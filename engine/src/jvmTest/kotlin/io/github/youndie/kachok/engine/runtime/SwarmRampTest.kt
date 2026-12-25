package io.github.youndie.kachok.engine.runtime

import io.github.youndie.kachok.engine.PeerId
import io.github.youndie.kachok.engine.PieceIndex
import io.github.youndie.kachok.engine.metainfo.Metainfo
import io.github.youndie.kachok.engine.peer.PeerAddress
import io.github.youndie.kachok.engine.peer.PeerConnection
import io.github.youndie.kachok.engine.peer.PeerDialer
import io.github.youndie.kachok.engine.peer.PeerEvent
import io.github.youndie.kachok.engine.picker.Bitfield
import io.github.youndie.kachok.engine.session.AgreeableHasher
import io.github.youndie.kachok.engine.session.Command
import io.github.youndie.kachok.engine.session.FakeBlock
import io.github.youndie.kachok.engine.session.FakeStorage
import io.github.youndie.kachok.engine.session.FakeTracker
import io.github.youndie.kachok.engine.session.Session
import io.github.youndie.kachok.engine.session.SessionConfig
import io.github.youndie.kachok.engine.session.torrent
import io.github.youndie.kachok.engine.wire.ExtensionHandshake
import io.github.youndie.kachok.engine.wire.Handshake
import io.github.youndie.kachok.engine.wire.Message
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import java.net.SocketTimeoutException
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * A real session and picker on a virtual clock. Only the network, disk and digest are fakes.
 * Similar to a public transfer with 8 MiB pieces: most addresses time out, some refuse, others
 * take minutes to unchoke us. The delays and rates are synthetic, in milliseconds per 16 KiB block.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SwarmRampTest {
    @Test
    fun aLongListOfDeadAddressesDoesNotHideTheFastPeers(): Unit =
        runTest {
            val peers =
                MutableList<Behaviour>(1_000) { index ->
                    when (index % 10) {
                        0, 1 -> Refusal
                        2 -> Closed
                        else -> Timeout
                    }
                }
            peers[8] = Sender(blockMillis = 100)
            peers[23] = Sender(unchokeAfter = 45_000)
            peers[73] = Sender(blockMillis = 40)
            peers[142] = Sender(roundTrip = 120)
            peers[226] = Sender(blockMillis = 6)
            val trial = runSwarm("mixed", peers, seconds = 60)
            assertTrue(trial.mibAt(30) >= 32, trial.summary)
            assertTrue(trial.mibAt(60) >= 128, trial.summary)
        }

    @Test
    fun resumingTriesTheProductivePeerBeforeRepeatingTheDeadPrefix(): Unit =
        runTest {
            val peers = listOf(Timeout, Sender())
            val trial = runSwarm("resume", peers, seconds = 22, dials = 1, pauseAt = 15)
            assertTrue(trial.mibAt(22) - trial.mibAt(15) >= 16, trial.summary)
        }

    @Test
    fun aPauseDoesNotLetAPendingHandshakeReopenTheTransfer(): Unit =
        runTest {
            val trial = runSwarm("pause", listOf(Sender(dialDelay = 1_500)), seconds = 3, pauseAt = 1)
            assertEquals(0, trial.sent.single())
        }

    @Test
    fun aSlowRouteGetsTheLongDeadlineOnRetryAndImmediatelyInASmallSwarm(): Unit =
        runTest {
            val seed = Sender(dialDelay = 6_000)
            val only = runSwarm("only", listOf(seed), seconds = 12)
            assertTrue(only.mibAt(12) >= 16, only.summary)
            val retry = runSwarm("second chance", listOf(seed) + List(70) { Timeout }, seconds = 50)
            assertEquals(0L, retry.mibAt(12))
            assertTrue(retry.mibAt(50) >= 32, retry.summary)
        }

    @Test
    fun aDistantSeedGetsEnoughRequestsToStayBusy(): Unit =
        runTest {
            val trial = runSwarm("distant", listOf(Sender(roundTrip = 160)), seconds = 20)
            assertTrue(trial.mibAt(20) >= 64, trial.summary)
        }

    /** A window worth less than the round trip never grows: half a second left this peer at 6 MiB. */
    @Test
    fun aSeedASecondAwayStillGetsAGrowingQueue(): Unit =
        runTest {
            val trial = runSwarm("a second away", listOf(Sender(blockMillis = 8, roundTrip = 1_000)), seconds = 60)
            assertTrue(trial.sent.single() / BLOCKS_IN_MIB >= 32, trial.summary)
        }

    @Test
    fun newAddressesGetATurnBeforeAnotherBatchOfTimeouts(): Unit =
        runTest {
            val peers = List(4) { Timeout } + Sender()
            val trial = runSwarm("retry", peers, seconds = 55, dials = 1)
            assertTrue(trial.mibAt(55) >= 32, trial.summary)
        }

    @Test
    fun aFullTableCanDiscoverAFasterPeerWithoutLosingALateSeed(): Unit =
        runTest {
            val peers =
                listOf(
                    Sender(unchokeAfter = 75_000),
                    Sender(blockMillis = 100),
                    Sender(unchokeAfter = 200_000, hasPieces = false),
                    Sender(unchokeAfter = 200_000),
                    Sender(blockMillis = 6),
                )
            val trial = runSwarm("full", peers, seconds = 100, connections = 4)
            assertTrue(trial.sent[0] > 4_000, "late seed lost: ${trial.summary}")
            assertTrue(trial.sent[4] > 1_000, "no rotation: ${trial.summary}")
        }

    @Test
    fun twentySilentSeatsStillProbeAndKeepTheDelayedSeed(): Unit =
        runTest {
            val starved = MutableList<Behaviour>(20) { Sender(unchokeAfter = 200_000) }
            starved[7] = Sender(unchokeAfter = 95_000)
            val trial = runSwarm("waiting", starved + Sender(), seconds = 110, connections = 20)
            assertTrue(trial.mibAt(55) >= 48, "all slots waited: ${trial.summary}")
            assertTrue(trial.sent[7] >= 3_000, "a late sender was lost: ${trial.summary}")
        }

    @Test
    fun twentyStalledUnchokedSendersCannotHoldTheWholeTable(): Unit =
        runTest {
            val stalled = List(20) { Sender(blockMillis = 90_000) }
            val trial = runSwarm("stalled", stalled + Sender(), seconds = 55, connections = 20)
            assertTrue(trial.mibAt(55) >= 48, "a request out is not evidence of progress: ${trial.summary}")
        }

    @Test
    fun retriesDoNotConsumeTheWholeExplorationBudget(): Unit =
        runTest {
            val result = runSwarm("retry rate", List(80) { Timeout }, seconds = 39)
            assertTrue(result.dialling.take(5).max() >= 60, "slow first pass")
            assertEquals(20, result.dialling.last(), "a second pass flooded the connection table")
        }

    @Test
    fun aSlowButBusyTableMakesRoomWithoutDroppingTheBestSender(): Unit =
        runTest {
            val peers =
                listOf(Sender(blockMillis = 20), Sender(blockMillis = 1_500), Sender(blockMillis = 40), Sender())
            val trial = runSwarm("slow table", peers, seconds = 55, connections = 3)
            assertTrue(trial.sent[0] >= 2_500, "lost the fastest sender: ${trial.summary}")
            assertTrue(trial.sent[3] >= 3_000, "a full table never tried the next peer: ${trial.summary}")
        }

    @Test
    fun aLateSeedAndAnAcceleratingPeerSurviveAnEarlyBurstAndDisconnect(): Unit =
        runTest {
            // Rounded five-second bands from a public transfer, with the original endpoints
            // and contents omitted. One sender sped up over 25s, another went quiet after 9s.
            val rising = Sender(bands = listOf(50, 9, 8, 6, 3, 4, 4, 4, 5, 5, 4, 4))
            val late = Sender(unchokeAfter = 45_000, blockMillis = 6)
            val burst = Sender(blockMillis = 3, disconnectAfter = 9_000)
            val trial = runSwarm("bursts", listOf(rising, late, burst, Timeout), seconds = 65, connections = 3)
            assertTrue(trial.sent[0] >= 11_000, "rising sender was lost: ${trial.summary}")
            assertTrue(trial.sent[1] >= 3_000, "late peer was lost: ${trial.summary}")
            assertTrue(trial.sent[2] > 2_000, "the initial burst was missed: ${trial.summary}")
            assertTrue(trial.mibAt(65) >= 240, trial.summary)
        }

    @Test
    fun theFirstPieceIsFinishedEvenWhenOneSenderGoesSilent(): Unit =
        runTest {
            val peers = listOf(Sender(blockMillis = 60_000), Sender(roundTrip = 50))
            val trial = runSwarm("silent", peers, seconds = 9)
            assertTrue(trial.firstPieceFinished, "the first piece still has a hole: ${trial.summary}")
            assertTrue(trial.mibAt(9) >= 32, trial.summary)
        }

    @Test
    fun aPeersAdvertisedRequestQueueIsRespected(): Unit =
        runTest {
            val trial = runSwarm("small queue", listOf(Sender(queue = 4)), seconds = 8)
            assertTrue(trial.sent.single() > 0)
            assertTrue(trial.highWater <= 4, "peer allowed four requests, got ${trial.highWater}")
        }

    /**
     * B-268: slow peers of many speeds hold a block of every open piece between them, and the window
     * is full. Without stealing the fast one gave 1.7 MiB/s of its 16 here, and nobody was
     * unreachable, silent or lying about it.
     */
    @Test
    fun aFastPeerIsNotHeldToThePaceOfSlowOnes(): Unit =
        runTest {
            val trial = runSwarm("motley", motley() + near(), seconds = 30)
            assertTrue(trial.sent.last() / BLOCKS_IN_MIB >= 30 * 8, "the fast peer stood idle: ${trial.sent.last()}")
            assertTrue(trial.duplicates <= trial.sent.sum() / 20, "${trial.duplicates} blocks came twice")
        }

    /** It joins when every block is spoken for, with no rate to its name, and still gets up to speed. */
    @Test
    fun aFastPeerThatJoinsAFullWindowGetsUpToSpeed(): Unit =
        runTest {
            val trial = runSwarm("late", motley() + near(unchokeAfter = 10_000), seconds = 30)
            assertTrue(trial.sent.last() / BLOCKS_IN_MIB >= 20 * 8, "the fast peer stood idle: ${trial.sent.last()}")
        }

    /** From 16 KiB/s to 530, each with half a second of its sending past recall. */
    private fun motley(): List<Behaviour> =
        List(180) { index ->
            Sender(
                blockMillis = listOf(30L, 60, 100, 200, 400, 1_000)[index % 6],
                roundTrip = 60,
                sendBuffer = 500,
            )
        }

    /** A neighbour: 16 MiB/s, two milliseconds away. */
    private fun near(unchokeAfter: Long = 0): Behaviour =
        Sender(blockMillis = 1, roundTrip = 2, unchokeAfter = unchokeAfter, sendBuffer = 0)

    /** Multiple discovery orders, including addresses learned after the first tracker response. */
    @Test
    fun aShuffledSwarmReachesSpeedAcrossDifferentOrders(): Unit =
        runTest {
            val results = (1..5).map { seed -> replay(seed) }
            val median = results.map { it.mibAt(60) }.sorted()[results.size / 2]
            val quickStarts = results.count { it.mibAt(30) >= 32 }
            assertTrue(quickStarts >= 4, "only $quickStarts of five swarms reached 32 MiB by 30 seconds")
            assertTrue(median >= 320, "median at 60 seconds was $median MiB")
        }

    private suspend fun TestScope.replay(
        seed: Int,
        dials: Int = SetLimits.RECOMMENDED_MAX_DIALS,
        pipeline: Int = RuntimeOptions.DEFAULT_PIPELINE,
    ): Result {
        val profiles =
            buildList {
                repeat(680) { add(Timeout) }
                repeat(170) { add(Refusal) }
                repeat(100) { add(Closed) }
                repeat(30) { add(Sender(unchokeAfter = 120_000)) }
                repeat(10) { add(Sender(blockMillis = 200, roundTrip = 120)) }
                repeat(5) { add(Sender(blockMillis = 40, roundTrip = 80)) }
                repeat(3) { add(Sender(unchokeAfter = 30_000, roundTrip = 60)) }
                add(Sender(roundTrip = 100))
                add(Sender(blockMillis = 6, roundTrip = 140))
            }
        return runSwarm(
            "shuffle-$seed",
            profiles.shuffled(Random(seed)),
            seconds = 60,
            initial = 80,
            dials = dials,
            pipeline = pipeline,
        )
    }

    private sealed interface Behaviour

    private object Timeout : Behaviour

    private object Refusal : Behaviour

    private object Closed : Behaviour

    private class Sender(
        val blockMillis: Long = 3,
        val roundTrip: Long = 40,
        val unchokeAfter: Long = 0,
        val hasPieces: Boolean = true,
        val queue: Int = 250,
        val dialDelay: Long = roundTrip,
        val bands: List<Long> = emptyList(),
        val disconnectAfter: Long? = null,
        /**
         * Milliseconds of its own sending a peer has already handed to the socket, which a cancel
         * cannot take back; half a second in libtorrent. Null keeps the simpler model, where a
         * cancelled block is never sent and leaves a gap where it would have been.
         */
        val sendBuffer: Long? = null,
    ) : Behaviour

    private class Result(
        val mib: List<Long>,
        val sent: List<Int>,
        val highWater: Int,
        val firstPieceFinished: Boolean,
        val dialling: List<Int>,
        val duplicates: Long,
    ) {
        fun mibAt(second: Int) = mib[second - 1]

        val summary get() =
            "MiB per 5s checkpoint: ${mib.filterIndexed { i, _ -> (i + 1) % 5 == 0 }}, " +
                "blocks by sender: ${sent.filter { it > 0 }}"
    }

    private suspend fun TestScope.runSwarm(
        name: String,
        peers: List<Behaviour>,
        seconds: Int,
        connections: Int = SetLimits.RECOMMENDED_MAX_CONNECTIONS,
        dials: Int = SetLimits.RECOMMENDED_MAX_DIALS,
        pipeline: Int = RuntimeOptions.DEFAULT_PIPELINE,
        initial: Int = peers.size,
        pauseAt: Int? = null,
    ): Result {
        val meta = torrent(pieces = 256, pieceLength = 8 * MIB)
        val addresses = peers.indices.map { PeerAddress("192.0.2.1", 10_000 + it) }
        val network = SimulatedNetwork(this, meta, addresses.zip(peers).toMap())
        val budget = SharedConnectionBudget(connections, dials, testScheduler.timeSource)
        val storage = FakeStorage()
        val capacity = SharedBlockBudget.split(192L * MIB, connections).second
        val blockBudget = SharedBlockBudget(capacity, testScheduler.timeSource).holder()
        val session =
            Session(
                metainfo = meta,
                peerId = PeerId("-KA0001-0123456789AB".encodeToByteArray()),
                listenPort = 6881,
                dialer = network,
                trackerClient = FakeTracker(addresses.take(initial)),
                storage = storage,
                hasher = AgreeableHasher(meta),
                config =
                    SessionConfig(
                        maxPeers = RuntimeOptions.DEFAULT_MAX_PEERS,
                        pipelineDepth = pipeline,
                        maxStartedPieces =
                            TorrentRuntime
                                .startedPieces(meta, RuntimeOptions.DEFAULT_MAX_PEERS, pipeline),
                        connections = budget,
                        pieceBudget = blockBudget,
                    ),
                random = Random(21),
                timeSource = testScheduler.timeSource,
            )
        val job = session.start(this)
        val progress = mutableListOf<Long>()
        val dialling = mutableListOf<Int>()
        try {
            session.send(Command.Share(connections, dials))
            repeat(seconds) { index ->
                if (index == pauseAt) session.send(Command.Pause)
                if (pauseAt != null && index == pauseAt + 2) session.send(Command.Resume)
                if (index == 10 && initial < peers.size) session.send(Command.AddPeers(addresses.drop(initial)))
                testScheduler.advanceTimeBy(1.seconds)
                testScheduler.runCurrent()
                val state = session.state.value
                check(state.sessionError == null) { state.sessionError ?: "failed session" }
                check(state.hashFailures == 0)
                if (state.paused) assertEquals(0, budget.connections - budget.dialling, "active peer while paused")
                check(budget.dialling <= dials && budget.connections <= connections)
                check(blockBudget.blocks <= capacity)
                progress += state.downloaded / MIB
                dialling += budget.dialling
                if ((index + 1) % 5 == 0) {
                    val sent = if (peers.size <= 10) addresses.map { network.sent[it] ?: 0 } else emptyList()
                    println(
                        "swarm=$name t=${index + 1}s MiB=${progress.last()} attempts=${state.dialsAttempted} " +
                            "connected=${state.connectedPeers} unchoked=${state.unchokedPeers} " +
                            "pending=${state.outstandingRequests} " +
                            "rotations=${state.disconnectReasons["rotated"] ?: 0}" +
                            if (sent.isEmpty()) "" else " blocks=$sent",
                    )
                }
            }
        } finally {
            job.cancelAndJoin()
            blockBudget.close()
        }
        assertEquals(0, budget.connections)
        assertEquals(0, budget.dialling)
        return Result(
            progress,
            addresses.map { network.sent[it] ?: 0 },
            network.highWater,
            network.firstPiece in storage.written,
            dialling,
            session.state.value.duplicateBlocks
                .toLong(),
        )
    }

    private class SimulatedNetwork(
        val clock: TestScope,
        val meta: Metainfo,
        val peers: Map<PeerAddress, Behaviour>,
    ) : PeerDialer {
        val sent = mutableMapOf<PeerAddress, Int>()
        var highWater = 0
        var firstPiece: PieceIndex? = null

        override suspend fun connect(address: PeerAddress): PeerConnection =
            connect(address, PeerDialer.DEFAULT_CONNECT_TIMEOUT)

        override suspend fun connect(
            address: PeerAddress,
            connectTimeout: Duration,
        ): PeerConnection =
            when (val behaviour = peers.getValue(address)) {
                Timeout -> {
                    delay(connectTimeout)
                    throw SocketTimeoutException()
                }

                Refusal -> {
                    delay(80)
                    error("Connection refused")
                }

                Closed -> {
                    delay(600)
                    error("peer closed during the handshake")
                }

                is Sender -> {
                    if (behaviour.dialDelay > connectTimeout.inWholeMilliseconds) {
                        delay(connectTimeout)
                        throw SocketTimeoutException()
                    }
                    delay(behaviour.dialDelay)
                    Link(address, behaviour)
                }
            }

        private inner class Link(
            override val address: PeerAddress,
            val profile: Sender,
        ) : PeerConnection {
            override val events = Channel<PeerEvent>(Channel.UNLIMITED)
            override val uploaded = 0L
            override val handshake =
                Handshake(
                    meta.infoHash,
                    PeerId(
                        address.port
                            .toString()
                            .padStart(20, '0')
                            .encodeToByteArray(),
                    ),
                    Handshake.reservedBits(extensionProtocol = true),
                )
            private val pending = mutableMapOf<Pair<PieceIndex, Int>, Job>()
            private var available = 0L
            private val queued = ArrayDeque<Pair<Message.Request, Long>>()
            private var uplink: Job? = null
            private val started = clock.testScheduler.currentTime
            private val greetings =
                clock.backgroundScope.launch {
                    val extensions = ExtensionHandshake(requestQueueLength = profile.queue)
                    events
                        .send(
                            PeerEvent.Received(Message.Extended(ExtensionHandshake.HANDSHAKE_ID, extensions.encode())),
                        )
                    val pieces = Bitfield(meta.pieceCount)
                    if (profile.hasPieces) repeat(meta.pieceCount) { pieces.set(it) }
                    events.send(PeerEvent.Received(Message.Bitfield(pieces.toBytes())))
                    delay(profile.unchokeAfter)
                    events.send(PeerEvent.Received(Message.Unchoke))
                    profile.disconnectAfter?.let { lifetime ->
                        delay(lifetime)
                        // What was still on its way is lost with the connection. A block due in this
                        // same millisecond would otherwise be sent into a closed channel.
                        pending.values.forEach { it.cancel() }
                        events.close()
                    }
                }

            override suspend fun send(message: Message) {
                when (message) {
                    is Message.Request -> {
                        if (firstPiece == null) firstPiece = message.piece
                        if (profile.sendBuffer != null) {
                            queued += message to clock.testScheduler.currentTime + profile.roundTrip / 2
                            if (uplink?.isActive != true) uplink = clock.backgroundScope.launch { drain() }
                            return
                        }
                        val key = message.piece to message.begin
                        val now = clock.testScheduler.currentTime
                        // Requests can overlap their round trips, but share one serial uplink.
                        val band = ((now - started) / 5_000).toInt()
                        val pace = profile.bands.getOrNull(band) ?: profile.blockMillis
                        available = maxOf(available, now + profile.roundTrip) + pace
                        val wait = available - now
                        pending[key] =
                            clock.backgroundScope.launch {
                                delay(wait)
                                pending.remove(key)
                                sent[address] = (sent[address] ?: 0) + 1
                                val block = FakeBlock(message.piece, message.begin, message.length)
                                events.send(PeerEvent.BlockReceived(block))
                            }
                        highWater = maxOf(highWater, pending.size)
                    }

                    is Message.Cancel -> {
                        pending.remove(message.piece to message.begin)?.cancel()
                        val sending = (profile.sendBuffer ?: 0L) / profile.blockMillis
                        val at =
                            queued.indexOfFirst { (asked, _) ->
                                asked.piece == message.piece && asked.begin == message.begin
                            }
                        if (at > sending) queued.removeAt(at)
                    }

                    else -> {
                        return
                    }
                }
            }

            /** One block after another, each a trip away: what is cancelled makes room for the next. */
            private suspend fun drain() {
                while (queued.isNotEmpty()) {
                    val (request, arrives) = queued.first()
                    delay((arrives - clock.testScheduler.currentTime).coerceAtLeast(0) + profile.blockMillis)
                    queued.removeFirst()
                    clock.backgroundScope.launch {
                        delay(profile.roundTrip / 2)
                        sent[address] = (sent[address] ?: 0) + 1
                        events.trySend(PeerEvent.BlockReceived(FakeBlock(request.piece, request.begin, request.length)))
                    }
                }
            }

            override suspend fun sendBlock(
                piece: PieceIndex,
                begin: Int,
                length: Int,
            ) = error("no upload requested")

            override fun close() {
                greetings.cancel()
                uplink?.cancel()
                pending.values.forEach { it.cancel() }
                events.close()
            }
        }
    }

    private companion object {
        const val MIB = 1024 * 1024
        const val BLOCKS_IN_MIB = 64

        @JvmStatic
        fun main(args: Array<String>) {
            val test = SwarmRampTest()
            val first = args.getOrNull(0)?.toInt() ?: 1
            val last = args.getOrNull(1)?.toInt() ?: 24
            val dials = args.getOrNull(2)?.toInt() ?: SetLimits.RECOMMENDED_MAX_DIALS
            val pipeline = args.getOrNull(3)?.toInt() ?: RuntimeOptions.DEFAULT_PIPELINE
            require(args.size <= 4 && first <= last && dials > 0 && pipeline > 0) {
                "Expected firstSeed lastSeed [dials [pipeline]]"
            }
            println("seed=$first..$last dials=$dials pipeline=$pipeline")
            val results = mutableListOf<Long>()
            for (seed in first..last) {
                runTest {
                    val trial = with(test) { replay(seed, dials, pipeline) }
                    results += trial.mib.last()
                    println("trial,$seed," + trial.mib.joinToString(","))
                }
            }
            results.sort()
            val median = (results[(results.size - 1) / 2] + results[results.size / 2]) / 2.0
            println("median at 60s: $median MiB, reached 32 MiB: ${results.count { it >= 32 }}/${results.size}")
        }
    }
}

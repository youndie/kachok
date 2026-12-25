package io.github.youndie.kachok.engine.session

import io.github.youndie.kachok.engine.PeerId
import io.github.youndie.kachok.engine.PieceIndex
import io.github.youndie.kachok.engine.choke.BothBudgets
import io.github.youndie.kachok.engine.choke.Choker
import io.github.youndie.kachok.engine.choke.PeerRates
import io.github.youndie.kachok.engine.choke.RateMeter
import io.github.youndie.kachok.engine.choke.TokenBucket
import io.github.youndie.kachok.engine.dht.Dht
import io.github.youndie.kachok.engine.metainfo.Metainfo
import io.github.youndie.kachok.engine.peer.CompactPeers
import io.github.youndie.kachok.engine.peer.PeerAddress
import io.github.youndie.kachok.engine.peer.PeerConnection
import io.github.youndie.kachok.engine.peer.PeerDialer
import io.github.youndie.kachok.engine.peer.PeerEvent
import io.github.youndie.kachok.engine.peer.clientOf
import io.github.youndie.kachok.engine.picker.Bitfield
import io.github.youndie.kachok.engine.picker.PiecePicker
import io.github.youndie.kachok.engine.resume.ResumeRecord
import io.github.youndie.kachok.engine.resume.ResumeStore
import io.github.youndie.kachok.engine.resume.StartupVerifier
import io.github.youndie.kachok.engine.storage.BlockWriter
import io.github.youndie.kachok.engine.storage.PieceHasher
import io.github.youndie.kachok.engine.storage.PieceOutcome
import io.github.youndie.kachok.engine.storage.Storage
import io.github.youndie.kachok.engine.storage.piecesOf
import io.github.youndie.kachok.engine.storage.unwantedPieces
import io.github.youndie.kachok.engine.storage.verifiedBytesPerFile
import io.github.youndie.kachok.engine.tracker.AnnounceEvent
import io.github.youndie.kachok.engine.tracker.AnnounceRequest
import io.github.youndie.kachok.engine.tracker.TrackerClient
import io.github.youndie.kachok.engine.tracker.TrackerException
import io.github.youndie.kachok.engine.wire.ExtensionHandshake
import io.github.youndie.kachok.engine.wire.Handshake
import io.github.youndie.kachok.engine.wire.Message
import io.github.youndie.kachok.engine.wire.MetadataMessage
import io.github.youndie.kachok.engine.wire.PeerWire
import io.github.youndie.kachok.engine.wire.PexMessage
import io.github.youndie.kachok.engine.wire.WireException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.ContinuationInterceptor
import kotlin.random.Random
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/**
 * One torrent, running.
 *
 * The session owns everything with a lifetime: the peers, the tracker loop, the writer, the timer.
 * They are all children of one `SupervisorJob`, so cancelling the session cancels every peer, and
 * one peer failing does not take the others with it.
 *
 * **Two doors, and no others.** A `StateFlow` out — conflated, so a reader sees the latest state
 * and never a backlog of updates — and a `Channel<Command>` in. That pair is the whole API a UI
 * talks to, which is what lets phase 2 put a socket between them ([B-40]) instead of redesigning
 * this class.
 *
 * **One timer for the whole session, never one per peer** (research §1.5, D1). Keep-alives at two
 * minutes, `force()` on its own interval, and later the ten-second choke pass — all of them are
 * session-wide periods, so a thousand peers cost one waking coroutine rather than a thousand.
 */
public class Session(
    public val metainfo: Metainfo,
    private val peerId: PeerId,
    private val listenPort: Int,
    private val dialer: PeerDialer,
    private val trackerClient: TrackerClient,
    private val hasher: PieceHasher,
    private val storage: Storage,
    /**
     * Where progress is recorded, or null for a session that keeps none.
     *
     * Optional because a client that refuses to download when it cannot save its progress is
     * worse than one that re-hashes on the next start.
     */
    private val resume: ResumeStore? = null,
    private val config: SessionConfig = SessionConfig(),
    private val timeSource: TimeSource = TimeSource.Monotonic,
    /**
     * Where a blocking call may go.
     *
     * The session confines its own state to one thread (see [start]); a dial is the one blocking
     * thing it does itself, and doing that under the confinement would stop the whole session for
     * the length of a TCP timeout. Null means "there is nowhere else", which is what the tests
     * want: a single-threaded test dispatcher is the point of them.
     */
    private val blocking: CoroutineDispatcher? = null,
    /**
     * The DHT, or null for a client that does not speak it.
     *
     * Null and not a flag: a session with no DHT has no socket, no routing table and no bootstrap
     * traffic, which is what "off" has to mean for something that talks to strangers.
     */
    private val dht: Dht? = null,
    /**
     * The one source of chance in the session: the optimistic unchoke, and the first piece.
     *
     * Injectable because BEP 3's optimistic slot is chosen at random among *all* peers, interested
     * or not — so with a seeded source a test can say which peer loses its slot, and without one it
     * can only say that somebody did.
     */
    private val random: Random = Random.Default,
    /**
     * Files this client will not ask for, by their index in [metainfo].
     *
     * The picker is told which *pieces* that makes skippable — only those every byte of which
     * belongs to an unwanted file — and everything else follows: what is announced as `left`, what
     * counts as complete, and what the *Files* tab draws a tick against.
     */
    unwantedFiles: Set<Int> = emptySet(),
    /**
     * Files whose pieces are asked for before every other's, by index
     * ([B-106](../../../../../../../../docs/backlog/B-106-per-file-priority.md)).
     *
     * Both this and [unwantedFiles] are the *opening* picture; [Command.PrioritiseFile] changes
     * either while the torrent runs, which is why neither is a `val` inside.
     */
    highFiles: Set<Int> = emptySet(),
    /** Ask for pieces in order. Decided when the torrent is opened; [Command.Reconfigure] changes it. */
    private val sequential: Boolean = false,
) {
    private val picker = PiecePicker(metainfo, config.maxStartedPieces, random, sequential, config.pieceBudget)

    /** Which files are not fetched, and which are fetched first. Sets, because a command moves one file at a time. */
    private val skipped: MutableSet<Int> = unwantedFiles.toMutableSet()
    private val raised: MutableSet<Int> = highFiles.toMutableSet()

    private fun priorityOf(file: Int): FilePriority =
        when (file) {
            in skipped -> FilePriority.SKIP
            in raised -> FilePriority.HIGH
            else -> FilePriority.NORMAL
        }

    /**
     * Hands the picker the two pools, derived from the file sets and the piece boundaries.
     *
     * Always, empty sets included. It used to return early when both were empty, which is right at
     * start-up and wrong on a running torrent: taking the last file off `skip` left the picker with
     * the old skip set, so the file was still not fetched and `left` still did not count it
     * ([B-132](../../../../../../../../docs/backlog/B-132-left-goes-negative-when-files-are-skipped.md)).
     */
    private fun applyPriorities() {
        picker.prioritise(unwantedPieces(metainfo, skipped), piecesOf(metainfo, raised))
    }

    private val choker = Choker(config.maxUnchoked, random = random)
    private val writer = BlockWriter(metainfo, hasher, storage)
    private val commands = Channel<Command>(Channel.BUFFERED)

    private val mutableState =
        MutableStateFlow(
            SessionState(
                infoHash = metainfo.infoHash,
                name = metainfo.name,
                totalLength = metainfo.totalLength,
                pieceCount = metainfo.pieceCount,
                // From the first state and not from the first restore: a control reading this
                // before the disk check finishes would show the wrong order for as long as the
                // check takes, which on a large torrent is minutes.
                sequential = sequential,
            ),
        )

    /** The only thing outside the engine reads. Conflated: the latest state, not every update. */
    public val state: StateFlow<SessionState> = mutableState.asStateFlow()

    private val connected = LinkedHashMap<PeerAddress, PeerLink>()
    private var known = LinkedHashSet<PeerAddress>()
    private val failed = LinkedHashMap<PeerAddress, Failure>()

    /**
     * When an address last failed, and how many dials in a row have failed on it.
     *
     * [dialsInARow] is what separates a peer from an address. A peer that answered and later hung
     * up is live and gets [SessionConfig.reconnectDelay] flat — it is worth asking again soon. An
     * address that has never completed a handshake is, on a public swarm, most often a peer behind
     * a NAT with nothing forwarded (research D14), and asking it again on the same schedule for the
     * life of the torrent is the treadmill B-118 measured. So only a *dial* failure counts here,
     * and a handshake clears the entry.
     */
    private class Failure(
        val at: kotlin.time.TimeMark,
        val dialsInARow: Int,
    )

    /**
     * How long an address waits before [connectMore] will look at it again.
     *
     * Doubling rather than a fixed multiple of the failure count: the useful range spans three
     * orders of magnitude — a peer that was there a second ago and one that has been dark since
     * the torrent was added — and a linear step either crawls to the ceiling or overshoots the
     * flickering peer. The shift is capped well below the width of an `Int` so that an address
     * failing for a week cannot overflow it into a negative, which would dial it every tick.
     */
    private fun retryAfter(failure: Failure): kotlin.time.Duration {
        val doublings = (failure.dialsInARow - 1).coerceIn(0, MAX_BACKOFF_DOUBLINGS)
        return (config.reconnectDelay * (1 shl doublings)).coerceAtMost(config.maxReconnectDelay)
    }

    /** Records a failed dial, carrying the address's streak forward. */
    private fun dialFailed(address: PeerAddress) {
        failed[address] = Failure(timeSource.markNow(), (failed[address]?.dialsInARow ?: 0) + 1)
    }

    /**
     * Records that a peer which *did* answer is gone.
     *
     * A streak of zero, which [retryAfter] reads as the flat delay: whatever ended this connection,
     * the address is one a handshake has completed on, and it has earned the short wait.
     */
    private fun peerLeft(address: PeerAddress) {
        failed[address] = Failure(timeSource.markNow(), 0)
    }

    /**
     * Addresses whose dial has gone out and not yet come back.
     *
     * The third state a known address can be in, and the one that did not exist. [connected] says
     * a peer answered, [failed] says it refused; an address inside a ten-second `connect` was in
     * neither, so it was dialled again by every caller of [connectMore] that happened along. See
     * that function for what the duplicate costs.
     *
     * An address leaves here when the dial ends, even when cancellation races its launch.
     */
    private val dialling = HashSet<PeerAddress>()

    /** [SessionState.dialsAttempted] and its two companions, kept here and published on change. */
    private var dialsAttempted = 0L
    private var dialsHandshaked = 0L
    private val dialFailures = LinkedHashMap<String, Int>()

    /** [SessionState.disconnects] and its tally. The mirror of the two above. */
    private var disconnects = 0L
    private val disconnectReasons = LinkedHashMap<String, Int>()

    /** B-112: what came of each interested peer, counted at its teardown. */
    private val interestOutcomes = HashMap<String, Int>()

    /**
     * How many peers to keep up, which [Command.Reconfigure] may change.
     *
     * A field rather than `config.maxPeers` because a running session can be told a new number and
     * `SessionConfig` is the number it started with.
     */
    private var ownMaxPeers = config.maxPeers

    /** The set's share of the client's connections for this torrent; null when it gave none (B-152). */
    private var shareOfPeers: Int? = null

    /** The set's share of the client's dials in flight for this torrent; null when it gave none (B-154). */
    private var shareOfDials: Int? = null

    /** The connections to keep up: this torrent's own number, or its share of the client's if smaller. */
    private val maxPeers: Int get() = shareOfPeers?.let { minOf(it, ownMaxPeers) } ?: ownMaxPeers

    private var announceInterval = DEFAULT_ANNOUNCE_SECONDS

    /**
     * What each tracker last said, by its URL.
     *
     * Keyed rather than indexed because the announce list is the metainfo's and this is a record of
     * attempts: a tracker never reached has no entry, which is what [TrackerView.Status.NotTried]
     * is drawn from.
     */
    private val trackerReports = LinkedHashMap<String, TrackerReport>()

    /** When the last DHT pass finished announcing, so the panel can count down to the next. */
    private var dhtAnnouncedAt: kotlin.time.TimeMark? = null

    /**
     * Ends [dhtLoop]'s wait early: a resume sends one, so a torrent that was paused looks in the
     * DHT now and not when the interval it was sleeping through runs out (B-141). Conflated, so
     * any number of resumes during one wait is one wake-up.
     */
    private val dhtWake = Channel<Unit>(Channel.CONFLATED)

    /** One tracker's last answer: when, what, and how long it asked to be left alone for. */
    private class TrackerReport(
        val at: kotlin.time.TimeMark,
        val failure: String?,
        val peers: Int,
        val intervalSeconds: Long,
    )

    /**
     * The session's two rate limits (B-22). Both are unlimited by default, and an unlimited bucket
     * takes no decision — the code paths below are the same ones an unthrottled client runs.
     */
    private val uploadBudget = TokenBucket(config.uploadLimitBytesPerSecond)
    private val downloadBudget = TokenBucket(config.downloadLimitBytesPerSecond)

    /**
     * What a byte is spent from: this session's bucket and the client's, together (B-151). The
     * session refills and retunes only its own; the client's refills itself.
     */
    private val upload = BothBudgets(uploadBudget, config.sharedUpload)
    private val download = BothBudgets(downloadBudget, config.sharedDownload)

    /**
     * Held by the set's queue rather than paused by a person (B-151). While true, [paused] is true
     * as well — the session is not transferring — and the published state says queued, not paused.
     */
    private var queued = false

    /** Rotated every tick so that a limited uplink is shared rather than taken by whoever asked first. */
    private var uploadTurn = 0

    /**
     * Bytes served by connections that have since gone, plus what the resume record carried.
     *
     * **The truthful count of an upload is the connection's own**, taken after `transferTo`
     * returned — and a connection that has left takes its counter with it. Until B-110 the state
     * summed the *live* connections at the moment a block was queued (before the writer had sent
     * it) and the tracker was told a field nothing ever incremented; both read zero for six
     * milestones, and both were right about what this client served.
     */
    private var departedUploaded = 0L

    private fun uploadedSoFar(): Long = departedUploaded + connected.values.sumOf { it.connection.uploaded }

    private var stopping = false

    /**
     * Not transferring, and not gone.
     *
     * Read in four places that would otherwise start work a paused session must not do: dialling a
     * peer, requesting a block, answering an incoming handshake, and telling a tracker or the DHT
     * that this client is here. Each of them is also guarded by [stopping], and the two are not the
     * same condition — a stopped session has left, a paused one is waiting.
     */
    private var paused = false
    private val startedAt = timeSource.markNow()

    /** The only way to change a session from outside. */
    public suspend fun send(command: Command) {
        commands.send(command)
    }

    /**
     * Reads the resume record and checks the disk, before any peer is dialled.
     *
     * Separate from [start] and suspending on purpose: a full check of a large torrent takes
     * minutes, and it must finish before the picker can hand out a single request — a client that
     * announced itself and then discovered it already had half the torrent would have asked the
     * swarm for it first.
     */
    public suspend fun restore(hasher: PieceHasher) {
        verify(resume?.load()?.let { withoutWhatIsGone(it) }, hasher)
    }

    /**
     * [record] without the pieces whose file somebody deleted, or cut short, since it was written.
     *
     * **Saved before anything is hashed.** The files have been opened and have their full length again,
     * so the next start cannot see that one of them was gone. A client that ended during the check would
     * leave a record that vouches for zeros
     * ([B-240](../../../../../../../../docs/backlog/B-240-a-file-that-is-gone-is-seeded-as-zeros.md)).
     */
    private suspend fun withoutWhatIsGone(record: ResumeRecord): ResumeRecord {
        val left = Bitfield(metainfo.pieceCount)
        (0 until metainfo.pieceCount)
            .filter { record.verified[it] && storage.wasThere(PieceIndex(it)) }
            .forEach(left::set)
        if (left.cardinality == record.verified.cardinality) return record
        return ResumeRecord(record.infoHash, left, record.uploaded, record.downloaded).also { resume?.save(it) }
    }

    /**
     * The pass itself, shared by the start-up check and [Command.Recheck].
     *
     * The record is the only difference between them: at start-up it says which pieces need not be
     * read, and a re-check passes null because "trust nothing" is the entire reason somebody asked
     * for one.
     */
    private suspend fun verify(
        record: ResumeRecord?,
        hasher: PieceHasher,
        onMissing: (PieceIndex) -> Unit = {},
    ) {
        // Before the restore, and every time: `forget` has just emptied the picker, so a re-check
        // re-applies the same sets rather than losing them.
        applyPriorities()
        val verified =
            StartupVerifier(metainfo, storage, hasher).verify(record, onMissing) { checked, total ->
                publish { it.copy(verifiedPieces = checked, verifyingOf = total) }
            }
        picker.restore(verified)
        departedUploaded = record?.uploaded ?: 0
        publish {
            it.withPickedPieces().copy(
                uploaded = record?.uploaded ?: 0,
                verifiedPieces = metainfo.pieceCount,
                verifyingOf = metainfo.pieceCount,
                sequential = sequential,
            )
        }
    }

    /** The four figures that say what this client has, all from the picker. */
    private fun SessionState.withPickedPieces(): SessionState =
        copy(
            completedPieces = picker.completed.cardinality,
            downloaded =
                (0 until metainfo.pieceCount)
                    .filter { picker.completed[it] }
                    .sumOf { metainfo.pieceLengthAt(PieceIndex(it)).toLong() },
            // BEP 3's `left` is what this client still needs, and it does not need the files
            // it is skipping; the picker counts it in pieces, the unit it is paid off in.
            left = picker.left,
            // The picker's too, for the same reason: done is having every wanted piece. The
            // bitfield's own answer counts the skipped files, and a torrent that skips one
            // then read `left 0 B` and *downloading* for good (B-149).
            isComplete = picker.isComplete,
        )

    /**
     * Starts every coroutine of this session as a child of [scope] and returns their parent.
     *
     * Joining the returned job waits for a clean stop: the tracker has heard `stopped`, the peers
     * are closed and the storage is flushed.
     *
     * **[startPaused] is not the same as starting and then pausing.** A torrent restored in a
     * paused state has to come up without touching the swarm at all; starting it normally would
     * announce `started`, dial peers, and then the pause would announce `stopped` and hang all of
     * them up — a round of churn on every restart, per paused torrent, over a decision that was
     * taken before the process began. The flag is set before the loops launch, and
     * [announceLoop] already says nothing while it is true.
     */
    public fun start(
        scope: CoroutineScope,
        startPaused: Boolean = false,
        /** Start held by the set's queue (B-151): not transferring, and saying so as queued. */
        startQueued: Boolean = false,
    ): Job {
        if (startPaused) {
            paused = true
            publish { it.copy(paused = true) }
        } else if (startQueued) {
            paused = true
            queued = true
            publish { it.copy(queued = true) }
        }
        val sessionJob = SupervisorJob(scope.coroutineContext[Job])
        // **One thread for the session's own state, and this is not an optimisation.**
        //
        // The peer table, the picker and every `PeerLink` are ordinary mutable structures with no
        // locks, touched by the timer, the tracker loop, the writer's outcomes and one coroutine
        // per peer. The engine's dispatcher is a virtual-thread-per-task executor, which runs all
        // of those on as many carriers as the machine has — so "ordinary mutable structure" meant
        // "data race". Against a real swarm it surfaced as a `NullPointerException` reading a
        // `LinkedHashMap` another thread was writing; the single-threaded test dispatcher had
        // hidden it completely.
        //
        // `limitedParallelism(1)` makes the session one logical actor again, and costs nothing:
        // its work is bookkeeping, and everything expensive — sockets, hashing, the disk — already
        // runs elsewhere. Nothing that blocks may run here; see [blocking].
        val current = scope.coroutineContext[ContinuationInterceptor] as? CoroutineDispatcher
        val confined = current?.limitedParallelism(1)
        val sessionScope =
            CoroutineScope(
                scope.coroutineContext + sessionJob +
                    (confined ?: kotlin.coroutines.EmptyCoroutineContext),
            )

        sessionScope.launchGuarded("writer") { writer.run() }
        sessionScope.launchGuarded("outcomes") { consumeOutcomes(sessionScope) }
        sessionScope.launchGuarded("tracker") { announceLoop(sessionScope) }
        if (dht != null && !metainfo.isPrivate && config.dhtBootstrap.isNotEmpty()) {
            sessionScope.launchGuarded("dht") { dhtLoop(sessionScope) }
        }
        sessionScope.launchGuarded("timer") { timerLoop(sessionScope) }
        sessionScope.launchGuarded("commands") { commandLoop(sessionScope, sessionJob) }
        return sessionJob
    }

    private suspend fun commandLoop(
        scope: CoroutineScope,
        sessionJob: Job,
    ) {
        for (command in commands) {
            if (command != Command.Stop) {
                carryOut(command, scope)
                continue
            }
            // Whatever fails on the way out, this session is over: nobody would answer another stop.
            try {
                reporting("stop") { shutDown() }
            } finally {
                sessionJob.cancel()
            }
            return
        }
    }

    /**
     * A failure of [step] is this step's own: the session says it, and the next command is carried out, a stop above
     * all ([B-243](../../../../../../../../docs/backlog/B-243-a-torrent-removed-without-its-disk-comes-back.md)).
     *
     * A pause whose flush threw used to end the loop. The torrent could not be stopped after that, and a removal waited
     * for a stop that nobody read.
     *
     * What the session said before stays. A writer that lost its disk is why the pause failed too, and it is the
     * sentence that says so. As in [tick], the mark comes off when what made it works again.
     */
    private suspend fun reporting(
        what: String,
        step: suspend () -> Unit,
    ) {
        fun isFree() = mutableState.value.sessionError?.startsWith("$what: ") ?: true
        try {
            step()
            if (isFree()) publish { it.copy(sessionError = null) }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            if (isFree()) publish { it.copy(sessionError = "$what: ${failure.message ?: failure::class.simpleName}") }
        }
    }

    private fun nameOf(command: Command): String =
        when (command) {
            Command.Pause -> "pause"
            Command.Recheck -> "check"
            else -> "command"
        }

    private suspend fun carryOut(
        command: Command,
        scope: CoroutineScope,
    ) {
        reporting(nameOf(command)) {
            when (command) {
                is Command.AddPeers -> {
                    known += command.peers
                    publish { it.copy(knownPeers = known.size) }
                    connectMore(scope)
                }

                is Command.AcceptPeer -> {
                    val address = command.connection.address
                    if (paused || address in connected) {
                        // Already talking to them, from our side — or paused, in which case the
                        // announce said `stopped` and answering anyway would contradict it.
                        command.connection.close()
                    } else if (config.connections?.tryAccept() == false) {
                        // The client's cap, not this torrent's (B-152): a peer that dials us is a
                        // connection like any other, and taking it past the cap would make the cap a
                        // limit on our dials only.
                        command.connection.close()
                    } else {
                        known += address
                        scope.launchReserved {
                            try {
                                serve(scope, command.connection, dialled = false)
                            } finally {
                                config.connections?.closed()
                            }
                        }
                    }
                }

                Command.Pause -> {
                    if (queued) {
                        // Already not transferring; a person's pause only changes what it is called.
                        queued = false
                        publish { it.copy(paused = true, queued = false) }
                    } else {
                        pause()
                    }
                }

                Command.Resume -> {
                    // A held torrent waits for its turn; a resume is not a way to jump the queue.
                    if (!queued) resume(scope)
                }

                is Command.Share -> {
                    shareOfPeers = command.maxPeers
                    shareOfDials = command.dials
                    trimToMaxPeers()
                    connectMore(scope)
                }

                is Command.Queue -> {
                    if (command.held) {
                        if (!paused) pause(held = true)
                    } else if (queued) {
                        resume(scope)
                    }
                }

                Command.Recheck -> {
                    recheck(scope)
                }

                is Command.PrioritiseFile -> {
                    if (command.file in metainfo.files.indices) {
                        skipped -= command.file
                        raised -= command.file
                        when (command.priority) {
                            FilePriority.SKIP -> skipped += command.file
                            FilePriority.HIGH -> raised += command.file
                            FilePriority.NORMAL -> Unit
                        }
                        // The picker may hold pieces in flight, and `prioritise` is the call that
                        // allows that: what is started finishes, what begins next follows the new
                        // sets. `left` follows the skip set the way it did at start-up, so a file
                        // taken off the list stops being counted as owed.
                        applyPriorities()
                        publish {
                            it.copy(
                                left = picker.left,
                                isComplete = picker.isComplete,
                                files = fileViews(),
                            )
                        }
                        // A raised file is a reason to ask now, not on the next block that lands.
                        connected.snapshot().forEach { requestMore(it) }
                    }
                }

                is Command.Reconfigure -> {
                    command.maxPeers?.let {
                        ownMaxPeers = it
                        trimToMaxPeers()
                    }
                    // **What is already asked for is left alone**, and that is the decision this
                    // command took. Cancelling the outstanding requests is a `Cancel` per peer per
                    // block and a swarm asked for the same work twice; letting them land costs one
                    // pipeline's worth of pieces in the old order — a second or two of mixture at
                    // the front, and then the order somebody asked for. Nothing already verified is
                    // touched either way.
                    command.sequential?.let {
                        picker.sequential = it
                        publish { state -> state.copy(sequential = it) }
                    }
                    command.uploadLimitBytesPerSecond?.let { uploadBudget.retune(it) }
                    command.downloadLimitBytesPerSecond?.let { downloadBudget.retune(it) }
                    // Both of these are wake-ups. Raising the peer count no longer depends on one:
                    // [timerLoop] dials every tick since B-95, so the new cap is acted on within a
                    // second either way and this call only makes it immediate. It is kept because
                    // "the setting took effect when you closed the dialog" is the behaviour a
                    // person expects from a dialog. Raising a download limit is not the same: requests
                    // are normally issued when a block arrives, no block arrives while nothing is
                    // asked for, and `refillRateLimits` — which exists to break exactly that
                    // circle — returns immediately once there is no limit left to refill. A
                    // session throttled to a standstill and then unthrottled stayed at a
                    // standstill, which is what the test for this found.
                    connectMore(scope)
                    connected.snapshot().forEach { requestMore(it) }
                }

                Command.Announce -> {
                    // Straight away and out of turn: the loop's own interval is the tracker's
                    // request, and this is a person overriding it once.
                    val peers = announce(null)
                    if (peers.isNotEmpty()) {
                        known += peers
                        publish { it.copy(knownPeers = known.size) }
                        connectMore(scope)
                    }
                }

                Command.Stop -> {
                    // The loop's own, because it is the end of it.
                }
            }
        }
    }

    /**
     * Check the disk again, from nothing.
     *
     * **Transfers stop; the session does not.** The pass reads the same files the writer appends
     * to, so the peers go for the duration — but the tracker is never told, because a `stopped`
     * followed by a `started` for a disk check is announce churn about something the swarm cannot
     * act on, and it is why the item rejected doing this as stop-recheck-start.
     *
     * **Off the confined dispatcher.** Hashing a large torrent is minutes of blocking reads, and
     * under the session's `limitedParallelism(1)` that would stop the timer, the tracker and every
     * peer coroutine along with it. The same escape a dial uses.
     *
     * A torrent that was paused before is still paused after, and one that was transferring goes on: a re-check is a
     * question, not a decision to start or to stop. That holds for a pass that fails too, which is reported when the
     * transfers are back ([B-267](../../../../../../../../docs/backlog/B-267-what-a-failed-re-check-leaves.md)).
     */
    private suspend fun recheck(scope: CoroutineScope) {
        if (stopping) return
        val wasPaused = paused
        val before = mutableState.value
        paused = true
        publish {
            // A held torrent stays queued through the pass rather than turning paused for good: the
            // pass ends by leaving a torrent that was not transferring as it was.
            it.copy(
                paused = !queued,
                verifiedPieces = 0,
                verifyingOf = metainfo.pieceCount,
                connectedPeers = 0,
                unchokedPeers = 0,
                outstandingRequests = 0,
            )
        }
        closeForRestart()
        val failure =
            try {
                readAgain(before)
                null
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (thrown: Exception) {
                thrown
            }
        if (!wasPaused) {
            paused = false
            publish { it.copy(paused = false) }
            failed.clear()
            connectMore(scope)
            // **Every peer that survived the pass is told again what this client wants.**
            //
            // A re-check changes `have` underneath connections that are already open — a dial in
            // flight when the pass began completes during it, and the peers closed above are not
            // the peers connected now. Interest is otherwise only recomputed when *their* bitfield
            // changes, never when ours shrinks, so a peer that connected while this client was
            // complete stays uninterested and is never asked for the piece the pass just threw
            // away. The symptom is a torrent stuck one piece short with a connected, unchoking peer
            // and no outstanding requests — reproducible on Windows, intermittent everywhere else.
            connected.snapshot().forEach { link ->
                updateInterest(link)
                requestMore(link)
            }
        }
        failure?.let { throw it }
    }

    /**
     * The pass of [recheck], and the record of what it found.
     *
     * **One that fails is over**, and the counters go back to [before]: a row reads *Checking* off them alone once the
     * error has been cleared by something else
     * ([B-265](../../../../../../../../docs/backlog/B-265-a-failed-re-check-stays-checking.md)).
     */
    private suspend fun readAgain(before: SessionState) {
        try {
            storage.flush()
            readPieces()
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            publish { it.copy(verifiedPieces = before.verifiedPieces, verifyingOf = before.verifyingOf) }
            throw failure
        }
        // Recorded straight away: the pass just spent minutes learning what is on the disk, and
        // losing that to a crash would mean spending them again.
        saveResume()
    }

    /**
     * Every piece off the disk and into an empty picker.
     *
     * Where the reading stops, the pieces the client had go back, less those already read and not found. What the pass
     * had not come to is neither proved nor disproved, and left out it would be fetched from the swarm again.
     */
    private suspend fun readPieces() {
        // What this client believed a moment ago, kept across the pass that is about to disprove
        // some of it. The re-check is the only thing that can tell "the picker was wrong" from
        // "the bytes are wrong", and without this it threw the answer away as it found it (B-122).
        val claimed = Bitfield.fromBytes(picker.completed.toBytes(), metainfo.pieceCount)
        val missing = Bitfield(metainfo.pieceCount)
        // The picker refuses to be restored into while it is in use, and rightly: at start-up that
        // guard catches a check running after the first request went out. A re-check is the one
        // caller that legitimately empties it first — every peer is closed by [recheck], so
        // there is nothing in flight to hand out twice.
        picker.forget()
        try {
            if (blocking != null) {
                kotlinx.coroutines.withContext(blocking) { verify(null, hasher) { missing.set(it.value) } }
            } else {
                verify(null, hasher) { missing.set(it.value) }
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            putBack(claimed, missing)
            recordAfter(failure)
            throw failure
        }
        publish { it.copy(claimedNotOnDisk = lostOf(claimed)) }
    }

    /** [claimed] into the picker again, without [missing], and with what the writer has verified since. */
    private fun putBack(
        claimed: Bitfield,
        missing: Bitfield,
    ) {
        val held = Bitfield(metainfo.pieceCount)
        (0 until metainfo.pieceCount)
            .filter { picker.completed[it] || (claimed[it] && !missing[it]) }
            .forEach(held::set)
        picker.forget()
        picker.restore(held)
        publish { it.withPickedPieces().copy(claimedNotOnDisk = lostOf(claimed)) }
    }

    private fun lostOf(claimed: Bitfield): Int =
        (0 until metainfo.pieceCount).count { claimed[it] && !picker.completed[it] }

    /**
     * The record, after a pass that [failure] ended: the one on the disk may vouch for a piece just found missing. A
     * disk that cannot be read may well refuse this too, and then the periodic save is the next to try.
     */
    private suspend fun recordAfter(failure: Exception) {
        try {
            saveResume()
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (refused: Exception) {
            failure.addSuppressed(refused)
        }
    }

    /**
     * [shutDown] without the leaving.
     *
     * The state is published *first*, before the announce: a `stopped` announce is a request to
     * somebody else's server and can take seconds, and a row that keeps saying *Downloading* for
     * that long after the button was pressed is the defect the button was fixed to stop having.
     *
     * The counters are zeroed with it rather than left to drift down as the peers close, so the
     * row does not spend those seconds claiming peers it has already hung up on.
     */
    private suspend fun pause(held: Boolean = false) {
        if (paused || stopping) return
        paused = true
        queued = held
        publish {
            it.copy(
                paused = !held,
                queued = held,
                connectedPeers = 0,
                unchokedPeers = 0,
                outstandingRequests = 0,
            )
        }
        announce(AnnounceEvent.STOPPED)
        closeForRestart()
        storage.flush()
        // Same order as the stop, and for the same reason: the record vouches for what is on the
        // disk, so it is written after the flush and never before.
        saveResume()
    }

    /** The next dial should go to a proven sender before the original tracker order.
     * Keep this preference in memory only. An incoming socket's source port is not a
     * listening address. Detach the old picker entries before any new link can take over.
     */
    private fun closeForRestart() {
        val now = elapsedMillis()
        val links = connected.snapshot()
        val senders =
            links
                .asSequence()
                .filter { it.dialled && it.download.bytesPerSecond(now) > 0 }
                .sortedByDescending { it.download.bytesPerSecond(now) }
                .mapTo(LinkedHashSet()) { it.connection.address }
        if (senders.isNotEmpty()) {
            senders.addAll(known)
            known = senders
        }
        connected.clear()
        for (link in links) {
            picker.removePeer(link.connection.address)
            departedUploaded += link.connection.uploaded
            link.connection.close()
        }
    }

    /** Give a known sender a head start while the tracker looks for more peers. */
    private suspend fun resume(scope: CoroutineScope) {
        if (!paused || stopping) return
        paused = false
        queued = false
        publish { it.copy(paused = false, queued = false) }
        failed.clear()
        connectMore(scope)
        val peers = announce(AnnounceEvent.STARTED)
        if (peers.isNotEmpty()) {
            known += peers
            publish { it.copy(knownPeers = known.size) }
        }
        connectMore(scope)
        dhtWake.trySend(Unit)
    }

    /**
     * The order matters and is the whole of the graceful stop: the tracker hears `stopped` while
     * the peers are still up, the peers are closed, and only then is the data made durable.
     */
    private suspend fun shutDown() {
        stopping = true
        announce(AnnounceEvent.STOPPED)
        connected.snapshot().forEach { it.connection.close() }
        connected.clear()
        // And whatever is still in the queue: a peer the listener accepted a moment ago is a
        // connection with a reader on it and no session left to hand it to, and the command loop
        // is about to return without reading it.
        while (true) {
            val queued = commands.tryReceive().getOrNull() ?: break
            if (queued is Command.AcceptPeer) queued.connection.close()
        }
        writer.blocks.close()
        storage.flush()
        // Last, and the order is the whole of it: the record vouches for pieces that are hashed
        // *and* on the disk, so it is written after the flush and never before.
        saveResume()
    }

    /**
     * Records what is verified, never what is merely written — and forces the disk to make that
     * true before it writes a word.
     *
     * `force()` runs on its own timer, so "hashed and handed to the kernel" is not the same claim
     * as "on the disk", and a record that vouched for the first would send this client back to a
     * swarm claiming a piece it does not have — and tell its owner a file is finished when the
     * bytes are not there. Under-claiming costs a re-hash and nothing else.
     *
     * **The flush belongs here and not at the call sites.** `shutDown`, `pause` and `recheck` each
     * flush for their own reasons and happen to do it in the right order; the periodic save in
     * [timerLoop] had no reason of its own and so did it in no order at all, which left the
     * invariant true at three call sites out of four
     * ([B-119](../../../../../../../../docs/backlog/B-122-a-file-the-files-tab-calls-complete-is-not.md)).
     * A second `force()` straight after theirs has nothing dirty to write.
     */
    private suspend fun saveResume() {
        val store = resume ?: return
        storage.flush()
        val snapshot = mutableState.value
        store.save(
            ResumeRecord(
                infoHash = metainfo.infoHash,
                verified = picker.completed,
                uploaded = snapshot.uploaded,
                downloaded = snapshot.downloaded,
            ),
        )
    }

    private suspend fun announceLoop(scope: CoroutineScope) {
        var event: AnnounceEvent? = AnnounceEvent.STARTED
        while (scope.isActive && !stopping) {
            // A paused session has told this tracker `stopped`; the loop keeps its interval and
            // says nothing until it is resumed, which does its own `started` announce.
            if (paused) {
                delay(announceInterval * MILLIS_PER_SECOND)
                continue
            }
            val peers = announce(event)
            event = null
            if (peers.isNotEmpty()) {
                known += peers
                publish { it.copy(knownPeers = known.size) }
                connectMore(scope)
            }
            delay(announceInterval * MILLIS_PER_SECOND)
        }
    }

    /**
     * BEP 5: find the torrent in the DHT, and say this client has it.
     *
     * A loop and not a one-off. A lookup is a snapshot of a network that changes, an announce is
     * forgotten after a day, and a client that did both once at start-up would be unfindable an
     * hour later — which is exactly the case a trackerless torrent depends on.
     *
     * **Not for a private torrent** (BEP 27), and the check is at the door in [start] rather than
     * here: the difference is a session that never opens a socket.
     */
    private suspend fun dhtLoop(scope: CoroutineScope) {
        val node = dht ?: return
        node.bootstrap(scope, config.dhtBootstrap)
        // Beside the lookups and not before them: the walk takes as long as its slowest round.
        // One torrent of the set does it and the rest find it fresh (B-141).
        scope.launchGuarded("dht refresh") { node.refreshIfStale(scope) }
        var starvedWait = config.dhtStarvedInterval
        while (!stopping) {
            // Announcing to the DHT is saying "this client has it and will serve it", which a
            // paused one will not. **Woken by the resume rather than left to sleep it out**: a
            // torrent restored paused and resumed a minute later used to wait the rest of fifteen
            // for its first lookup, holding only the tracker's peers while the DHT had five times
            // as many (B-141).
            if (paused) {
                withTimeoutOrNull(config.dhtInterval) { dhtWake.receive() }
                continue
            }
            var wait = config.dhtInterval
            tick("dht lookup") {
                // The set's one table, refreshed by whichever torrent finds it stale first.
                scope.launchGuarded("dht refresh") { node.refreshIfStale(scope) }
                val found =
                    node.lookup(scope, metainfo.infoHash) { peers ->
                        if (known.addAll(peers)) {
                            publish { it.copy(knownPeers = known.size) }
                            connectMore(scope)
                        }
                    }
                // The announce keeps its own clock: a starving client looks again in seconds, but
                // saying "I have it" every thirty seconds to the same eight nodes is noise.
                val announceDue = dhtAnnouncedAt?.let { it.elapsedNow() >= config.dhtInterval } ?: true
                if (announceDue && !paused && !stopping) {
                    node.announce(scope, metainfo.infoHash, listenPort, found.tokens)
                    dhtAnnouncedAt = timeSource.markNow()
                }
                publish { it.copy(dhtNodes = node.table.size) }
                // **A lookup that left the client short of addresses is not kept for fifteen
                // minutes.** The first lookup on the public swarm, taken while two of the three
                // bootstrap nodes were not answering this address, found nothing — and the
                // tracker there hands out one peer — so the client sat on one peer for the whole
                // interval, twice in a row, while the reference client on the same box held
                // seventy seeds. Fewer known addresses than connections it could hold is the sign
                // of a snapshot worth retaking soon; the wait doubles so a swarm that really is
                // this small is not asked every half minute for ever.
                if (known.size < config.maxPeers) {
                    wait = starvedWait
                    starvedWait = (starvedWait * 2).coerceAtMost(config.dhtInterval)
                } else {
                    starvedWait = config.dhtStarvedInterval
                }
            }
            // A pause and a resume inside this wait is a resume all the same.
            withTimeoutOrNull(wait) { dhtWake.receive() }
        }
    }

    /**
     * How many addresses to ask a tracker for: the connections this client is short of.
     *
     * **A number and not the absence of one.** `numwant` was never filled in, so both transports
     * asked for the tracker's own default — chosen by somebody who does not know what this client
     * needs, and on the common implementations a number small enough to be interesting next to
     * `maxPeers`. Asking for the deficit instead is also the reason not to send a large constant:
     * a client sitting at its cap that keeps asking for hundreds of addresses is load on a tracker
     * for a list it will not dial.
     *
     * Dials in flight are not subtracted. Most of them fail — that is the measurement this whole
     * stage came out of — so counting them as connections would ask for too few exactly when the
     * client needs most.
     *
     * Zero on `stopped`, whatever the deficit says: a client that is leaving has no use for peers,
     * and BEP 3's optional field is the standard way to tell a tracker so.
     */
    private fun numWant(event: AnnounceEvent?): Int =
        if (event == AnnounceEvent.STOPPED) 0 else (maxPeers - connected.size).coerceAtLeast(0)

    /**
     * Every tracker in order until one answers; a dead tracker is not a dead swarm.
     *
     * **Unless [SessionConfig.announceToAllTrackers], and that is a setting rather than the
     * default.** Stopping at the first that answers is what BEP 12 asks for, and on a public
     * torrent the trackers largely hold the same peers, so asking all of them multiplies this
     * client's announces for mostly the same addresses. A swarm genuinely split across trackers
     * that do not share peers is the case the default cannot serve, and the case this switch
     * exists for.
     */
    private suspend fun announce(event: AnnounceEvent?): List<PeerAddress> {
        val snapshot = mutableState.value
        val request =
            AnnounceRequest(
                infoHash = metainfo.infoHash,
                peerId = peerId,
                port = listenPort,
                uploaded = uploadedSoFar(),
                downloaded = snapshot.downloaded,
                left = snapshot.left,
                event = event,
                numWant = numWant(event),
            )
        var lastError: String? = null
        // A set and not a list: two trackers of one torrent hand back overlapping swarms, and
        // `known` would deduplicate them anyway — doing it here keeps the count this reports
        // honest about how many distinct peers the announce actually found.
        val found = LinkedHashSet<PeerAddress>()
        var answered = false
        metainfo.trackers.forEach { tracker ->
            if (answered && !config.announceToAllTrackers) return@forEach
            try {
                val response = trackerClient.announce(tracker, request)
                // The shortest interval any tracker asked for. Announcing to several and then
                // keeping the last one's interval would obey whichever tracker happened to be last
                // in the metainfo.
                val interval = response.interval.coerceAtLeast(MIN_ANNOUNCE_SECONDS)
                announceInterval = if (answered) minOf(announceInterval, interval) else interval
                answered = true
                found += response.peers
                trackerReports[tracker] =
                    TrackerReport(timeSource.markNow(), failure = null, response.peers.size, announceInterval.toLong())
            } catch (refused: TrackerException) {
                lastError = refused.message
                trackerReports[tracker] =
                    TrackerReport(
                        timeSource.markNow(),
                        refused.message,
                        peers = 0,
                        intervalSeconds = announceInterval.toLong(),
                    )
            }
        }
        publish { it.copy(trackerError = if (answered) null else lastError, trackers = trackerViews()) }
        return found.toList()
    }

    /**
     * Every announce URL the torrent names, with whatever is known about it.
     *
     * In the metainfo's order and never in the order things were tried: the list is the torrent's,
     * and a row that moved when a tracker failed would be a list nobody could read twice.
     */
    private fun trackerViews(): List<TrackerView> =
        metainfo.trackers.map { url ->
            val report = trackerReports[url]
            when {
                report == null -> {
                    TrackerView(url, TrackerView.Status.NotTried)
                }

                report.failure != null -> {
                    TrackerView(
                        url = url,
                        status = TrackerView.Status.Failed,
                        message = report.failure,
                        lastAnnounceSecondsAgo = report.at.elapsedNow().inWholeSeconds,
                    )
                }

                else -> {
                    TrackerView(
                        url = url,
                        status = TrackerView.Status.Working,
                        peers = report.peers,
                        lastAnnounceSecondsAgo = report.at.elapsedNow().inWholeSeconds,
                        nextAnnounceInSeconds =
                            (report.intervalSeconds - report.at.elapsedNow().inWholeSeconds)
                                .coerceAtLeast(0),
                    )
                }
            }
        }

    /**
     * Dials up to the number of connections this session is short of.
     *
     * **[dialling] is why this is not three lines.** A dial takes up to the connect timeout, and
     * for most of a public swarm's addresses it takes all of it — 22 of 50 dials were still inside
     * `connect` when five connections were doing the work (B-19). An address in that state is in
     * neither [connected] nor [failed], so without a third set every call here would dial it again:
     * two sockets to one peer, `connected[address]` keeping the second, and the first leaking with
     * its coroutine and its picker entry. That was survivable while the callers were rare events;
     * [timerLoop] calls this every tick, which makes it the normal case.
     *
     * For the same reason the room is counted against dials in flight as well as connections.
     * Counting only [connected] would launch a fresh `maxPeers` dials every tick on top of the ones
     * already outstanding, which is a burst of hundreds of sockets against a swarm that has not
     * answered the first ones yet.
     *
     * **[retryAfter] is why the room does not simply refill with the same addresses.** Room exists
     * for as long as the swarm holds more addresses than this client can reach, which on a public
     * torrent is always; what the room is spent on is decided here. Until B-118 a failure bought
     * one `reconnectDelay` however many times it had happened, so the addresses that never answer
     * — 65 % of a public swarm's, research D14 — came back around every thirty seconds and took
     * the budget with them. The wait now doubles per consecutive failed dial, which is what keeps
     * a torrent that has been seeding overnight from dialling all night.
     */
    private fun connectMore(scope: CoroutineScope) {
        if (paused || stopping) return
        // This torrent's share of the client's dials as well as its own room (B-154): the client's
        // cap alone goes to whichever session asks first, every tick.
        val dialRoom = shareOfDials?.let { it - dialling.size } ?: Int.MAX_VALUE
        val room = minOf(maxPeers - connected.size - dialling.size, dialRoom)
        if (room <= 0) return
        candidates()
            .take(room)
            .toList()
            .forEach { address ->
                // The client's caps before this torrent's (B-152): one slot of the dials in flight
                // and one of the connections, taken here so that two sessions cannot both see the
                // last one free. The rest of the room waits for the next tick.
                val exploring = !picker.isComplete && address !in failed
                if (config.connections?.tryDial(exploring) == false) return
                // Entered here and not inside the coroutine, because `launch` only schedules: the
                // session's dispatcher runs one coroutine at a time, so a second `connectMore` can
                // run before the first one's children have started and would see an empty set.
                dialling += address
                dialsAttempted++
                scope.launchReserved { runPeer(scope, address) }
            }
    }

    /** A first try beats a repeat. Otherwise a prefix of timeouts is due again before the
     * session reaches the rest of the tracker, DHT or PEX response. Read retries lazily.
     */
    private fun candidates(): Sequence<PeerAddress> {
        val fresh = known.asSequence().filterNot { it in failed }
        val retries =
            failed
                .asSequence()
                .filter { (_, failure) -> failure.at.elapsedNow() >= retryAfter(failure) }
                .map { it.key }
        return (fresh + retries).filterNot { it in connected || it in dialling }
    }

    /**
     * Trade at most one slot per optimistic pass, and only for a new address. Prefer
     * an idle peer with no useful pieces. A choked seed may yet unchoke us. Judge a
     * sender only after it has actually had a chance to serve us, on both rate windows.
     */
    private fun rotateSlowPeer() {
        if (paused || stopping || picker.isComplete || connected.size < maxPeers) return
        if (known.none { it !in connected && it !in dialling && it !in failed }) return
        val now = elapsedMillis()
        val best = connected.values.maxOfOrNull { it.download.bytesPerSecond(now) } ?: return
        // If nobody has sent anything in the whole rate window, sample one alternative
        // earlier. The rest of the table can still unchoke us while it is being tried.
        val stalled = download.isUnlimited && best == 0L
        val grace = if (stalled) SAMPLE_MILLIS else SEED_GRACE_MILLIS
        val slow = minOf(best / 8, 4L * PeerWire.BLOCK_SIZE)
        val replace =
            connected.values
                .asSequence()
                .filter { it.dialled && !it.peerInterested && it.upload.bytesPerSecond(now) == 0L }
                .filter { link ->
                    val rate = link.download.bytesPerSecond(now)
                    val age = now - link.connectedAt
                    when {
                        !link.interested -> {
                            age >= IDLE_GRACE_MILLIS && rate == 0L
                        }

                        link.choked -> {
                            age >= grace && rate == 0L && link.outstanding == 0
                        }

                        else -> {
                            download.isUnlimited && now - (link.firstRequestAt ?: now) >= SAMPLE_MILLIS &&
                                (stalled || (rate < slow && link.recent.bytesPerSecond(now) < slow))
                        }
                    }
                }.sortedWith(compareBy({ it.interested }, { it.download.bytesPerSecond(now) }, { it.connectedAt }))
                .firstOrNull { !picker.isSoleSource(it.connection.address) } ?: return
        replace.rotated = true
        replace.connection.close()
    }

    /**
     * A slot was taken before launch. Even if Stop is ahead of this coroutine in the
     * dispatcher queue, it must start to give the slot back to the remaining torrents.
     */
    @OptIn(kotlinx.coroutines.DelicateCoroutinesApi::class)
    private fun CoroutineScope.launchReserved(block: suspend () -> Unit) {
        launch(start = CoroutineStart.ATOMIC) { block() }
    }

    /** One coroutine per peer, from the dial to the last event. */
    private suspend fun runPeer(
        scope: CoroutineScope,
        address: PeerAddress,
    ) {
        if (stopping || paused || !scope.isActive) {
            dialling -= address
            config.connections?.dialEnded(connected = false)
            return
        }
        // **Held outside the dial, because a dial that finishes into a cancelled session loses
        // its connection otherwise.** `withContext` discards the value of a block that completed
        // and throws instead, so the socket, its reader and its writer were made and then nobody
        // held them: a client that stopped mid-dial left a virtual thread inside a blocking read
        // that no cancellation can reach, and did not exit. Rare while a dial was one round trip;
        // routine once the dial was an encrypted handshake with a fall-back behind it (B-100).
        // Decide before leaving the confined dispatcher. A slow route still gets the full
        // deadline on a retry, and on the first attempt when there are few alternatives.
        val timeout =
            if (known.size > SHORT_LIST &&
                address !in failed
            ) {
                FIRST_CONNECT_TIMEOUT
            } else {
                PeerDialer.DEFAULT_CONNECT_TIMEOUT
            }
        var made: PeerConnection? = null
        val connection =
            try {
                // Off the confined dispatcher: a dial blocks for up to the connect timeout, and
                // under confinement that would stop every other peer, the timer and the tracker
                // along with it.
                if (blocking != null) {
                    kotlinx.coroutines.withContext(blocking) { dialer.connect(address, timeout).also { made = it } }
                } else {
                    dialer.connect(address, timeout).also { made = it }
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                // A blanket `catch (Exception)` around a suspending call swallows cancellation as
                // well, and a peer that cannot be cancelled outlives the session it belongs to.
                // Rethrow it first, always.
                dialling -= address
                config.connections?.dialEnded(connected = false)
                made?.close()
                throw cancelled
            } catch (refused: Exception) {
                dialling -= address
                config.connections?.dialEnded(connected = false)
                dialFailed(address)
                val label = dialFailureLabel(refused)
                dialFailures[label] = (dialFailures[label] ?: 0) + 1
                // Kept and published: "no peers, no reason" is a state nobody can act on.
                publish {
                    it.copy(
                        lastPeerError = "$address: ${refused.message ?: refused::class.simpleName}",
                        dialsAttempted = dialsAttempted,
                        dialFailures = dialFailures.toMap(),
                    )
                }
                return
            }
        // **At the dial's end and not in a `finally` around [serve].** The address is about to be
        // in [connected], and an entry left here would be counted twice by `connectMore`'s room —
        // once as a connection and once as a dial — so the session would keep that many slots
        // permanently empty. A `finally` is wrong for the mirror reason: it would fire when this
        // peer's connection ends, by which time a reconnect may already have put the address back
        // here, and it would remove somebody else's entry. That is the race the
        // `connected[address] === link` guard in [serve] exists for, one set over.
        dialling -= address
        // The streak is broken by the handshake and not by the disconnection that follows it: an
        // address that answers is reachable, whatever it does next, and it must not inherit the
        // backoff earned by however many times it was dark before. [peerLeft] then gives it the
        // flat wait when this connection ends.
        failed -= address
        dialsHandshaked++
        publish { it.copy(dialsAttempted = dialsAttempted, dialsHandshaked = dialsHandshaked) }
        // The dial's slot back, its connection slot kept until the connection is over (B-152).
        config.connections?.dialEnded(connected = true)
        try {
            serve(scope, connection, dialled = true)
        } finally {
            config.connections?.closed()
        }
    }

    /**
     * Closes connections down to [maxPeers], the least useful first (B-152).
     *
     * Least useful is a peer that is choking us, and among those the one giving us least — what a
     * person lowering the cap would choose by hand. Closed as this client's decision, so the peer is
     * neither counted as a failure nor made to wait before it may be dialled again.
     */
    private fun trimToMaxPeers() {
        val excess = connected.size - maxPeers
        if (excess <= 0) return
        val now = elapsedMillis()
        connected
            .snapshot()
            .sortedWith(compareBy<PeerLink>({ !it.choked }, { it.download.bytesPerSecond(now) }))
            .take(excess)
            .forEach { link ->
                link.closedByUs = true
                link.connection.close()
            }
    }

    /**
     * Why one connection ended, as one of a closed set of labels.
     *
     * The same rule as [dialFailureLabel] and for the same reason: the message of the exception
     * that ended a connection names the peer, so counting messages would give one bucket per peer.
     * What is worth telling apart here is who stopped and why — a peer that closed cleanly, one
     * that vanished, one this client dropped for protocol reasons, and one that was never asked
     * for anything and lost interest in us.
     */
    private fun disconnectReason(link: PeerLink): String {
        val failure = link.endedBy
        val name =
            failure?.let { it::class.simpleName }
                ?: return if (link.firstRequestAt != null) "peer closed" else "peer closed, never asked"
        val text = failure.message?.lowercase() ?: ""
        return when {
            name == "WireException" -> "protocol error"
            name == "EOFException" -> "peer closed"
            "stopped reading" in text -> "not reading"
            "reset" in text -> "reset"
            "abort" in text -> "aborted"
            else -> "other"
        }
    }

    /**
     * What came of a peer's interest in us, as one of four labels — or null for a peer that was
     * never interested, which is most of a public swarm and says nothing about the choker.
     *
     * The question this answers is [B-112](../../../../../../../../docs/backlog/B-112-a-peer-interested-for-seconds-is-never-unchoked.md)'s:
     * whether interested peers leave before the ten-second pass ever gets to them. "Served" and
     * "unchoked, never asked" are the choker doing its job; the two "left choked" buckets are
     * split at the choke interval because a peer gone inside it may never have been *seen* by a
     * pass, and one gone after it was seen and passed over — different findings, one counter each.
     */
    private fun interestOutcomeOf(link: PeerLink): String? {
        val interested = link.interestedAt ?: return null
        if (link.servedAt != null) return "served"
        if (link.unchokedAt != null) return "unchoked, never asked"
        val stay = elapsedMillis() - interested
        return if (stay < config.chokeInterval.inWholeMilliseconds) {
            "left choked inside one pass"
        } else {
            "left choked after a pass"
        }
    }

    /**
     * A dial failure as one of a closed set of labels.
     *
     * **Matched on the message and not only on the type, and that is a compromise this says out
     * loud.** The platform throws `IOException` or `SocketException` for cases a person needs told
     * apart — nothing listening, nothing answering, the route gone — and the text is the only
     * thing that distinguishes them. So the mapping is best-effort, lowercase, and everything it
     * does not recognise lands in `other` rather than in a bucket of its own: a label set that
     * grows with the wording of somebody's libc would make two runs incomparable, which is the one
     * thing these counters exist to avoid.
     */
    private fun dialFailureLabel(failure: Exception): String {
        val name = failure::class.simpleName ?: "other"
        val text = failure.message?.lowercase() ?: ""
        return when {
            name == "SocketTimeoutException" && "handshake" in text -> "handshake timed out"
            name == "SocketTimeoutException" -> "connect timed out"
            name == "WireException" && "another torrent" in text -> "another torrent"
            name == "WireException" -> "bad handshake"
            name == "EOFException" -> "closed during the handshake"
            "connection refused" in text -> "refused"
            "unreachable" in text -> "unreachable"
            "reset" in text -> "reset"
            else -> "other"
        }
    }

    /**
     * One coroutine per connection, however it was made.
     *
     * A peer that dialled us and a peer we dialled differ only in who spoke first; from here they
     * are the same thing, which is why the accepting path adds no state machine of its own.
     */
    private suspend fun serve(
        scope: CoroutineScope,
        connection: PeerConnection,
        dialled: Boolean,
    ) {
        // A dial or an accepted socket may finish after a pause or a recheck.
        if (paused || stopping || !scope.isActive) {
            connection.close()
            releaseUnread(connection)
            return
        }
        val address = connection.address
        // **One connection per peer, by peer id and not by address** — the address is exactly what
        // differs: the same client reached through loopback and through the LAN, or dialled off
        // the tracker and dialled back off local discovery, is one peer, and a picker that saw two
        // asked the second for everything in endgame while a seeder served the file twice
        // ([B-111](../../../../../../../../docs/backlog/B-111-two-connections-to-the-same-peer.md)).
        // BEP 3 says to drop the second; the cheapest case of the same rule is a connection
        // offering *our* id, which is a tracker or LSD handing back our own address.
        val theirs = connection.handshake.peerId.bytes
        val ourselves = theirs.contentEquals(peerId.bytes)
        val held =
            if (ourselves) {
                null
            } else {
                connected.values.firstOrNull {
                    it.connection.handshake.peerId.bytes
                        .contentEquals(theirs)
                }
            }
        // **Which of the two survives has to be the same answer on both machines**, or two clients
        // that hear each other at once — LSD on one segment does exactly that — each keep the one
        // they saw first, which is a different one, close the other, and have nothing; then
        // redial after the wait and do it again. So the rule is not "first seen" but a tie-break
        // both sides can compute from the two handshakes: the connection *dialled by the lower
        // peer id* is the one that stays. Two of the same kind — a peer reconnecting from a fresh
        // port before the old socket has been noticed dead — keep the one already held.
        val keptIsDialled = peerId.bytes.compareUnsigned(theirs) < 0
        val newcomerStays = held != null && dialled == keptIsDialled && held.dialled != dialled
        if (ourselves || (held != null && !newcomerStays)) {
            connection.close()
            // The same wait a failed dial gets: whoever handed out this address will hand it out
            // again, and a duplicate redialled every tick is a busy wait against a peer we hold.
            // The flat wait and not the backoff — this address just handshaked, twice.
            peerLeft(address)
            disconnects++
            val reason = if (ourselves) "ourselves" else "duplicate peer"
            disconnectReasons[reason] = (disconnectReasons[reason] ?: 0) + 1
            publish { it.copy(disconnects = disconnects, disconnectReasons = disconnectReasons.toMap()) }
            return
        }
        // Our own dial may also finish after the table filled up or the share went down. Only a dial:
        // the share says how many peers to go looking for, while a peer that dialled us was let in by
        // the client's cap (B-152), and a seed whose table is full of idle peers would otherwise turn
        // away the ones that want something. And only here, after the tie: a connection that replaces
        // one already held takes no new slot, and closing it leaves both sides with none (B-111).
        if (dialled && held == null && connected.size >= maxPeers) {
            connection.close()
            releaseUnread(connection)
            return
        }
        if (held != null) {
            // The one already held is the loser: closing it lands in its own coroutine's teardown,
            // which counts it under the same reason so the two sides of the tie read alike.
            held.duplicate = true
            held.connection.close()
        }
        val link = PeerLink(connection, elapsedMillis())
        // Which side dialled decides what BEP 11 may say about this peer: the address an accepted
        // connection came from is an ephemeral port, not one anybody can dial back.
        link.dialled = dialled
        connected[address] = link
        picker.addPeer(address)
        publish { it.copy(connectedPeers = connected.size) }
        try {
            // BEP 10: the extension handshake goes first, before the bitfield, and only to a peer
            // whose reserved bits asked for it. Sending id 20 to a peer that never advertised the
            // bit is an unknown message id, which BEP 3 clients close the connection over.
            if (connection.handshake.supportsExtensionProtocol) {
                link.send(Message.Extended(ExtensionHandshake.HANDSHAKE_ID, ourExtensionHandshake().encode()))
            }
            link.fast = ourFastExtension && connection.handshake.supportsFastExtension
            // BEP 6: on a fast connection the first message is one of these three and is never
            // omitted. `have all` and `have none` exist because the alternative is 250 KiB of ones
            // or of zeros for a torrent with two million pieces.
            when {
                !link.fast -> {
                    if (picker.completed.cardinality > 0) {
                        link.send(Message.Bitfield(picker.completed.toBytes()))
                    }
                }

                picker.isComplete -> {
                    link.send(Message.HaveAll)
                }

                picker.completed.cardinality == 0 -> {
                    link.send(Message.HaveNone)
                }

                else -> {
                    link.send(Message.Bitfield(picker.completed.toBytes()))
                }
            }
            for (event in connection.events) {
                handle(scope, link, event) ?: break
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            // One peer must never take anything else down. Under the session's SupervisorJob a
            // throw here would reach the exception handler as an uncaught failure — visible in a
            // test as "uncaught exceptions before the test started", and in production as a log
            // line nobody can attribute. The peer is dropped and the reason is published.
            link.endedBy = failure
            publish { it.copy(lastPeerError = "$address: ${failure.message ?: failure::class.simpleName}") }
        } finally {
            connection.close()
            releaseUnread(connection)
            // **Only if this link is still the registered one.**
            //
            // Everything below is keyed by address, and a reconnect to the same address installs a
            // new link, a new picker entry and a new bitfield. If this teardown then runs — the old
            // coroutine finishing after the new one started, which is exactly what a pause or a
            // re-check causes — it removes state the new connection is relying on. The symptom is a
            // peer that is connected and unchoked with the picker holding no bitfield for it, so
            // `next` returns nothing and the torrent asks for nothing, for ever. Found on Windows,
            // where the reconnect always wins the race; on Linux it wins sometimes.
            if (connected[address] === link) {
                connected.remove(address)?.let { departedUploaded += it.connection.uploaded }
                picker.removePeer(address)
                // The same wait as after a failed dial, and for a stronger reason: a peer that
                // accepts and immediately hangs up would otherwise be redialled in a tight loop,
                // which is a busy wait against somebody else's machine as well as our own. A peer
                // this client hung up on for a pause or a re-check is not that, and must not be
                // made to serve the delay.
                val ours = link.closedByUs
                if (!ours) peerLeft(address)
                // Counted here and not at every `close()`: this is the one place that knows the
                // connection was the registered one and is really over. A peer this client hung up
                // on for a pause or a re-check is its own bucket rather than a silence, because
                // "we closed it" and "it went away" are the two answers B-105 has to tell apart.
                disconnects++
                val reason =
                    when {
                        ours -> "closed by us"
                        link.duplicate -> "duplicate peer"
                        link.rotated -> "rotated"
                        else -> disconnectReason(link)
                    }
                disconnectReasons[reason] = (disconnectReasons[reason] ?: 0) + 1
                // Only a peer that left on its own says anything about the choker; one this client
                // hung up on at stop or pause was not given the chance to stay.
                if (!ours && !link.rotated) {
                    interestOutcomeOf(link)?.let { outcome ->
                        interestOutcomes[outcome] = (interestOutcomes[outcome] ?: 0) + 1
                    }
                }
                publish {
                    it.copy(
                        connectedPeers = connected.size,
                        disconnects = disconnects,
                        disconnectReasons = disconnectReasons.toMap(),
                        interestOutcomes = interestOutcomes.toMap(),
                    )
                }
                if (!stopping && !paused && scope.isActive) connectMore(scope)
            }
        }
    }

    /** Null means the connection is over. */
    private suspend fun handle(
        scope: CoroutineScope,
        link: PeerLink,
        event: PeerEvent,
    ): Unit? {
        val address = link.connection.address
        when (event) {
            is PeerEvent.Closed -> {
                return null
            }

            is PeerEvent.BlockReceived -> {
                val block = event.block
                // Not below zero: a block that was in flight when the peer choked us — and the
                // choke zeroed the count — still arrives, and used to be counted as minus one. A
                // block this client cancelled left the count when it was cancelled (B-175).
                if (!link.uncancel(block.piece.value, block.begin)) {
                    link.outstanding = (link.outstanding - 1).coerceAtLeast(0)
                }
                // Counted before anything else: these bytes came off the wire whatever becomes of
                // them, and the rate this peer is giving us is what the choker ranks it by.
                val receivedAt = elapsedMillis()
                link.download.add(block.length.toLong(), receivedAt)
                // Or a second copy of a block of a piece still open: the writer may have completed
                // that piece already and removed its entry, and a copy reaching it then starts a
                // fresh one that nothing completes — a pool buffer gone for the life of the
                // torrent, or with one-block pieces the same piece written twice (B-148).
                if (picker.completed[block.piece.value] || picker.alreadyReceived(block.piece, block.begin)) {
                    // **A block for a piece this client already has, and it must not reach the
                    // writer.** The writer gathers by piece index and removes the entry when the
                    // piece completes, so blocks arriving after that start a fresh entry which
                    // fills up and verifies — and writes — the same piece a second time. Endgame
                    // asks several peers for the same block on purpose, so this is ordinary
                    // (B-129). The session drops it rather than the writer because of what each
                    // knows here: the writer knows what *it* finished, and this knows what is still
                    // wanted, which a re-check changes under both of them.
                    block.release()
                    publish { it.copy(duplicateBlocks = it.duplicateBlocks + 1) }
                } else {
                    link.recent.add(block.length.toLong(), receivedAt)
                    picker.blockReceived(address, block.piece, block.begin).forEach { other ->
                        connected[other]?.let { loser ->
                            // Out of the loser's pipeline now, not when its copy comes: a peer
                            // that honours the cancel sends nothing, and the request would hold a
                            // slot of its pipeline for the life of the connection (B-175).
                            loser.cancel(block.piece.value, block.begin)
                            loser.send(Message.Cancel(block.piece, block.begin, block.length))
                        }
                    }
                    writer.blocks.send(block)
                }
                requestMore(link)
            }

            is PeerEvent.Received -> {
                when (val message = event.message) {
                    Message.Choke -> {
                        link.choked = true
                        link.outstanding = 0
                        link.cancelled.clear()
                        picker.requestsDropped(address)
                    }

                    Message.Unchoke -> {
                        link.choked = false
                        requestMore(link)
                    }

                    is Message.Bitfield -> {
                        picker.setBitfield(address, message.bits)
                        updateInterest(link)
                    }

                    is Message.Have -> {
                        picker.addHave(address, message.piece)
                        updateInterest(link)
                    }

                    is Message.Request -> {
                        serveRequest(link, message)
                    }

                    // Interest changes what the next choke pass will decide; it does not unchoke
                    // anyone on its own. The algorithm runs on the timer, not on the peer's word.
                    Message.Interested -> {
                        link.peerInterested = true
                        if (link.interestedAt == null) link.interestedAt = elapsedMillis()
                        // B-112's measurement: a peer that was unchoked before it asked — the
                        // optimistic slot, or a leecher-to-leecher unchoke — counts from here.
                        if (!link.choking && link.unchokedAt == null) link.unchokedAt = elapsedMillis()
                    }

                    Message.NotInterested -> {
                        link.peerInterested = false
                    }

                    is Message.Extended -> {
                        receiveExtended(scope, link, message)
                    }

                    Message.HaveAll -> {
                        picker.setBitfield(address, everyPiece())
                        updateInterest(link)
                        requestMore(link)
                    }

                    Message.HaveNone -> {
                        picker.setBitfield(address, ByteArray((metainfo.pieceCount + 7) / 8))
                        updateInterest(link)
                    }

                    is Message.Reject -> {
                        // The whole point of BEP 6: the block is free now rather than in thirty
                        // seconds, and somebody else can be asked for it on this pass.
                        picker.requestRejected(address, message.piece, message.begin)
                        // BEP 6 answers a cancel with a reject, and the cancel already counted it.
                        if (!link.uncancel(message.piece.value, message.begin) && link.outstanding > 0) {
                            link.outstanding--
                        }
                        requestMore(link)
                    }

                    is Message.Suggest -> {
                        // BEP 6: a peer only suggests a piece it has. Honoured as a `have` and not
                        // as a preference — the picker orders by rarity and by what is already
                        // started, and putting one peer's hint above both needs a rule for two
                        // peers suggesting different pieces that this item has no data for.
                        picker.addHave(address, message.piece)
                        updateInterest(link)
                    }

                    is Message.AllowedFast -> {
                        link.allowedFast += message.piece.value
                        if (link.choked) requestMore(link)
                    }

                    // `cancel` is honoured by the connection's queue order; a block already handed
                    // to the writer is on its way out. Dropping a queued one arrives with B-33's
                    // reject, which is where the bookkeeping to do it properly lives.
                    else -> {}
                }
            }
        }
        return Unit
    }

    /**
     * BEP 6: a choke kills every request this peer had outstanding with us, and each one is said
     * out loud.
     *
     * Without the extension the peer learns it from a timeout, thirty seconds later, and cannot
     * tell "choked" from "went away". The queue here is the one the upload limit builds; with no
     * limit a request is answered as it arrives and there is nothing left to reject, which is the
     * same statement about outstanding work rather than a different one.
     */
    private suspend fun rejectWaiting(link: PeerLink) {
        if (!link.fast) {
            link.waiting.clear()
            return
        }
        while (link.waiting.isNotEmpty()) {
            val dropped = link.waiting.removeFirst()
            link.send(Message.Reject(dropped.piece, dropped.begin, dropped.length))
        }
    }

    /**
     * BEP 9 from the other side: a peer asks this client for the info dictionary.
     *
     * The bytes are the ones the torrent arrived with — `metainfo.infoBytes`, a slice of the file
     * or of what the swarm sent — and never a re-encode. The info hash is the SHA-1 of exactly
     * those bytes, and a torrent whose keys are not canonically sorted would re-encode into
     * something with a different hash: well formed, and the wrong answer to the question asked.
     *
     * Served from the moment the torrent is open, not from the moment it completes. The dictionary
     * is whole either way; it is the pieces that are missing.
     */
    private suspend fun serveMetadata(
        link: PeerLink,
        payload: ByteArray,
    ) {
        val request =
            try {
                MetadataMessage.decode(payload)
            } catch (malformed: WireException) {
                return
            }
        if (request.type != MetadataMessage.REQUEST) return
        val total = metainfo.infoBytes.size
        val from = request.piece.toLong() * MetadataMessage.BLOCK_SIZE
        if (request.piece < 0 || from >= total) {
            link.send(Message.Extended(METADATA_ID, MetadataMessage.reject(request.piece).encode()))
            return
        }
        val to = minOf(from + MetadataMessage.BLOCK_SIZE, total.toLong()).toInt()
        val block = metainfo.infoBytes.copyOfRange(from.toInt(), to)
        // Through the upload budget, so a peer cannot ask for the same block a thousand times to
        // get around a rate limit. BEP 9 gives `reject` for exactly this: a refusal that says so.
        if (!upload.take(block.size.toLong())) {
            link.send(Message.Extended(METADATA_ID, MetadataMessage.reject(request.piece).encode()))
            return
        }
        link.send(
            Message.Extended(METADATA_ID, MetadataMessage.data(request.piece, total, block).encode()),
        )
    }

    /**
     * A peer told us about peers.
     *
     * Treated exactly like a tracker's answer, which is what it is: addresses go into the same
     * `known` set and are dialled by the same rule. `dropped` is not acted on — a peer this client
     * is connected to and enjoying is not dropped because somebody else lost it.
     */
    private fun receivePex(
        scope: CoroutineScope,
        link: PeerLink,
        payload: ByteArray,
    ) {
        val message =
            try {
                PexMessage.decode(payload)
            } catch (malformed: WireException) {
                publish { it.copy(lastPeerError = "${link.connection.address}: ${malformed.message}") }
                return
            }
        val before = known.size
        // Bounded: `known` is fed by anything that can talk to us, and a peer sending a megabyte of
        // addresses should cost this client one message's worth and not a growing set.
        message.added.take(PexMessage.MAX_PER_MESSAGE).forEach { known += it }
        if (known.size == before) return
        publish { it.copy(knownPeers = known.size) }
        // Dialled the same way a tracker's peers are. Without this a peer learned from `ut_pex`
        // would wait for some *other* connection to end before anyone tried it, which for a client
        // whose peers are all healthy is never.
        scope.launch { connectMore(scope) }
    }

    /**
     * BEP 11: tell each peer what has changed in the swarm since it was last told.
     *
     * The address advertised for a peer this client *accepted* is not the address it dialled from
     * — that is an ephemeral port nothing listens on — but the one its BEP 10 handshake gave as
     * `p`. A peer with no such handshake is not advertised at all: sending everyone to a dead port
     * is worse than sending them one peer fewer.
     */
    private suspend fun sendPex() {
        if (metainfo.isPrivate) return
        val links = connected.snapshot()
        val reachable =
            links.mapNotNull { link -> advertisedAddress(link)?.let { link.connection.address to it } }.toMap()
        for (link in links) {
            val id = link.extensions?.id(ExtensionHandshake.UT_PEX) ?: continue
            val current = (reachable - link.connection.address).values.toSet()
            val added = (current - link.lastPexSent).take(PexMessage.MAX_PER_MESSAGE)
            val dropped = (link.lastPexSent - current).take(PexMessage.MAX_PER_MESSAGE)
            link.lastPexSent = current
            val message =
                PexMessage(
                    added = added,
                    dropped = dropped,
                    addedFlags = added.map { if (picker.isSeed(it)) PexMessage.FLAG_SEED else 0 },
                )
            if (message.isEmpty) continue
            link.send(Message.Extended(id, message.encode()))
        }
    }

    /** Where another client should dial this peer, or null if this client does not know. */
    private fun advertisedAddress(link: PeerLink): PeerAddress? {
        val address = link.connection.address
        if (!CompactPeers.isPackable(address.host)) return null
        if (link.dialled) return address
        val port = link.extensions?.listenPort ?: return null
        return PeerAddress(address.host, port)
    }

    /** Whether this client's own handshake carries BEP 6's bit. Read once, from what it sends. */
    private val ourFastExtension: Boolean = Handshake.hasFastExtension(config.reserved)

    private fun everyPiece(): ByteArray {
        val all = Bitfield(metainfo.pieceCount)
        (0 until metainfo.pieceCount).forEach { all.set(it) }
        return all.toBytes()
    }

    /**
     * Asks a choking peer for the pieces it said it would serve anyway.
     *
     * Bounded by the same pipeline depth as anything else: `allowed fast` changes which pieces may
     * be asked for, not how many.
     */
    private suspend fun requestAllowedFast(link: PeerLink) {
        val room = requestRoom(link)
        if (room <= 0) return
        var left = room
        for (index in link.allowedFast.toList()) {
            if (left <= 0) return
            if (picker.completed[index]) continue
            val requests = picker.nextFrom(link.connection.address, PieceIndex(index), left, elapsedMillis())
            for (request in requests) {
                if (!download.take(request.length.toLong())) return
                if (!link.send(Message.Request(request.piece, request.begin, request.length))) return
                link.outstanding++
                left--
            }
        }
    }

    /**
     * What this client tells a peer it can do — and BEP 27: a private torrent gets **no** `ut_pex`
     * in the dictionary at all.
     *
     * Not "offered and then never sent": the point of `private = 1` is that the swarm is the
     * tracker's business, and a peer that sees `ut_pex` in the handshake will ask. The rule lives
     * here, next to the only place that could break it.
     */
    private val offeredExtensions: Map<String, Int> =
        buildMap {
            putAll(config.extensions)
            // BEP 27 names PEX, DHT and local discovery; metadata exchange is not on that list and
            // there is nothing to hide — every peer of a private torrent got the file from the
            // same tracker this client did.
            put(ExtensionHandshake.UT_METADATA, METADATA_ID)
            if (metainfo.isPrivate) remove(ExtensionHandshake.UT_PEX) else put(ExtensionHandshake.UT_PEX, PEX_ID)
        }

    /** The dictionary itself, which is [offeredExtensions] plus who this client is. */
    private fun ourExtensionHandshake(): ExtensionHandshake =
        ExtensionHandshake(
            extensions = offeredExtensions,
            clientVersion = config.clientVersion,
            listenPort = listenPort,
            requestQueueLength = config.pipelineDepth,
            // BEP 9: without this a peer knows the extension is offered and not how much to ask
            // for, which is the same as it not being offered.
            metadataSize = metainfo.infoBytes.size,
        )

    /**
     * BEP 10's extended messages: the handshake, and everything this client did not ask for.
     *
     * A peer may send an extended message under any id it likes; the ids it may *use* are the ones
     * this client offered in its own `m`, which in phase 1 is none. So anything but id 0 is a peer
     * being generous or confused, and either way it is dropped — not an error, because BEP 10's
     * whole mechanism rests on both sides ignoring what they do not recognise.
     */
    private fun receiveExtended(
        scope: CoroutineScope,
        link: PeerLink,
        message: Message.Extended,
    ) {
        if (message.extensionId == PEX_ID && offeredExtensions.containsKey(ExtensionHandshake.UT_PEX)) {
            receivePex(scope, link, message.payload)
            return
        }
        if (message.extensionId == METADATA_ID) {
            scope.launch { serveMetadata(link, message.payload) }
            return
        }
        if (message.extensionId != ExtensionHandshake.HANDSHAKE_ID) return
        val handshake =
            try {
                ExtensionHandshake.decode(message.payload)
            } catch (malformed: WireException) {
                // A peer whose handshake will not parse keeps its connection: everything BEP 3
                // needs still works, and the extensions are what it loses.
                publish { it.copy(lastPeerError = "${link.connection.address}: ${malformed.message}") }
                return
            }
        link.extensions = handshake
        publish { it.copy(extendedPeers = connected.values.count { peer -> peer.extensions != null }) }
    }

    /**
     * Answers a `request`, or refuses to.
     *
     * BEP 3: a request larger than 16 KiB is a connection every deployed client closes, so this
     * one does too — a peer asking for a megabyte is either broken or trying something, and there
     * is no reading of the specification under which it is neither.
     */
    private suspend fun serveRequest(
        link: PeerLink,
        request: Message.Request,
    ) {
        if (request.length !in 1..PeerWire.BLOCK_SIZE) {
            link.connection.close()
            return
        }
        if (link.choking || !picker.completed[request.piece.value]) {
            // BEP 6: a request that will not be answered is answered anyway, so that the peer's
            // picker can free the block instead of waiting out its own timeout. Without the
            // extension the only honest thing to do is nothing.
            if (link.fast) link.send(Message.Reject(request.piece, request.begin, request.length))
            return
        }
        if (upload.take(request.length.toLong())) {
            serveNow(link, request)
            return
        }
        // The limit is reached, so the block waits for the timer's refill rather than being
        // refused: BEP 3 has no way to say "not now", and a request dropped in silence costs the
        // peer a timeout it did not earn. A peer that queues more than it could ever be sent is
        // ignored past the bound — the alternative is a queue a peer can grow from the other end
        // of the wire.
        if (link.waiting.size < MAX_WAITING_REQUESTS) link.waiting.addLast(request)
    }

    private suspend fun serveNow(
        link: PeerLink,
        request: Message.Request,
    ) {
        link.connection.sendBlock(request.piece, request.begin, request.length)
        val now = elapsedMillis()
        if (link.servedAt == null) link.servedAt = now
        link.upload.add(request.length.toLong(), now)
        publish { it.copy(uploaded = uploadedSoFar()) }
    }

    /**
     * Spends the tick's upload tokens on the requests that were waiting for them.
     *
     * Round robin from a rotating start, so that a peer which asks first does not take the whole
     * budget every tick. Conditions are re-checked before each block: a peer choked or a piece
     * dropped between the request and the tokens for it is a block that must not go out, and
     * checking after spending would throw the tokens away with it.
     */
    private suspend fun drainWaitingUploads() {
        if (upload.isUnlimited) return
        val links = connected.snapshot()
        if (links.isEmpty()) return
        uploadTurn = (uploadTurn + 1) % links.size
        val order = links.drop(uploadTurn) + links.take(uploadTurn)
        for (link in order) {
            while (true) {
                val next = link.waiting.firstOrNull() ?: break
                if (link.choking || !picker.completed[next.piece.value]) {
                    link.waiting.removeFirst()
                    continue
                }
                if (!upload.take(next.length.toLong())) return
                link.waiting.removeFirst()
                serveNow(link, next)
            }
        }
    }

    /**
     * Runs BEP 3's choking algorithm and tells the peers whose answer changed.
     *
     * From the one timer, every ten seconds, with the optimistic choice rotating every thirty —
     * "the currently deployed choking algorithm avoids fibrillation by only changing who's choked
     * once every ten seconds", and a peer given an optimistic chance needs long enough to use it.
     *
     * Only the differences are sent. A `choke` to a peer that is already choked is a byte that
     * says nothing, and fifty of them every ten seconds is a client that talks more than it
     * listens.
     */
    private suspend fun chokePass(rotateOptimistic: Boolean) {
        val now = elapsedMillis()
        val links = connected.snapshot()
        val decision =
            choker.pass(
                links.map { link ->
                    PeerRates(
                        peer = link.connection.address,
                        interested = link.peerInterested,
                        downloadRate = link.download.bytesPerSecond(now),
                        uploadRate = link.upload.bytesPerSecond(now),
                    )
                },
                seeding = picker.isComplete,
                rotateOptimistic = rotateOptimistic,
            )
        links.forEach { link ->
            val shouldChoke = link.connection.address !in decision.unchoked
            if (shouldChoke == link.choking) return@forEach
            link.choking = shouldChoke
            if (!shouldChoke && link.interestedAt != null && link.unchokedAt == null) link.unchokedAt = now
            link.send(if (shouldChoke) Message.Choke else Message.Unchoke)
            if (shouldChoke) rejectWaiting(link) else drainWaitingUploads()
        }
    }

    private suspend fun updateInterest(link: PeerLink) {
        val interesting = picker.isInteresting(link.connection.address)
        if (interesting == link.interested) return
        link.interested = interesting
        link.send(if (interesting) Message.Interested else Message.NotInterested)
        if (interesting) requestMore(link)
    }

    /**
     * Probe new senders with a few requests, then keep [QUEUE_SECONDS] of useful data on the
     * wire. The longer rate window used for choking takes too long to follow a new peer.
     *
     * **The seconds have to outlast the round trip.** A peer waiting for requests gives one window
     * per round trip, so the next window is this one times seconds over round trip: with half a
     * second, a peer further away than that never left the probe. The rate also reads low while the
     * current second is still filling, which asks for a margin on top.
     * With a download cap, the token bucket already paces requests and may refill in bursts.
     */
    private fun requestRoom(link: PeerLink): Int {
        val advertised = link.extensions?.requestQueueLength?.takeIf { it > 0 } ?: config.pipelineDepth
        val limit = minOf(config.pipelineDepth, advertised)
        if (!download.isUnlimited) return limit - link.outstanding
        val rate = link.recent.bytesPerSecond(elapsedMillis())
        val target = PROBE_REQUESTS + (rate * QUEUE_SECONDS / PeerWire.BLOCK_SIZE).toInt()
        return minOf(limit, target) - link.outstanding
    }

    private suspend fun requestMore(link: PeerLink) {
        if (stopping || paused) return
        // BEP 6: a choked peer will still serve the pieces it named as `allowed fast`, and asking
        // for them is the difference between a cold start and waiting for an unchoke.
        if (link.choked) {
            if (link.fast && link.allowedFast.isNotEmpty()) requestAllowedFast(link)
            return
        }
        if (!link.interested) return
        val room = requestRoom(link)
        if (room <= 0) return
        // Asked of the budget *before* the picker, because `next` marks the blocks it hands back as
        // in flight. Taking more than the limit pays for and then not sending them would leave the
        // picker holding blocks nobody is fetching until the request timeout expired them.
        val affordable =
            if (download.isUnlimited) {
                room
            } else {
                minOf(room.toLong(), download.available / PeerWire.BLOCK_SIZE).toInt()
            }
        if (affordable <= 0) return
        val now = elapsedMillis()
        picker.next(link.connection.address, affordable, now, link.recent.pace(now)).forEach { request ->
            download.take(request.length.toLong())
            if (!link.send(Message.Request(request.piece, request.begin, request.length))) return
            link.outstanding++
        }
    }

    private suspend fun consumeOutcomes(scope: CoroutineScope) {
        for (outcome in writer.outcomes) {
            when (outcome) {
                is PieceOutcome.Verified -> {
                    picker.pieceVerified(outcome.piece)
                    val length = metainfo.pieceLengthAt(outcome.piece).toLong()
                    publish {
                        it.copy(
                            completedPieces = picker.completed.cardinality,
                            downloaded = it.downloaded + length,
                            left = picker.left,
                            isComplete = picker.isComplete,
                        )
                    }
                    connected.snapshot().forEach { it.send(Message.Have(outcome.piece)) }
                    if (picker.isComplete) scope.launch { announce(AnnounceEvent.COMPLETED) }
                }

                is PieceOutcome.HashMismatch -> {
                    picker.pieceFailed(outcome.piece)
                    publish { it.copy(hashFailures = it.hashFailures + 1) }
                }
            }
            connected.snapshot().forEach { requestMore(it) }
        }
    }

    /**
     * The one timer. Everything periodic in the session is a multiple of [SessionConfig.tick] and
     * happens here; a per-peer ticker would be one waking coroutine per peer for periods that are
     * not per-peer in the first place.
     */
    private suspend fun timerLoop(scope: CoroutineScope) {
        var sinceKeepAlive = kotlin.time.Duration.ZERO
        var sinceFlush = kotlin.time.Duration.ZERO
        var sinceChoke = kotlin.time.Duration.ZERO
        var sinceResume = kotlin.time.Duration.ZERO
        var sincePex = kotlin.time.Duration.ZERO
        var sinceOptimistic = config.optimisticInterval
        while (!stopping) {
            delay(config.tick)
            sinceKeepAlive += config.tick
            sinceFlush += config.tick
            if (sinceKeepAlive >= config.keepAliveInterval) {
                sinceKeepAlive = kotlin.time.Duration.ZERO
                tick("keep-alives") { connected.snapshot().forEach { it.send(Message.KeepAlive) } }
            }
            if (sinceFlush >= config.flushInterval) {
                sinceFlush = kotlin.time.Duration.ZERO
                tick("flush") { storage.flush() }
            }
            sincePex += config.tick
            if (sincePex >= config.pexInterval) {
                sincePex = kotlin.time.Duration.ZERO
                tick("peer exchange") { sendPex() }
            }
            // B-105: the download window, once a tick. A figure nobody can see is a figure nobody
            // notices going wrong, and this one bounds the whole client's throughput.
            tick("window") {
                val closed = picker.finishedPieces
                val mean = if (closed > 0) picker.finishedPieceMillis / closed else 0L
                publish { it.copy(startedPieces = picker.startedPieces, meanPieceMillis = mean) }
            }
            tick("rates") { refillRateLimits() }
            tick("expiry") { expireRequests() }
            // B-174: room in the client's budget opens when *another* torrent closes a piece, which
            // is no event here. A peer refused a piece for want of it is asked again by the clock,
            // or an idle peer with nothing outstanding would wait for an event that never comes.
            // B-175: the same for a peer that came away short while pieces were open, whose
            // blocks may be stragglers it can take by the next tick. Both are read, to clear both.
            tick("budget") {
                if (picker.takeRefusedByBudget() or picker.takeShortOfWork()) {
                    connected.snapshot().forEach { requestMore(it) }
                }
            }
            // **The only thing that keeps the connection count up, and it used to not be here.**
            //
            // Every other caller of `connectMore` is an event: an announce, a DHT lookup, a
            // `ut_pex` message, a peer disconnecting. None of them fires when a batch of dials
            // simply fails, which on a public swarm is most of them — so a client that lost
            // forty-five of its first fifty dials sat on the five that answered until the next
            // announce, half an hour later, with hundreds of untried addresses in `known`. A swarm
            // is not an event source; the thing that tops the connections up has to be the clock.
            tick("dialling") { connectMore(scope) }
            sinceResume += config.tick
            if (sinceResume >= config.resumeInterval) {
                sinceResume = kotlin.time.Duration.ZERO
                tick("resume") { saveResume() }
            }
            sinceChoke += config.tick
            if (sinceChoke >= config.chokeInterval) {
                sinceChoke = kotlin.time.Duration.ZERO
                sinceOptimistic += config.chokeInterval
                val rotate = sinceOptimistic >= config.optimisticInterval
                if (rotate) sinceOptimistic = kotlin.time.Duration.ZERO
                tick("choking") { chokePass(rotate) }
                if (rotate) tick("rotation") { rotateSlowPeer() }
            }
            publishPeerCounts()
        }
    }

    /**
     * One tick's worth of tokens, and what they pay for.
     *
     * A throttled download would otherwise stall until some other event woke it: requests are
     * normally issued when a block arrives, and a peer sends no block while nothing is asked of it.
     * The refill is what breaks that circle, which is why it also asks every peer for more.
     */
    private suspend fun refillRateLimits() {
        if (upload.isUnlimited && download.isUnlimited) return
        uploadBudget.refill(config.tick)
        downloadBudget.refill(config.tick)
        drainWaitingUploads()
        if (!download.isUnlimited) connected.snapshot().forEach { requestMore(it) }
    }

    /**
     * Runs one of the timer's jobs so that its failure does not end the others.
     *
     * The timer is the session's only periodic anything: keep-alives, `force()`, and taking back
     * requests nobody answered. A single throw used to end the loop, after which a download simply
     * stopped — no error a user could see, because the failure went to `sessionError` and nothing
     * printed it. One job failing is a problem; all three stopping is a dead client.
     */
    private suspend fun tick(
        what: String,
        job: suspend () -> Unit,
    ) {
        try {
            job()
            // **And the mark comes off when the thing that made it works again.**
            //
            // These are *periodic* jobs: the loop that runs them survives the failure and runs them
            // again a second later. Before this, one bad pass left `sessionError` set for the life
            // of the session — the row said `Error` and the banner stayed up on a torrent that had
            // recovered inside a second, and the only way to be rid of either was to remove the
            // torrent and add it again. Reported that way, after a `dht lookup`
            // `ConcurrentModificationException` (B-94).
            //
            // Only its own: a `dht lookup` that starts working again must not rub out a `flush`
            // that is still failing, so the prefix has to match.
            if (mutableState.value.sessionError?.startsWith("$what: ") == true) {
                publish { it.copy(sessionError = null) }
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            publish { it.copy(sessionError = "$what: ${failure.message ?: failure::class.simpleName}") }
        }
    }

    /**
     * Sends, and reports whether the peer was still there.
     *
     * A peer that went away has a closed outgoing queue, and sending to one throws. Every loop
     * that writes to *all* peers — the timer's keep-alives, the `have` broadcast, the re-request
     * after an expiry — would otherwise die on the first departed peer and take the whole periodic
     * half of the session with it. That is not hypothetical: it is what stopped the Debian
     * download dead at 123 pieces with five peers unchoked and sixteen requests outstanding for
     * ever (B-19).
     *
     * The reason is published rather than dropped. It is usually "the peer left", which the
     * connection also reports as a `Closed` event — but "usually" is not "always", and a send that
     * fails for another reason should not be the one failure nobody can see.
     */
    private suspend fun PeerLink.send(message: Message): Boolean =
        try {
            connection.send(message)
            if (message is Message.Request && firstRequestAt == null) firstRequestAt = elapsedMillis()
            true
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (gone: Exception) {
            // Kept on the link so that its teardown can name the reason — "not reading" is the one
            // the connection raises itself, having closed the peer for it.
            if (endedBy == null) endedBy = gone
            publish {
                it.copy(lastPeerError = "${connection.address}: ${gone.message ?: gone::class.simpleName}")
            }
            false
        }

    /**
     * The files, derived from the pieces.
     *
     * On the timer with the peer list, because it is a pass over the piece bitfield: doing it when
     * a piece lands would be work proportional to the torrent on the hot path.
     */
    private fun fileViews(): List<FileView> {
        val verified = verifiedBytesPerFile(metainfo, picker.completed)
        return metainfo.files.mapIndexed { at, file ->
            FileView(
                path = file.path.joinToString("/"),
                length = file.length,
                verifiedBytes = verified[at],
                wanted = at !in skipped,
                priority = priorityOf(at),
            )
        }
    }

    /** Recomputed rather than tracked: two counters that must agree with the peer table. */
    private fun publishPeerCounts() {
        val links = connected.values
        val now = elapsedMillis()
        publish {
            it.copy(
                connectedPeers = links.size,
                unchokedPeers = links.count { link -> !link.choked },
                outstandingRequests = links.sumOf { link -> link.outstanding },
                // On the tick and not only when a block is queued: the writer sends after the
                // queueing, and the last blocks of a torrent would otherwise never be counted.
                uploaded = uploadedSoFar(),
                // Built here and nowhere else. This is the one field whose cost grows with the
                // swarm, and the timer is the one place in the session that already runs at the
                // rate a table is redrawn at.
                peers = links.map { link -> link.view(now, picker.piecesHeldBy(link.connection.address)) },
                files = fileViews(),
                // Recomputed here so the countdowns tick down instead of standing still between
                // announces, which are half an hour apart.
                trackers = trackerViews(),
                dhtAnnouncedSecondsAgo = dhtAnnouncedAt?.elapsedNow()?.inWholeSeconds,
                dhtNextInSeconds =
                    dhtAnnouncedAt?.let {
                        (config.dhtInterval - it.elapsedNow()).inWholeSeconds.coerceAtLeast(0)
                    },
            )
        }
    }

    /**
     * Takes back the blocks nobody answered for.
     *
     * The one timer's third job, after keep-alives and `force()`. Each freed block is a request
     * this client is still owed and will now ask somebody else for; the peer keeps its connection,
     * because a peer that is slow now may be fast in a minute, but it loses the claim.
     */
    private suspend fun expireRequests() {
        val expired = picker.expireRequests(elapsedMillis() - config.requestTimeout.inWholeMilliseconds)
        if (expired.isEmpty()) return
        expired.forEach { request ->
            connected[request.peer]?.let { link -> link.outstanding = (link.outstanding - 1).coerceAtLeast(0) }
        }
        connected.snapshot().forEach { requestMore(it) }
    }

    /**
     * Hands back the blocks a connection delivered and this session never read.
     *
     * The event loop ends early when [handle] throws — a bitfield of the wrong length is enough —
     * and whatever the reader had queued behind the bad message is still in the channel, each block
     * in a pooled buffer. Closing the connection does not drop them: a closed channel keeps its
     * elements for a consumer, and the consumer was this loop. Left there they are gone from the
     * pool for good (B-147). The connection is closed by now, so nothing more arrives behind these.
     */
    private fun releaseUnread(connection: PeerConnection) {
        while (true) {
            val unread = connection.events.tryReceive().getOrNull() ?: return
            (unread as? PeerEvent.BlockReceived)?.block?.release()
        }
    }

    /** Milliseconds since this session started; the picker's only notion of time. */
    private fun elapsedMillis(): Long = startedAt.elapsedNow().inWholeMilliseconds

    /**
     * A copy of the peer table to iterate over.
     *
     * Every loop that sends to each peer suspends inside itself, and a suspension is a point where
     * another coroutine runs — including a peer coroutine adding or removing its own entry. Being
     * single-threaded does not help: coroutines interleave at suspension points exactly as threads
     * interleave anywhere, and the symptom is an intermittent `ConcurrentModificationException`
     * from a loop that "cannot" race.
     */
    private fun Map<PeerAddress, PeerLink>.snapshot(): List<PeerLink> = values.toList()

    /**
     * Launches one of the session's loops so that its failure becomes state rather than smoke.
     *
     * Under a `SupervisorJob` a child that throws does not cancel its siblings — it goes to the
     * context's exception handler, which by default means "reported in a platform-dependent
     * manner", which means a log line nobody attributes and, in a test suite, an intermittent
     * failure in whichever test runs next. A session that is degraded should say so.
     *
     * **And its failure is permanent by construction.** Unlike [tick] this wraps something that
     * runs *once* — a loop, not a pass — so an exception out of it means that loop has stopped for
     * good and the mark stays until somebody restarts the session. That asymmetry is the point: a
     * periodic job that recovers clears its own error, and a dead writer or a dead command loop
     * does not get to look healthy again.
     */
    private fun CoroutineScope.launchGuarded(
        what: String,
        block: suspend () -> Unit,
    ): Job =
        launch {
            try {
                block()
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                publish { it.copy(sessionError = "$what: ${failure.message ?: failure::class.simpleName}") }
            }
        }

    private inline fun publish(update: (SessionState) -> SessionState) {
        mutableState.value = update(mutableState.value)
    }

    /** What the session tracks about one connection: the protocol's two flags and the pipeline. */
    private class PeerLink(
        val connection: PeerConnection,
        val connectedAt: Long,
    ) {
        var closedByUs = false
        var rotated = false

        /** What ended this connection, or null when the peer simply closed it (B-105). */
        var endedBy: Exception? = null

        /** When our first request went out, in session milliseconds. */
        var firstRequestAt: Long? = null

        /** This peer as a row: everything a reader is allowed to know, and nothing they can hold. */
        fun view(
            nowMillis: Long,
            pieces: Int,
        ): PeerView =
            PeerView(
                address = connection.address.toString(),
                client = clientOf(connection.handshake.peerId),
                dialled = dialled,
                choking = choked,
                choked = choking,
                interested = interested,
                peerInterested = peerInterested,
                fast = fast,
                encrypted = connection.encrypted,
                extended = extensions != null,
                outstanding = outstanding,
                pieces = pieces,
                downBytesPerSecond = download.bytesPerSecond(nowMillis),
                upBytesPerSecond = upload.bytesPerSecond(nowMillis),
            )

        /** BEP 3: "Connections start out choked and not interested." Four flags, two per side. */
        var choked: Boolean = true
        var interested: Boolean = false

        /** Whether *we* are choking *them*, and whether they said they want anything. */
        var choking: Boolean = true
        var peerInterested: Boolean = false
        var outstanding: Int = 0

        /**
         * Requests this client cancelled and the peer may still answer, as `piece shl 32 or begin`.
         *
         * A cancelled request leaves [outstanding] when it is cancelled, so the copy or the reject
         * that may follow must not leave it a second time.
         */
        val cancelled: MutableSet<Long> = HashSet()

        fun cancel(
            piece: Int,
            begin: Int,
        ) {
            if (cancelled.add(requestKey(piece, begin))) outstanding = (outstanding - 1).coerceAtLeast(0)
        }

        /** Whether this answer was to a request this client had cancelled, and forgets it. */
        fun uncancel(
            piece: Int,
            begin: Int,
        ): Boolean = cancelled.isNotEmpty() && cancelled.remove(requestKey(piece, begin))

        private fun requestKey(
            piece: Int,
            begin: Int,
        ): Long = (piece.toLong() shl Int.SIZE_BITS) or (begin.toLong() and 0xFFFF_FFFFL)

        /** What this peer is doing for us, and we for it, over the choker's window. */
        val recent = RateMeter(windowSeconds = 2)
        val download: RateMeter = RateMeter()
        val upload: RateMeter = RateMeter()

        /**
         * BEP 10's handshake, once it arrives. Null means either that the peer does not speak the
         * extension protocol or that it has not said so yet — and the difference does not matter
         * to anyone asking "can I send this peer a `ut_pex`", which is the only question this
         * answers.
         */
        var extensions: ExtensionHandshake? = null

        /**
         * Requests this peer made that the upload limit has not paid for yet.
         *
         * Empty whenever there is no limit: an unthrottled client answers a request as it arrives
         * and never queues one.
         */
        val waiting: ArrayDeque<Message.Request> = ArrayDeque()

        /** BEP 6, and only when *both* sides advertised it. */
        var fast: Boolean = false

        /** Pieces this peer will serve while it is choking us (BEP 6's `allowed fast`). */
        val allowedFast: MutableSet<Int> = LinkedHashSet()

        /** Whether this client dialled the peer, or the peer dialled it (BEP 11 cares). */
        var dialled: Boolean = false

        /** Closed by this session because a second connection to the same peer won the tie (B-111). */
        var duplicate: Boolean = false

        /** When the peer first said `interested`, in session milliseconds, or null if it never did (B-112). */
        var interestedAt: Long? = null

        /** When this session first unchoked the peer after it was interested; null until then. */
        var unchokedAt: Long? = null

        /** When the first block went to this peer; null until then. */
        var servedAt: Long? = null

        /** What this peer was last told about the swarm, so the next `ut_pex` can be a delta. */
        var lastPexSent: Set<PeerAddress> = emptySet()
    }

    private companion object {
        /** Byte-wise, unsigned, the order a peer id has on the wire; both sides of a tie compute it. */
        private fun ByteArray.compareUnsigned(other: ByteArray): Int {
            val shared = minOf(size, other.size)
            for (i in 0 until shared) {
                val delta = (this[i].toInt() and 0xFF) - (other[i].toInt() and 0xFF)
                if (delta != 0) return delta
            }
            return size - other.size
        }

        const val SHORT_LIST = 20
        val FIRST_CONNECT_TIMEOUT = 4.seconds
        const val SAMPLE_MILLIS = 30_000L
        const val IDLE_GRACE_MILLIS = 60_000L
        const val SEED_GRACE_MILLIS = 180_000L
        const val PROBE_REQUESTS = 4
        const val QUEUE_SECONDS = 2
        const val DEFAULT_ANNOUNCE_SECONDS = 1800
        const val MIN_ANNOUNCE_SECONDS = 60
        const val MILLIS_PER_SECOND = 1000L

        /**
         * How far the reconnect backoff may double.
         *
         * Twenty is not a tuning knob — `SessionConfig.maxReconnectDelay` is. It is the guard that
         * keeps `1 shl doublings` inside an `Int`: the ceiling is reached after seven doublings at
         * the default delay, and this only has to stop an address that has failed for a week from
         * shifting the sign bit into place and being dialled every tick.
         */
        const val MAX_BACKOFF_DOUBLINGS = 20

        /**
         * The ids this client asks peers to use. Ours to choose, and theirs to choose theirs —
         * BEP 10's ids are not symmetric.
         */
        const val PEX_ID = ExtensionHandshake.ID_UT_PEX
        const val METADATA_ID = ExtensionHandshake.ID_UT_METADATA

        /**
         * How many of a peer's requests may wait for upload tokens.
         *
         * Bounded because the other end of this queue is somebody else's client: without a bound a
         * peer could grow it by pipelining, and the memory would be this client's problem.
         */
        const val MAX_WAITING_REQUESTS = 64
    }
}

private fun SessionState.copy(
    completedPieces: Int = this.completedPieces,
    downloaded: Long = this.downloaded,
    uploaded: Long = this.uploaded,
    left: Long = this.left,
    connectedPeers: Int = this.connectedPeers,
    unchokedPeers: Int = this.unchokedPeers,
    outstandingRequests: Int = this.outstandingRequests,
    knownPeers: Int = this.knownPeers,
    dhtNodes: Int = this.dhtNodes,
    extendedPeers: Int = this.extendedPeers,
    hashFailures: Int = this.hashFailures,
    duplicateBlocks: Int = this.duplicateBlocks,
    claimedNotOnDisk: Int = this.claimedNotOnDisk,
    verifiedPieces: Int = this.verifiedPieces,
    verifyingOf: Int = this.verifyingOf,
    dialsAttempted: Long = this.dialsAttempted,
    dialsHandshaked: Long = this.dialsHandshaked,
    dialFailures: Map<String, Int> = this.dialFailures,
    disconnects: Long = this.disconnects,
    disconnectReasons: Map<String, Int> = this.disconnectReasons,
    interestOutcomes: Map<String, Int> = this.interestOutcomes,
    startedPieces: Int = this.startedPieces,
    meanPieceMillis: Long = this.meanPieceMillis,
    trackerError: String? = this.trackerError,
    lastPeerError: String? = this.lastPeerError,
    sessionError: String? = this.sessionError,
    isComplete: Boolean = this.isComplete,
    paused: Boolean = this.paused,
    queued: Boolean = this.queued,
    sequential: Boolean = this.sequential,
    dhtAnnouncedSecondsAgo: Long? = this.dhtAnnouncedSecondsAgo,
    dhtNextInSeconds: Long? = this.dhtNextInSeconds,
    peers: List<PeerView> = this.peers,
    files: List<FileView> = this.files,
    trackers: List<TrackerView> = this.trackers,
): SessionState =
    SessionState(
        infoHash = infoHash,
        name = name,
        totalLength = totalLength,
        pieceCount = pieceCount,
        completedPieces = completedPieces,
        downloaded = downloaded,
        uploaded = uploaded,
        left = left,
        connectedPeers = connectedPeers,
        unchokedPeers = unchokedPeers,
        outstandingRequests = outstandingRequests,
        knownPeers = knownPeers,
        dhtNodes = dhtNodes,
        extendedPeers = extendedPeers,
        hashFailures = hashFailures,
        duplicateBlocks = duplicateBlocks,
        claimedNotOnDisk = claimedNotOnDisk,
        verifiedPieces = verifiedPieces,
        verifyingOf = verifyingOf,
        trackerError = trackerError,
        lastPeerError = lastPeerError,
        dialsAttempted = dialsAttempted,
        dialsHandshaked = dialsHandshaked,
        dialFailures = dialFailures,
        disconnects = disconnects,
        disconnectReasons = disconnectReasons,
        interestOutcomes = interestOutcomes,
        startedPieces = startedPieces,
        meanPieceMillis = meanPieceMillis,
        sessionError = sessionError,
        isComplete = isComplete,
        paused = paused,
        queued = queued,
        sequential = sequential,
        dhtAnnouncedSecondsAgo = dhtAnnouncedSecondsAgo,
        dhtNextInSeconds = dhtNextInSeconds,
        peers = peers,
        files = files,
        trackers = trackers,
    )

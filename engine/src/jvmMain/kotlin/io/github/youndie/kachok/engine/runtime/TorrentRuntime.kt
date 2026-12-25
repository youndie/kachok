package io.github.youndie.kachok.engine.runtime

import io.github.youndie.kachok.engine.PeerId
import io.github.youndie.kachok.engine.choke.RateBudget
import io.github.youndie.kachok.engine.dht.Dht
import io.github.youndie.kachok.engine.dht.NodeId
import io.github.youndie.kachok.engine.hash.MessageDigestPieceHasher
import io.github.youndie.kachok.engine.hex
import io.github.youndie.kachok.engine.io.BlockSource
import io.github.youndie.kachok.engine.io.BufferPool
import io.github.youndie.kachok.engine.io.DatagramKrpcTransport
import io.github.youndie.kachok.engine.io.EngineDispatchers
import io.github.youndie.kachok.engine.io.PeerListener
import io.github.youndie.kachok.engine.io.SocketPeerConnection
import io.github.youndie.kachok.engine.io.SocketPeerDialer
import io.github.youndie.kachok.engine.metainfo.Metainfo
import io.github.youndie.kachok.engine.peer.Encryption
import io.github.youndie.kachok.engine.peer.PeerAddress
import io.github.youndie.kachok.engine.resume.FileResumeStore
import io.github.youndie.kachok.engine.session.Command
import io.github.youndie.kachok.engine.session.FilePriority
import io.github.youndie.kachok.engine.session.Session
import io.github.youndie.kachok.engine.session.SessionConfig
import io.github.youndie.kachok.engine.session.SessionState
import io.github.youndie.kachok.engine.storage.FileSet
import io.github.youndie.kachok.engine.storage.FileStorage
import io.github.youndie.kachok.engine.storage.PieceLayout
import io.github.youndie.kachok.engine.tracker.HttpTrackerClient
import io.github.youndie.kachok.engine.tracker.TrackerClientByScheme
import io.github.youndie.kachok.engine.tracker.TrackerProtocol
import io.github.youndie.kachok.engine.tracker.UdpTrackerClient
import io.github.youndie.kachok.engine.wire.Handshake
import io.github.youndie.kachok.engine.wire.PeerWire
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.net.BindException
import java.nio.file.Files
import java.nio.file.Path
import kotlin.random.Random
import kotlin.time.Duration

/** Everything a caller may choose about one running torrent. */
public class RuntimeOptions(
    public val directory: Path,
    public val port: Int? = null,
    public val maxPeers: Int = DEFAULT_MAX_PEERS,
    public val pipelineDepth: Int = DEFAULT_PIPELINE,
    /** Ask every tracker the torrent names, not only the first that answers (BEP 12's default). */
    public val announceToAllTrackers: Boolean = false,
    public val uploadLimitBytesPerSecond: Long = NO_LIMIT,
    public val downloadLimitBytesPerSecond: Long = NO_LIMIT,
    /**
     * Files this client will not fetch, by their index in the metainfo.
     *
     * The opening picture; [TorrentRuntime.prioritise] moves one file at a time afterwards
     * ([B-106](../../../../../../../../docs/backlog/B-106-per-file-priority.md)).
     */
    public val unwantedFiles: Set<Int> = emptySet(),
    /** Files fetched before the others, by index. Same lifetime as [unwantedFiles]. */
    public val highFiles: Set<Int> = emptySet(),
    /** Ask for pieces in order rather than rarest first. Slower, and a worse swarm member. */
    public val sequential: Boolean = false,
    /**
     * What every dial this torrent makes offers a peer (B-100).
     *
     * On the torrent and not on the set because it is about *dialling*, and a set's listener
     * answers for every torrent at once — the two halves of the choice have different owners.
     */
    public val encryption: Encryption = Encryption.PREFERRED,
) {
    public companion object {
        public const val DEFAULT_MAX_PEERS: Int = 250
        public const val DEFAULT_PIPELINE: Int = SessionConfig.DEFAULT_PIPELINE

        /** What `SessionConfig` means by a rate limit of nothing. Not a limit of zero bytes. */
        public const val NO_LIMIT: Long = 0
    }
}

/**
 * One torrent, wired up and running: the single place where the engine's interfaces meet their
 * JVM implementations.
 *
 * **There is one of these and not one per surface.** The headless client and the desktop window
 * both need a buffer pool, a virtual-thread dialer, `FileChannel` storage, a `MessageDigest`
 * hasher and a peer id generated exactly once — and two copies of that list mean two clients, of
 * which the second is always the one that is wrong. What each surface writes for itself is what it
 * does with [state], not how the engine is built.
 *
 * **The listener and the DHT belong to [TorrentSet] and not here.** There is one port for the
 * process and one routing table, and a torrent cannot own either without being the only one. Open
 * a runtime through a set, even when the set holds one.
 *
 * Still a hand-written factory that reads top to bottom rather than a container. It lives in
 * `jvmMain` because every class it names does; nothing in `commonMain` can see it, which is the
 * point.
 */
public class TorrentRuntime internal constructor(
    public val metainfo: Metainfo,
    public val session: Session,
    public val pool: BufferPool,
    private val hasher: MessageDigestPieceHasher,
    private val files: FileSet,
    /** The identity this torrent announced and offers in every handshake. */
    public val peerId: PeerId,
    /** The bits its handshakes carry, which the set has to repeat when it answers one. */
    public val reserved: ByteArray,
    /** The port the tracker was told about, which is the one the set actually bound. */
    public val listenPort: Int,
    /**
     * Where a connection to this torrent serves blocks from — the set needs it for the connections
     * *it* accepts and routes here, which are half a swarm's ([B-110](../../../../../../../../docs/backlog/B-110-this-client-never-uploads-a-block.md)).
     */
    internal val blocks: BlockSource,
    /**
     * The engine's own I/O dispatcher, and the reason [restore] has one at all.
     *
     * A suspend function that reads and hashes a hundred gigabytes on whatever thread called it is
     * a suspend function only in its signature. The window calls this one from the composition,
     * which on the desktop is the AWT event thread
     * ([B-115](../../../../../../../../docs/backlog/B-115-the-startup-check-runs-on-the-window-s-thread.md)).
     */
    private val io: CoroutineDispatcher,
    /**
     * Where this torrent saves, which since B-81 is not always where the settings say.
     *
     * A restored torrent keeps the folder it was added with, and the add dialog could always send
     * one elsewhere — so a caller that wants to show or resolve a path has to ask the torrent
     * rather than the preferences. The window showed the settings' default under *Save to* for
     * every torrent, including the ones that are not there.
     */
    public val directory: Path,
    /**
     * What this torrent was opened with, so that [TorrentSet.move] can open it again elsewhere with
     * everything else the same ([B-134](../../../../../../../../docs/backlog/B-134-move-a-torrent-s-data.md)).
     */
    internal val options: RuntimeOptions,
    internal val onResumeFailure: (String) -> Unit,
    /**
     * Where this torrent's resume record is kept: the set's resume directory when it has one, and
     * beside the files when it does not (B-150). Exposed so that removing a torrent with its data
     * removes the record too, wherever it is.
     */
    public val resumePath: Path,
    /** This torrent's account in the set's block budget, closed with the torrent (B-174). */
    private val pieceBudget: AutoCloseable? = null,
) : AutoCloseable {
    public val state: StateFlow<SessionState> get() = session.state

    /**
     * Every file this torrent writes, as it actually opened them.
     *
     * Exposed so that removing a torrent *with* its data deletes what was written rather than what
     * a caller thinks was written: the layout of a multi-file torrent — the directory named after
     * it, a path per file — is the `FileSet`'s decision, and a second implementation of it in the
     * window would be a second chance to delete the wrong thing.
     */
    public val paths: List<Path> get() = files.paths

    /**
     * What is already on disk, before a single peer is dialled.
     *
     * A client that announced itself and then discovered it already had half the torrent would
     * have asked the swarm for it first.
     */
    public suspend fun restore(): Unit = withContext(io) { session.restore(hasher) }

    /**
     * Starts the session in [scope].
     *
     * The scope is the caller's rather than one held here, so a cancelled scope takes the torrent
     * with it and there is no second lifetime to get wrong. Incoming peers arrive through the
     * set's listener, which is already accepting.
     *
     * [paused] starts it stopped rather than starting it and pausing it: a torrent that was paused
     * when the window closed must not announce and dial on the way to being paused again.
     */
    public fun start(
        scope: CoroutineScope,
        paused: Boolean = false,
    ): Job =
        session
            .start(scope, startPaused = paused, startQueued = !paused && holdOnStart())
            .also { running = it }

    /**
     * Whether the set's queue has no turn for this torrent when it starts (B-151). Asked at the
     * start rather than a moment after, so a torrent that has to wait never announces itself first.
     */
    internal var holdOnStart: () -> Boolean = { false }

    /** Whether this torrent has been started, which is when the set's queue may hold or release it. */
    public val isStarted: Boolean get() = running != null

    /** Holds the torrent for a turn, or gives it one; the set's queue calls this (B-151). */
    public suspend fun queue(held: Boolean): Unit = session.send(Command.Queue(held))

    /** This torrent's share of the client's connections and dials, null for none; the set calls this (B-152, B-154). */
    internal suspend fun share(
        maxPeers: Int?,
        dials: Int?,
    ): Unit = session.send(Command.Share(maxPeers, dials))

    private var running: Job? = null

    /**
     * Waits for the session's own job to finish, which is what a clean stop actually is.
     *
     * Not `state.first { … }`: `Command.Stop` is a request, and the announce, the closes, the
     * flush and the record all happen after it and after the last state a reader sees.
     */
    public suspend fun awaitStopped() {
        running?.join()
    }

    /**
     * Waits for the stop that was asked for, and ends the session where it is when that takes longer than [patience].
     *
     * What it had left to do was to tell the tracker and to write its record. The one that waits is about to delete
     * the record, and the session must not write it after that (B-243): so what it is in the middle of is waited for
     * too, for as long again.
     */
    internal suspend fun endWithin(patience: Duration) {
        if (withTimeoutOrNull(patience) { awaitStopped() } != null) return
        running?.cancel()
        withTimeoutOrNull(patience) { awaitStopped() }
    }

    /**
     * Give up the peers and keep everything else.
     *
     * Not [stop] followed by a fresh [start]: that re-opens the files, re-reads the resume record
     * and re-verifies whatever the record does not vouch for. A pause keeps the session, so
     * resuming costs one announce.
     */
    public suspend fun pause(): Unit = session.send(Command.Pause)

    public suspend fun resume(): Unit = session.send(Command.Resume)

    /**
     * Read the whole torrent off the disk again and hash it, trusting no record.
     *
     * Transfers stop for the length of the pass and start again after it; the tracker is not told,
     * and a torrent that was paused stays paused.
     */
    public suspend fun recheck(): Unit = session.send(Command.Recheck)

    /**
     * Ask for pieces in order, or stop.
     *
     * Its own call rather than a field on [reconfigure]'s options: those are the *settings*, sent
     * to every torrent at once when somebody edits them, and this is a decision about one film
     * ([B-89](../../../../../../../../docs/backlog/B-89-sequential-on-a-running-torrent.md)).
     * Sending it through the settings would turn one torrent's order into all of them.
     */
    public suspend fun sequential(inOrder: Boolean): Unit = session.send(Command.Reconfigure(sequential = inOrder))

    /**
     * One file to another tier, on the running torrent.
     *
     * Its own call for the same reason [sequential] is: a decision about one file of one torrent,
     * never a setting ([B-106](../../../../../../../../docs/backlog/B-106-per-file-priority.md)).
     */
    public suspend fun prioritise(
        file: Int,
        priority: FilePriority,
    ): Unit = session.send(Command.PrioritiseFile(file, priority))

    /**
     * New values for the settings that can change under a running torrent.
     *
     * Everything else in [RuntimeOptions] is decided when the torrent is opened: the directory is
     * where the files are, the port is the set's, the pipeline depth is the buffer pool's working
     * set, and which files to skip is what the picker was told once.
     */
    public suspend fun reconfigure(options: RuntimeOptions): Unit =
        session.send(
            Command.Reconfigure(
                maxPeers = options.maxPeers,
                uploadLimitBytesPerSecond = options.uploadLimitBytesPerSecond,
                downloadLimitBytesPerSecond = options.downloadLimitBytesPerSecond,
            ),
        )

    /** Ask the trackers again, out of turn. Does not reset the interval they asked for. */
    public suspend fun announce(): Unit = session.send(Command.Announce)

    /** Announce *stopped*, close the peers, flush, record. Bounded by the caller, not here. */
    public suspend fun stop(): Unit = session.send(Command.Stop)

    /** Closes the files. The sockets are the set's, and outlive one torrent. */
    override fun close() {
        files.close()
        pieceBudget?.close()
    }

    public companion object {
        /**
         * Opens the files and builds the session. Nothing runs until [start].
         *
         * [onResumeFailure] rather than an exception: a resume record that cannot be written is a
         * torrent that will re-verify on the next run, which is slow and not fatal, and the surface
         * decides whether that is a line on stderr or a banner.
         */
        internal fun open(
            metainfo: Metainfo,
            options: RuntimeOptions,
            dispatchers: EngineDispatchers,
            scope: CoroutineScope,
            listenPort: Int,
            dht: Dht?,
            onResumeFailure: (String) -> Unit = {},
            resumeDirectory: Path? = null,
            /** The set's own limits, spent on top of this torrent's (B-151). */
            sharedUpload: RateBudget? = null,
            sharedDownload: RateBudget? = null,
            /** The set's connections and dials, shared with every other torrent (B-152). */
            connections: io.github.youndie.kachok.engine.peer.ConnectionBudget? = null,
            /**
             * The set's buffers and its budget for started pieces (B-174): this torrent's pool
             * lends from the one and its picker reserves from the other.
             */
            blockPool: BufferPool? = null,
            pieceBudget: SharedBlockBudget.Holder? = null,
        ): TorrentRuntime {
            Files.createDirectories(options.directory)
            val files = FileSet.open(options.directory, metainfo)
            val own = poolCapacity(metainfo, options.maxPeers, options.pipelineDepth)
            val pool = BufferPool(capacity = blockPool?.let { minOf(own, it.capacity) } ?: own, parent = blockPool)
            val hasher = MessageDigestPieceHasher(dispatchers.io)
            val port = listenPort
            // One identity, announced to the tracker and offered in every handshake. Generating it
            // twice would have told the tracker about a peer no swarm member ever meets.
            val identity = randomPeerId()
            // The bits in every handshake this client sends and accepts, and the same array the
            // session is told about — both extensions are two-sided, and a second place recording
            // "we advertised this" is a second place for it to be wrong.
            val reserved = Handshake.reservedBits(extensionProtocol = true, fastExtension = true)
            // One storage for both directions: the session writes through it, and every connection
            // — dialled here, or accepted by the set and routed to this runtime — serves from it.
            // Until B-110 nothing gave the connections one, and this client never uploaded a block.
            val storage = FileStorage(PieceLayout(metainfo), files, pool)
            val besideFiles = options.directory.resolve(resumeName(metainfo))
            val resumePath = resumeDirectory?.let { resumePath(it, metainfo) } ?: besideFiles
            val session =
                Session(
                    metainfo = metainfo,
                    peerId = identity,
                    listenPort = port,
                    dialer =
                        SocketPeerDialer(
                            scope,
                            metainfo.infoHash,
                            identity,
                            pool,
                            storage,
                            reserved,
                            options.encryption,
                        ),
                    // Most public torrents announce over UDP; the scheme in the URL decides,
                    // tracker by tracker, and an announce list may mix them.
                    trackerClient =
                        TrackerClientByScheme(
                            http = HttpTrackerClient(dispatchers.io),
                            udp = UdpTrackerClient(dispatchers.io),
                        ),
                    hasher = hasher,
                    storage = storage,
                    resume =
                        FileResumeStore(
                            // The info hash in the name, not just the torrent's name. Two different
                            // torrents can be called `payload.bin`, and both wrote to
                            // `payload.bin.resume`: whichever saved last won, and the loser's record
                            // was then refused on the next start for the piece count — the resume
                            // path doing the right thing with a file it should never have been
                            // handed (B-60).
                            //
                            // In the set's own directory when it has one (B-150): a download folder
                            // is the person's, and a `.resume` beside every film in it is litter.
                            // There the full hash is the whole name; the torrent's name only ever
                            // helped somebody reading a download folder.
                            path = resumePath,
                            infoHash = metainfo.infoHash,
                            pieceCount = metainfo.pieceCount,
                            dispatcher = dispatchers.io,
                            onFailure = onResumeFailure,
                            legacy = besideFiles.takeIf { resumeDirectory != null },
                        ),
                    blocking = dispatchers.io,
                    dht = dht,
                    config =
                        SessionConfig(
                            maxStartedPieces = startedPieces(metainfo, options.maxPeers, options.pipelineDepth),
                            pipelineDepth = options.pipelineDepth,
                            maxPeers = options.maxPeers,
                            reserved = reserved,
                            announceToAllTrackers = options.announceToAllTrackers,
                            dhtBootstrap = if (dht != null) BOOTSTRAP_NODES else emptyList(),
                            uploadLimitBytesPerSecond = options.uploadLimitBytesPerSecond,
                            downloadLimitBytesPerSecond = options.downloadLimitBytesPerSecond,
                            sharedUpload = sharedUpload,
                            sharedDownload = sharedDownload,
                            connections = connections,
                            pieceBudget = pieceBudget,
                        ),
                    unwantedFiles = options.unwantedFiles,
                    highFiles = options.highFiles,
                    sequential = options.sequential,
                )
            return TorrentRuntime(
                directory = options.directory,
                metainfo = metainfo,
                session = session,
                pool = pool,
                hasher = hasher,
                files = files,
                peerId = identity,
                reserved = reserved,
                listenPort = port,
                blocks = storage,
                io = dispatchers.io,
                options = options,
                onResumeFailure = onResumeFailure,
                resumePath = resumePath,
                pieceBudget = pieceBudget,
            )
        }

        /**
         * BEP 5's public bootstrap nodes: where a client with an empty routing table starts.
         *
         * Three of them because any one may be down, and they are the addresses every mainstream
         * client ships. A DHT with no way in is a DHT that is off.
         */
        private val BOOTSTRAP_NODES =
            listOf(
                PeerAddress("router.bittorrent.com", 6881),
                PeerAddress("dht.transmissionbt.com", 6881),
                PeerAddress("router.utorrent.com", 6881),
                // Two more, because on 2026-09-18 the first and the third stopped answering this
                // address for an hour and the DHT went in through transmissionbt alone; libtorrent
                // ships both of these as well.
                PeerAddress("dht.libtorrent.org", 25401),
                PeerAddress("dht.aelitis.com", 6881),
            )

        /**
         * The floor on the download window, in pieces, and the ceiling on it.
         *
         * **This used to be a constant 8 and that constant was the whole client's speed limit.**
         * A piece holds a picker slot from its first requested block until the writer has hashed
         * it, so no more than this many pieces are ever in flight however many peers are
         * connected — measured on a real swarm in B-105: `window 8 pieces @ 959ms` against 13
         * peers, which is 8 x 256 KiB / 0.959 s = 2.13 MB/s, and the run downloaded at 2.03 MB/s.
         * The measured throughput *was* the window.
         *
         * Worse than slow, it starved the peers. With the window full the picker has nothing to
         * hand out, most connected peers are asked for nothing, and a peer that is asked for
         * nothing leaves: 40 of 44 disconnections in that run were `peer closed, never asked`.
         * So meeting more peers made the client slower, because each one's share of an unchanged
         * window was smaller — which is how [B-95](../../../../../../../../../docs/backlog/B-95-the-dial-loop-only-runs-when-something-else-happens.md)
         * arrived looking like a regression.
         *
         * The window is now derived from what the peers can actually ask for, below. The floor is
         * the old constant, for a torrent whose pieces are enormous; the ceiling is there because
         * every started piece is a partially written one, and a client that opens a thousand of
         * them turns a sequential write into a scattered one.
         */
        private const val MIN_STARTED_PIECES = 8
        private const val MAX_STARTED_PIECES = 256
        private const val MIN_POOL = 64

        /**
         * Buffers for every block of every piece in flight, plus one read in progress per peer.
         *
         * **The second term is the number of peers, not one peer's pipeline**, and getting that
         * wrong is measurable: a block occupies a buffer from the moment its read begins, so every
         * connected peer can hold one that belongs to no started piece yet. With the old formula
         * the pool peaked at 117 of 144 against a real swarm — 81 % of a cap a faster link would
         * have hit, and hitting it throttles the download silently rather than breaking anything
         * (research §1.2c).
         */
        private fun poolCapacity(
            metainfo: Metainfo,
            maxPeers: Int,
            pipelineDepth: Int,
        ): Int {
            val blocksPerPiece = blocksPerPiece(metainfo)
            return (startedPieces(metainfo, maxPeers, pipelineDepth) * blocksPerPiece + maxPeers)
                .coerceAtLeast(MIN_POOL)
        }

        private fun blocksPerPiece(metainfo: Metainfo): Int =
            ((metainfo.pieceLength + PeerWire.BLOCK_SIZE - 1) / PeerWire.BLOCK_SIZE)

        /**
         * How many pieces may be open at once: enough that every peer can fill its pipeline.
         *
         * **The window is a number of blocks and only incidentally a number of pieces.** What has
         * to fit in it is `maxPeers` peers each holding `pipelineDepth` requests — that is what a
         * peer is asked for, and a window smaller than that guarantees some peers are asked for
         * nothing whatever the picker does. Pieces are the unit the picker bounds, so the block
         * count is divided by the blocks a piece holds, which is a property of the torrent and not
         * of the client: the same fifty peers need fifty slots on a 256 KiB piece and four on a
         * 4 MiB one.
         */
        internal fun startedPieces(
            metainfo: Metainfo,
            maxPeers: Int,
            pipelineDepth: Int,
        ): Int {
            val blocks = maxPeers.toLong() * pipelineDepth
            val perPiece = blocksPerPiece(metainfo).coerceAtLeast(1)
            val pieces = ((blocks + perPiece - 1) / perPiece).toInt()
            return pieces.coerceIn(MIN_STARTED_PIECES, MAX_STARTED_PIECES)
        }

        /** The record of [metainfo] in a set's own [directory] for them. */
        internal fun resumePath(
            directory: Path,
            metainfo: Metainfo,
        ): Path = directory.resolve("${metainfo.infoHash.hex()}.resume")

        /**
         * `payload.bin.2b3a91c4.resume` — the torrent's name and eight hex of its info hash.
         *
         * The name is kept because a directory of records nobody can read is its own problem; the
         * hash is what makes a record one torrent's. Two different torrents can be called
         * `payload.bin` and both wrote to `payload.bin.resume` (B-60).
         */
        internal fun resumeName(metainfo: Metainfo): String {
            val hash =
                metainfo.infoHash.bytes
                    .take(RESUME_HASH_BYTES)
                    .joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }
            return "${metainfo.name}.$hash.resume"
        }

        private const val RESUME_HASH_BYTES = 4

        /**
         * BEP 20's Azureus style: `-KA0100-` and twelve random bytes.
         *
         * The four digits are the version — 0.1.0.0 — and they were `0001` until the *Peers* tab
         * made this client visible to itself, announcing 0.0.0.1 to every swarm it joined.
         */
        private fun randomPeerId(): PeerId {
            val bytes = ByteArray(PeerId.SIZE)
            "-KA0100-".encodeToByteArray().copyInto(bytes)
            Random.Default.nextBytes(bytes, 8, PeerId.SIZE)
            return PeerId(bytes)
        }
    }
}

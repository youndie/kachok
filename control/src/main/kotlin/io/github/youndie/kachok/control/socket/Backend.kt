package io.github.youndie.kachok.control.socket

import io.github.youndie.kachok.control.Fetches
import io.github.youndie.kachok.control.addOrSayWhy
import io.github.youndie.kachok.control.begin
import io.github.youndie.kachok.control.inWords
import io.github.youndie.kachok.control.mcp.McpKeeper
import io.github.youndie.kachok.control.snapshot
import io.github.youndie.kachok.control.why
import io.github.youndie.kachok.engine.hex
import io.github.youndie.kachok.engine.metainfo.MagnetParser
import io.github.youndie.kachok.engine.metainfo.Metainfo
import io.github.youndie.kachok.engine.metainfo.MetainfoParser
import io.github.youndie.kachok.engine.runtime.RuntimeOptions
import io.github.youndie.kachok.engine.runtime.TorrentRuntime
import io.github.youndie.kachok.engine.runtime.TorrentSet
import io.github.youndie.kachok.engine.storage.DownloadedFiles
import io.github.youndie.kachok.wire.Refusal
import io.github.youndie.kachok.wire.Reply
import io.github.youndie.kachok.wire.Request
import io.github.youndie.kachok.wire.Snapshot
import io.github.youndie.kachok.wire.wireName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import java.io.IOException
import java.nio.file.Path
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * The headless client with a socket on it: one engine, and a client that is not in this process.
 *
 * Every connected client is sent the whole state once a second and may send requests back. That is
 * the same shape the desktop window uses in-process — sample the sessions on a tick, turn each into
 * rows — so the two surfaces are the same program with a socket in the middle of one of them
 * ([B-40](../../../../../../../../docs/backlog/B-40-wasmjs-ui-is-a-client-of-the-headless-engine.md)).
 *
 * **The whole state and not a delta.** A snapshot of sixteen torrents is a few kilobytes of JSON
 * once a second on loopback; a delta protocol is a second thing that can be wrong, and its failure
 * mode is a client whose numbers drift instead of one that is briefly behind.
 *
 * **It opens no socket.** Whoever has one hands each connection to [connected], so where connections
 * come from — and there can be more than one place — is not decided here
 * ([B-196](../../../../../../../../../../docs/backlog/B-196-the-socket-and-its-backend-move-to-control.md)).
 */
public class Backend(
    private val set: TorrentSet,
    private val scope: CoroutineScope,
    /** Where a magnet is until it is a torrent. */
    private val fetches: Fetches,
    /**
     * Where a torrent added over the wire is saved when the request names nowhere. Asked each time: a
     * window's own is a setting, and may be another one by then.
     */
    private val directory: () -> Path,
    private val tick: Duration = 1.seconds,
    /**
     * What a client changed, told to whoever keeps the torrent list, as an agent's changes are
     * ([B-215](../../../../../../../../../../docs/backlog/B-215-what-the-socket-changes-is-kept.md)).
     * Nothing for `serve` without `--remote`, which has no list.
     */
    private val keeper: McpKeeper = McpKeeper.NOTHING,
) {
    /**
     * **`encodeDefaults`, and it is not a preference.**
     *
     * Without it a torrent with no peers has no `peers` key at all and an empty list is *absent*
     * rather than empty — so a JavaScript client reads `undefined` and throws on `.length`, which
     * is exactly what the first browser to connect to this did. Every client would have to know
     * every default in this protocol to defend against it; a few dozen bytes a second on loopback
     * is the cheaper half of that trade.
     *
     * `ignoreUnknownKeys` for the other direction: a newer client sending a field this backend does
     * not know is not an error, and refusing it would make the two halves impossible to upgrade
     * separately.
     */
    private val json =
        Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }
    private val clients = java.util.concurrent.CopyOnWriteArrayList<WebSocketServer.Connection>()

    /** Counts snapshots so a client can order them. Atomic: a new client is served off its own thread. */
    private val sampled =
        java.util.concurrent.atomic
            .AtomicLong()

    /** The last of what was asked about each thing, while it goes on. */
    private val going = ConcurrentHashMap<String, Job>()

    @Volatile
    private var stopping = false

    /**
     * A client that has just connected, or one that has just said who it is; called on the thread
     * that will read it.
     *
     * A [remote] is a person who is not at this computer: what names a place on its disk, and what
     * the first version draws no control for, is refused to it (research D19). [onClosed] is called
     * once, when the connection has ended.
     */
    public fun connected(
        connection: WebSocketServer.Connection,
        remote: Boolean = false,
        onClosed: () -> Unit = {},
    ) {
        connection.onMessage = { text -> handle(connection, remote, text) }
        connection.onClose = {
            clients.remove(connection)
            onClosed()
        }
        clients += connection
        // Straight away, rather than up to a tick later: a client that has just connected and
        // sees an empty window for a second cannot tell that from a backend with nothing in it.
        connection.offer(encoded(Reply.State(snapshot())))
    }

    /** Sends every client the state once a [tick], for as long as [scope] lives. */
    public fun start() {
        scope.launch {
            while (scope.isActive) {
                delay(tick)
                if (clients.isEmpty()) continue
                val state = encoded(Reply.State(snapshot()))
                clients.forEach { it.offer(state) }
            }
        }
    }

    /**
     * The engine is about to close. Whatever is asked from here on is refused in words: a request
     * handed to a set that is closing is one nobody answers.
     */
    public fun stop() {
        stopping = true
    }

    private fun handle(
        connection: WebSocketServer.Connection,
        remote: Boolean,
        text: String,
    ) {
        val request =
            try {
                json.decodeFromString<Request>(text)
            } catch (unreadable: Exception) {
                // Deliberately broad: `kotlinx.serialization` throws several unrelated types for a
                // malformed document, and a client's bad JSON must not take the backend down.
                refuse(connection, "?", "not a request this backend understands: ${unreadable.message}")
                return
            }
        when {
            stopping -> {
                refuse(connection, request.wireName, STOPPING)
            }

            remote && !request.isForARemote() -> {
                refuse(
                    connection,
                    request.wireName,
                    NOT_FOR_A_REMOTE,
                    Refusal.NOT_FOR_REMOTE,
                )
            }

            else -> {
                inTurn(request.about()) {
                    try {
                        carryOut(connection, remote, request)
                    } catch (failed: IOException) {
                        // Whatever was asked, a disk that is full or gone is an answer. Without one a client says
                        // that nobody is here, and somebody looks at the network (B-241).
                        refuse(connection, request.wireName, failed.inWords())
                    }
                }
            }
        }
    }

    /**
     * After whatever was asked before it [about] the same thing, by anybody (B-237). What has nothing
     * before it waits for nobody: a move takes as long as the copying does.
     */
    private fun inTurn(
        about: String?,
        carryOut: suspend () -> Unit,
    ) {
        if (about == null) {
            scope.launch { carryOut() }
            return
        }
        val turn =
            going.compute(about) { _, before ->
                scope.launch(start = CoroutineStart.LAZY) {
                    before?.join()
                    carryOut()
                }
            } ?: return
        turn.invokeOnCompletion { going.remove(about, turn) }
        turn.start()
    }

    /** What is lost when two of these change places. */
    private fun Request.about(): String? =
        when (this) {
            is Request.Pause -> infoHash
            is Request.Resume -> infoHash
            is Request.Recheck -> infoHash
            is Request.Announce -> infoHash
            is Request.Sequential -> infoHash
            is Request.Move -> infoHash
            is Request.Remove -> infoHash
            is Request.RemoveWithData -> infoHash
            is Request.SetLimits -> LIMITS
            is Request.AddTorrent, is Request.AddMagnet, is Request.Pair, is Request.Hello -> null
        }

    /** Every request is named here, so that a new one is a decision and does not slip through. */
    private fun Request.isForARemote(): Boolean =
        when (this) {
            is Request.Pause, is Request.Resume, is Request.SetLimits -> true
            is Request.Remove, is Request.RemoveWithData -> true
            is Request.AddTorrent -> directory == null
            is Request.AddMagnet -> directory == null
            is Request.Recheck, is Request.Announce, is Request.Sequential, is Request.Move -> false
            is Request.Pair, is Request.Hello -> true
        }

    private suspend fun carryOut(
        connection: WebSocketServer.Connection,
        remote: Boolean,
        request: Request,
    ) {
        when (request) {
            is Request.Pause -> {
                onTorrent(connection, request, request.infoHash) {
                    it.pause()
                    keeper.paused(request.infoHash, paused = true)
                }
            }

            is Request.Resume -> {
                onTorrent(connection, request, request.infoHash) {
                    it.resume()
                    keeper.paused(request.infoHash, paused = false)
                }
            }

            is Request.Recheck -> {
                onTorrent(connection, request, request.infoHash) { it.recheck() }
            }

            is Request.Announce -> {
                onTorrent(connection, request, request.infoHash) { it.announce() }
            }

            is Request.Sequential -> {
                onTorrent(connection, request, request.infoHash) {
                    it.sequential(request.on)
                    keeper.sequential(request.infoHash, request.on)
                }
            }

            is Request.Move -> {
                onTorrent(connection, request, request.infoHash) { runtime ->
                    val moved =
                        try {
                            set.move(runtime, Path.of(request.directory))
                        } catch (refused: IllegalArgumentException) {
                            refuse(connection, "move", refused.message.orEmpty())
                            return@onTorrent
                        }
                    moved.runtime.restore()
                    moved.runtime.start(scope, paused = moved.paused)
                    val failure = moved.failure
                    if (failure == null) {
                        keeper.moved(request.infoHash, moved.runtime.directory)
                    } else {
                        refuse(connection, "move", failure)
                    }
                }
            }

            is Request.SetLimits -> {
                val now = set.limits.value
                try {
                    set.limit(
                        io.github.youndie.kachok.engine.runtime.SetLimits(
                            downloadBytesPerSecond = request.downloadBytesPerSecond ?: now.downloadBytesPerSecond,
                            uploadBytesPerSecond = request.uploadBytesPerSecond ?: now.uploadBytesPerSecond,
                            maxActiveDownloads = request.maxActiveDownloads ?: now.maxActiveDownloads,
                            maxConnections = request.maxConnections ?: now.maxConnections,
                            maxDialsInFlight = request.maxDialsInFlight ?: now.maxDialsInFlight,
                        ),
                    )
                } catch (refused: IllegalArgumentException) {
                    refuse(connection, "setLimits", refused.message.orEmpty())
                }
            }

            is Request.Remove -> {
                if (isGivenUp(request.infoHash)) return
                onTorrent(connection, request, request.infoHash) {
                    set.remove(it)
                    keeper.removed(request.infoHash)
                }
            }

            is Request.RemoveWithData -> {
                if (isGivenUp(request.infoHash)) return
                onTorrent(connection, request, request.infoHash) { runtime ->
                    // Read before the remove: `remove` closes the files, and a closed `FileSet` is
                    // not somewhere to ask what it was writing.
                    val paths = runtime.paths
                    set.remove(runtime, forgetProgress = true)
                    keeper.removed(request.infoHash)
                    // The one rule for what a removed torrent may take away with it (B-191): its
                    // files, and the folders of its own that they leave empty.
                    val left = DownloadedFiles.delete(paths, runtime.directory)
                    left.firstOrNull()?.let { (path, failed) ->
                        val because = failed.why()?.let { ": $it" }.orEmpty()
                        // One sentence, whatever their number: a client shows one, and it would be the last.
                        val others = if (left.size > 1) "; and ${left.size - 1} more" else ""
                        refuse(connection, "removeWithData", "$path was not deleted$because$others")
                    }
                }
            }

            is Request.AddTorrent -> {
                val bytes =
                    try {
                        Base64.getDecoder().decode(request.base64)
                    } catch (notBase64: IllegalArgumentException) {
                        refuse(connection, "addTorrent", "the torrent is not base64: ${notBase64.message}")
                        return
                    }
                add(connection, "addTorrent", request.directory) { MetainfoParser.parse(bytes) }
            }

            is Request.AddMagnet -> {
                fetch(connection, request)
            }

            // Nobody has to say who they are on loopback, where whoever connects is already the person;
            // and a remote that gets here has said it. The one that asks is `RemoteListener`.
            is Request.Pair -> {
                refuse(connection, "pair", if (remote) ALREADY_KNOWN else NOTHING_TO_PAIR)
            }

            is Request.Hello -> {
                refuse(connection, "hello", if (remote) ALREADY_KNOWN else NOTHING_TO_PAIR)
            }
        }
    }

    private suspend fun add(
        connection: WebSocketServer.Connection,
        name: String,
        directory: String?,
        parse: () -> Metainfo,
    ) {
        val metainfo =
            try {
                parse()
            } catch (malformed: IllegalArgumentException) {
                refuse(connection, name, "not a usable torrent: ${malformed.message}")
                return
            }
        val runtime =
            try {
                open(metainfo, directory)
            } catch (refused: IllegalArgumentException) {
                // The set refuses a torrent it already has, and one whose files another one owns.
                refuse(connection, name, refused.message.orEmpty())
                return
            }
        connection.sendText(json.encodeToString<Reply>(Reply.Added(metainfo.infoHash.hex())))
        set.begin(runtime, scope)
    }

    private fun open(
        metainfo: Metainfo,
        directory: String?,
    ): TorrentRuntime {
        val saveTo = directory?.let { Path.of(it) } ?: this.directory()
        val runtime = set.addOrSayWhy(metainfo, RuntimeOptions(directory = saveTo))
        // Before its files are looked at, which can take minutes: it is in every snapshot from here on,
        // and a pause that came before the list had the torrent would be a pause nobody wrote down.
        keeper.added(metainfo, saveTo, high = emptySet(), sequential = false)
        return runtime
    }

    /** What the swarm says comes later, and is in the snapshot for everybody. */
    private fun fetch(
        connection: WebSocketServer.Connection,
        request: Request.AddMagnet,
    ) {
        val link =
            try {
                MagnetParser.parse(request.link)
            } catch (malformed: IllegalArgumentException) {
                refuse(connection, "addMagnet", "not a usable magnet link: ${malformed.message}")
                return
            }
        try {
            fetches.start(link) { metainfo ->
                // Handed to a set that is closing, it would be a torrent nobody runs.
                if (!stopping) {
                    val runtime = open(metainfo, request.directory)
                    scope.launch { set.begin(runtime, scope) }
                }
            }
        } catch (refused: IllegalArgumentException) {
            refuse(connection, "addMagnet", refused.message.orEmpty())
            return
        }
        connection.sendText(json.encodeToString<Reply>(Reply.Added(link.infoHash.hex())))
    }

    /** Whether that was a magnet and nothing more. One that has just become a torrent is removed as one. */
    private suspend fun isGivenUp(infoHash: String): Boolean =
        fetches.remove(infoHash) && set.torrents.none { it.metainfo.infoHash.hex() == infoHash }

    private suspend fun onTorrent(
        connection: WebSocketServer.Connection,
        request: Request,
        infoHash: String,
        act: suspend (TorrentRuntime) -> Unit,
    ) {
        val runtime = set.torrents.firstOrNull { it.metainfo.infoHash.hex() == infoHash }
        if (runtime == null) {
            refuse(connection, request.wireName, "no torrent here with info hash $infoHash")
            return
        }
        act(runtime)
    }

    private fun refuse(
        connection: WebSocketServer.Connection,
        request: String,
        why: String,
        reason: Refusal = Refusal.OTHER,
    ): Unit = connection.sendText(json.encodeToString<Reply>(Reply.Refused(request, why, reason)))

    private fun encoded(reply: Reply): ByteArray = json.encodeToString<Reply>(reply).encodeToByteArray()

    private fun snapshot(): Snapshot = set.snapshot(sampled.incrementAndGet(), fetches.states)

    private companion object {
        /** No info hash, and so nobody's. */
        const val LIMITS = "limits"

        const val NOTHING_TO_PAIR = "this socket is for programs on this computer and pairs with nobody"
        const val ALREADY_KNOWN = "this connection has already said who it is"
        const val NOT_FOR_A_REMOTE = "not available to a remote"
        const val STOPPING = "the client is closing and does nothing more"
    }
}

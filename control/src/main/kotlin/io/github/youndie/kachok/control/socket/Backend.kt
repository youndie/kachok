package io.github.youndie.kachok.control.socket

import io.github.youndie.kachok.control.mcp.McpKeeper
import io.github.youndie.kachok.control.snapshot
import io.github.youndie.kachok.engine.hex
import io.github.youndie.kachok.engine.metainfo.MetainfoParser
import io.github.youndie.kachok.engine.runtime.RuntimeOptions
import io.github.youndie.kachok.engine.runtime.TorrentRuntime
import io.github.youndie.kachok.engine.runtime.TorrentSet
import io.github.youndie.kachok.engine.storage.DownloadedFiles
import io.github.youndie.kachok.wire.Reply
import io.github.youndie.kachok.wire.Request
import io.github.youndie.kachok.wire.Snapshot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import java.nio.file.Path
import java.util.Base64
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
    /** Where a torrent added over the wire is saved when the request names nowhere. */
    private val directory: Path,
    private val tick: Duration = 1.seconds,
    /**
     * What a client changed, told to whoever keeps the torrent list, as an agent's changes are
     * ([B-215](../../../../../../../../../../docs/backlog/B-215-what-the-socket-changes-is-kept.md)).
     * Nothing for `serve`, which has no list.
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

    /** A client that has just connected; called on the thread that will read it. */
    public fun connected(connection: WebSocketServer.Connection) {
        connection.onMessage = { text -> handle(connection, text) }
        connection.onClose = { clients.remove(connection) }
        clients += connection
        // Straight away, rather than up to a tick later: a client that has just connected and
        // sees an empty window for a second cannot tell that from a backend with nothing in it.
        connection.sendText(json.encodeToString<Reply>(Reply.State(snapshot())))
    }

    /** Sends every client the state once a [tick], for as long as [scope] lives. */
    public fun start() {
        scope.launch {
            while (scope.isActive) {
                delay(tick)
                if (clients.isEmpty()) continue
                val text = json.encodeToString<Reply>(Reply.State(snapshot()))
                clients.toList().forEach { connection ->
                    try {
                        if (connection.isOpen) connection.sendText(text) else clients.remove(connection)
                    } catch (gone: java.io.IOException) {
                        clients.remove(connection)
                    }
                }
            }
        }
    }

    private fun handle(
        connection: WebSocketServer.Connection,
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
        scope.launch { carryOut(connection, request) }
    }

    private suspend fun carryOut(
        connection: WebSocketServer.Connection,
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
                onTorrent(connection, request, request.infoHash) {
                    set.remove(it)
                    keeper.removed(request.infoHash)
                }
            }

            is Request.RemoveWithData -> {
                onTorrent(connection, request, request.infoHash) { runtime ->
                    // Read before the remove: `remove` closes the files, and a closed `FileSet` is
                    // not somewhere to ask what it was writing.
                    val paths = runtime.paths
                    set.remove(runtime, forgetProgress = true)
                    keeper.removed(request.infoHash)
                    // The one rule for what a removed torrent may take away with it (B-191): its
                    // files, and the folders of its own that they leave empty.
                    DownloadedFiles.delete(paths, runtime.directory).forEach { (path, why) ->
                        refuse(connection, "removeWithData", "$path was not deleted: ${why.message}")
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
                refuse(
                    connection,
                    "addMagnet",
                    "a magnet has to be fetched from the swarm before it is a torrent, and this " +
                        "backend does not do that yet",
                )
            }

            // Nobody has to say who they are here: this socket is on loopback, and whoever reached it
            // is already the person. The listener that asks is B-199's.
            is Request.Pair -> {
                refuse(connection, "pair", NOTHING_TO_PAIR)
            }

            is Request.Hello -> {
                refuse(connection, "hello", NOTHING_TO_PAIR)
            }
        }
    }

    private suspend fun add(
        connection: WebSocketServer.Connection,
        name: String,
        directory: String?,
        parse: () -> io.github.youndie.kachok.engine.metainfo.Metainfo,
    ) {
        val metainfo =
            try {
                parse()
            } catch (malformed: IllegalArgumentException) {
                refuse(connection, name, "not a usable torrent: ${malformed.message}")
                return
            }
        val saveTo = directory?.let { Path.of(it) } ?: this.directory
        val runtime =
            try {
                set.add(metainfo, RuntimeOptions(directory = saveTo))
            } catch (refused: IllegalArgumentException) {
                // The set refuses a torrent it already has, and one whose files another one owns.
                refuse(connection, name, refused.message.orEmpty())
                return
            }
        // Before its files are looked at, which can take minutes: it is in every snapshot from here on,
        // and a pause that came before the list had the torrent would be a pause nobody wrote down.
        keeper.added(metainfo, saveTo, high = emptySet(), sequential = false)
        runtime.restore()
        runtime.start(scope)
    }

    private suspend fun onTorrent(
        connection: WebSocketServer.Connection,
        request: Request,
        infoHash: String,
        act: suspend (TorrentRuntime) -> Unit,
    ) {
        val runtime = set.torrents.firstOrNull { it.metainfo.infoHash.hex() == infoHash }
        if (runtime == null) {
            refuse(connection, request::class.simpleName.orEmpty(), "no torrent here with info hash $infoHash")
            return
        }
        act(runtime)
    }

    private fun refuse(
        connection: WebSocketServer.Connection,
        request: String,
        why: String,
    ) {
        try {
            connection.sendText(json.encodeToString<Reply>(Reply.Refused(request, why)))
        } catch (gone: java.io.IOException) {
            // The only way this fails is a client that went away between asking and being told no,
            // and there is nobody left to tell. Not silence for its own sake: a line on stderr per
            // refusal to a departed client is a log that fills when somebody reloads a page.
            clients.remove(connection)
        }
    }

    private fun snapshot(): Snapshot = set.snapshot(sampled.incrementAndGet())

    private companion object {
        const val NOTHING_TO_PAIR = "this socket is for programs on this computer and pairs with nobody"
    }
}

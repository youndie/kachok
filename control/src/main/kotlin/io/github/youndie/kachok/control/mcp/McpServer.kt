package io.github.youndie.kachok.control.mcp

import io.github.youndie.kachok.control.Fetches
import io.github.youndie.kachok.control.Rates
import io.github.youndie.kachok.control.addOrSayWhy
import io.github.youndie.kachok.control.begin
import io.github.youndie.kachok.control.inWords
import io.github.youndie.kachok.control.onTheWire
import io.github.youndie.kachok.control.snapshot
import io.github.youndie.kachok.control.why
import io.github.youndie.kachok.engine.hex
import io.github.youndie.kachok.engine.metainfo.MagnetParser
import io.github.youndie.kachok.engine.metainfo.Metainfo
import io.github.youndie.kachok.engine.metainfo.MetainfoParser
import io.github.youndie.kachok.engine.runtime.RuntimeOptions
import io.github.youndie.kachok.engine.runtime.SetLimits
import io.github.youndie.kachok.engine.runtime.TorrentRuntime
import io.github.youndie.kachok.engine.runtime.TorrentSet
import io.github.youndie.kachok.engine.runtime.fetchMetainfo
import io.github.youndie.kachok.engine.session.FilePriority
import io.github.youndie.kachok.engine.session.SessionState
import io.github.youndie.kachok.engine.storage.DownloadedFiles
import io.github.youndie.kachok.engine.wire.PeerWire
import io.github.youndie.kachok.wire.FetchState
import io.github.youndie.kachok.wire.Snapshot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.atomic.AtomicLong
import kotlin.time.Duration.Companion.seconds

/**
 * The engine as a Model Context Protocol server: JSON-RPC 2.0, one message per line, on a pipe an
 * agent runtime holds both ends of
 * ([B-108](../../../../../../../../docs/backlog/B-108-an-mcp-server-for-agents.md)).
 *
 * **A third protocol adapter on the same engine, not a second backend.** The command line and the
 * WebSocket already drive a `TorrentSet`; this drives the same one with the same calls — `add`,
 * `pause`, `remove`, `prioritise` — and reads state through the same `onTheWire()` the socket
 * sends, so the snapshot resource here is byte-for-byte the socket's payload. What is different is
 * the shape of the surface: an agent wants *"add this and wait until it is done"*, not a request
 * type and a sequence number to poll, so the tools are task-shaped and one of them blocks.
 *
 * **Every refusal is a sentence the agent can relay.** A tool that fails answers with `isError` and
 * words — which torrent, which path, what was wrong — rather than a code, because the thing on
 * the other end will show the words to a person and has nowhere to look up a code.
 *
 * **Stdout carries frames and nothing else.** One stray line of logging on stdout is a client that
 * disconnects with "invalid JSON"; every human-readable word goes to stderr. Frames are written
 * under one lock because tool calls finish on the engine's threads in whatever order they finish.
 */
public class McpServer(
    private val set: TorrentSet,
    private val scope: CoroutineScope,
    /** Where a torrent is saved when the tool call names nowhere. */
    private val directory: Path,
    /** Where a magnet is until it is a torrent; the host's other clients see it there ([Fetches]). */
    private val fetches: Fetches,
    /** Told what an agent changed, so a host that keeps a torrent list can keep it ([McpKeeper]). */
    private val keeper: McpKeeper = McpKeeper.NOTHING,
    /** One frame, with no newline in it; the caller appends the newline and flushes. */
    private val write: (String) -> Unit,
) {
    private val json =
        Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }
    private val sequence = AtomicLong()
    private val writing = Any()

    /**
     * Where a tool call runs, and **not** where a torrent runs.
     *
     * A call belongs to the session that asked for it: when the agent goes, the answers it is owed
     * are the only thing left to finish, and [finish] waits for exactly these. A torrent is the
     * opposite — `runtime.start(scope)` and the magnet fetch stay on the caller's [scope], because
     * a download must outlive the conversation that started it, which is the whole point of
     * attaching to a running client.
     *
     * A supervisor, so one refused call does not take the session's other calls with it.
     */
    private val calls = CoroutineScope(scope.coroutineContext + SupervisorJob(scope.coroutineContext[Job]))

    /**
     * Waits for the calls already asked for to answer, then takes no more.
     *
     * The agent's pipe closing means it is leaving, not that it is owed nothing: a `tools/call` is
     * answered from the engine's threads, so a session torn down the moment its input ends loses
     * the answer to the last thing it was asked. Bounded, because this is politeness and not
     * correctness, and a call that will not finish must not hold a departing session open.
     *
     * Torrents are untouched. They were started on the caller's scope and go on downloading.
     */
    public fun finish(millis: Long) {
        runBlocking {
            withTimeoutOrNull(millis) {
                calls.coroutineContext.job
                    .children
                    .toList()
                    .joinAll()
            }
        }
        calls.cancel()
    }

    /**
     * One line from the client. A request gets exactly one reply — at once for the cheap methods,
     * from the session's own scope for a tool call — and a notification gets none.
     */
    public fun receive(line: String) {
        val message =
            try {
                json.parseToJsonElement(line).jsonObject
            } catch (unreadable: Exception) {
                // Deliberately broad: `kotlinx.serialization` throws several unrelated types for a
                // document that is not JSON, and a client's bad frame must not take the server down.
                send(error(JsonNull, PARSE_ERROR, "not JSON-RPC: ${unreadable.message}"))
                return
            }
        val id = message["id"]
        val method = message["method"]?.jsonPrimitive?.contentOrNull
        val params = message["params"] as? JsonObject
        if (method == null) {
            if (id != null) send(error(id, INVALID_REQUEST, "a request without a method"))
            return
        }
        // A notification: no id, no reply, whatever it says. `notifications/initialized` and
        // `notifications/cancelled` are the two a client sends; neither needs anything done.
        if (id == null) return

        when (method) {
            "initialize" -> {
                send(result(id, initialize(params)))
            }

            "ping" -> {
                send(result(id, JsonObject(emptyMap())))
            }

            "tools/list" -> {
                send(
                    result(id, buildJsonObject { putJsonArray("tools") { TOOLS.forEach { add(it.description()) } } }),
                )
            }

            "resources/list" -> {
                send(result(id, resources()))
            }

            "resources/read" -> {
                send(readResource(id, params))
            }

            "prompts/list" -> {
                send(result(id, buildJsonObject { putJsonArray("prompts") {} }))
            }

            "tools/call" -> {
                calls.launch { send(call(id, params)) }
            }

            else -> {
                send(error(id, METHOD_NOT_FOUND, "no such method: $method"))
            }
        }
    }

    private fun initialize(params: JsonObject?): JsonObject {
        // The client's version when it is one this speaks, else the newest this speaks: a client
        // that cannot take that answer disconnects, which the specification says it should.
        val asked = params?.get("protocolVersion")?.jsonPrimitive?.contentOrNull
        val version = if (asked != null && asked in PROTOCOL_VERSIONS) asked else PROTOCOL_VERSIONS.last()
        return buildJsonObject {
            put("protocolVersion", version)
            putJsonObject("capabilities") {
                putJsonObject("tools") {}
                putJsonObject("resources") {}
            }
            putJsonObject("serverInfo") {
                put("name", "kachok")
                put("version", VERSION)
            }
            put(
                "instructions",
                "kachok is a BitTorrent client. add_torrent takes a .torrent path or a magnet link and " +
                    "answers with the torrent's info hash; every other tool names a torrent by that hash. " +
                    "wait_for_completion blocks until the torrent is done, so 'download this and tell me " +
                    "when it has finished' is add_torrent followed by wait_for_completion.",
            )
        }
    }

    private fun resources(): JsonObject =
        buildJsonObject {
            putJsonArray("resources") {
                add(
                    buildJsonObject {
                        put("uri", SNAPSHOT_URI)
                        put("name", "snapshot")
                        put("description", "Every torrent this client holds, as the WebSocket sends it once a second.")
                        put("mimeType", "application/json")
                    },
                )
            }
        }

    private fun readResource(
        id: JsonElement,
        params: JsonObject?,
    ): JsonObject {
        val uri = params?.get("uri")?.jsonPrimitive?.contentOrNull
        if (uri !=
            SNAPSHOT_URI
        ) {
            return error(id, RESOURCE_NOT_FOUND, "no such resource: $uri; there is only $SNAPSHOT_URI")
        }
        val text = json.encodeToString(Snapshot.serializer(), set.snapshot(sequence.incrementAndGet(), fetches.states))
        return result(
            id,
            buildJsonObject {
                putJsonArray("contents") {
                    add(
                        buildJsonObject {
                            put("uri", SNAPSHOT_URI)
                            put("mimeType", "application/json")
                            put("text", text)
                        },
                    )
                }
            },
        )
    }

    private suspend fun call(
        id: JsonElement,
        params: JsonObject?,
    ): JsonObject {
        val name = params?.get("name")?.jsonPrimitive?.contentOrNull
        val tool = TOOLS.firstOrNull { it.name == name } ?: return error(id, INVALID_PARAMS, "no such tool: $name")
        val arguments = params?.get("arguments") as? JsonObject ?: JsonObject(emptyMap())
        val outcome =
            try {
                tool.run(this, arguments)
            } catch (refused: Refusal) {
                Outcome(refused.message.orEmpty(), isError = true)
            } catch (failed: IOException) {
                // A call that is not answered is an agent that waits for ever (B-241).
                Outcome(failed.inWords(), isError = true)
            }
        return result(
            id,
            buildJsonObject {
                putJsonArray("content") {
                    add(
                        buildJsonObject {
                            put("type", "text")
                            put("text", outcome.text)
                        },
                    )
                }
                put("isError", outcome.isError)
            },
        )
    }

    private class Outcome(
        val text: String,
        val isError: Boolean = false,
    )

    /** A tool's refusal, in words. The message is what the agent is shown. */
    private class Refusal(
        message: String,
    ) : Exception(message)

    private class Tool(
        val name: String,
        val about: String,
        val schema: JsonObject,
        val run: suspend McpServer.(JsonObject) -> Outcome,
    ) {
        fun description(): JsonObject =
            buildJsonObject {
                put("name", name)
                put("description", about)
                put("inputSchema", schema)
            }
    }

    // ---- the tools ----------------------------------------------------------------------------

    private suspend fun addTorrent(arguments: JsonObject): Outcome {
        val source =
            arguments.string("source")
                ?: throw Refusal("add_torrent needs `source`: a path to a .torrent file, or a magnet link")
        val saveTo = arguments.string("directory")?.let { Path.of(it) } ?: directory
        val high =
            arguments["high"]
                ?.let { it as? JsonArray }
                ?.mapNotNull { it.jsonPrimitive.intOrNull }
                ?.toSet()
                .orEmpty()
        val sequential = arguments["sequential"]?.jsonPrimitive?.booleanOrNull ?: false

        // On the client's scope and not on the call's: an agent that leaves does not take its torrent along.
        fun add(metainfo: Metainfo): Deferred<Unit> {
            val runtime =
                set.addOrSayWhy(metainfo, RuntimeOptions(directory = saveTo, highFiles = high, sequential = sequential))
            // Before its files are looked at, as the socket does it (B-216): it is in every list from here on.
            keeper.added(metainfo, saveTo, high, sequential)
            return scope.async { set.begin(runtime, scope) }
        }
        val metainfo =
            if (source.startsWith(MAGNET_SCHEME)) {
                fromMagnet(source, ::add)
            } else {
                fromFile(source).also {
                    try {
                        add(it)
                    } catch (refused: IllegalArgumentException) {
                        // The set refuses a torrent it already has, and one whose files another one owns.
                        throw Refusal(refused.message.orEmpty())
                    }.await()
                }
            }
        return Outcome(
            "Added ${metainfo.name}: ${human(metainfo.totalLength)} in ${metainfo.pieceCount} pieces, " +
                "${metainfo.files.size} file(s), saving to $saveTo, ${orderWords(sequential)}." +
                "\ninfo_hash: ${metainfo.infoHash.hex()}\n" +
                metainfo.files.withIndex().joinToString("\n") { (at, file) ->
                    "  [$at] ${file.path.joinToString("/")}  ${human(file.length)}" + if (at in high) "  (high)" else ""
                },
        )
    }

    /** The torrent of a magnet, once it is open and its files are looked at. Every client sees the magnet until then. */
    private suspend fun fromMagnet(
        source: String,
        add: (Metainfo) -> Deferred<Unit>,
    ): Metainfo {
        val link =
            try {
                MagnetParser.parse(source)
            } catch (malformed: IllegalArgumentException) {
                throw Refusal("not a usable magnet link: ${malformed.message}")
            }
        val opened = CompletableDeferred<Pair<Metainfo, Deferred<Unit>>>()
        val fetching =
            try {
                fetches.start(link) { opened.complete(it to add(it)) }
            } catch (refused: IllegalArgumentException) {
                throw Refusal(refused.message.orEmpty())
            }
        val failure =
            try {
                fetching.await()
            } catch (cancelled: CancellationException) {
                currentCoroutineContext().ensureActive()
                throw Refusal("the magnet was taken off the list before its torrent came")
            }
        if (failure != null) throw Refusal("that magnet did not become a torrent: $failure")
        val (metainfo, started) = opened.await()
        started.await()
        return metainfo
    }

    private fun fromFile(source: String): Metainfo {
        val bytes =
            try {
                Files.readAllBytes(Path.of(source))
            } catch (unreadable: IOException) {
                throw Refusal("cannot read $source: ${unreadable.message}")
            } catch (notAPath: java.nio.file.InvalidPathException) {
                throw Refusal("$source is not a path: ${notAPath.message}")
            }
        return try {
            MetainfoParser.parse(bytes)
        } catch (malformed: IllegalArgumentException) {
            throw Refusal("$source is not a usable torrent: ${malformed.message}")
        }
    }

    private fun listTorrents(): Outcome {
        val torrents = set.torrents
        val magnets = fetches.states
        if (torrents.isEmpty() && magnets.isEmpty()) return Outcome("No torrents. add_torrent adds one.")
        return Outcome(
            (torrents.map(::inOneLine) + magnets.map(::inOneLine)).joinToString("\n"),
        )
    }

    private fun inOneLine(magnet: FetchState): String =
        "${magnet.infoHash}  ${magnet.name ?: "a magnet without a name"}  " +
            when {
                magnet.isRemembered -> "not open: ${magnet.failure}"
                magnet.failure != null -> "no torrent: ${magnet.failure}"
                else -> "a magnet, asking the swarm for its torrent"
            }

    private fun inOneLine(runtime: TorrentRuntime): String {
        val state = runtime.state.value.onTheWire()
        val percent = if (state.pieceCount == 0) 0 else state.completedPieces * PERCENT / state.pieceCount
        val word = stateWord(state.paused, state.isComplete, state.sessionError, state.queued)
        return "${state.infoHash}  ${state.name}  $word  " +
            "$percent%  down ${human(state.downBytesPerSecond)}/s  up ${human(state.upBytesPerSecond)}/s  " +
            "peers ${state.connectedPeers}/${state.knownPeers}" + if (state.sequential) "  in order" else ""
    }

    private fun torrentStatus(arguments: JsonObject): Outcome {
        val runtime = runtimeFor(arguments)
        val state = runtime.state.value.onTheWire()
        return Outcome(
            buildString {
                appendLine(
                    "${state.name} (${state.infoHash}): ${stateWord(
                        state.paused,
                        state.isComplete,
                        state.sessionError,
                        state.queued,
                    )}",
                )
                appendLine(
                    "pieces ${state.completedPieces}/${state.pieceCount}, downloaded ${human(
                        state.downloaded,
                    )}, left ${human(state.left)}, uploaded ${human(state.uploaded)}",
                )
                appendLine(
                    "down ${human(
                        state.downBytesPerSecond,
                    )}/s, up ${human(
                        state.upBytesPerSecond,
                    )}/s, peers ${state.connectedPeers} connected of ${state.knownPeers} known, ${state.outstandingRequests} requests out",
                )
                // The number that tells a pool running dry from a swarm with nothing to give: both
                // read 0 B/s with peers connected (B-147).
                appendLine("buffers: ${runtime.pool.outstanding} of ${runtime.pool.capacity} on loan")
                state.trackerError?.let { appendLine("tracker: $it") }
                state.lastPeerError?.let { appendLine("last peer error: $it") }
                state.sessionError?.let { appendLine("session error: $it") }
                appendLine("saving to ${runtime.directory}")
                appendLine("order: ${orderWords(state.sequential)}")
                if (state.files.isNotEmpty()) {
                    appendLine("files:")
                    state.files.forEachIndexed { at, file ->
                        val percent = if (file.length == 0L) PERCENT else file.verifiedBytes * PERCENT / file.length
                        appendLine("  [$at] ${file.path}  ${human(file.length)}  $percent%  ${file.priority}")
                    }
                }
            }.trimEnd(),
        )
    }

    private suspend fun waitForCompletion(arguments: JsonObject): Outcome {
        val runtime = runtimeFor(arguments)
        val asked = arguments["timeout_seconds"]?.jsonPrimitive?.longOrNull ?: DEFAULT_WAIT_SECONDS
        val timeout = asked.coerceIn(1, MAX_WAIT_SECONDS).seconds
        val settled = withTimeoutOrNull(timeout) { runtime.state.first { it.isComplete || it.sessionError != null } }
        val state = runtime.state.value
        return when {
            settled?.isComplete == true -> {
                Outcome(
                    "${state.name} has finished: ${human(state.downloaded)} downloaded, saved to ${runtime.directory}.",
                )
            }

            settled != null -> {
                Outcome("${state.name} failed: ${settled.sessionError}", isError = true)
            }

            else -> {
                val percent = if (state.pieceCount == 0) 0 else state.completedPieces * PERCENT / state.pieceCount
                Outcome(
                    "${state.name} is still downloading after ${timeout.inWholeSeconds}s: $percent%, " +
                        "${state.connectedPeers} peers, ${human(state.left)} left" +
                        (state.trackerError?.let { "; tracker: $it" } ?: "") +
                        ". Call wait_for_completion again to keep waiting.",
                )
            }
        }
    }

    private suspend fun pause(arguments: JsonObject): Outcome {
        val runtime = runtimeFor(arguments)
        runtime.pause()
        keeper.paused(runtime.metainfo.infoHash.hex(), paused = true)
        return if (runtime.settled { it.paused }) {
            Outcome("Paused ${runtime.metainfo.name}.")
        } else {
            Outcome("Asked ${runtime.metainfo.name} to pause; the session has not confirmed it yet.")
        }
    }

    private suspend fun resume(arguments: JsonObject): Outcome {
        val runtime = runtimeFor(arguments)
        runtime.resume()
        keeper.paused(runtime.metainfo.infoHash.hex(), paused = false)
        return if (runtime.settled { !it.paused }) {
            Outcome("Resumed ${runtime.metainfo.name}.")
        } else {
            Outcome("Asked ${runtime.metainfo.name} to resume; the session has not confirmed it yet.")
        }
    }

    /**
     * Waits, briefly, for the session to say what a command just asked for.
     *
     * A command is a message to the session's own thread, and a tool that answered "paused" the
     * moment it was *sent* would be answering about the future. The next tool call — an agent's
     * `torrent_status` straight after `set_file_priority` — reads the state, and it must read
     * the change, not a race with it. Two seconds is longer than any command takes and shorter
     * than an agent's patience.
     */
    private suspend fun TorrentRuntime.settled(what: (SessionState) -> Boolean): Boolean =
        withTimeoutOrNull(SETTLE_SECONDS.seconds) { state.first(what) } != null

    private suspend fun remove(arguments: JsonObject): Outcome {
        val hash = arguments.string("info_hash").orEmpty().lowercase()
        // One that has become a torrent meanwhile is removed as one.
        val unopened = fetches.states.firstOrNull { it.infoHash == hash && it.isRemembered }
        if (fetches.remove(hash) && set.torrents.none { it.metainfo.infoHash.hex() == hash }) {
            return Outcome(
                unopened?.let { "Removed ${it.name} from the list. It was not open, and nothing of it was deleted." }
                    ?: "Took the magnet off the list; there was no torrent of it yet.",
            )
        }
        val runtime = runtimeFor(arguments)
        val deleteData = arguments["delete_data"]?.jsonPrimitive?.booleanOrNull ?: false
        val name = runtime.metainfo.name
        // Read before the remove: `remove` closes the files, and a closed `FileSet` is not
        // somewhere to ask what it was writing.
        val paths = runtime.paths
        set.remove(runtime, forgetProgress = deleteData)
        keeper.removed(runtime.metainfo.infoHash.hex())
        if (!deleteData) return Outcome("Removed $name from the list; its files are still on the disk.")
        // The files and the folders they leave empty, as the window does it (B-191): files alone
        // left a multi-file torrent's empty folder in the save directory.
        val kept =
            DownloadedFiles.delete(paths, runtime.directory).map { (path, failed) ->
                "$path${failed.why()?.let { " ($it)" }.orEmpty()}"
            }
        return if (kept.isEmpty()) {
            Outcome("Removed $name and deleted its ${paths.size} file(s).")
        } else {
            Outcome("Removed $name; ${kept.size} file(s) could not be deleted: ${kept.joinToString()}", isError = true)
        }
    }

    private suspend fun setFilePriority(arguments: JsonObject): Outcome {
        val runtime = runtimeFor(arguments)
        val file =
            arguments["file"]?.jsonPrimitive?.intOrNull
                ?: throw Refusal("set_file_priority needs `file`, the file's index as torrent_status lists it")
        val files = runtime.metainfo.files
        if (file !in
            files.indices
        ) {
            throw Refusal(
                "${runtime.metainfo.name} has ${files.size} file(s), indexed 0..${files.size - 1}; there is no file $file",
            )
        }
        val word =
            arguments.string("priority") ?: throw Refusal("set_file_priority needs `priority`: skip, normal or high")
        val priority =
            FilePriority.entries.firstOrNull { it.name.equals(word, ignoreCase = true) }
                ?: throw Refusal("priority must be skip, normal or high, not '$word'")
        runtime.prioritise(file, priority)
        // The sets are what the engine last reported with this change applied, the way the window
        // derives them, so a host that writes them down does not wait for the next state.
        val tiers = runtime.state.value.files
        val tierOf = { at: Int -> if (at == file) priority else tiers.getOrNull(at)?.priority ?: FilePriority.NORMAL }
        keeper.priorities(
            runtime.metainfo.infoHash.hex(),
            unwanted = files.indices.filter { tierOf(it) == FilePriority.SKIP }.toSet(),
            high = files.indices.filter { tierOf(it) == FilePriority.HIGH }.toSet(),
        )
        val name = files[file].path.joinToString("/")
        return if (runtime.settled { it.files.getOrNull(file)?.priority == priority }) {
            Outcome("$name is now ${priority.name.lowercase()}.")
        } else {
            Outcome("Asked for $name to be ${priority.name.lowercase()}; the session has not confirmed it yet.")
        }
    }

    /**
     * The order on a running torrent, both ways
     * ([B-133](../../../../../../../../docs/backlog/B-133-sequential-over-mcp-and-the-wire.md)).
     *
     * The same call the Files tab's "Ask in order" makes (B-89): what is already asked for is left
     * alone and what begins next follows the new order.
     */
    private suspend fun setSequential(arguments: JsonObject): Outcome {
        val runtime = runtimeFor(arguments)
        val on =
            arguments["on"]?.jsonPrimitive?.booleanOrNull
                ?: throw Refusal("set_sequential needs `on`: true for in order, false for rarest first")
        runtime.sequential(on)
        keeper.sequential(runtime.metainfo.infoHash.hex(), on)
        return if (runtime.settled { it.sequential == on }) {
            Outcome("${runtime.metainfo.name} is now ${orderWords(on)}.")
        } else {
            Outcome("Asked ${runtime.metainfo.name} to be ${orderWords(on)}; the session has not confirmed it yet.")
        }
    }

    /**
     * The torrent's files and its resume record to another directory, keeping its progress
     * ([B-134](../../../../../../../../docs/backlog/B-134-move-a-torrent-s-data.md)).
     *
     * A refusal — the target already holds its files, not enough room, it is already there —
     * leaves everything as it was and says so. A failure part-way puts back what was moved and the
     * torrent goes on from where it was, and that is an error too, with the reason.
     */
    private suspend fun moveTorrent(arguments: JsonObject): Outcome {
        val runtime = runtimeFor(arguments)
        val to =
            arguments.string("directory")?.let {
                try {
                    Path.of(it)
                } catch (notAPath: java.nio.file.InvalidPathException) {
                    throw Refusal("$it is not a path: ${notAPath.message}")
                }
            } ?: throw Refusal("move_torrent needs `directory`, where the files should go")
        val name = runtime.metainfo.name
        val moved =
            try {
                set.move(runtime, to)
            } catch (refused: IllegalArgumentException) {
                throw Refusal(refused.message.orEmpty())
            } catch (unreadable: IOException) {
                throw Refusal("cannot move $name to $to: ${unreadable.message}")
            }
        moved.runtime.restore()
        moved.runtime.start(scope, paused = moved.paused)
        moved.failure?.let { return Outcome("$name was not moved: $it", isError = true) }
        keeper.moved(runtime.metainfo.infoHash.hex(), moved.runtime.directory)
        return Outcome(
            "Moved $name to ${moved.runtime.directory}; ${stateWord(
                moved.paused,
                moved.runtime.state.value.isComplete,
                null,
            )}.",
        )
    }

    /**
     * What decides how many peers this client can reach, which is what to look at before blaming a
     * swarm for being slow ([B-140](../../../../../../../../docs/backlog/B-140-the-snapshot-reports-the-network.md)).
     */
    private fun networkStatus(): Outcome =
        Outcome(
            buildString {
                appendLine("listen port: ${set.listenPort}")
                appendLine("port mapping: ${set.portMapping}")
                appendLine(
                    "DHT: " + (set.dhtForLookups?.let { "${it.table.size} node(s) in the routing table" } ?: "off"),
                )
                set.dhtPortMapping?.let { appendLine("DHT udp port ${set.dhtPort}: $it") }
                appendLine(limitLines())
                // What a download stood still against before B-174, so it is in sight before blaming
                // a swarm: the blocks every started piece may hold, across the client.
                val blocks = set.blockStatus
                appendLine(
                    "block memory: ${mib(blocks.onLoan)} of ${mib(blocks.buffers)} on loan, " +
                        "${mib(blocks.reserved)} of ${mib(blocks.reservable)} reserved by started pieces",
                )
                val torrents = set.torrents.map { it.state.value }
                val running = torrents.filter { !it.paused && !it.queued }
                append(
                    "torrents: ${torrents.size}, ${running.size} running, " +
                        "${running.sumOf {
                            it.connectedPeers
                        }} peer(s) connected of ${running.sumOf { it.knownPeers }} known",
                )
            },
        )

    /**
     * The client's own limits, changed while it runs (B-151). A field left out stays as it was, so
     * an agent can raise one limit without restating the others.
     */
    private fun setLimits(arguments: JsonObject): Outcome {
        val now = set.limits.value
        val download = arguments.string("download")?.let(::rate) ?: now.downloadBytesPerSecond
        val upload = arguments.string("upload")?.let(::rate) ?: now.uploadBytesPerSecond
        val maxActive = arguments["max_active_downloads"]?.jsonPrimitive?.intOrNull ?: now.maxActiveDownloads
        val maxConnections = arguments["max_connections"]?.jsonPrimitive?.intOrNull ?: now.maxConnections
        val maxDials = arguments["max_dials"]?.jsonPrimitive?.intOrNull ?: now.maxDialsInFlight
        if (maxActive < 0 || maxConnections < 0 || maxDials < 0) {
            throw Refusal(
                "a count is 0 for no limit, or more; max_active_downloads, max_connections and max_dials are never below 0",
            )
        }
        set.limit(SetLimits(download, upload, maxActive, maxConnections, maxDials))
        return Outcome("Limits for the whole client, in effect now:\n${limitLines()}")
    }

    private fun rate(text: String): Long =
        try {
            Rates.parse(text)
        } catch (nonsense: IllegalArgumentException) {
            throw Refusal(nonsense.message ?: "\"$text\" is not a rate")
        }

    private fun limitLines(): String {
        val limits = set.limits.value
        val queue = set.queueStatus
        val turns = if (queue.maxActive == 0) "no limit" else "${queue.maxActive}"
        val held = set.connectionStatus
        return "download limit: ${Rates.describe(limits.downloadBytesPerSecond)}, for the whole client\n" +
            "upload limit: ${Rates.describe(limits.uploadBytesPerSecond)}, for the whole client\n" +
            "downloads at once: $turns (${queue.active} running, ${queue.queued} queued)\n" +
            "connections: ${held.connections} of ${cap(held.maxConnections)}, " +
            "dialling ${held.dialling} of ${cap(held.maxDialsInFlight)}"
    }

    private fun cap(count: Int): String = if (count == 0) "no cap" else "$count"

    /** Blocks as MiB, which is what a person compares with the memory the client was given. */
    private fun mib(blocks: Int): String = "${blocks.toLong() * PeerWire.BLOCK_SIZE / (1024 * 1024)} MiB"

    private fun runtimeFor(arguments: JsonObject): TorrentRuntime {
        val hash =
            arguments.string("info_hash")
                ?: throw Refusal(
                    "this tool needs `info_hash`, the forty hex characters add_torrent and list_torrents show",
                )
        return set.torrents.firstOrNull {
            it.metainfo.infoHash
                .hex()
                .equals(hash, ignoreCase = true)
        }
            ?: throw Refusal("no torrent here with info hash $hash; list_torrents says what there is")
    }

    // ---- framing ------------------------------------------------------------------------------

    private fun send(frame: JsonObject) {
        synchronized(writing) { write(frame.toString()) }
    }

    private fun result(
        id: JsonElement,
        result: JsonObject,
    ): JsonObject =
        buildJsonObject {
            put("jsonrpc", "2.0")
            put("id", id)
            put("result", result)
        }

    private fun error(
        id: JsonElement,
        code: Int,
        message: String,
    ): JsonObject =
        buildJsonObject {
            put("jsonrpc", "2.0")
            put("id", id)
            putJsonObject("error") {
                put("code", code)
                put("message", message)
            }
        }

    private fun JsonObject.string(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull?.takeIf {
            it.isNotBlank()
        }

    internal companion object {
        const val SNAPSHOT_URI: String = "kachok://snapshot"
        const val VERSION: String = "0.1.0"

        /** Oldest first. The last is the newest this speaks and the one offered to a client that asks for something else. */
        val PROTOCOL_VERSIONS: List<String> = listOf("2024-11-05", "2025-03-26", "2025-06-18")

        private const val MAGNET_SCHEME = "magnet:"
        private const val PERCENT = 100
        private const val DEFAULT_WAIT_SECONDS = 600L
        private const val SETTLE_SECONDS = 2L
        private const val MAX_WAIT_SECONDS = 3_600L

        private const val PARSE_ERROR = -32_700
        private const val INVALID_REQUEST = -32_600
        private const val METHOD_NOT_FOUND = -32_601
        private const val INVALID_PARAMS = -32_602
        private const val RESOURCE_NOT_FOUND = -32_002

        private fun stateWord(
            paused: Boolean,
            complete: Boolean,
            sessionError: String?,
            queued: Boolean = false,
        ): String =
            when {
                sessionError != null -> "error"
                queued -> "queued"
                paused -> "paused"
                complete -> "seeding"
                else -> "downloading"
            }

        private fun orderWords(sequential: Boolean): String =
            if (sequential) "in order (both ends of each file first)" else "rarest first"

        /**
         * What sequential gives, said where an agent reads it. It follows the order of the files
         * *inside the torrent*, which is often by size or by name and not the order a person means
         * by "episode 1, then 2" — and an agent that promised the second would be wrong.
         */
        private const val ORDER =
            "In order means pieces are asked for from the start of the torrent to its end, with both " +
                "ends of every file first so a player can open a file while it downloads. It follows the " +
                "order of the files inside the torrent, as torrent_status lists them, which is not always " +
                "episode order; to get one file before another, use set_file_priority."

        private const val KIB = 1024.0

        fun human(bytes: Long): String {
            var value = bytes.toDouble()
            val units = listOf("B", "KiB", "MiB", "GiB", "TiB")
            var unit = 0
            while (value >= KIB && unit < units.lastIndex) {
                value /= KIB
                unit++
            }
            return if (unit == 0) "$bytes B" else String.format(java.util.Locale.ROOT, "%.1f %s", value, units[unit])
        }

        private fun schema(
            required: List<String>,
            build: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit,
        ): JsonObject =
            buildJsonObject {
                put("type", "object")
                putJsonObject("properties", build)
                putJsonArray("required") { required.forEach { add(JsonPrimitive(it)) } }
            }

        private fun kotlinx.serialization.json.JsonObjectBuilder.property(
            name: String,
            type: String,
            about: String,
            items: String? = null,
            enum: List<String>? = null,
        ) {
            putJsonObject(name) {
                put("type", type)
                put("description", about)
                items?.let { putJsonObject("items") { put("type", it) } }
                enum?.let { putJsonArray("enum") { it.forEach { word -> add(JsonPrimitive(word)) } } }
            }
        }

        private const val HASH =
            "The torrent's info hash: forty hex characters, as add_torrent and list_torrents show it."

        private val TOOLS: List<Tool> =
            listOf(
                Tool(
                    "add_torrent",
                    "Add a torrent from a .torrent file on this machine or from a magnet link, and start " +
                        "downloading it. " +
                        "Answers with the info hash every other tool needs. A magnet is fetched from the swarm first, which can take a while.",
                    schema(listOf("source")) {
                        property("source", "string", "A path to a .torrent file, or a magnet: link.")
                        property("directory", "string", "Where to save it. Defaults to the server's directory.")
                        property("high", "array", "Indices of files to fetch before the others.", items = "integer")
                        property(
                            "sequential",
                            "boolean",
                            "Download in order rather than rarest first. Default false. $ORDER",
                        )
                    },
                ) { addTorrent(it) },
                Tool(
                    "network_status",
                    "How reachable this client is: the listen port, whether the router forwards it and why not, how " +
                        "many DHT nodes it knows, the client's speed limits and download queue, and how many peers " +
                        "its running torrents are connected to.",
                    schema(emptyList()) {},
                ) { networkStatus() },
                Tool(
                    "set_limits",
                    "Limit the whole client, across every torrent: how fast it downloads, how fast it uploads, " +
                        "how many peer connections and connection attempts it holds, " +
                        "and how many torrents download at once — the rest wait as queued and start, in the order " +
                        "they were added, as turns free up; seeding never waits. Takes effect at once and is kept " +
                        "between runs. Leave a field out to keep it as it is.",
                    schema(emptyList()) {
                        property(
                            "download",
                            "string",
                            "A rate such as \"10 Mbit/s\", \"1.5 MB/s\" or \"800 KiB/s\", or \"off\" for no limit. " +
                                "Lowercase b is bits, uppercase B is bytes.",
                        )
                        property("upload", "string", "The same, for what this client serves.")
                        property(
                            "max_active_downloads",
                            "integer",
                            "How many torrents download at once; 0 for no limit.",
                        )
                        property(
                            "max_connections",
                            "integer",
                            "Peer connections across every torrent, shared out equally among those transferring; " +
                                "lowering it closes the least useful at once. 0 for no cap.",
                        )
                        property(
                            "max_dials",
                            "integer",
                            "Connection attempts in flight at once, across every torrent — each one is an entry " +
                                "in the router's table until it answers or times out. 0 for no cap.",
                        )
                    },
                ) { setLimits(it) },
                Tool(
                    "list_torrents",
                    "Every torrent this client holds: hash, name, state, percentage, rates, peers. One line each.",
                    schema(emptyList()) {},
                ) { listTorrents() },
                Tool(
                    "torrent_status",
                    "One torrent in detail: progress, rates, peers, tracker and peer errors, and every file with its priority.",
                    schema(listOf("info_hash")) { property("info_hash", "string", HASH) },
                ) { torrentStatus(it) },
                Tool(
                    "wait_for_completion",
                    "Block until the torrent has finished downloading, has failed, or the timeout passes. " +
                        "Answers with what happened; if it is still going, call again to keep waiting.",
                    schema(listOf("info_hash")) {
                        property("info_hash", "string", HASH)
                        property(
                            "timeout_seconds",
                            "integer",
                            "How long to wait before answering anyway. Default 600, at most 3600.",
                        )
                    },
                ) { waitForCompletion(it) },
                Tool(
                    "pause_torrent",
                    "Stop transferring and tell the tracker so; the torrent keeps its place and its progress.",
                    schema(listOf("info_hash")) { property("info_hash", "string", HASH) },
                ) { pause(it) },
                Tool(
                    "resume_torrent",
                    "Start a paused torrent again.",
                    schema(listOf("info_hash")) { property("info_hash", "string", HASH) },
                ) { resume(it) },
                Tool(
                    "remove_torrent",
                    "Take a torrent off the list. With delete_data, also delete the files it wrote.",
                    schema(listOf("info_hash")) {
                        property("info_hash", "string", HASH)
                        property("delete_data", "boolean", "Delete the downloaded files too. Default false.")
                    },
                ) { remove(it) },
                Tool(
                    "set_file_priority",
                    "Move one file of a torrent to another tier: skip (do not fetch), normal, or high " +
                        "(fetch before the others). " +
                        "Works on a running torrent.",
                    schema(listOf("info_hash", "file", "priority")) {
                        property("info_hash", "string", HASH)
                        property("file", "integer", "The file's index, as torrent_status lists it.")
                        property("priority", "string", "skip, normal or high.", enum = listOf("skip", "normal", "high"))
                    },
                ) { setFilePriority(it) },
                Tool(
                    "set_sequential",
                    "Switch a running torrent between downloading in order and rarest first. $ORDER",
                    schema(listOf("info_hash", "on")) {
                        property("info_hash", "string", HASH)
                        property("on", "boolean", "true for in order, false for rarest first.")
                    },
                ) { setSequential(it) },
                Tool(
                    "move_torrent",
                    "Move a torrent's downloaded files to another directory and go on from there, keeping " +
                        "its progress, file priorities and order. Refused, with nothing touched, when the " +
                        "directory already holds its files or has too little room.",
                    schema(listOf("info_hash", "directory")) {
                        property("info_hash", "string", HASH)
                        property("directory", "string", "Where the files should go, on this machine.")
                    },
                ) { moveTorrent(it) },
            )
    }
}

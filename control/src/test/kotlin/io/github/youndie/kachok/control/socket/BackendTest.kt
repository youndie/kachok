package io.github.youndie.kachok.control.socket

import io.github.youndie.kachok.control.Fetches
import io.github.youndie.kachok.control.mcp.McpKeeper
import io.github.youndie.kachok.control.store.StoredTorrent
import io.github.youndie.kachok.control.store.StoredTorrentsKeeper
import io.github.youndie.kachok.control.store.loadStoredTorrents
import io.github.youndie.kachok.engine.hex
import io.github.youndie.kachok.engine.io.EngineDispatchers
import io.github.youndie.kachok.engine.metainfo.Metainfo
import io.github.youndie.kachok.engine.runtime.RuntimeOptions
import io.github.youndie.kachok.engine.runtime.TorrentRuntime
import io.github.youndie.kachok.engine.runtime.TorrentSet
import io.github.youndie.kachok.swarm.LocalSwarm
import io.github.youndie.kachok.wire.Reply
import io.github.youndie.kachok.wire.Request
import io.github.youndie.kachok.wire.Snapshot
import io.github.youndie.kachok.wire.TorrentState
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.WebSocket
import java.nio.file.Files
import java.nio.file.Path
import java.util.Base64
import java.util.concurrent.CompletionStage
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.io.path.deleteRecursively
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds

/**
 * A real download, driven from outside the process
 * ([B-40](../../../../../../../../docs/backlog/B-40-wasmjs-ui-is-a-client-of-the-headless-engine.md)).
 *
 * The claim this item rests on is that the engine's `StateFlow` plus command channel can be put
 * behind a socket without redesign, and the only way to find out is to do it against the same swarm
 * the other two surfaces are tested on: a tracker and a seeding peer on loopback, a real file on a
 * real disk, and a client that shares nothing with the backend except JSON.
 *
 * The client is the JDK's own `java.net.http.WebSocket` — an implementation nobody here wrote.
 */
class BackendTest {
    private val root: Path = Files.createTempDirectory("kachok-backend")
    private var swarm: LocalSwarm? = null
    private val json = Json { ignoreUnknownKeys = true }
    private val http = HttpClient.newHttpClient()

    @AfterTest
    @OptIn(kotlin.io.path.ExperimentalPathApi::class)
    fun cleanUp() {
        swarm?.close()
        root.deleteRecursively()
    }

    private class Listening : WebSocket.Listener {
        val replies = LinkedBlockingQueue<String>()
        private val partial = StringBuilder()

        override fun onText(
            socket: WebSocket,
            data: CharSequence,
            last: Boolean,
        ): CompletionStage<*>? {
            partial.append(data)
            if (last) {
                replies += partial.toString()
                partial.clear()
            }
            socket.request(1)
            return null
        }
    }

    /** Waits for a snapshot that answers [until], so a test never asserts on the first tick it sees. */
    private fun Listening.awaitSnapshot(
        seconds: Long = 30,
        until: (Snapshot) -> Boolean,
    ): Snapshot {
        val deadline = System.nanoTime() + seconds * 1_000_000_000
        while (System.nanoTime() < deadline) {
            val text = replies.poll(seconds, TimeUnit.SECONDS) ?: break
            val reply = json.decodeFromString<Reply>(text)
            if (reply is Reply.State && until(reply.snapshot)) return reply.snapshot
        }
        throw AssertionError("no snapshot answered the question within ${seconds}s")
    }

    private fun Listening.awaitRefusal(): Reply.Refused {
        val deadline = System.nanoTime() + 10_000_000_000
        while (System.nanoTime() < deadline) {
            val text = replies.poll(10, TimeUnit.SECONDS) ?: break
            val reply = json.decodeFromString<Reply>(text)
            if (reply is Reply.Refused) return reply
        }
        throw AssertionError("nothing was refused")
    }

    /** The next of what is not a snapshot. */
    private fun Listening.awaitAnswer(): Reply {
        val deadline = System.nanoTime() + 10_000_000_000
        while (System.nanoTime() < deadline) {
            val reply = json.decodeFromString<Reply>(replies.poll(10, TimeUnit.SECONDS) ?: break)
            if (reply !is Reply.State) return reply
        }
        throw AssertionError("nothing was answered")
    }

    private fun <T> serving(
        blockMillis: Long = 20,
        keeper: McpKeeper = McpKeeper.NOTHING,
        files: List<Pair<String, Int>>? = null,
        serveMetadata: Boolean = false,
        body: (LocalSwarm, WebSocketServer, Listening, WebSocket) -> T,
    ): T =
        runBlocking {
            val local =
                LocalSwarm
                    .start(delayPerBlockMillis = blockMillis, files = files, serveMetadata = serveMetadata)
                    .also { swarm = it }
            val dispatchers = EngineDispatchers()
            val job = SupervisorJob()
            // Nobody waits for what carries a request out, so what broke in it is looked at in the end.
            val broken = LinkedBlockingQueue<Throwable>()
            val scope =
                CoroutineScope(
                    coroutineContext + dispatchers.io + job + CoroutineExceptionHandler { _, why -> broken += why },
                )
            val set = TorrentSet(dispatchers, scope)
            // A fifth of a second rather than a second: this is a test, and the tick is the only
            // thing between an assertion and waiting for it.
            val backend =
                Backend(
                    set,
                    scope,
                    Fetches.of(set, scope, dispatchers),
                    { root },
                    tick = 200.milliseconds,
                    keeper = keeper,
                )
            val server = WebSocketServer(onConnection = backend::connected)
            try {
                server.start()
                backend.start()
                val listening = Listening()
                val socket =
                    http
                        .newWebSocketBuilder()
                        .buildAsync(URI.create("ws://127.0.0.1:${server.port}"), listening)
                        .get(10, TimeUnit.SECONDS)
                body(local, server, listening, socket).also { assertEquals(emptyList(), broken.toList()) }
            } finally {
                server.close()
                set.close()
                job.cancelAndJoin()
                dispatchers.close()
            }
        }

    private fun WebSocket.send(request: Request) {
        sendText(json.encodeToString<Request>(request), true).get(10, TimeUnit.SECONDS)
    }

    @Test
    fun aTorrentSentOverTheSocketDownloadsAndItsProgressComesBack(): Unit =
        serving { local, _, listening, socket ->
            socket.send(Request.AddTorrent(Base64.getEncoder().encodeToString(local.torrent)))

            val started = listening.awaitSnapshot { it.torrents.isNotEmpty() }
            assertEquals("payload.bin", started.torrents.single().name)
            assertEquals(local.content.size.toLong(), started.torrents.single().totalLength)

            val finished = listening.awaitSnapshot { it.torrents.singleOrNull()?.isComplete == true }
            assertEquals(0L, finished.torrents.single().left)
            assertTrue(local.served > 0, "the bytes came off the wire, not off the disk")
            assertContentEqualsOnDisk(local)
        }

    private fun assertContentEqualsOnDisk(local: LocalSwarm) {
        val written = Files.readAllBytes(root.resolve("payload.bin"))
        assertTrue(written.contentEquals(local.content), "the file on the disk is not the torrent's")
    }

    /** The first thing a client gets, so a fresh window is not blank for a tick. */
    @Test
    fun aClientIsSentTheStateBeforeItAsksForAnything(): Unit =
        serving { _, server, listening, _ ->
            val first = listening.awaitSnapshot { true }
            assertTrue(first.listenPort > 0, "the snapshot did not say which port the peers use")
            assertEquals(null, first.dhtNodes, "a DHT that was never asked for counted nodes")
            assertNotNull(server.port)
        }

    /** A command from a client reaches the engine, which is the other half of the wire. */
    @Test
    fun pauseAndResumeSentOverTheSocketReachTheSession(): Unit =
        serving { local, _, listening, socket ->
            socket.send(Request.AddTorrent(Base64.getEncoder().encodeToString(local.torrent)))
            val hash =
                listening
                    .awaitSnapshot { it.torrents.isNotEmpty() }
                    .torrents
                    .single()
                    .infoHash

            socket.send(Request.Pause(hash))
            assertTrue(
                listening
                    .awaitSnapshot { it.torrents.single().paused }
                    .torrents
                    .single()
                    .paused,
            )

            socket.send(Request.Resume(hash))
            assertTrue(
                !listening
                    .awaitSnapshot { !it.torrents.single().paused }
                    .torrents
                    .single()
                    .paused,
            )
        }

    /** The order is switched over the socket both ways, and the snapshot says which it is (B-133). */
    @Test
    fun sequentialSentOverTheSocketReachesTheSessionBothWays(): Unit =
        serving { local, _, listening, socket ->
            socket.send(Request.AddTorrent(Base64.getEncoder().encodeToString(local.torrent)))
            val hash =
                listening
                    .awaitSnapshot { it.torrents.isNotEmpty() }
                    .torrents
                    .single()
                    .infoHash
            assertFalse(
                listening
                    .awaitSnapshot { true }
                    .torrents
                    .single()
                    .sequential,
                "a torrent starts rarest first",
            )

            socket.send(Request.Sequential(hash, on = true))
            assertTrue(
                listening
                    .awaitSnapshot { it.torrents.single().sequential }
                    .torrents
                    .single()
                    .sequential,
            )

            socket.send(Request.Sequential(hash, on = false))
            assertFalse(
                listening
                    .awaitSnapshot { !it.torrents.single().sequential }
                    .torrents
                    .single()
                    .sequential,
            )
        }

    /** A move over the socket takes the files, and the torrent goes on complete from there (B-134). */
    @Test
    fun aMoveSentOverTheSocketTakesTheFilesAndKeepsTheProgress(): Unit =
        serving { local, _, listening, socket ->
            socket.send(Request.AddTorrent(Base64.getEncoder().encodeToString(local.torrent)))
            val hash =
                listening
                    .awaitSnapshot { it.torrents.singleOrNull()?.isComplete == true }
                    .torrents
                    .single()
                    .infoHash
            val elsewhere = root.resolve("elsewhere")

            socket.send(Request.Move(hash, elsewhere.toString()))

            val deadline = System.nanoTime() + 30_000_000_000
            while (!Files.exists(elsewhere.resolve("payload.bin")) && System.nanoTime() < deadline) Thread.sleep(50)
            assertTrue(Files.readAllBytes(elsewhere.resolve("payload.bin")).contentEquals(local.content))
            assertTrue(
                listening
                    .awaitSnapshot { it.torrents.single().isComplete }
                    .torrents
                    .single()
                    .isComplete,
            )
        }

    @Test
    fun removingATorrentOverTheSocketTakesItOutOfTheList(): Unit =
        serving { local, _, listening, socket ->
            socket.send(Request.AddTorrent(Base64.getEncoder().encodeToString(local.torrent)))
            val hash =
                listening
                    .awaitSnapshot { it.torrents.isNotEmpty() }
                    .torrents
                    .single()
                    .infoHash

            socket.send(Request.Remove(hash))
            assertTrue(listening.awaitSnapshot { it.torrents.isEmpty() }.torrents.isEmpty())
        }

    // ---- what the backend will not do, and says so

    /**
     * A request that fails is answered, because a client told nothing draws a button that did nothing.
     */
    @Test
    fun aCommandForATorrentThatIsNotHereIsRefusedInWords(): Unit =
        serving { _, _, listening, socket ->
            socket.send(Request.Pause("0".repeat(40)))
            assertContains(listening.awaitRefusal().why, "no torrent here")
        }

    @Test
    fun aTorrentThatIsNotATorrentIsRefusedInWords(): Unit =
        serving { _, _, listening, socket ->
            socket.send(Request.AddTorrent(Base64.getEncoder().encodeToString("not a torrent".encodeToByteArray())))
            assertContains(listening.awaitRefusal().why, "not a usable torrent")
        }

    @Test
    fun somethingThatIsNotBase64IsRefusedInWords() =
        serving { _, _, listening, socket ->
            socket.send(Request.AddTorrent("this is not base64!!"))
            assertContains(listening.awaitRefusal().why, "base64")
        }

    /** Malformed JSON from a client must not take the backend down with it. */
    @Test
    fun nonsenseOnTheSocketIsRefusedAndTheBackendKeepsRunning(): Unit =
        serving { local, _, listening, socket ->
            socket.sendText("{not json", true).get(10, TimeUnit.SECONDS)
            assertContains(listening.awaitRefusal().why, "not a request")

            socket.send(Request.AddTorrent(Base64.getEncoder().encodeToString(local.torrent)))
            assertEquals(1, listening.awaitSnapshot { it.torrents.isNotEmpty() }.torrents.size)
        }

    /** The loopback socket has nobody to ask who they are, and a phone that finds it is told so. */
    @Test
    fun pairAndHelloAreRefusedInWordsOnTheLoopbackSocket(): Unit =
        serving { _, _, listening, socket ->
            socket.send(Request.Pair("K7Q2M4XD", "Pixel", version = 1))
            val pair = listening.awaitRefusal()
            assertEquals("pair", pair.request)
            assertContains(pair.why, "pairs with nobody")

            socket.send(Request.Hello("d-1", "secret", version = 1))
            val hello = listening.awaitRefusal()
            assertEquals("hello", hello.request)
            assertContains(hello.why, "pairs with nobody")
        }

    /** The set refuses a torrent it already has, and the reason reaches the client rather than a log. */
    @Test
    fun addingTheSameTorrentTwiceIsRefusedInWords(): Unit =
        serving { local, _, listening, socket ->
            val base64 = Base64.getEncoder().encodeToString(local.torrent)
            socket.send(Request.AddTorrent(base64))
            listening.awaitSnapshot { it.torrents.isNotEmpty() }
            socket.send(Request.AddTorrent(base64))
            assertContains(listening.awaitRefusal().why, "already has")
        }

    // ---- what a client changed is there after a restart (B-215)

    private val store: Path get() = root.resolve("list")

    private fun remembered(): StoredTorrent? = loadStoredTorrents(store).singleOrNull()

    private fun await(
        what: String,
        until: () -> Boolean,
    ) {
        val deadline = System.nanoTime() + 10_000_000_000
        while (!until()) {
            assertTrue(System.nanoTime() < deadline, "not within ten seconds: $what")
            Thread.sleep(20)
        }
    }

    private fun add(
        local: LocalSwarm,
        listening: Listening,
        socket: WebSocket,
        until: (TorrentState) -> Boolean = { true },
    ): String {
        socket.send(Request.AddTorrent(Base64.getEncoder().encodeToString(local.torrent)))
        return listening
            .awaitSnapshot { it.torrents.singleOrNull()?.let(until) == true }
            .torrents
            .single()
            .infoHash
    }

    /** The list as the next start of the client opens it, in an engine of its own. */
    private fun <T> afterARestart(body: (List<TorrentRuntime>) -> T): T =
        runBlocking {
            val dispatchers = EngineDispatchers()
            val job = SupervisorJob()
            val scope = CoroutineScope(coroutineContext + dispatchers.io + job)
            val set = TorrentSet(dispatchers, scope)
            try {
                loadStoredTorrents(store).forEach { entry ->
                    val options = RuntimeOptions(directory = Path.of(entry.directory), sequential = entry.sequential)
                    val runtime = set.add(assertNotNull(entry.metainfo), options)
                    runtime.restore()
                    runtime.start(scope, paused = entry.paused)
                }
                body(set.torrents)
            } finally {
                set.close()
                job.cancelAndJoin()
                dispatchers.close()
            }
        }

    @Test
    fun whatAClientAddedPausedAndOrderedIsSoAfterARestart() {
        serving(keeper = StoredTorrentsKeeper(store)) { local, _, listening, socket ->
            val hash = add(local, listening, socket)
            await("the torrent is in the list") { remembered() != null }
            assertEquals(root.toString(), remembered()?.directory)
            assertEquals(false, remembered()?.paused)
            assertEquals(false, remembered()?.sequential)

            socket.send(Request.Pause(hash))
            await("the pause is in the list") { remembered()?.paused == true }
            socket.send(Request.Sequential(hash, on = true))
            await("the order is in the list") { remembered()?.sequential == true }
        }
        afterARestart { torrents ->
            val state = torrents.single().state
            await("paused, and in order") { state.value.paused && state.value.sequential }
        }
        serving(keeper = StoredTorrentsKeeper(store)) { local, _, listening, socket ->
            val hash = add(local, listening, socket)
            socket.send(Request.Pause(hash))
            await("paused") { remembered()?.paused == true }
            socket.send(Request.Resume(hash))
            await("resumed") { remembered()?.paused == false }
        }
    }

    /** A person who presses twice means the second. Each change of places ended half of them the other way. */
    @Test
    fun whatIsAskedAboutOneTorrentIsDoneInTheOrderItWasAsked(): Unit =
        serving(keeper = StoredTorrentsKeeper(store)) { local, _, listening, socket ->
            val hash = add(local, listening, socket)
            await("the torrent is in the list") { remembered() != null }
            for (round in 1..20) {
                val order = round % 2 == 1
                socket.send(Request.Pause(hash))
                socket.send(Request.Resume(hash))
                socket.send(Request.Sequential(hash, on = !order))
                socket.send(Request.Sequential(hash, on = order))
                await("the last of round $round") { remembered()?.sequential == order }
                assertEquals(false, remembered()?.paused, "round $round")
            }
            listening.awaitSnapshot { it.torrents.single().run { !paused && !sequential } }
        }

    @Test
    fun theLimitsAreTheOnesAskedForLast(): Unit =
        serving { _, _, listening, socket ->
            for (round in 1..20) {
                for (limit in 1..10) socket.send(Request.SetLimits(downloadBytesPerSecond = round * 100L + limit))
                Thread.sleep(50)
                socket.send(Request.SetLimits(uploadBytesPerSecond = round.toLong()))
                val limits = listening.awaitSnapshot { it.uploadLimitBytesPerSecond == round.toLong() }
                assertEquals(round * 100L + 10, limits.downloadLimitBytesPerSecond, "round $round")
            }
        }

    @Test
    fun whatAClientMovedIsWhereItIsAfterARestart() {
        val elsewhere = root.resolve("elsewhere")
        serving(keeper = StoredTorrentsKeeper(store)) { local, _, listening, socket ->
            val hash = add(local, listening, socket) { it.isComplete }
            socket.send(Request.Move(hash, elsewhere.toString()))
            await("the new directory is in the list") { remembered()?.directory == elsewhere.toString() }

            // Where it is already: a refusal, and the list stays right.
            socket.send(Request.Move(hash, elsewhere.toString()))
            assertEquals("move", listening.awaitRefusal().request)
            assertEquals(elsewhere.toString(), remembered()?.directory)
        }
        afterARestart { torrents ->
            assertEquals(elsewhere, torrents.single().directory)
            await("its data is there") {
                torrents
                    .single()
                    .state.value.isComplete
            }
        }
    }

    @Test
    fun aMoveThatFailedIsRefusedInWordsAndNotWrittenDown(): Unit =
        serving(keeper = StoredTorrentsKeeper(store), files = twoFiles) { local, _, listening, socket ->
            val hash = add(local, listening, socket) { it.isComplete }
            // A file where the torrent's folder has to be made, which nothing sees before it is made.
            val elsewhere = Files.createDirectories(root.resolve("elsewhere"))
            Files.writeString(elsewhere.resolve("bundle"), "")

            socket.send(Request.Move(hash, elsewhere.toString()))

            val refused = listening.awaitRefusal()
            assertEquals("move", refused.request)
            assertTrue(refused.why.isNotBlank())
            assertEquals(root.toString(), remembered()?.directory)
            assertTrue(Files.exists(root.resolve("bundle/one.bin")), "the file is where it was")
        }

    @Test
    fun whatAClientRemovedIsNotThereAfterARestart(): Unit =
        serving(keeper = StoredTorrentsKeeper(store)) { local, _, listening, socket ->
            listOf<(String) -> Request>(Request::Remove, Request::RemoveWithData).forEach { remove ->
                val hash = add(local, listening, socket)
                await("the torrent is in the list") { remembered() != null }
                socket.send(remove(hash))
                await("the torrent is off the list") { loadStoredTorrents(store).isEmpty() }
                listening.awaitSnapshot { it.torrents.isEmpty() }
            }
            assertEquals(emptyList(), afterARestart { it.toList() })
        }

    private val twoFiles = LocalSwarm.content().size.let { listOf("one.bin" to it / 2, "two.bin" to it - it / 2) }

    @Test
    fun removeWithDataTakesTheTorrentsOwnFolderAndNotTheOneItWasSavedInto(): Unit =
        serving(files = twoFiles) { local, _, listening, socket ->
            val hash = add(local, listening, socket) { it.isComplete }
            assertTrue(Files.exists(root.resolve("bundle/one.bin")))
            socket.send(Request.RemoveWithData(hash))
            await("the folder is gone") { !Files.exists(root.resolve("bundle")) }
            assertTrue(Files.exists(root))
        }

    @Test
    fun removeWithDataLeavesAFolderWithSomebodyElsesFile(): Unit =
        serving(files = twoFiles) { local, _, listening, socket ->
            val hash = add(local, listening, socket) { it.isComplete }
            val foreign = Files.writeString(root.resolve("bundle/notes.txt"), "mine")
            socket.send(Request.RemoveWithData(hash))
            await("both files are gone") {
                !Files.exists(root.resolve("bundle/one.bin")) && !Files.exists(root.resolve("bundle/two.bin"))
            }
            assertEquals("mine", Files.readString(foreign))
        }

    /** The row goes whatever the disk says; what stayed behind is named, so somebody can go and look. */
    @Test
    fun aFileThatCannotBeDeletedIsNamedAndTheTorrentIsOffTheList(): Unit =
        serving(keeper = StoredTorrentsKeeper(store), files = twoFiles) { local, _, listening, socket ->
            val hash = add(local, listening, socket) { it.isComplete }
            await("the torrent is in the list") { remembered() != null }
            val inTheWay = root.resolve("bundle/one.bin")
            val windows = System.getProperty("os.name").startsWith("Windows")
            if (windows) {
                // The engine has it open, so nothing else can take its name; read-only is enough there.
                Files.setAttribute(inTheWay, "dos:readonly", true)
            } else {
                // In the file's place a directory that is not empty, which is what no system deletes.
                Files.delete(inTheWay)
                Files.createDirectory(inTheWay)
                Files.writeString(inTheWay.resolve("inside"), "")
            }

            socket.send(Request.RemoveWithData(hash))
            val refused = listening.awaitRefusal()
            assertEquals("removeWithData", refused.request)
            val why = if (windows) "access denied" else "it is a folder, and not empty"
            assertEquals("$inTheWay was not deleted: $why", refused.why)
            assertEquals(emptyList(), loadStoredTorrents(store))
            assertFalse(Files.exists(root.resolve("bundle/two.bin")), "the other file went all the same")
            if (windows) Files.setAttribute(inTheWay, "dos:readonly", false)
        }

    /** One sentence for all of them: a client shows one, and five hundred would leave it the last. */
    @Test
    fun ofManyFilesThatCannotBeDeletedOneIsNamedAndTheOthersAreCounted(): Unit =
        serving(files = twoFiles) { local, _, listening, socket ->
            if (System.getProperty("os.name").startsWith("Windows")) return@serving
            val hash = add(local, listening, socket) { it.isComplete }
            for (name in listOf("one.bin", "two.bin")) {
                val inTheWay = root.resolve("bundle/$name")
                Files.delete(inTheWay)
                Files.createDirectory(inTheWay)
                Files.writeString(inTheWay.resolve("inside"), "")
            }
            socket.send(Request.RemoveWithData(hash))
            val why = listening.awaitRefusal().why
            assertContains(why, "${root.resolve("bundle/one.bin")} was not deleted")
            assertTrue(why.endsWith("; and 1 more"), why)
            socket.send(Request.Pause("0".repeat(40)))
            assertContains(listening.awaitRefusal().why, "no torrent here", message = "and nothing in between")
        }

    // ---- a magnet (B-216)

    private fun LocalSwarm.magnet(name: String = "&dn=from-the-link"): String =
        "magnet:?xt=urn:btih:${metainfo.infoHash.hex()}&tr=${URLEncoder.encode(trackerUrl, Charsets.UTF_8)}$name"

    /** No tracker and no DHT: given up at once. */
    private val nowhere = "magnet:?xt=urn:btih:${"ab".repeat(20)}&dn=nobody-has-it"

    @Test
    fun aMagnetSentOverTheSocketIsATorrentInTheDefaultDirectoryAndIsKept() {
        serving(keeper = StoredTorrentsKeeper(store), serveMetadata = true) { local, _, listening, socket ->
            socket.send(Request.AddMagnet(local.magnet()))
            assertEquals(local.metainfo.infoHash.hex(), assertIs<Reply.Added>(listening.awaitAnswer()).infoHash)

            val here = listening.awaitSnapshot { it.torrents.singleOrNull()?.isComplete == true }
            assertEquals("payload.bin", here.torrents.single().name)
            assertEquals(emptyList(), here.fetching)
            assertContentEqualsOnDisk(local)
            assertEquals(root.toString(), remembered()?.directory)

            socket.send(Request.AddMagnet(local.magnet()))
            val refused = listening.awaitRefusal()
            assertEquals("addMagnet" to "this set already has payload.bin", refused.request to refused.why)
        }
    }

    /** The seed serves no metadata, so the fetch goes on for as long as this looks at it. */
    @Test
    fun aMagnetIsSeenByEveryClientWhileItIsFetchedAndCanBeTakenOff(): Unit =
        serving { local, server, listening, socket ->
            val other = Listening()
            http
                .newWebSocketBuilder()
                .buildAsync(URI.create("ws://127.0.0.1:${server.port}"), other)
                .get(10, TimeUnit.SECONDS)
            socket.send(Request.AddMagnet(local.magnet()))
            for (client in listOf(listening, other)) {
                val fetch = client.awaitSnapshot { it.fetching.isNotEmpty() }.fetching.single()
                assertEquals(local.metainfo.infoHash.hex(), fetch.infoHash)
                assertEquals("from-the-link", fetch.name)
                assertEquals(null, fetch.failure)
            }
            socket.send(Request.AddMagnet(local.magnet()))
            val refused = listening.awaitRefusal()
            assertEquals("addMagnet" to "this magnet is being fetched already", refused.request to refused.why)

            socket.send(Request.Remove(local.metainfo.infoHash.hex()))
            assertEquals(emptyList(), other.awaitSnapshot { it.fetching.isEmpty() }.torrents)
        }

    @Test
    fun aMagnetNobodyAnswersForStaysWithItsSentenceUntilItIsRemoved(): Unit =
        serving { _, _, listening, socket ->
            for (remove in listOf(Request::Remove, Request::RemoveWithData)) {
                socket.send(Request.AddMagnet(nowhere))
                assertIs<Reply.Added>(listening.awaitAnswer())
                val failed = listening.awaitSnapshot { it.fetching.singleOrNull()?.failure != null }
                assertContains(assertNotNull(failed.fetching.single().failure), "no peers to ask for the metadata")

                socket.send(remove("ab".repeat(20)))
                listening.awaitSnapshot { it.fetching.isEmpty() }
            }
            socket.send(Request.Remove("ab".repeat(20)))
            assertContains(
                listening.awaitRefusal().why,
                "no torrent here",
                message = "removed, and not refused, until now",
            )
        }

    @Test
    fun aMagnetIsTakenOffBesideATorrentWithoutARefusal(): Unit =
        serving { local, _, listening, socket ->
            add(local, listening, socket) { true }
            socket.send(Request.AddMagnet(nowhere))
            listening.awaitSnapshot { it.fetching.singleOrNull()?.failure != null }
            socket.send(Request.Remove("ab".repeat(20)))
            // Requests are not answered in turn, so the word against it is given two snapshots to come.
            var without = 0
            while (without < 2) {
                val reply = json.decodeFromString<Reply>(assertNotNull(listening.replies.poll(10, TimeUnit.SECONDS)))
                assertIs<Reply.State>(reply, "it was refused: $reply")
                if (reply.snapshot.fetching.isEmpty()) without++
            }
        }

    /** It is on both lists for a moment, and what is asked for then is that it is on neither. */
    @Test
    fun aMagnetThatIsJustBecomingATorrentIsRemovedAsOne() {
        val opened = CountDownLatch(1)
        val goOn = CountDownLatch(1)
        val removed = LinkedBlockingQueue<String>()
        val keeper =
            object : McpKeeper {
                override fun added(
                    metainfo: Metainfo,
                    directory: Path,
                    high: Set<Int>,
                    sequential: Boolean,
                ) {
                    opened.countDown()
                    goOn.await(10, TimeUnit.SECONDS)
                }

                override fun removed(infoHash: String) {
                    removed += infoHash
                }
            }
        serving(keeper = keeper, serveMetadata = true) { local, _, listening, socket ->
            val hash = local.metainfo.infoHash.hex()
            socket.send(Request.AddMagnet(local.magnet()))
            assertTrue(opened.await(10, TimeUnit.SECONDS), "it was opened")
            socket.send(Request.Remove(hash))
            Thread.sleep(300)
            goOn.countDown()
            assertEquals(hash, removed.poll(10, TimeUnit.SECONDS))
            listening.awaitSnapshot { it.torrents.isEmpty() && it.fetching.isEmpty() }
        }
    }

    @Test
    fun whatIsNotAMagnetIsRefusedAtOnce(): Unit =
        serving { _, _, listening, socket ->
            socket.send(Request.AddMagnet("https://example.org/file.iso"))
            val refused = assertIs<Reply.Refused>(listening.awaitAnswer())
            assertEquals("addMagnet", refused.request)
            assertContains(refused.why, "not a usable magnet link: not a magnet link")
        }

    @Test
    fun aTorrentThatWasAddedIsSaidToWhoeverSentIt(): Unit =
        serving { local, _, listening, socket ->
            socket.send(Request.AddTorrent(Base64.getEncoder().encodeToString(local.torrent)))
            assertEquals(local.metainfo.infoHash.hex(), assertIs<Reply.Added>(listening.awaitAnswer()).infoHash)
        }

    // ---- the disk (B-241)

    /** Without this a client waits, and then says that there is nobody at the computer. */
    @Test
    fun aTorrentTheDiskRefusesIsRefusedInWordsAndIsInNoList(): Unit =
        serving(keeper = StoredTorrentsKeeper(store), files = twoFiles) { local, _, listening, socket ->
            val inTheWay = Files.writeString(root.resolve("bundle"), "a file where the folder should be")
            socket.send(Request.AddTorrent(Base64.getEncoder().encodeToString(local.torrent)))
            val refused = assertIs<Reply.Refused>(listening.awaitAnswer())
            assertEquals("addTorrent", refused.request)
            assertEquals("bundle cannot be saved in $root: $inTheWay is in the way", refused.why)
            assertEquals(emptyList(), listening.awaitSnapshot { true }.torrents)
            assertEquals(null, remembered())

            Files.delete(inTheWay)
            add(local, listening, socket) { it.isComplete }
        }

    /** Nobody waits for the answer by then, so the row is where it is said. */
    @Test
    fun aMagnetWhoseTorrentTheDiskRefusesSaysSoInItsRow(): Unit =
        serving(files = twoFiles, serveMetadata = true) { local, _, listening, socket ->
            val inTheWay = Files.writeString(root.resolve("bundle"), "a file where the folder should be")
            socket.send(Request.AddMagnet(local.magnet()))
            val here = listening.awaitSnapshot { it.fetching.singleOrNull()?.failure != null }
            assertEquals("bundle cannot be saved in $root: $inTheWay is in the way", here.fetching.single().failure)
        }

    @Test
    fun anythingElseTheDiskRefusesIsAnsweredToo(): Unit =
        serving(
            keeper =
                object : McpKeeper by McpKeeper.NOTHING {
                    override fun paused(
                        infoHash: String,
                        paused: Boolean,
                    ): Unit = throw java.nio.file.FileSystemException("list", null, "No space left on device")
                },
        ) { local, _, listening, socket ->
            val hash = add(local, listening, socket) { true }
            socket.send(Request.Pause(hash))
            val refused = listening.awaitRefusal()
            assertEquals("pause" to "list: No space left on device", refused.request to refused.why)
        }
}

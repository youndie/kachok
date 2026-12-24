package io.github.youndie.kachok.control.mcp

import io.github.youndie.kachok.control.Fetches
import io.github.youndie.kachok.engine.hex
import io.github.youndie.kachok.engine.io.EngineDispatchers
import io.github.youndie.kachok.engine.metainfo.Metainfo
import io.github.youndie.kachok.engine.runtime.TorrentSet
import io.github.youndie.kachok.swarm.LocalSwarm
import io.github.youndie.kachok.wire.Snapshot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.URLEncoder
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.io.path.deleteRecursively
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * The engine driven the way an agent drives it: JSON-RPC frames in, frames out, and a real
 * download in between ([B-108](../../../../../../../../docs/backlog/B-108-an-mcp-server-for-agents.md)).
 *
 * The same swarm the socket is tested on — a tracker and a seeding peer on loopback, a real file on
 * a real disk — because the claim is that this is a third adapter on one engine, and the only way
 * to find out is to download something through it. The frames are built by hand here and read back
 * as JSON, so that nothing in the test shares the server's idea of what a frame is.
 */
class McpServerTest {
    private val root: Path = Files.createTempDirectory("kachok-mcp")
    private var swarm: LocalSwarm? = null
    private val json = Json { ignoreUnknownKeys = true }

    @AfterTest
    @OptIn(kotlin.io.path.ExperimentalPathApi::class)
    fun cleanUp() {
        swarm?.close()
        root.deleteRecursively()
    }

    /** What the server wrote, one frame per line, and a way to wait for the answer to one id. */
    private class Frames {
        val lines = LinkedBlockingQueue<String>()
        private val json = Json { ignoreUnknownKeys = true }

        /** Replies to other requests, met on the way to one: calls are not answered in turn. */
        private val others = mutableMapOf<String?, JsonObject>()

        fun reply(
            id: Int,
            seconds: Long = 60,
        ): JsonObject {
            others.remove(id.toString())?.let { return it }
            val deadline = System.nanoTime() + seconds * 1_000_000_000
            while (System.nanoTime() < deadline) {
                val line = lines.poll(seconds, TimeUnit.SECONDS) ?: break
                // Every line is a frame, and a frame is JSON-RPC: the one rule of the transport.
                val frame = json.parseToJsonElement(line).jsonObject
                assertEquals(
                    "2.0",
                    frame["jsonrpc"]?.jsonPrimitive?.content,
                    "a line on stdout was not a JSON-RPC frame: $line",
                )
                val answers = frame["id"]?.jsonPrimitive?.content
                if (answers == id.toString()) return frame
                others[answers] = frame
            }
            throw AssertionError("no reply to request $id within ${seconds}s")
        }
    }

    private class Driver(
        val server: McpServer,
        val frames: Frames,
        val fetches: Fetches,
    ) {
        private var next = 0

        fun request(
            method: String,
            params: String = "{}",
        ): Int {
            val id = ++next
            server.receive("""{"jsonrpc":"2.0","id":$id,"method":"$method","params":$params}""")
            return id
        }

        fun notify(method: String) {
            server.receive("""{"jsonrpc":"2.0","method":"$method"}""")
        }

        /** A tool call's text and whether it was refused. */
        fun call(
            tool: String,
            arguments: String = "{}",
            seconds: Long = 60,
        ): Pair<String, Boolean> {
            val reply = frames.reply(request("tools/call", """{"name":"$tool","arguments":$arguments}"""), seconds)
            val result = assertNotNull(reply["result"]?.jsonObject, "the call was not answered with a result: $reply")
            val text =
                result["content"]!!
                    .jsonArray
                    .joinToString("\n") { it.jsonObject["text"]!!.jsonPrimitive.content }
            return text to (result["isError"]?.jsonPrimitive?.content == "true")
        }
    }

    private fun <T> serving(
        keeper: McpKeeper = McpKeeper.NOTHING,
        serveMetadata: Boolean = false,
        body: (LocalSwarm, Driver) -> T,
    ): T =
        runBlocking {
            val local = LocalSwarm.start(delayPerBlockMillis = 20, serveMetadata = serveMetadata).also { swarm = it }
            val dispatchers = EngineDispatchers()
            val job = SupervisorJob()
            val scope = CoroutineScope(coroutineContext + dispatchers.io + job)
            val set = TorrentSet(dispatchers, scope)
            val frames = Frames()
            val fetches = Fetches.of(set, scope, dispatchers)
            val server = McpServer(set, scope, root, fetches, keeper) { frames.lines += it }
            try {
                body(local, Driver(server, frames, fetches))
            } finally {
                set.close()
                job.cancelAndJoin()
                dispatchers.close()
            }
        }

    private fun torrentFile(local: LocalSwarm): Path =
        root.resolve("payload.torrent").also {
            Files.write(it, local.torrent)
        }

    /**
     * `add_torrent`'s arguments for the swarm's torrent, saved under [root].
     *
     * The paths go through a JSON string, so they are escaped: a Windows path spliced in raw has
     * backslashes in it, the frame is not JSON, and the call is answered with a parse error whose id
     * the test never sees — which is how every test that added a torrent failed on Windows.
     */
    private fun addArguments(
        local: LocalSwarm,
        more: String = "",
    ): String =
        """{"source":${JsonPrimitive(
            torrentFile(local).toString(),
        )},"directory":${JsonPrimitive(root.toString())}$more}"""

    /** Every call a keeper got, in order, as words. */
    private class RecordingKeeper : McpKeeper {
        val calls = java.util.concurrent.CopyOnWriteArrayList<String>()

        override fun added(
            metainfo: Metainfo,
            directory: Path,
            high: Set<Int>,
            sequential: Boolean,
        ) {
            calls += "added ${metainfo.name} sequential=$sequential"
        }

        override fun removed(infoHash: String) {
            calls += "removed"
        }

        override fun paused(
            infoHash: String,
            paused: Boolean,
        ) {
            calls += "paused=$paused"
        }

        override fun priorities(
            infoHash: String,
            unwanted: Set<Int>,
            high: Set<Int>,
        ) {
            calls += "priorities unwanted=$unwanted high=$high"
        }

        override fun sequential(
            infoHash: String,
            on: Boolean,
        ) {
            calls += "sequential=$on"
        }

        override fun moved(
            infoHash: String,
            directory: Path,
        ) {
            calls += "moved to ${directory.fileName}"
        }
    }

    /**
     * The files go, the torrent goes on from the new place complete, and a target that already has
     * them is refused with nothing touched (B-134).
     */
    @Test
    fun aDownloadedTorrentIsMovedAndGoesOnFromThere() {
        val keeper = RecordingKeeper()
        serving(keeper) { local, driver ->
            val (added, _) = driver.call("add_torrent", addArguments(local))
            val hash = Regex("info_hash: ([0-9a-f]{40})").find(added)!!.groupValues[1]
            driver.call("wait_for_completion", """{"info_hash":"$hash","timeout_seconds":60}""")

            val occupied = Files.createDirectories(root.resolve("occupied"))
            Files.write(occupied.resolve("payload.bin"), byteArrayOf(1))
            val (refusal, refused) =
                driver.call(
                    "move_torrent",
                    """{"info_hash":"$hash","directory":${JsonPrimitive(occupied.toString())}}""",
                )
            assertTrue(refused, refusal)
            assertContains(refusal, "already exists")
            assertTrue(Files.exists(root.resolve("payload.bin")), "a refused move took the file")

            val elsewhere = root.resolve("elsewhere")
            val (moved, failed) =
                driver.call(
                    "move_torrent",
                    """{"info_hash":"$hash","directory":${JsonPrimitive(elsewhere.toString())}}""",
                )
            assertFalse(failed, moved)
            assertTrue(
                Files.readAllBytes(elsewhere.resolve("payload.bin")).contentEquals(local.content),
                "the file did not arrive whole",
            )
            assertFalse(Files.exists(root.resolve("payload.bin")), "the file stayed behind")
            val (status, _) = driver.call("torrent_status", """{"info_hash":"$hash"}""")
            assertContains(status, "saving to $elsewhere")
            assertContains(status, "seeding")
        }
        assertTrue("moved to elsewhere" in keeper.calls, keeper.calls.toString())
    }

    /**
     * B-151: one limit for the whole client and a cap on downloads at once, set while it runs and
     * read back the same way, in the units a person used.
     */
    @Test
    fun theClientsLimitsAreSetAndReadBack(): Unit =
        serving { _, driver ->
            val (set, refused) =
                driver.call("set_limits", """{"download":"10 Mbit/s","max_active_downloads":2}""")
            assertFalse(refused, set)
            assertContains(set, "download limit: 10 Mbit/s")
            assertContains(set, "upload limit: no limit")
            assertContains(set, "downloads at once: 2")

            // A field left out is kept.
            val (raised, _) = driver.call("set_limits", """{"upload":"1 MB/s"}""")
            assertContains(raised, "download limit: 10 Mbit/s")
            assertContains(raised, "upload limit: 8 Mbit/s")

            assertContains(driver.call("network_status").first, "downloads at once: 2")

            // B-152: the caps on connections and dials, set and read back the same way.
            val (capped, _) = driver.call("set_limits", """{"max_connections":150,"max_dials":12}""")
            assertContains(capped, "of 150, dialling")
            assertContains(capped, "of 12")

            val (nonsense, wasRefused) = driver.call("set_limits", """{"download":"fast"}""")
            assertTrue(wasRefused, nonsense)
            assertContains(nonsense, "not a rate")
        }

    /** The order goes in with the torrent, reads back in the status, and switches both ways (B-133). */
    @Test
    fun theOrderIsSetOnAddAndSwitchedOnARunningTorrent(): Unit =
        serving { local, driver ->
            val (added, refused) = driver.call("add_torrent", addArguments(local, ""","sequential":true"""))
            assertFalse(refused, added)
            assertContains(added, "in order")
            val hash = Regex("info_hash: ([0-9a-f]{40})").find(added)!!.groupValues[1]

            val (status, _) = driver.call("torrent_status", """{"info_hash":"$hash"}""")
            assertContains(status, "order: in order")
            // B-147: how much of the pool is out, which is what tells a dry pool from a dry swarm.
            assertTrue(Regex("buffers: \\d+ of \\d+ on loan").containsMatchIn(status), status)
            assertContains(driver.call("list_torrents").first, "in order")

            val (switched, refusedSwitch) = driver.call("set_sequential", """{"info_hash":"$hash","on":false}""")
            assertFalse(refusedSwitch, switched)
            assertContains(switched, "rarest first")
            assertContains(driver.call("torrent_status", """{"info_hash":"$hash"}""").first, "order: rarest first")

            val (missing, refusedMissing) = driver.call("set_sequential", """{"info_hash":"$hash"}""")
            assertTrue(refusedMissing, missing)
            assertContains(missing, "`on`")
        }

    /** Every change an agent makes is told to the keeper, which is how the window's list learns of it (B-133). */
    @Test
    fun theKeeperIsToldWhatAnAgentChanged() {
        val keeper = RecordingKeeper()
        serving(keeper) { local, driver ->
            val (added, _) = driver.call("add_torrent", addArguments(local))
            val hash = Regex("info_hash: ([0-9a-f]{40})").find(added)!!.groupValues[1]
            driver.call("set_file_priority", """{"info_hash":"$hash","file":0,"priority":"skip"}""")
            driver.call("set_sequential", """{"info_hash":"$hash","on":true}""")
            driver.call("pause_torrent", """{"info_hash":"$hash"}""")
            driver.call("resume_torrent", """{"info_hash":"$hash"}""")
            driver.call("remove_torrent", """{"info_hash":"$hash"}""")
        }
        assertEquals(
            listOf(
                "added payload.bin sequential=false",
                "priorities unwanted=[0] high=[]",
                "sequential=true",
                "paused=true",
                "paused=false",
                "removed",
            ),
            keeper.calls.toList(),
        )
    }

    /** The handshake, and what the server says it can do. */
    @Test
    fun initializeAnnouncesToolsAndResources(): Unit =
        serving { _, driver ->
            val init =
                driver.frames.reply(
                    driver.request(
                        "initialize",
                        """{"protocolVersion":"2025-06-18","capabilities":{},"clientInfo":{"name":"t","version":"0"}}""",
                    ),
                )
            val result = init["result"]!!.jsonObject
            assertEquals("2025-06-18", result["protocolVersion"]?.jsonPrimitive?.content)
            assertNotNull(result["capabilities"]!!.jsonObject["tools"])
            assertNotNull(result["capabilities"]!!.jsonObject["resources"])
            driver.notify("notifications/initialized")

            val tools =
                driver.frames
                    .reply(driver.request("tools/list"))["result"]!!
                    .jsonObject["tools"]!!
                    .jsonArray
            val names = tools.map { it.jsonObject["name"]!!.jsonPrimitive.content }
            listOf(
                "add_torrent",
                "list_torrents",
                "network_status",
                "torrent_status",
                "wait_for_completion",
                "pause_torrent",
                "resume_torrent",
                "remove_torrent",
                "set_file_priority",
                "set_sequential",
                "move_torrent",
            ).forEach { assertContains(names, it) }
            tools.forEach { assertNotNull(it.jsonObject["inputSchema"], "a tool without a schema: $it") }
        }

    /**
     * The acceptance: "add this and tell me when it has finished", as two tool calls.
     *
     * The second one *blocks* until the torrent is done, which is what makes the sentence a plan an
     * agent can carry out without polling a sequence number.
     */
    @Test
    fun aTorrentAddedByPathDownloadsAndWaitForCompletionAnswersWhenItIsDone(): Unit =
        serving { local, driver ->
            val (added, refused) =
                driver.call(
                    "add_torrent",
                    addArguments(local),
                )
            assertFalse(refused, added)
            assertContains(added, "payload.bin")
            val hash = Regex("info_hash: ([0-9a-f]{40})").find(added)!!.groupValues[1]

            val (listed, _) = driver.call("list_torrents")
            assertContains(listed, hash)

            val (done, failed) = driver.call("wait_for_completion", """{"info_hash":"$hash","timeout_seconds":60}""")
            assertFalse(failed, done)
            assertContains(done, "has finished")
            assertTrue(local.served > 0, "the bytes came off the wire, not off the disk")
            assertTrue(
                Files.readAllBytes(root.resolve("payload.bin")).contentEquals(local.content),
                "the file on the disk is not the torrent's",
            )
        }

    /** A refusal is a sentence with the hash in it, and `isError`, not a code and not silence. */
    @Test
    fun aTorrentThatIsNotThereIsRefusedInWords(): Unit =
        serving { _, driver ->
            val (text, refused) = driver.call("pause_torrent", """{"info_hash":"${"0".repeat(40)}"}""")
            assertTrue(refused, "a missing torrent was not an error")
            assertContains(text, "no torrent here")
            assertContains(text, "0".repeat(40))

            val (missing, refusedToo) = driver.call("torrent_status")
            assertTrue(refusedToo)
            assertContains(missing, "info_hash")
        }

    /** A call that is not answered is an agent that waits for ever (B-241). */
    @Test
    fun aTorrentTheDiskRefusesIsRefusedInWords(): Unit =
        serving { local, driver ->
            val inTheWay = Files.createDirectory(root.resolve(local.metainfo.name))
            val (text, refused) = driver.call("add_torrent", addArguments(local))
            assertTrue(refused, "a torrent that is nowhere was not an error")
            assertContains(text, "${local.metainfo.name} cannot be saved in $root: ")
            Files.delete(inTheWay)
            assertFalse(driver.call("add_torrent", addArguments(local)).second, "and the folder was all that was wrong")
        }

    /** A tier moves through the tool and shows in the status, which is B-106 reached from outside. */
    @Test
    fun aFilesTierIsChangedThroughTheToolAndShowsInTheStatus(): Unit =
        serving { local, driver ->
            val (added, _) = driver.call("add_torrent", addArguments(local))
            val hash = Regex("info_hash: ([0-9a-f]{40})").find(added)!!.groupValues[1]

            val (moved, refused) =
                driver.call(
                    "set_file_priority",
                    """{"info_hash":"$hash","file":0,"priority":"high"}""",
                )
            assertFalse(refused, moved)
            assertContains(moved, "high")

            val (status, _) = driver.call("torrent_status", """{"info_hash":"$hash"}""")
            assertContains(status, "[0] payload.bin")
            assertContains(status, "high")

            val (noSuchFile, refusedFile) =
                driver.call(
                    "set_file_priority",
                    """{"info_hash":"$hash","file":9,"priority":"skip"}""",
                )
            assertTrue(refusedFile, noSuchFile)
            assertContains(noSuchFile, "no file 9")
        }

    /** What decides how many peers the client reaches, in one call (B-140). */
    @Test
    fun theNetworkStatusSaysWhatDecidesReach(): Unit =
        serving { _, driver ->
            val (status, refused) = driver.call("network_status")
            assertFalse(refused, status)
            assertContains(status, "listen port:")
            assertContains(status, "port mapping:")
            assertContains(status, "DHT: off")
            // B-174: the memory a download stands still against, before a swarm is blamed for it.
            assertTrue(
                Regex("""block memory: 0 MiB of \d+ MiB on loan, 0 MiB of \d+ MiB reserved""").containsMatchIn(status),
                status,
            )
        }

    /** The resource is the socket's payload: the same class decodes it. */
    @Test
    fun theSnapshotResourceIsTheWiresOwnJson(): Unit =
        serving { _, driver ->
            val listed =
                driver.frames
                    .reply(
                        driver.request("resources/list"),
                    )["result"]!!
                    .jsonObject["resources"]!!
                    .jsonArray
            assertEquals(
                McpServer.SNAPSHOT_URI,
                listed
                    .single()
                    .jsonObject["uri"]
                    ?.jsonPrimitive
                    ?.content,
            )

            val read = driver.frames.reply(driver.request("resources/read", """{"uri":"${McpServer.SNAPSHOT_URI}"}"""))
            val text =
                read["result"]!!
                    .jsonObject["contents"]!!
                    .jsonArray
                    .single()
                    .jsonObject["text"]!!
                    .jsonPrimitive.content
            val snapshot = json.decodeFromString<Snapshot>(text)
            assertTrue(snapshot.listenPort > 0, "the snapshot did not say which port the peers use")
            assertEquals(0, snapshot.torrents.size)
        }

    /** Removing with the data takes the file with it; without, the file stays. */
    @Test
    fun removeWithDataDeletesWhatWasWritten(): Unit =
        serving { local, driver ->
            val (added, _) = driver.call("add_torrent", addArguments(local))
            val hash = Regex("info_hash: ([0-9a-f]{40})").find(added)!!.groupValues[1]
            driver.call("wait_for_completion", """{"info_hash":"$hash","timeout_seconds":60}""")
            assertTrue(Files.exists(root.resolve("payload.bin")))

            val (removed, refused) = driver.call("remove_torrent", """{"info_hash":"$hash","delete_data":true}""")
            assertFalse(refused, removed)
            assertFalse(Files.exists(root.resolve("payload.bin")), "the data was not deleted")
            // B-191: the folders the torrent leaves empty go, the folder it was saved into does not.
            assertTrue(Files.exists(root), "the save directory went with a single-file torrent")
            val (listed, _) = driver.call("list_torrents")
            assertContains(listed, "No torrents")
        }

    /** Which file stayed and why, each once (B-245). */
    @Test
    fun aFileThatCannotBeDeletedIsNamedWithTheReason(): Unit =
        serving { local, driver ->
            if (System.getProperty("os.name").startsWith("Windows")) return@serving
            val (added, _) = driver.call("add_torrent", addArguments(local))
            val hash = Regex("info_hash: ([0-9a-f]{40})").find(added)!!.groupValues[1]
            driver.call("wait_for_completion", """{"info_hash":"$hash","timeout_seconds":60}""")
            val inTheWay = root.resolve("payload.bin")
            Files.delete(inTheWay)
            Files.createDirectory(inTheWay)
            Files.writeString(inTheWay.resolve("inside"), "")

            val (removed, refused) = driver.call("remove_torrent", """{"info_hash":"$hash","delete_data":true}""")
            assertTrue(refused, removed)
            assertTrue(removed.endsWith("could not be deleted: $inTheWay (it is a folder, and not empty)"), removed)
        }

    /** The one rule of the transport: an unknown method is an error frame, and a bad line is too. */
    @Test
    fun whatIsNotUnderstoodIsAnsweredWithAnErrorFrameNotSilence(): Unit =
        serving { _, driver ->
            val unknown = driver.frames.reply(driver.request("tools/dance"))
            assertEquals(
                -32601,
                unknown["error"]!!
                    .jsonObject["code"]
                    ?.jsonPrimitive
                    ?.content
                    ?.toInt(),
            )

            driver.server.receive("this is not json")
            val line = driver.frames.lines.poll(10, TimeUnit.SECONDS)
            assertNotNull(line, "a bad line was met with silence")
            assertContains(line, "-32700")
        }

    // ---- a magnet, in the list every client of this engine reads (B-234)

    private fun LocalSwarm.addMagnet(): String {
        val tracker = URLEncoder.encode(trackerUrl, Charsets.UTF_8)
        return """{"source":"magnet:?xt=urn:btih:${metainfo.infoHash.hex()}&dn=from-the-link&tr=$tracker"}"""
    }

    private fun await(
        what: String,
        until: () -> Boolean,
    ) {
        val deadline = System.nanoTime() + 10_000_000_000
        while (!until()) {
            assertTrue(System.nanoTime() < deadline, "not within ten seconds: $what")
            Thread.sleep(10)
        }
    }

    @Test
    fun aMagnetIsAnsweredWhenItIsATorrentAndIsKept() {
        val keeper = RecordingKeeper()
        serving(keeper, serveMetadata = true) { local, driver ->
            val (added, isRefused) = driver.call("add_torrent", local.addMagnet())
            assertFalse(isRefused, added)
            assertContains(added, "Added payload.bin")
            assertEquals(listOf("added payload.bin sequential=false"), keeper.calls)
            assertEquals(emptyList(), driver.fetches.states)
            assertContains(driver.call("list_torrents").first, "payload.bin")

            val (again, isRefusedAgain) = driver.call("add_torrent", local.addMagnet())
            assertTrue(isRefusedAgain)
            assertEquals("this set already has payload.bin", again)
        }
    }

    @Test
    fun anAgentIsToldWhichTorrentIsNotOpenAndCanTakeItOff(): Unit =
        serving { _, driver ->
            val hash = "ab".repeat(20)
            var isForgotten = false
            driver.fetches.unopened(hash, "game", "D: is not there") { isForgotten = true }
            assertEquals("$hash  game  not open: D: is not there", driver.call("list_torrents").first)

            val removed = driver.call("remove_torrent", """{"info_hash":"$hash"}""")
            assertEquals(
                "Removed game from the list. It was not open, and nothing of it was deleted." to false,
                removed,
            )
            assertTrue(isForgotten)
        }

    /** The seed serves no metadata, so the fetch goes on until somebody ends it. */
    @Test
    fun aMagnetAnAgentAskedForIsInTheListUntilSomebodyTakesItOff(): Unit =
        serving { local, driver ->
            val hash = local.metainfo.infoHash.hex()
            val asked = driver.request("tools/call", """{"name":"add_torrent","arguments":${local.addMagnet()}}""")
            await("it is in the list") { driver.fetches.states.isNotEmpty() }
            assertEquals(
                hash to "from-the-link",
                driver.fetches.states
                    .single()
                    .let { it.infoHash to it.name },
            )
            assertEquals(
                "$hash  from-the-link  a magnet, asking the swarm for its torrent",
                driver.call("list_torrents").first,
            )
            assertEquals("this magnet is being fetched already", driver.call("add_torrent", local.addMagnet()).first)
            val read = driver.frames.reply(driver.request("resources/read", """{"uri":"kachok://snapshot"}"""))
            val text =
                read["result"]!!
                    .jsonObject["contents"]!!
                    .jsonArray
                    .single()
                    .jsonObject["text"]!!
            assertEquals(
                listOf(hash),
                json.decodeFromString<Snapshot>(text.jsonPrimitive.content).fetching.map { it.infoHash },
            )

            val (removed, isRefused) = driver.call("remove_torrent", """{"info_hash":"${hash.uppercase()}"}""")
            assertFalse(isRefused)
            assertEquals("Took the magnet off the list; there was no torrent of it yet.", removed)
            val answer = driver.frames.reply(asked).toString()
            assertContains(answer, "the magnet was taken off the list before its torrent came")
            assertContains(answer, "\"isError\":true")
            assertEquals("No torrents. add_torrent adds one.", driver.call("list_torrents").first)
        }

    /** The answer comes when what is on the disk has been looked at, and the list says so at once. */
    @Test
    fun aMagnetOfWhatIsAlreadyOnTheDiskIsAllThereWhenTheCallAnswers(): Unit =
        serving(serveMetadata = true) { local, driver ->
            Files.write(root.resolve("payload.bin"), local.content)
            val (added, isRefused) = driver.call("add_torrent", local.addMagnet())
            assertFalse(isRefused, added)
            val listed = driver.call("list_torrents").first
            val asIs =
                Regex(
                    """${local.metainfo.infoHash.hex()}  payload\.bin  \S+  100%  down \S.*/s  up \S.*/s  peers \d+/\d+""",
                )
            assertTrue(asIs.matches(listed), listed)
        }

    @Test
    fun aMagnetIsTakenOffBesideATorrent(): Unit =
        serving { local, driver ->
            driver.call("add_torrent", addArguments(local))
            driver.call("add_torrent", """{"source":"magnet:?xt=urn:btih:${"ab".repeat(20)}"}""")
            assertEquals(
                2,
                driver
                    .call("list_torrents")
                    .first
                    .lines()
                    .size,
                "one line each",
            )
            val (removed, isRefused) = driver.call("remove_torrent", """{"info_hash":"${"ab".repeat(20)}"}""")
            assertFalse(isRefused, removed)
            assertContains(driver.call("list_torrents").first, "payload.bin")
        }

    /** It is on both lists for a moment, and what is asked for then is that it is on neither. */
    @Test
    fun aMagnetThatIsJustBecomingATorrentIsRemovedAsOne() {
        val opened = CountDownLatch(1)
        val goOn = CountDownLatch(1)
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
            }
        serving(keeper, serveMetadata = true) { local, driver ->
            driver.request("tools/call", """{"name":"add_torrent","arguments":${local.addMagnet()}}""")
            assertTrue(opened.await(10, TimeUnit.SECONDS), "it was opened")
            val hash = local.metainfo.infoHash.hex()
            val asked =
                driver.request("tools/call", """{"name":"remove_torrent","arguments":{"info_hash":"$hash"}}""")
            Thread.sleep(300)
            goOn.countDown()
            assertContains(driver.frames.reply(asked).toString(), "Removed payload.bin from the list")
            assertEquals("No torrents. add_torrent adds one.", driver.call("list_torrents").first)
        }
    }

    @Test
    fun aMagnetNobodyAnswersForIsRefusedAndStaysWithItsSentence(): Unit =
        serving { _, driver ->
            val nowhere = """{"source":"magnet:?xt=urn:btih:${"ab".repeat(20)}"}"""
            val (why, isRefused) = driver.call("add_torrent", nowhere)
            assertTrue(isRefused)
            assertContains(why, "that magnet did not become a torrent: ")
            assertContains(why, "no peers to ask for the metadata")
            val listed = driver.call("list_torrents").first
            assertContains(listed, "${"ab".repeat(20)}  a magnet without a name  no torrent: ")
            assertContains(listed, "no peers to ask for the metadata")
        }
}

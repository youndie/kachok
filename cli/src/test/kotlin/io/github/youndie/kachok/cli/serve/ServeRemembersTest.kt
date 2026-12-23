package io.github.youndie.kachok.cli.serve

import io.github.youndie.kachok.control.SingleInstance
import io.github.youndie.kachok.control.remote.RemoteAccess
import io.github.youndie.kachok.control.store.limitsFile
import io.github.youndie.kachok.control.store.loadLimits
import io.github.youndie.kachok.control.store.loadStoredTorrents
import io.github.youndie.kachok.engine.hex
import io.github.youndie.kachok.swarm.LocalSwarm
import io.github.youndie.kachok.wire.Reply
import io.github.youndie.kachok.wire.Request
import io.github.youndie.kachok.wire.Version
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import org.junit.jupiter.api.condition.EnabledOnOs
import org.junit.jupiter.api.condition.OS
import java.net.ServerSocket
import java.nio.file.Files
import java.nio.file.Path
import java.util.Base64
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.io.path.exists
import kotlin.io.path.listDirectoryEntries
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * `kachok serve --remote` as the machine's one client: what it keeps, whom it gives way to and whom
 * it does not disturb
 * ([B-217](../../../../../../../../../../docs/backlog/B-217-serve-remote-is-the-machine-s-one-client.md)).
 */
class ServeRemembersTest {
    private val root = Files.createTempDirectory("kachok-serve-remembers")
    private val config = root.resolve("config")
    private val downloads = Files.createDirectories(root.resolve("downloads"))
    private val swarm = LocalSwarm.start()
    private val hash = swarm.metainfo.infoHash.hex()

    @AfterTest
    fun clean() {
        swarm.close()
        root.toFile().deleteRecursively()
    }

    private fun options(remote: Boolean = true) =
        ServeOptions(downloads, port = 0, peerPort = 0, dht = false, allowedOrigins = emptySet(), remote = remote)

    private fun atFreePort() {
        val port = ServerSocket(0).use { it.localPort }
        val file = Files.createDirectories(config.resolve("remote")).resolve("instance.properties")
        Files.writeString(file, "instanceId=${"0f".repeat(16)}\nport=$port\n")
    }

    private inner class Serving(
        remote: Boolean = true,
    ) : AutoCloseable {
        val out = Text()
        val err = Text()

        @Volatile
        var exit: Int? = null
            private set
        private val command =
            thread {
                try {
                    exit = Serve.run(options(remote), out, err, config, isTerminal = false) { listOf("127.0.0.1") }
                } catch (stopped: InterruptedException) {
                    // As a signal would.
                }
            }

        init {
            await(if (remote) "works once" else "no --origin given")
        }

        fun await(
            printed: String,
            where: Text = out,
        ) {
            val deadline = System.nanoTime() + 30_000_000_000
            while (printed !in where.toString()) {
                assertTrue(System.nanoTime() < deadline, "'$printed' was never printed. out: $out err: $err")
                Thread.sleep(20)
            }
        }

        fun page() = Phone("127.0.0.1", Regex("ws://127.0.0.1:(\\d+)").find(out.toString())!!.groupValues[1].toInt())

        fun phone() = Phone("127.0.0.1", RemoteAccess(config).identity.port)

        val code: String
            get() {
                val (first, second) = Regex("the code (\\S{4})-(\\S{4})").find(out.toString())!!.destructured
                return first + second
            }

        fun join() {
            command.join(20_000)
            assertFalse(command.isAlive, "it did not end. out: $out err: $err")
        }

        override fun close() {
            command.interrupt()
            join()
        }
    }

    private fun Phone.add() = say(Request.AddTorrent(Base64.getEncoder().encodeToString(swarm.torrent)))

    @Test
    fun aTorrentAndALimitAreThereAfterARestart() {
        atFreePort()
        Serving().use { first ->
            first.page().use { page ->
                page.add()
                page.say(Request.SetLimits(downloadBytesPerSecond = 123_456))
                page.state("both are taken") { it.torrents.size == 1 && it.downloadLimitBytesPerSecond == 123_456L }
            }
        }
        assertEquals(123_456, loadLimits(limitsFile(config.resolve("torrents"))) { error(it) }?.downloadBytesPerSecond)
        assertTrue(config.resolve("resume").listDirectoryEntries().isNotEmpty(), "where it had got to")
        Serving().use { second ->
            second.page().use { page ->
                val state = page.state("the torrent is back") { it.torrents.isNotEmpty() }
                assertEquals(hash, state.torrents.single().infoHash)
                assertEquals(123_456, state.downloadLimitBytesPerSecond)
                page.say(Request.Remove(hash))
                page.state("and can be removed") { it.torrents.isEmpty() }
            }
        }
        assertEquals(emptyList(), loadStoredTorrents(config.resolve("torrents")).map { it.infoHash })
    }

    @Test
    fun aTorrentThatCannotBeOpenedAgainIsNamedAndTheRestAreOpened() {
        atFreePort()
        Serving().use { first ->
            first.page().use { page ->
                page.add()
                page.state("it is there") { it.torrents.size == 1 }
            }
        }
        val list = config.resolve("torrents")
        Files.writeString(list.resolve("${"0".repeat(40)}.properties"), "name=Lost\ndirectory=$root\n")
        Serving().use { second ->
            second.page().use { page -> page.state("the other is back") { it.torrents.size == 1 } }
            second.await("kachok: Lost its torrent file is gone: ", second.err)
            assertEquals(
                1,
                second.err
                    .toString()
                    .lines()
                    .count { it.startsWith("kachok: ") },
                "one and not both",
            )
        }
    }

    @Test
    fun besideARunningClientItEndsAndDisturbsNothing() {
        assertNotNull(SingleInstance.claim(config, emptyList())).use { running ->
            var asked = false
            running.onYield = { asked = true }
            val err = Text()
            val out = Text()
            assertEquals(1, Serve.run(options(), out, err, config, isTerminal = false) { emptyList() })
            assertContains(err.toString(), "another kachok is running here")
            assertContains(err.toString(), "turn on Remote control in its window")
            assertEquals("", out.toString())
            assertFalse(asked, "nobody is asked to give way")
            assertFalse(config.resolve("remote").exists(), "and the machine's devices are not touched")
        }
    }

    @Test
    fun withoutTheOptionItRunsBesideAClientAndKeepsNothing() {
        assertNotNull(SingleInstance.claim(config, emptyList())).use {
            Serving(remote = false).use { serve ->
                serve.page().use { page ->
                    page.add()
                    page.state("it is a client of its own") { it.torrents.size == 1 }
                }
            }
            assertFalse(config.resolve("torrents").exists())
            assertFalse(config.resolve("remote").exists())
        }
    }

    /** The window's own switch is B-202; what it opens is opened here as it will be there. */
    @Test
    fun aWindowGetsTheListAndLetsInWhomServeLetIn() {
        atFreePort()
        Serving().use { serve ->
            val paired =
                serve.phone().use { phone ->
                    assertIs<Reply.Paired>(phone.ask(Request.Pair(serve.code, "Pixel", Version.CURRENT))).also {
                        assertIs<Reply.Welcome>(phone.ask(Request.Hello(it.deviceId, it.token, Version.CURRENT)))
                        phone.add()
                        phone.state("the phone added it") { state -> state.torrents.size == 1 }
                    }
                }
            assertNotNull(SingleInstance.claimForWindow(config, emptyList()), "it gives way").use {
                serve.join()
                assertEquals(0, serve.exit)
                assertContains(serve.out.toString(), "kachok: a window was opened and has the torrents now\n")
                assertEquals(listOf(hash), loadStoredTorrents(config.resolve("torrents")).map { it.infoHash })
                val scope = CoroutineScope(Dispatchers.IO)
                try {
                    RemoteAccess(config).listen(scope) { null }.use {
                        serve.phone().use { phone ->
                            // Known, and not "not paired": the window here has no torrents to show.
                            val answer = phone.ask(Request.Hello(paired.deviceId, paired.token, Version.CURRENT))
                            assertContains(assertIs<Reply.Refused>(answer).why, "not ready")
                        }
                    }
                } finally {
                    scope.cancel()
                }
            }
        }
    }

    @Test
    fun anAgentIsAttachedToItAndNotGivenAnEngineOfItsOwn() {
        atFreePort()
        Serving().use { serve ->
            serve.page().use { page ->
                page.add()
                page.state("the page added it") { it.torrents.size == 1 }
            }
            val out = Text()
            val list = """"method":"tools/call","params":{"name":"list_torrents","arguments":{}}"""
            val call = """{"jsonrpc":"2.0","id":1,$list}"""
            assertNotNull(SingleInstance.attach(config)).use { it.pump("$call\n".byteInputStream(), out) }
            assertContains(out.toString(), hash)
        }
    }

    /** What ends it on a machine nobody sits at is a signal, and a record is written then too. */
    @Test
    @EnabledOnOs(OS.LINUX, OS.MAC)
    fun aSignalStopsItAsAWindowDoes() {
        val home = Files.createDirectories(root.resolve("home"))
        val java = Path.of(System.getProperty("java.home"), "bin", "java").toString()
        val process =
            ProcessBuilder(
                java,
                "-Duser.home=$home",
                "-cp",
                System.getProperty("java.class.path"),
                "io.github.youndie.kachok.cli.MainKt",
                "serve",
                "--remote",
                "--no-dht",
                "--ws-port",
                "0",
                "--dir",
                downloads.toString(),
            ).redirectErrorStream(true)
                .apply { environment().remove("XDG_CONFIG_HOME") }
                .start()
        val out = Text()
        val reading = thread { process.inputStream.bufferedReader().forEachLine { out.append(it).append('\n') } }
        try {
            val port = Regex("ws://127.0.0.1:(\\d+)")
            val deadline = System.nanoTime() + 60_000_000_000
            while (port.find(out.toString()) == null) {
                assertTrue(System.nanoTime() < deadline, "it never served: $out")
                Thread.sleep(20)
            }
            Phone("127.0.0.1", port.find(out.toString())!!.groupValues[1].toInt()).use { page ->
                page.add()
                page.state("it is there") { it.torrents.size == 1 }
            }
            process.toHandle().destroy()
            assertTrue(process.waitFor(20, TimeUnit.SECONDS), "it did not stop: $out")
            reading.join(5_000)
        } finally {
            process.destroyForcibly()
        }
        val left = Files.walk(home).use { files -> files.map { home.relativize(it).toString() }.toList() }
        assertTrue(left.any { it.endsWith(".resume") }, "no record of where it had got to: $left; $out")
        assertFalse(left.any { it.endsWith("kachok/instance") }, "nobody holds the machine any more: $left")
    }
}

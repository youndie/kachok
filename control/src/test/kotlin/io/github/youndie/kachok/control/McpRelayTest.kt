package io.github.youndie.kachok.control

import java.io.IOException
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.io.path.deleteRecursively
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * What an attached agent sees when the client it is attached to goes
 * ([B-269](../../../../../../../../docs/backlog/B-269-an-attached-agent-outlives-its-engine.md)).
 *
 * The client is a socket that speaks the lock's words and answers only when the test says so, because every case
 * here is about what was and was not answered at the moment it went. `RememberTest` has the real thing.
 */
class McpRelayTest {
    private val config: Path = Files.createTempDirectory("kachok-relay")
    private val open = mutableListOf<AutoCloseable>()

    @AfterTest
    @OptIn(kotlin.io.path.ExperimentalPathApi::class)
    fun cleanUp() {
        open.forEach { it.close() }
        config.deleteRecursively()
    }

    /** With [hasEngine] false it is a window still starting: it holds the lock and takes no agent yet. */
    private inner class Client(
        @Volatile var hasEngine: Boolean = true,
    ) : AutoCloseable {
        private val server = ServerSocket(0, 4, InetAddress.getLoopbackAddress())
        private val sessions = LinkedBlockingQueue<Socket>()
        private val frames = LinkedBlockingQueue<String>()
        private val attached = CountDownLatch(1)
        private val turnedAway = CountDownLatch(1)

        init {
            open += this
            Files.write(config.resolve("instance"), listOf("${server.localPort}", SECRET))
            thread(isDaemon = true) {
                try {
                    while (true) serve(server.accept())
                } catch (closed: IOException) {
                    // The test let it go.
                }
            }
        }

        private fun serve(socket: Socket) {
            thread(isDaemon = true) {
                try {
                    val reader = socket.getInputStream().bufferedReader()
                    check(reader.readLine() == SECRET && reader.readLine() == "mcp") { "not an agent" }
                    if (!hasEngine) {
                        socket.say("kachok\nkachok/no-engine")
                        socket.close()
                        turnedAway.countDown()
                        return@thread
                    }
                    sessions += socket
                    socket.say("kachok\nkachok/mcp")
                    attached.countDown()
                    while (true) frames += reader.readLine() ?: break
                    socket.close()
                } catch (closed: IOException) {
                    // As above.
                }
            }
        }

        private fun Socket.say(line: String) = getOutputStream().write("$line\n".toByteArray())

        /**
         * The agent has come from the client before this one. Until it has, what it says may still go to a socket
         * that nobody reads, and is then a call in flight.
         */
        fun awaitAgent() = assertTrue(attached.await(WAIT_SECONDS, TimeUnit.SECONDS), "the agent did not follow")

        /** The agent has noticed that its client went, and has nobody to go to. */
        fun awaitTurnedAway() = assertTrue(turnedAway.await(WAIT_SECONDS, TimeUnit.SECONDS), "the agent did not look")

        fun asked(): String = assertNotNull(frames.poll(WAIT_SECONDS, TimeUnit.SECONDS), "the client was asked nothing")

        fun askedNothingMore() = assertNull(frames.poll(QUIET_MILLIS, TimeUnit.MILLISECONDS))

        fun answer(line: String) = sessions.peek().say(line)

        /** As a process that exits: the lock's file first, and then every socket at once. */
        override fun close() {
            Files.deleteIfExists(config.resolve("instance"))
            server.close()
            sessions.forEach { it.close() }
        }
    }

    private inner class Agent(
        waitMillis: Long = WAIT_SECONDS * 1_000,
    ) : AutoCloseable {
        private val toRelay = PipedOutputStream()
        private val stdin = PipedInputStream(toRelay)
        private val stdout = LinkedBlockingQueue<String>()
        private val out =
            object : Appendable {
                private val line = StringBuilder()

                override fun append(value: CharSequence?): Appendable = apply { value?.forEach { append(it) } }

                override fun append(
                    value: CharSequence?,
                    start: Int,
                    end: Int,
                ): Appendable = append(value?.subSequence(start, end))

                override fun append(value: Char): Appendable =
                    apply {
                        if (value == '\n') {
                            stdout += line.toString()
                            line.setLength(0)
                        } else {
                            line.append(value)
                        }
                    }
            }
        private val relay = assertNotNull(SingleInstance.attach(config), "not attached")
        private val process = thread(isDaemon = true) { relay.use { it.pump(stdin, out, waitMillis) } }

        init {
            open += this
        }

        fun says(line: String) {
            toRelay.write("$line\n".toByteArray())
            toRelay.flush()
        }

        fun hears(): String = assertNotNull(stdout.poll(WAIT_SECONDS, TimeUnit.SECONDS), "the agent was told nothing")

        fun exits() {
            process.join(WAIT_SECONDS * 1_000)
            assertFalse(process.isAlive, "still up, attached to nothing")
        }

        override fun close() = toRelay.close()
    }

    @Test
    fun theNextCallIsAnsweredByTheClientThatTookTheLock() {
        val first = Client()
        val agent = Agent()
        agent.says(call(1))
        assertEquals(call(1), first.asked())
        first.answer(answer(1))
        assertEquals(answer(1), agent.hears())

        first.close()
        val second = Client()
        second.awaitAgent()
        agent.says(call(2))
        assertEquals(call(2), second.asked())
        second.answer(answer(2))
        assertEquals(answer(2), agent.hears())
    }

    /** What is said between the two is kept, and in order. */
    @Test
    fun whatIsAskedWhileThereIsNoClientWaitsForTheNext() {
        val first = Client()
        val agent = Agent()
        first.close()
        val second = Client(hasEngine = false)
        second.awaitTurnedAway()
        (1..3).forEach { agent.says(call(it)) }
        second.hasEngine = true
        assertEquals((1..3).map(::call), List(3) { second.asked() })
    }

    /** Whether an `add_torrent` was carried out is not known, so it is said and not sent again. */
    @Test
    fun aCallInFlightIsAnsweredWithASentenceAndNotAskedAgain() {
        val first = Client()
        val agent = Agent()
        agent.says(call(7))
        first.asked()
        first.close()
        val told = agent.hears()
        assertContains(told, """"id":7""")
        assertContains(told, """"isError":true""")
        assertContains(told, "whether it was done is not known")
        Client().askedNothingMore()
    }

    /** An agent whose handshake fell between the two would have no tools at all. */
    @Test
    fun aHandshakeInFlightIsAskedOfTheNextClient() {
        val initialize = """{"jsonrpc":"2.0","id":0,"method":"initialize","params":{}}"""
        val first = Client()
        val agent = Agent()
        agent.says(initialize)
        first.asked()
        first.close()
        val second = Client()
        assertEquals(initialize, second.asked())
        second.answer(answer(0))
        assertEquals(answer(0), agent.hears())
    }

    /** The agent says nothing here: it is the silence in which the process used to stay up. */
    @Test
    fun withNoClientToFollowItExitsByItself() {
        val first = Client()
        val agent = Agent(waitMillis = 300)
        first.close()
        agent.exits()
    }

    @Test
    fun withNoClientToFollowWhatWasAskedIsRefused() {
        val first = Client()
        val agent = Agent(waitMillis = 1_000)
        first.close()
        agent.says(call(5))
        val told = agent.hears()
        assertContains(told, """"id":5""")
        assertContains(told, """"isError":true""")
        agent.exits()
    }

    private companion object {
        const val SECRET = "0123456789abcdef"
        const val WAIT_SECONDS = 10L
        const val QUIET_MILLIS = 500L

        fun call(id: Int) =
            """{"jsonrpc":"2.0","id":$id,"method":"tools/call","params":{"name":"list_torrents","arguments":{}}}"""

        fun answer(id: Int) = """{"jsonrpc":"2.0","id":$id,"result":{}}"""
    }
}

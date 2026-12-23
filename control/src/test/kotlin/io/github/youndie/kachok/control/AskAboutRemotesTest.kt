package io.github.youndie.kachok.control

import io.github.youndie.kachok.control.remote.RemoteAnswer
import io.github.youndie.kachok.control.remote.RemoteQuestion
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.file.Files
import kotlin.concurrent.thread
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/** The lock's word for `kachok remote`, between two ends that need not be of one release (B-218). */
class AskAboutRemotesTest {
    private val root = Files.createTempDirectory("kachok-ask-remotes")

    @AfterTest
    fun clean() {
        root.toFile().deleteRecursively()
    }

    /**
     * Whoever is at the port of the lock file, answering a caller's three lines with [answer], and then
     * hanging up as [andThen] says.
     */
    private fun answeredBy(
        answer: String,
        asked: MutableList<String> = mutableListOf(),
        andThen: (Socket) -> Unit = {},
    ): RemoteAnswer? =
        ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { server ->
            Files.write(root.resolve("instance"), listOf(server.localPort.toString(), "secret"))
            val answering =
                thread {
                    server.accept().use { socket ->
                        val reader = socket.getInputStream().bufferedReader()
                        repeat(3) { asked += reader.readLine() }
                        socket.getOutputStream().write(answer.encodeToByteArray())
                        andThen(socket)
                    }
                }
            SingleInstance.askAboutRemotes(root, RemoteQuestion.Revoke("3f")).also { answering.join(5_000) }
        }

    @Test
    fun aClientThatDoesNotKnowTheWordHangsUp() {
        val asked = mutableListOf<String>()
        val refused = assertIs<RemoteAnswer.Refused>(answeredBy("kachok\n", asked))
        assertEquals(OLDER, refused.why)
        assertEquals(listOf("secret", "remote", """{"type":"revoke","id":"3f"}"""), asked)
    }

    @Test
    fun aConnectionThatBreaksIsAnOlderClientOnlyAfterItSaidWhoItIs() {
        // Long enough for the greeting to be read: a reset throws away what was not.
        val reset = { socket: Socket ->
            Thread.sleep(300)
            socket.setSoLinger(true, 0)
        }
        assertEquals(OLDER, assertIs<RemoteAnswer.Refused>(answeredBy("kachok\n", andThen = reset)).why)
        assertNull(answeredBy("", andThen = reset))
    }

    @Test
    fun aClientThatGreetsAndSaysNothingIsNotWaitedFor() {
        val started = TimeSource.Monotonic.markNow()
        val refused = answeredBy("kachok\n") { it.getInputStream().read() }
        assertEquals(OLDER, assertIs<RemoteAnswer.Refused>(refused).why)
        assertTrue(started.elapsedNow() in 1.seconds..15.seconds, "${started.elapsedNow()}")
    }

    @Test
    fun aClientThatLetsNobodyInSaysWhereTheSwitchIs() {
        assertNotNull(SingleInstance.claim(root, emptyList())).use {
            val refused = assertIs<RemoteAnswer.Refused>(SingleInstance.askAboutRemotes(root, RemoteQuestion.Code))
            assertEquals(
                "the kachok that is running lets no remotes in: turn on Remote control in its window, " +
                    "or stop it and start kachok serve --remote",
                refused.why,
            )
        }
    }

    @Test
    fun somebodyElseOnThePortIsNobody() {
        assertNull(answeredBy("HTTP/1.1 400 Bad Request\n"))
        assertNull(answeredBy(""))
    }

    @Test
    fun anAnswerOfAnotherReleaseIsSaidAndNotThrown() {
        val refused = assertIs<RemoteAnswer.Refused>(answeredBy("kachok\n{\"type\":\"renamed\"}\n"))
        assertContains(refused.why, "cannot read")
        val newer =
            assertIs<RemoteAnswer.Refused>(answeredBy("kachok\n{\"type\":\"refused\",\"why\":\"no\",\"until\":3}\n"))
        assertEquals("no", newer.why)
    }

    @Test
    fun aQuestionThisClientDoesNotKnowIsRefusedInWords() {
        assertNotNull(SingleInstance.claim(root, emptyList())).use {
            val (port, secret) = Files.readAllLines(root.resolve("instance"))
            Socket(InetAddress.getLoopbackAddress(), port.toInt()).use { socket ->
                socket.getOutputStream().write("$secret\nremote\n{\"type\":\"rename\"}\n".encodeToByteArray())
                val reader = socket.getInputStream().bufferedReader()
                assertEquals("kachok", reader.readLine())
                assertContains(reader.readLine(), "is older than this command")
            }
        }
    }

    private companion object {
        const val OLDER = "the kachok that is running is older than this command and does not know it; start it again"
    }
}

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

/** The lock's word for `kachok remote`, between two ends that need not be of one release (B-218). */
class AskAboutRemotesTest {
    private val root = Files.createTempDirectory("kachok-ask-remotes")

    @AfterTest
    fun clean() {
        root.toFile().deleteRecursively()
    }

    /** Whoever is at the port of the lock file, answering a caller's three lines with [answer]. */
    private fun answeredBy(
        answer: String,
        asked: MutableList<String> = mutableListOf(),
    ): RemoteAnswer? =
        ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { server ->
            Files.write(root.resolve("instance"), listOf(server.localPort.toString(), "secret"))
            val answering =
                thread {
                    server.accept().use { socket ->
                        val reader = socket.getInputStream().bufferedReader()
                        repeat(3) { asked += reader.readLine() }
                        socket.getOutputStream().write(answer.encodeToByteArray())
                    }
                }
            SingleInstance.askAboutRemotes(root, RemoteQuestion.Revoke("3f")).also { answering.join(5_000) }
        }

    @Test
    fun aClientThatDoesNotKnowTheWordHangsUp() {
        val asked = mutableListOf<String>()
        val refused = assertIs<RemoteAnswer.Refused>(answeredBy("kachok\n", asked))
        assertContains(refused.why, "is older than this command")
        assertEquals(listOf("secret", "remote", """{"type":"revoke","id":"3f"}"""), asked)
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
}

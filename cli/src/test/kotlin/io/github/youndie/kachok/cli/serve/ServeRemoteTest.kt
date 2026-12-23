package io.github.youndie.kachok.cli.serve

import com.google.zxing.common.BitMatrix
import com.google.zxing.qrcode.decoder.Decoder
import io.github.youndie.kachok.cli.Cli
import io.github.youndie.kachok.control.remote.HomeNetwork
import io.github.youndie.kachok.control.remote.QrCode
import io.github.youndie.kachok.wire.PairingLink
import io.github.youndie.kachok.wire.Reply
import io.github.youndie.kachok.wire.Request
import io.github.youndie.kachok.wire.Version
import kotlinx.serialization.json.Json
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URI
import java.net.http.HttpClient
import java.net.http.WebSocket
import java.nio.charset.Charset
import java.nio.file.Files
import java.util.concurrent.CompletionStage
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * `kachok serve --remote`, by what a person sees and what a phone does with it
 * ([B-200](../../../../../../../../../../docs/backlog/B-200-serve-remote-prints-how-to-pair.md)).
 */
class ServeRemoteTest {
    private val root = Files.createTempDirectory("kachok-serve-remote")
    private val config = root.resolve("config")
    private val json = Json { ignoreUnknownKeys = true }
    private val http = HttpClient.newHttpClient()

    /** Where a phone would find this computer; a machine with no network still has itself. */
    private val addresses = HomeNetwork.addresses().take(1).ifEmpty { listOf("127.0.0.1") }

    @AfterTest
    fun clean() {
        http.shutdownNow()
        root.toFile().deleteRecursively()
    }

    private fun options(remote: Boolean) =
        ServeOptions(root, port = 0, peerPort = 0, dht = false, allowedOrigins = emptySet(), remote = remote)

    /** The port of this computer's identity, as an earlier run would have left it. */
    private fun atPort(port: Int) {
        val file = Files.createDirectories(config.resolve("remote")).resolve("instance.properties")
        Files.writeString(file, "instanceId=${"0f".repeat(16)}\nport=$port\n")
    }

    private fun freePort(): Int = ServerSocket(0).use { it.localPort }

    private class Text : Appendable {
        private val written = StringBuffer()

        override fun append(text: CharSequence?): Appendable = apply { written.append(text) }

        override fun append(
            text: CharSequence?,
            start: Int,
            end: Int,
        ): Appendable = apply { written.append(text, start, end) }

        override fun append(char: Char): Appendable = apply { written.append(char) }

        override fun toString(): String = written.toString()
    }

    /** `serve` until [body] is done with what it printed once [last] was on the terminal. */
    private fun <T> serving(
        remote: Boolean = true,
        last: String,
        isTerminal: Boolean = false,
        addresses: List<String> = this.addresses,
        body: (String) -> T,
    ): T {
        val out = Text()
        val err = Text()
        val command =
            thread {
                try {
                    Serve.run(options(remote), out, err, config, isTerminal) { addresses }
                } catch (stopped: InterruptedException) {
                    // As a signal would, which is the only end it has.
                }
            }
        try {
            val deadline = System.nanoTime() + 20_000_000_000
            while (last !in out.toString()) {
                assertTrue(System.nanoTime() < deadline, "'$last' was never printed. out: $out err: $err")
                Thread.sleep(20)
            }
            return body(out.toString())
        } finally {
            command.interrupt()
            command.join(20_000)
            assertFalse(command.isAlive, "it did not stop")
        }
    }

    /** What a phone's camera reads off the printed lines, whichever way round they are drawn. */
    private fun scanned(
        printed: String,
        inColour: Boolean = false,
    ): PairingLink {
        val lines =
            printed
                .lines()
                .map { it.replace(Regex("\u001B\\[[0-9;]*m"), "") }
                .filter { line -> line.isNotEmpty() && line.all { it in " █▀▄" } }
        val size = lines.first().length - 2 * QrCode.BORDER
        assertTrue(lines.all { it.length == lines.first().length }, "a border all the way round")
        assertEquals(size + 2 * QrCode.BORDER, lines.size * 2 - 1, "a border above and below")
        assertTrue(lines.last().all { it == if (inColour) ' ' else '▀' }, "nothing is drawn under the border")

        fun isDrawn(
            column: Int,
            row: Int,
        ): Boolean = lines[row / 2][column].let { it == '█' || it == if (row % 2 == 0) '▀' else '▄' }
        for (at in 0..<size + 2 * QrCode.BORDER) {
            for (depth in 0..<QrCode.BORDER) {
                assertEquals(!inColour, isDrawn(at, depth), "the border above is light")
                assertEquals(!inColour, isDrawn(depth, at), "the border on the left is light")
            }
        }
        val matrix = BitMatrix(size)
        for (row in 0..<size) {
            for (column in 0..<size) {
                if (isDrawn(column + QrCode.BORDER, row + QrCode.BORDER) == inColour) matrix.set(column, row)
            }
        }
        return assertNotNull(PairingLink.parse(Decoder().decode(matrix).text))
    }

    private inner class Phone(
        link: PairingLink,
    ) : WebSocket.Listener,
        AutoCloseable {
        private val told = LinkedBlockingQueue<String>()
        private val text = StringBuilder()
        private val socket =
            http
                .newWebSocketBuilder()
                .buildAsync(URI.create("ws://${link.hosts.first()}:${link.port}"), this)
                .get(10, TimeUnit.SECONDS)

        override fun onText(
            socket: WebSocket,
            data: CharSequence,
            last: Boolean,
        ): CompletionStage<*>? {
            text.append(data)
            if (last) {
                told += text.toString()
                text.clear()
            }
            socket.request(1)
            return null
        }

        fun ask(request: Request): Reply {
            socket.sendText(json.encodeToString<Request>(request), true).get(10, TimeUnit.SECONDS)
            return json.decodeFromString<Reply>(assertNotNull(told.poll(10, TimeUnit.SECONDS), "no answer to $request"))
        }

        override fun close() = socket.abort()
    }

    @Test
    fun aPhoneIsLetInWithWhatWasPrintedAndAgainAfterARestart() {
        atPort(freePort())
        val (link, paired) =
            serving(last = "works once") { printed ->
                val link = scanned(printed)
                assertEquals(addresses, link.hosts)
                assertContains(printed, "kachok: remotes may connect to ${addresses.single()}:${link.port}\n")
                assertContains(printed, "the code ${link.code.take(4)}-${link.code.drop(4)}\n")
                assertContains(printed, Regex("works once and for 1[12][0-9] seconds"))
                Phone(link).use { phone ->
                    val paired = assertIs<Reply.Paired>(phone.ask(Request.Pair(link.code, "Pixel", Version.CURRENT)))
                    assertIs<Reply.Welcome>(phone.ask(Request.Hello(paired.deviceId, paired.token, Version.CURRENT)))
                    link to paired
                }
            }
        serving(last = "works once") { printed ->
            val again = scanned(printed)
            assertEquals(link.port, again.port, "the phone knows no other")
            assertTrue(link.code != again.code)
            Phone(link).use { phone ->
                assertIs<Reply.Welcome>(phone.ask(Request.Hello(paired.deviceId, paired.token, Version.CURRENT)))
            }
        }
    }

    @Test
    fun onATerminalBothColoursAreSaidOutright() {
        atPort(freePort())
        serving(last = "works once", isTerminal = true) { printed ->
            assertEquals(addresses, scanned(printed, inColour = true).hosts)
            val drawn = printed.lines().filter { '█' in it }
            assertTrue(drawn.all { it.startsWith("\u001B[30;107m") && it.endsWith("\u001B[0m") })
        }
    }

    @Test
    fun everyAddressIsPrinted() {
        atPort(freePort())
        serving(last = "works once", addresses = listOf("192.168.0.20", "10.0.0.7")) { printed ->
            val link = scanned(printed)
            assertEquals(listOf("192.168.0.20", "10.0.0.7"), link.hosts)
            assertContains(printed, "192.168.0.20:${link.port} or 10.0.0.7:${link.port}\n")
        }
    }

    /** A machine with containers on it: every bridge is a private address, and a code holds eight. */
    @Test
    fun withMoreAddressesThanTheCodeHoldsItCarriesTheFirstAndTheRestArePrinted() {
        atPort(freePort())
        val many = List(12) { "172.$it.100.100" }
        serving(last = "works once", addresses = many) { printed ->
            assertEquals(many.take(8), scanned(printed).hosts)
            assertTrue(many.all { "$it:" in printed })
        }
    }

    @Test
    fun onNoNetworkItSaysSoAndShowsNoCode() {
        atPort(freePort())
        serving(last = "no network", addresses = emptyList()) { printed ->
            assertContains(printed, "no code to show")
            assertFalse("the code " in printed)
        }
    }

    @Test
    fun withoutTheOptionNothingOfItIsPrintedAndNothingIsWritten() {
        serving(remote = false, last = "no --origin given") { printed ->
            assertEquals(3, printed.trim().lines().size, printed)
            assertFalse("remotes" in printed)
        }
        assertFalse(Files.exists(config), "it has nothing to keep")
    }

    @Test
    fun aTakenPortEndsTheCommandWithTheSystemsSentence() {
        ServerSocket(0, 1, InetAddress.getByName("0.0.0.0")).use { taken ->
            atPort(taken.localPort)
            val out = Text()
            val err = Text()
            assertEquals(1, Serve.run(options(remote = true), out, err, config, isTerminal = false) { addresses })
            assertContains(
                err.toString(),
                Regex("kachok: remotes cannot connect to port ${taken.localPort}: .*[Aa]ddress already in use"),
            )
            assertFalse("the code " in out.toString())
        }
    }

    @Test
    fun aWordAfterTheOptionIsAUsageError() {
        val err = Text()
        assertEquals(2, Cli.run(listOf("serve", "--remote", "please"), Text(), err))
        assertContains(err.toString(), "unknown option 'please'")
    }

    /** A container has no locale: its stdout is ASCII, and the terminal it ends at is not. */
    @Test
    fun whereTheBlocksCannotBeWrittenTheyAreWrittenAsUtf8() {
        fun written(charset: Charset): ByteArray {
            val bytes = ByteArrayOutputStream()
            PairingPrint.into(PrintStream(bytes, true, charset)).append("█▀▄")
            return bytes.toByteArray()
        }
        assertEquals("█▀▄", written(Charsets.US_ASCII).toString(Charsets.UTF_8))
        assertEquals("█▀▄", written(Charsets.UTF_8).toString(Charsets.UTF_8))
        val console = Charset.forName("IBM866")
        assertEquals("█▀▄", written(console).toString(console))
    }

    /** What a person is waiting for does not stay in a buffer that nothing after it would empty. */
    @Test
    fun whatIsWrittenAsUtf8LeavesTheBufferAtOnce() {
        val bytes = ByteArrayOutputStream()
        PairingPrint.into(PrintStream(BufferedOutputStream(bytes), false, Charsets.US_ASCII)).append("█\n")
        assertEquals("█\n", bytes.toString(Charsets.UTF_8))
    }
}

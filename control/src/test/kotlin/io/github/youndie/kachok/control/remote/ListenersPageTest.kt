package io.github.youndie.kachok.control.remote

import io.github.youndie.kachok.control.Fetches
import io.github.youndie.kachok.control.socket.Backend
import io.github.youndie.kachok.control.socket.WebPage
import io.github.youndie.kachok.control.socket.WebSocketServer
import io.github.youndie.kachok.engine.io.EngineDispatchers
import io.github.youndie.kachok.engine.runtime.TorrentSet
import io.github.youndie.kachok.wire.Reply
import io.github.youndie.kachok.wire.Request
import io.github.youndie.kachok.wire.Version
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import java.io.ByteArrayOutputStream
import java.net.Socket
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.GZIPOutputStream
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/**
 * The page at the remotes' port: what a browser is sent, and which page's socket is let in
 * ([B-252](../../../../../../../../../../docs/backlog/B-252-the-listener-serves-a-page.md)).
 */
class ListenersPageTest {
    private val root = Files.createTempDirectory("kachok-page")
    private val dispatchers = EngineDispatchers()
    private val scope = CoroutineScope(dispatchers.io + SupervisorJob())
    private val set = TorrentSet(dispatchers, scope)
    private val codes = PairingCodes()
    private val devices = RemoteDevices(root.resolve("devices"))
    private val identity = RemoteIdentity.of(root.resolve("instance.properties"))
    private val backend =
        Backend(set, scope, Fetches.of(set, scope, dispatchers), { root }, tick = 50.milliseconds).also { it.start() }
    private val open = mutableListOf<AutoCloseable>()

    private val program = ByteArray(300_000) { (it * 31).toByte() }
    private val packed =
        ByteArrayOutputStream().also { GZIPOutputStream(it).use { out -> out.write(program) } }.toByteArray()

    private val typed =
        mapOf(
            "a.js" to "text/javascript; charset=utf-8",
            "b.mjs" to "text/javascript; charset=utf-8",
            "c.css" to "text/css; charset=utf-8",
            "d.json" to "application/json",
            "e.svg" to "image/svg+xml",
            "f.png" to "image/png",
            "g.ico" to "image/x-icon",
        )

    private val directory: Path =
        Files.createDirectories(root.resolve("page")).also {
            Files.writeString(it.resolve("index.html"), "<p>kachok</p>")
            Files.write(it.resolve("app.wasm"), program)
            Files.write(it.resolve("app.wasm.gz"), packed)
            Files.createDirectories(it.resolve("font"))
            Files.writeString(it.resolve("font/a.ttf"), "face")
            Files.writeString(it.resolve("notes"), "plain")
            typed.keys.forEach { name -> Files.writeString(it.resolve(name), "") }
        }
    private val page = assertNotNull(WebPage.at(directory))

    @AfterTest
    fun clean() {
        open.asReversed().forEach { it.close() }
        set.close()
        scope.cancel()
        dispatchers.close()
        root.toFile().deleteRecursively()
    }

    private fun listen(
        guard: WebSocketServer.Guard = WebSocketServer.Guard(),
        page: WebPage? = this.page,
    ): RemoteListener =
        RemoteListener(RemoteListener.bound(port = 0), codes, devices, identity, "study-pc", scope, guard) { backend }
            .also {
                open += it
                it.page = page
            }

    private class Answer(
        bytes: ByteArray,
    ) {
        private val end = bytes.toString(Charsets.ISO_8859_1).indexOf("\r\n\r\n")
        private val lines = bytes.decodeToString(0, end).split("\r\n")
        val status = lines.first().removePrefix("HTTP/1.1 ")
        val headers = lines.drop(1).associate { it.substringBefore(": ").lowercase() to it.substringAfter(": ") }
        val body = bytes.copyOfRange(end + 4, bytes.size)
    }

    private fun RemoteListener.get(
        path: String,
        vararg headers: String,
        method: String = "GET",
        host: String = "127.0.0.1:$port",
    ): Answer =
        Socket("127.0.0.1", port).use {
            it.soTimeout = 20_000
            val lines = listOf("$method $path HTTP/1.1", "Host: $host", *headers)
            it.getOutputStream().write(lines.joinToString("\r\n", postfix = "\r\n\r\n").encodeToByteArray())
            Answer(it.getInputStream().readAllBytes())
        }

    private fun RemoteListener.client(): RawClient = RawClient(port).also { open += it }

    private fun RemoteListener.address(host: String = "127.0.0.1") = "$host:$port"

    private fun RawClient.enter(): Reply.Paired {
        send(Request.Pair(codes.show().value, "Browser", Version.CURRENT))
        val paired = expect<Reply.Paired>()
        send(Request.Hello(paired.deviceId, paired.token, Version.CURRENT))
        expect<Reply.Welcome>()
        return paired
    }

    // ---- the files

    @Test
    fun itsFilesComeWithTheirTypes() {
        val listener = listen()
        val index = listener.get("/")
        assertEquals("200 OK", index.status)
        assertEquals("<p>kachok</p>", index.body.decodeToString())
        assertEquals("text/html; charset=utf-8", index.headers["content-type"])
        assertEquals("13", index.headers["content-length"])
        assertEquals("close", index.headers["connection"])
        assertContentEquals(index.body, listener.get("/index.html?again").body)

        val whole = listener.get("/app.wasm")
        assertEquals("application/wasm", whole.headers["content-type"])
        assertNull(whole.headers["content-encoding"])
        assertContentEquals(program, whole.body)
        assertEquals("font/ttf", listener.get("/font/a.ttf").headers["content-type"])
        assertEquals("application/octet-stream", listener.get("/notes").headers["content-type"])
        // Told not to guess, a browser runs no script and applies no style that is not called one.
        for ((name, type) in typed) assertEquals(type, listener.get("/$name").headers["content-type"], name)
    }

    @Test
    fun aBrowserThatTakesItCompressedIsSentItSo() {
        val answer = listen().get("/app.wasm", "Accept-Encoding: gzip, deflate")
        assertEquals("gzip", answer.headers["content-encoding"])
        assertEquals("application/wasm", answer.headers["content-type"], "the type is the file's and not the packing's")
        assertEquals("${packed.size}", answer.headers["content-length"])
        assertEquals("Accept-Encoding", answer.headers["vary"])
        assertContentEquals(packed, answer.body)
        assertNull(
            listen().get("/", "Accept-Encoding: gzip").headers["content-encoding"],
            "nothing compressed is beside it",
        )
    }

    @Test
    fun whatABrowserHasIsNotSentAgain() {
        val listener = listen()
        val first = listener.get("/app.wasm")
        val tag = assertNotNull(first.headers["etag"])
        assertEquals("no-cache", first.headers["cache-control"], "it asks each time, or an update is never seen")
        val again = listener.get("/app.wasm", "If-None-Match: $tag")
        assertEquals("304 Not Modified", again.status)
        assertEquals(0, again.body.size)
        val packed = listener.get("/app.wasm", "Accept-Encoding: gzip", "If-None-Match: $tag")
        assertEquals("200 OK", packed.status)
        assertTrue(tag.matches(Regex("\"[0-9a-f]+\"")), tag)
        assertEquals("${tag.dropLast(1)}-gz\"", packed.headers["etag"])
        assertEquals("200 OK", listener.get("/", "If-None-Match: $tag").status)

        Files.write(directory.resolve("app.wasm"), program.reversedArray())
        listener.page = WebPage.at(directory)
        assertNotEquals(tag, listener.get("/app.wasm").headers["etag"], "of the same size, and another file")
    }

    @Test
    fun aHeadIsTheAnswerWithoutTheFile() {
        val answer = listen().get("/app.wasm", method = "HEAD")
        assertEquals("200 OK", answer.status)
        assertEquals("${program.size}", answer.headers["content-length"])
        assertEquals(0, answer.body.size)
    }

    @Test
    fun whatIsNotOfThePageIsNotThere() {
        val listener = listen()
        listOf("/devices", "/../instance.properties", "/..%2Finstance.properties", "/font", "/app.wasm.gz", "", "//")
            .forEach {
                assertEquals("404 Not Found", listener.get(it).status, it)
            }
        assertEquals("There is no such file here.\n", listener.get("/devices").body.decodeToString())
        val post = listener.get("/", method = "POST")
        assertEquals("405 Method Not Allowed", post.status)
        assertEquals("GET, HEAD", post.headers["allow"])
        assertEquals("This page is only read.\n", post.body.decodeToString())
        assertNull(WebPage.at(directory.resolve("font")), "a directory without an index is no page")
    }

    @Test
    fun aFileThatIsGoneIsNotHalfAnAnswer() {
        Files.delete(directory.resolve("font/a.ttf"))
        val listener = listen()
        listener.client().use {
            it.raw("GET /font/a.ttf HTTP/1.1\r\nHost: ${listener.address()}\r\n\r\n")
            assertNull(it.next())
        }
    }

    @Test
    fun noOtherSiteMayFrameItAndItRunsNoScriptButItsOwn() {
        val listener = listen()
        val headers = listener.get("/").headers
        val policy = headers.getValue("content-security-policy").split("; ")
        assertContains(policy, "default-src 'none'")
        assertContains(policy, "script-src 'self' 'wasm-unsafe-eval'")
        assertContains(policy, "frame-ancestors 'none'")
        assertContains(policy, "connect-src 'self' ws://${listener.address()}")
        assertEquals("DENY", headers["x-frame-options"])
        assertEquals("nosniff", headers["x-content-type-options"])
        assertEquals("no-referrer", headers["referrer-policy"])
    }

    // ---- under which address, and from whom

    /** Whoever owns a name can point it at this computer, and their page would be of the same origin. */
    @Test
    fun underANameThereIsNoPage() {
        val listener = listen()
        listOf(
            "study-pc.lan",
            "evil.example:${listener.port}",
            "",
            "1.2.3",
            "1.2.3.4.5",
            "1.2.3.256",
            "1.2.3.4:x",
            "1.2.3.4:65536",
            "1.2.3.4:-1",
            "1.2.3.+4",
            "1.2.3.0004",
        ).forEach { assertEquals("421 Misdirected Request", listener.get("/", host = it).status, it) }
        assertContains(listener.get("/", host = "study-pc.lan").body.decodeToString(), "at the address kachok shows")
        listOf("localhost:${listener.port}", "192.168.0.20", "0.0.0.0:80", "255.255.255.255:65535")
            .forEach { assertEquals("200 OK", listener.get("/", host = it).status, it) }
    }

    @Test
    fun thePageOfThisPortIsAskedWhoItIsAndLetIn() {
        val listener = listen()
        val stranger = listener.client().shake(listener.address(), "http://${listener.address()}")
        stranger.send(Request.SetLimits(downloadBytesPerSecond = 1))
        assertContains(stranger.expect<Reply.Refused>().why, "say who you are first")

        val browser = listener.client().shake(listener.address(), "http://${listener.address()}")
        browser.enter()
        browser.expect<Reply.State>()
    }

    @Test
    fun aPageOfAnotherOriginIsForbidden() {
        val listener = listen()
        val here = listener.address()
        listOf(
            here to "http://evil.example",
            here to "https://$here",
            here to "http://127.0.0.1",
            here to "http://${listener.address("localhost")}",
            here to "null",
            "evil.example:${listener.port}" to "http://evil.example:${listener.port}",
        ).forEach { (host, origin) ->
            val client = listener.client()
            client.ask(host, origin)
            assertContains(client.answer(), "403 Forbidden", message = "$origin at $host")
        }
    }

    // ---- whose place it takes

    @Test
    fun whoeverFetchesThePageKeepsNoPhoneOut() {
        val guard = WebSocketServer.Guard()
        assertEquals(60.seconds, guard.fetching)
        assertEquals(24, guard.fetchingAtOnce)
        // Larger than what the two systems keep on the way, so that whoever does not read holds the sender up.
        Files.write(directory.resolve("large"), ByteArray(24 * 1024 * 1024))
        val listener =
            listen(WebSocketServer.Guard(time = 60.seconds, atOnce = 1, fetching = 60.seconds), WebPage.at(directory))
        val slow = List(8) { listener.slow() }
        assertEquals("200 OK", listener.get("/").status)
        listener.client().shake().enter()
        slow.forEach { assertTrue(it.isStillSent()) }
    }

    @Test
    fun aReaderThatStopsIsHungUpOnAndTheOldestLosesItsPlace() {
        Files.write(directory.resolve("large"), ByteArray(24 * 1024 * 1024))
        val large = WebPage.at(directory)
        val started = TimeSource.Monotonic.markNow()
        val late = listen(WebSocketServer.Guard(time = 10.milliseconds, fetching = 1.seconds), large).slow()
        Thread.sleep(1_500)
        assertFalse(late.isStillSent())
        assertTrue(started.elapsedNow() < 20.seconds)

        val listener = listen(WebSocketServer.Guard(fetching = 60.seconds, fetchingAtOnce = 2), large)
        val slow = List(3) { listener.slow() }
        assertEquals(listOf(false, true, true), slow.map { it.isStillSent() })
    }

    @Test
    fun aFileThatWasSentTakesNobodysPlace() {
        Files.write(directory.resolve("large"), ByteArray(24 * 1024 * 1024))
        // Of more places than two, because the last one is given back a moment after the browser has the file.
        val listener = listen(WebSocketServer.Guard(fetching = 60.seconds, fetchingAtOnce = 4), WebPage.at(directory))
        val slow = listener.slow()
        repeat(12) { assertEquals("200 OK", listener.get("/").status) }
        assertTrue(slow.isStillSent())
    }

    /** Somebody who was sent the first line of a large file and has not read on. */
    private fun RemoteListener.slow(): Slow = Slow(port).also { open += it }

    private class Slow(
        port: Int,
    ) : AutoCloseable {
        private val socket =
            Socket("127.0.0.1", port).also {
                it.soTimeout = 20_000
                it.getOutputStream().write("GET /large HTTP/1.1\r\nHost: 127.0.0.1\r\n\r\n".encodeToByteArray())
                assertEquals("HTTP/1.1 200 OK", it.getInputStream().readNBytes(15).decodeToString())
            }

        /** Whether the rest of it comes. */
        fun isStillSent(): Boolean =
            try {
                socket.getInputStream().readAllBytes().size > 24 * 1024 * 1024
            } catch (reset: java.io.IOException) {
                false
            }

        override fun close(): Unit = socket.close()
    }

    // ---- off

    @Test
    fun withoutAPageThePortIsWhatItWas() {
        val listener = listen(page = null)
        val answer = listener.get("/")
        assertEquals("426 Upgrade Required", answer.status)
        assertEquals("kachok speaks WebSocket on this port, not HTTP.\n", answer.body.decodeToString())
        assertEquals("${answer.body.size}", answer.headers["content-length"])
        val client = listener.client()
        client.ask(listener.address(), "http://${listener.address()}")
        assertContains(client.answer(), "403 Forbidden")
    }

    @Test
    fun takenAwayTheBrowsersAreToldGoodbyeAndThePhonesAreNot() {
        val listener = listen()
        val browser = listener.client().shake(listener.address(), "http://${listener.address()}")
        browser.enter()
        val phone = listener.client().shake()
        phone.enter()
        val greeting = listener.client().shake(listener.address(), "http://${listener.address()}")

        listener.page = null
        assertTrue(browser.untilTheEnd().all { it is Reply.State })
        assertEquals("the remote in a browser was turned off", browser.closeReason)
        greeting.send(Request.Pair(codes.show().value, "Late", Version.CURRENT))
        val paired = greeting.expect<Reply.Paired>()
        greeting.send(Request.Hello(paired.deviceId, paired.token, Version.CURRENT))
        assertEquals(emptyList(), greeting.untilTheEnd())
        assertEquals(1008, greeting.closeCode)
        phone.expect<Reply.State>()
        assertEquals(3, devices.devices.value.size, "a browser is a device still")
    }
}

package io.github.youndie.kachok.ui.session

import io.github.youndie.kachok.wire.Reply
import io.github.youndie.kachok.wire.Request
import io.github.youndie.kachok.wire.Snapshot
import io.github.youndie.kachok.wire.Version
import kotlinx.serialization.json.Json
import java.net.ServerSocket
import java.net.URI
import java.net.http.HttpClient
import java.net.http.WebSocket
import java.util.concurrent.CompletionStage
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.random.Random
import kotlin.test.assertIs
import kotlin.test.assertNotNull

/**
 * A port nobody has, and nobody is given: the systems hand out those above 32 767, so one of theirs is
 * somebody else's by the time a test that closed it opens it again.
 */
internal fun freePort(): Int =
    generateSequence { Random.nextInt(20_000, 32_000) }.first { port ->
        runCatching { ServerSocket(port).close() }.isSuccess
    }

/** A phone that shares nothing with the listener but messages: the JDK's own client. */
internal class PhoneSocket(
    port: Int,
    /** Where the page is from that it speaks for, when it is a browser. */
    origin: String? = null,
) : WebSocket.Listener,
    AutoCloseable {
    private val json = Json { ignoreUnknownKeys = true }
    private val http = HttpClient.newHttpClient()
    private val told = LinkedBlockingQueue<String>()
    private val text = StringBuilder()
    private val socket =
        http
            .newWebSocketBuilder()
            .apply { origin?.let { header("Origin", it) } }
            .buildAsync(URI.create("ws://127.0.0.1:$port"), this)
            .get(10, TimeUnit.SECONDS)

    /** The other side ended it, or the connection broke. */
    @Volatile
    var isOver = false
        private set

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

    override fun onClose(
        socket: WebSocket,
        code: Int,
        reason: String,
    ): CompletionStage<*>? {
        isOver = true
        return null
    }

    override fun onError(
        socket: WebSocket,
        error: Throwable,
    ) {
        isOver = true
    }

    private fun ask(request: Request): Reply {
        socket.sendText(json.encodeToString<Request>(request), true).get(10, TimeUnit.SECONDS)
        return json.decodeFromString(assertNotNull(told.poll(10, TimeUnit.SECONDS), "no answer to $request"))
    }

    fun offer(code: String): Reply = ask(Request.Pair(code, "Pixel 8", Version.CURRENT))

    fun hello(phone: Reply.Paired): Reply = ask(Request.Hello(phone.deviceId, phone.token, Version.CURRENT))

    /** In, by [code]: a device from here on. */
    fun pair(code: String): Reply.Paired {
        val paired = assertIs<Reply.Paired>(offer(code))
        assertIs<Reply.Welcome>(hello(paired))
        return paired
    }

    /** What the computer last said there is, once it answers [until]. */
    fun awaitSnapshot(until: (Snapshot) -> Boolean): Snapshot {
        while (true) {
            val reply = json.decodeFromString<Reply>(assertNotNull(told.poll(10, TimeUnit.SECONDS), "no snapshot"))
            if (reply is Reply.State && until(reply.snapshot)) return reply.snapshot
        }
    }

    fun send(request: Request) {
        socket.sendText(json.encodeToString<Request>(request), true).get(10, TimeUnit.SECONDS)
    }

    override fun close() {
        socket.abort()
        http.shutdownNow()
    }
}

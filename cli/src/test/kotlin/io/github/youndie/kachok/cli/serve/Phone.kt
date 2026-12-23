package io.github.youndie.kachok.cli.serve

import io.github.youndie.kachok.wire.Reply
import io.github.youndie.kachok.wire.Request
import io.github.youndie.kachok.wire.Snapshot
import kotlinx.serialization.json.Json
import java.net.URI
import java.net.http.HttpClient
import java.net.http.WebSocket
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.test.assertNotNull

/** A client of either socket that is not this repository's: the JDK's own. */
internal class Phone(
    host: String,
    port: Int,
) : WebSocket.Listener,
    AutoCloseable {
    private val json = Json { ignoreUnknownKeys = true }
    private val http = HttpClient.newHttpClient()
    private val told = LinkedBlockingQueue<String>()
    private val text = StringBuilder()
    private val closed = CompletableFuture<Int>()
    private val socket =
        http.newWebSocketBuilder().buildAsync(URI.create("ws://$host:$port"), this).get(10, TimeUnit.SECONDS)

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

    fun say(request: Request) {
        socket.sendText(json.encodeToString<Request>(request), true).get(10, TimeUnit.SECONDS)
    }

    private fun next(why: String): Reply =
        json.decodeFromString<Reply>(assertNotNull(told.poll(10, TimeUnit.SECONDS), why))

    fun ask(request: Request): Reply {
        say(request)
        return next("no answer to $request")
    }

    /** The first snapshot that is as [expected], out of those that come. */
    fun state(
        what: String,
        expected: (Snapshot) -> Boolean,
    ): Snapshot {
        val deadline = System.nanoTime() + 10_000_000_000
        while (System.nanoTime() < deadline) {
            val reply = next("$what: nothing more came")
            if (reply is Reply.State && expected(reply.snapshot)) return reply.snapshot
        }
        throw AssertionError("$what: no snapshot was like that")
    }

    /** The code of the close it is sent, while nothing more is read. */
    fun closedWith(): Int = closed.get(10, TimeUnit.SECONDS)

    override fun onClose(
        socket: WebSocket,
        code: Int,
        reason: String,
    ): CompletionStage<*>? {
        closed.complete(code)
        return null
    }

    override fun close() {
        socket.abort()
        http.shutdownNow()
    }
}

/** What a command printed, readable while it is still printing. */
internal class Text : Appendable {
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

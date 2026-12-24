package io.github.youndie.kachok.remote.net

import io.github.youndie.kachok.wire.Reply
import io.github.youndie.kachok.wire.Request
import io.github.youndie.kachok.wire.Snapshot
import io.github.youndie.kachok.wire.Version
import io.ktor.server.application.install
import io.ktor.server.cio.CIO
import io.ktor.server.engine.embeddedServer
import io.ktor.server.routing.routing
import io.ktor.server.websocket.DefaultWebSocketServerSession
import io.ktor.server.websocket.WebSockets
import io.ktor.server.websocket.webSocket
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

/** The computer's end of the socket: every connection does what [script] says, told which one it is, from 1. */
internal class Computer(
    private val script: suspend DefaultWebSocketServerSession.(Int) -> Unit,
) : AutoCloseable {
    private val opened = AtomicInteger()
    private val closed = AtomicInteger()

    /** Every `hello` that was read, in order. */
    val hellos: MutableList<Request.Hello> = CopyOnWriteArrayList()

    val pairs: MutableList<Request.Pair> = CopyOnWriteArrayList()

    val connections: Int get() = opened.get()
    val openNow: Int get() = opened.get() - closed.get()

    private val server =
        embeddedServer(CIO, port = 0, host = "127.0.0.1") {
            install(WebSockets)
            routing {
                webSocket("/") {
                    val number = opened.incrementAndGet()
                    try {
                        script(number)
                    } finally {
                        closed.incrementAndGet()
                    }
                }
            }
        }.start()

    val port: Int =
        runBlocking {
            server.engine
                .resolvedConnectors()
                .first()
                .port
        }

    fun pairing(vararg hosts: String = arrayOf("127.0.0.1")): Pairing =
        Pairing(hosts.toList(), port, "phone-1", "secret", "desk")

    suspend fun DefaultWebSocketServerSession.readHello() {
        hellos += JSON.decodeFromString<Request>((incoming.receive() as Frame.Text).readText()) as Request.Hello
    }

    suspend fun DefaultWebSocketServerSession.readPair() {
        pairs += JSON.decodeFromString<Request>((incoming.receive() as Frame.Text).readText()) as Request.Pair
    }

    suspend fun DefaultWebSocketServerSession.readRequest(): Request =
        JSON.decodeFromString<Request>((incoming.receive() as Frame.Text).readText())

    suspend fun DefaultWebSocketServerSession.welcome() {
        readHello()
        say(Reply.Welcome("desk", Version.CURRENT))
    }

    suspend fun DefaultWebSocketServerSession.say(reply: Reply): Unit =
        send(Frame.Text(JSON.encodeToString<Reply>(reply)))

    suspend fun DefaultWebSocketServerSession.snapshot(sequence: Long): Unit =
        say(Reply.State(Snapshot(sequence = sequence)))

    override fun close(): Unit = server.stop(gracePeriodMillis = 0, timeoutMillis = 0)

    private companion object {
        val JSON = Json { encodeDefaults = true }
    }
}

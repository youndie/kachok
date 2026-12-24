package io.github.youndie.kachok.control.socket

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.thread
import kotlin.concurrent.withLock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlin.time.toJavaDuration

/**
 * A WebSocket server on loopback, and nothing else on loopback.
 *
 * **Bound to `127.0.0.1` and not to `0.0.0.0`**, which is the owner's security decision: the client
 * is a page on this machine, there is no authentication, and a socket on every interface with no
 * authentication is a torrent client anybody on the network can drive.
 *
 * **And an `Origin` check, which is not authentication.** "Localhost only" reads as "only this
 * machine's own programs" and is not that: a WebSocket is exempt from the same-origin rule that
 * keeps an ordinary request from crossing into `127.0.0.1`, so a page on any site somebody visits
 * can open `ws://127.0.0.1:<port>` and remove their torrents *with their data*. Refusing an `Origin`
 * this server did not expect refuses other people's pages, not the person — a browser sets the
 * header itself and a page cannot forge it. Non-browser clients send no `Origin` at all and are
 * allowed: they are already on this machine and already the person
 * ([B-40](../../../../../../../../docs/backlog/B-40-wasmjs-ui-is-a-client-of-the-headless-engine.md)).
 */
public class WebSocketServer internal constructor(
    private val server: ServerSocket,
    /**
     * Origins a browser may connect from. Empty means no browser may — every non-browser client
     * still can, which is what a `curl` or the JDK's client is.
     */
    private val allowedOrigins: Set<String>,
    /** What a connection may do before it has said who it is; null where nobody is asked. */
    private val guard: Guard?,
    /** How long a client may take nothing it is sent. */
    private val patience: Duration = PATIENCE,
    /** What a browser that opens this port is shown, and whose socket is let in; null for none. */
    private val page: () -> WebPage? = { null },
    private val onConnection: (Connection) -> Unit,
) : AutoCloseable {
    /** The loopback socket, where whoever connects is already the person. */
    public constructor(
        port: Int = 0,
        allowedOrigins: Set<String> = emptySet(),
        onConnection: (Connection) -> Unit,
    ) : this(
        server = ServerSocket(port, BACKLOG, InetAddress.getLoopbackAddress()),
        allowedOrigins = allowedOrigins,
        guard = null,
        onConnection = onConnection,
    )

    /**
     * What a stranger gets: [time] to say who they are, messages and a request head of [bytes], and
     * a place among [atOnce].
     *
     * **The oldest loses its place and not the newest.** A program that opens connections and says
     * nothing would otherwise hold every place for as long as it cared to, and a phone needs one for
     * a few milliseconds.
     */
    internal class Guard(
        val time: Duration = 5.seconds,
        val bytes: Int = 4 * 1024,
        val atOnce: Int = 8,
        /**
         * For one file of the page: megabytes, over whatever Wi-Fi there is. Whoever fetches one has said what they
         * want, so they are not among the strangers and take nobody's place there.
         */
        val fetching: Duration = 60.seconds,
        val fetchingAtOnce: Int = 24,
    )

    public val port: Int get() = server.localPort

    private val connections = ConcurrentHashMap.newKeySet<Connection>()
    private val strangers = ArrayDeque<Connection>()
    private val fetching = ArrayDeque<Connection>()

    @Volatile
    private var accepting: Thread? = null

    public fun start() {
        thread(isDaemon = true, name = "kachok-ws-accept") {
            while (!server.isClosed) {
                val socket =
                    try {
                        server.accept()
                    } catch (closed: IOException) {
                        return@thread
                    }
                val connection = Connection(socket)
                connections += connection
                // Closed between the accept and the line above: nobody would close this one.
                if (server.isClosed) connection.close()
                if (guard != null) admit(connection, guard)
                thread(isDaemon = true, name = "kachok-ws-${socket.port}") {
                    try {
                        serve(connection, socket)
                    } finally {
                        connection.close()
                        connections -= connection
                        proved(connection)
                        connection.onClose()
                    }
                }
            }
        }.also { accepting = it }
    }

    private fun admit(
        connection: Connection,
        guard: Guard,
    ) {
        connection.allow(guard.time)
        synchronized(strangers) {
            strangers += connection
            if (strangers.size > guard.atOnce) strangers.removeFirst().close()
        }
        Thread.startVirtualThread {
            while (connection.isStranger) {
                val left = connection.timeLeft
                if (left <= Duration.ZERO) {
                    connection.close()
                    return@startVirtualThread
                }
                Thread.sleep(left.toJavaDuration())
            }
        }
    }

    private fun proved(connection: Connection) {
        synchronized(strangers) {
            strangers -= connection
            fetching -= connection
        }
    }

    /** From a stranger to somebody who is sent a file, with the time and the places of those. */
    private fun fetches(
        connection: Connection,
        guard: Guard,
    ) {
        connection.allow(guard.fetching)
        synchronized(strangers) {
            strangers -= connection
            fetching += connection
            if (fetching.size > guard.fetchingAtOnce) fetching.removeFirst().close()
        }
    }

    private fun serve(
        connection: Connection,
        socket: Socket,
    ) {
        val input = BufferedInputStream(socket.getInputStream())
        try {
            val output = socket.getOutputStream()
            val request = readRequest(input)
            val key = request.headers["sec-websocket-key"]
            val page = page()
            if (key == null) {
                if (page == null) {
                    // A sentence rather than hanging up: somebody who opens this port in a browser's
                    // address bar deserves to be told what it is.
                    return WebPage.say(
                        output,
                        "426 Upgrade Required",
                        "kachok speaks WebSocket on this port, not HTTP.",
                    )
                }
                if (guard != null) fetches(connection, guard)
                return page.answer(request, output)
            }
            val origin = request.headers["origin"]
            val host = request.headers["host"].orEmpty()
            connection.isOfPage = page != null && origin == "http://$host" && WebPage.isAddress(host)
            if (origin != null && origin !in allowedOrigins && !connection.isOfPage) {
                output.write(
                    (
                        "HTTP/1.1 403 Forbidden\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                    ).encodeToByteArray(),
                )
                output.flush()
                return
            }
            output.write(
                (
                    "HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\n" +
                        "Connection: Upgrade\r\nSec-WebSocket-Accept: ${WebSocket.accept(key)}\r\n\r\n"
                ).encodeToByteArray(),
            )
            output.flush()

            connection.startWriting()
            onConnection(connection)
            pump(connection, input)
        } catch (tooLarge: WebSocket.TooLargeException) {
            // The one protocol error a person can cause, with a torrent of a size nobody expected.
            connection.finish(MESSAGE_TOO_BIG, tooLarge.message.orEmpty())
            try {
                drain(input)
            } catch (ended: IOException) {
                // It hung up, or did not and was hung up on.
            }
        } catch (ended: IOException) {
            // A client that went away is the normal way one of these ends.
        }
    }

    /**
     * Reads frames until the client goes, handling everything that is not a message itself.
     *
     * Fragmentation is reassembled here rather than handed up: a browser is allowed to split a
     * message across frames whenever it likes, and a reader that treated the first fragment as the
     * message would work for every small snapshot and fail on the one large one.
     */
    private fun pump(
        connection: Connection,
        input: BufferedInputStream,
    ) {
        val assembling = ByteArrayOutputStream()
        var assemblingText = false
        while (true) {
            val frame = WebSocket.readFrame(input, limit = connection.limit) ?: return
            // It was told goodbye. What it still says is read, so that the goodbye arrives, and not heard.
            if (connection.isFinishing && frame.opcode != WebSocket.OPCODE_CLOSE) continue
            when (frame.opcode) {
                WebSocket.OPCODE_PING -> {
                    connection.send(WebSocket.OPCODE_PONG, frame.payload)
                }

                WebSocket.OPCODE_PONG -> {}

                WebSocket.OPCODE_CLOSE -> {
                    // Echoed, which is what closes a connection cleanly instead of leaving the
                    // browser to time out and report a network error to its console.
                    connection.finish(NORMAL_CLOSURE)
                    drain(input)
                    return
                }

                WebSocket.OPCODE_TEXT, WebSocket.OPCODE_BINARY -> {
                    assemblingText = frame.opcode == WebSocket.OPCODE_TEXT
                    assembling.reset()
                    assembling.write(frame.payload)
                    if (frame.fin) deliver(connection, assembling, assemblingText)
                }

                WebSocket.OPCODE_CONTINUATION -> {
                    val size = assembling.size().toLong() + frame.payload.size
                    if (size > connection.limit) throw WebSocket.TooLargeException(connection.limit)
                    assembling.write(frame.payload)
                    if (frame.fin) deliver(connection, assembling, assemblingText)
                }

                else -> {
                    throw WebSocket.ProtocolException("unknown opcode ${frame.opcode}")
                }
            }
        }
    }

    /**
     * What is still on its way from a client that was told goodbye, read and dropped until it hangs
     * up. Closing over unread bytes resets the connection, and a reset takes the goodbye with it.
     */
    private fun drain(input: BufferedInputStream) {
        val dropped = ByteArray(DROPPED_AT_ONCE)
        do {
            val read = input.read(dropped)
        } while (read >= 0)
    }

    private fun deliver(
        connection: Connection,
        assembling: ByteArrayOutputStream,
        text: Boolean,
    ) {
        val message = assembling.toByteArray()
        assembling.reset()
        // Binary is not part of this protocol and saying so beats ignoring it: a client sending
        // binary has misunderstood something, and silence is the slowest way to find out.
        if (text) connection.onMessage(message.decodeToString()) else connection.finish(UNSUPPORTED_DATA)
    }

    private fun readRequest(input: BufferedInputStream): RequestHead {
        val headers = mutableMapOf<String, String>()
        var line = readLine(input) ?: throw IOException("no request line")
        val first = line
        var size = line.length
        while (true) {
            line = readLine(input) ?: break
            size += line.length
            if (guard != null && size > guard.bytes) throw IOException("a request head ran past ${guard.bytes} bytes")
            if (line.isEmpty()) break
            val colon = line.indexOf(':')
            if (colon > 0) {
                headers[line.take(colon).trim().lowercase()] = line.drop(colon + 1).trim()
            }
            if (headers.size > MAX_HEADERS) throw IOException("too many headers")
        }
        return RequestHead(first, headers)
    }

    private fun readLine(input: BufferedInputStream): String? {
        val line = StringBuilder()
        while (true) {
            val byte = input.read()
            if (byte < 0) return if (line.isEmpty()) null else line.toString()
            if (byte == '\n'.code) return line.toString().removeSuffix("\r")
            line.append(byte.toChar())
            if (line.length > MAX_LINE) throw IOException("a header line ran past $MAX_LINE bytes")
        }
    }

    /**
     * Nobody new, and everybody who is here is told goodbye. The port is free when this returns: Linux
     * keeps the socket for as long as the thread that accepts is inside `accept`, and closing it wakes
     * that thread and does not wait for it (B-224).
     */
    override fun close() {
        try {
            server.close()
        } catch (ignored: IOException) {
            // Closing a socket that is already shut is not news.
        }
        connections.forEach { it.finish(GOING_AWAY) }
        try {
            accepting?.join(LET_GO.toJavaDuration())
        } catch (interrupted: InterruptedException) {
            Thread.currentThread().interrupt()
        }
    }

    /**
     * One connected client, written to from a thread of its own.
     *
     * Whoever sends hands over what is to be sent and goes on: one client that stopped reading — a
     * phone asleep in a pocket — would otherwise hold up the snapshots of all the others. Of
     * snapshots only the newest is kept, so what waits for a slow client does not grow.
     */
    public inner class Connection internal constructor(
        private val socket: Socket,
    ) {
        /** What it says, on the thread that reads it. */
        internal var onMessage: (String) -> Unit = {}

        /** Once, when it is over, whoever ended it. */
        internal var onClose: () -> Unit = {}

        /** The longest message, and the longest frame, that is read from it. */
        @Volatile
        internal var limit: Long = guard?.bytes?.toLong() ?: WebSocket.MAX_FRAME
            private set

        @Volatile
        internal var isStranger: Boolean = guard != null
            private set

        /** The page of this server speaks here, and not a program. */
        @Volatile
        internal var isOfPage: Boolean = false

        /** The address of this computer that it reached. */
        internal val localAddress: InetAddress get() = socket.localAddress

        @Volatile
        private var until = TimeSource.Monotonic.markNow()

        internal val timeLeft: Duration get() = -until.elapsedNow()

        private val lock = ReentrantLock()
        private val changed = lock.newCondition()
        private val waiting = ArrayDeque<Outgoing>()
        private var newest: Outgoing? = null
        private var writingSince: TimeMark? = null
        private var finishing = false

        internal val isFinishing: Boolean get() = lock.withLock { finishing }

        /** From here on it has [time] to say who it is. */
        internal fun allow(time: Duration) {
            until = TimeSource.Monotonic.markNow() + time
        }

        /** It said who it is: no deadline any more, and messages of [bytes]. */
        internal fun prove(bytes: Long) {
            limit = bytes
            isStranger = false
            proved(this)
        }

        internal fun sendText(text: String): Unit = send(WebSocket.OPCODE_TEXT, text.encodeToByteArray())

        internal fun send(
            opcode: Int,
            payload: ByteArray,
        ): Unit =
            lock.withLock {
                if (finishing) return
                // Answers to a client that does not read them. It asked for each, so it can stop.
                if (waiting.size == MAX_WAITING) return close()
                waiting += Outgoing(opcode, payload)
                changed.signal()
            }

        /** The state as it is now, in place of one that has not been sent yet. */
        internal fun offer(state: ByteArray): Unit =
            lock.withLock {
                if (finishing) return
                if ((writingSince?.elapsedNow() ?: Duration.ZERO) > patience) return close()
                newest = Outgoing(WebSocket.OPCODE_TEXT, state)
                changed.signal()
            }

        /**
         * A close with its [code], after what was sent before it, and then nothing more in either
         * direction. A client that does not hang up itself is hung up on [GOODBYE] later.
         */
        internal fun finish(
            code: Int,
            reason: String = "",
        ) {
            lock.withLock {
                if (finishing) return
                finishing = true
                waiting += Outgoing(WebSocket.OPCODE_CLOSE, WebSocket.closing(code, reason))
                changed.signal()
            }
            Thread.startVirtualThread {
                Thread.sleep(GOODBYE.toJavaDuration())
                close()
            }
        }

        internal fun close() {
            try {
                socket.close()
            } catch (ignored: IOException) {
                // Closing a socket that is already shut is not news.
            }
            lock.withLock { changed.signalAll() }
        }

        internal fun startWriting() {
            Thread.ofVirtual().name("kachok-ws-write-${socket.port}").start {
                try {
                    val output = socket.getOutputStream()
                    while (true) {
                        val next = next() ?: break
                        WebSocket.writeFrame(output, next.opcode, next.payload)
                        if (next.opcode == WebSocket.OPCODE_CLOSE) {
                            socket.shutdownOutput()
                            break
                        }
                    }
                } catch (gone: IOException) {
                    close()
                }
            }
        }

        /** What to write next, waiting for it; null once the socket is closed. */
        private fun next(): Outgoing? =
            lock.withLock {
                writingSince = null
                while (waiting.isEmpty() && newest == null && !socket.isClosed) changed.await()
                if (socket.isClosed) return null
                writingSince = TimeSource.Monotonic.markNow()
                waiting.removeFirstOrNull() ?: newest.also { newest = null }
            }
    }

    private class Outgoing(
        val opcode: Int,
        val payload: ByteArray,
    )

    private companion object {
        const val BACKLOG = 8
        const val MAX_HEADERS = 64
        const val MAX_LINE = 8 * 1024
        const val MAX_WAITING = 64
        const val DROPPED_AT_ONCE = 8 * 1024
        const val NORMAL_CLOSURE = 1000
        const val GOING_AWAY = 1001
        const val UNSUPPORTED_DATA = 1003
        const val MESSAGE_TOO_BIG = 1009
        val PATIENCE = 5.seconds
        val GOODBYE = 1.seconds

        /** How long [close] waits for the port: a busy computer took up to 20 ms. */
        val LET_GO = 1.seconds
    }
}

package io.github.youndie.kachok.control.remote

import io.github.youndie.kachok.wire.Reply
import io.github.youndie.kachok.wire.Request
import kotlinx.serialization.json.Json
import java.io.DataInputStream
import java.io.EOFException
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import kotlin.test.assertEquals
import kotlin.test.assertIs

/**
 * A client that may do what no client should: claim a length it never sends, split a message for
 * ever, say nothing, and read nothing. The JDK's would refuse to.
 */
internal class RawClient(
    port: Int,
    address: String = "127.0.0.1",
    receiveBuffer: Int? = null,
) : AutoCloseable {
    private val json = Json { ignoreUnknownKeys = true }
    private val socket =
        Socket().apply {
            receiveBuffer?.let { receiveBufferSize = it }
            connect(InetSocketAddress(address, port), 5_000)
            soTimeout = 20_000
        }
    private val input = DataInputStream(socket.getInputStream().buffered())
    private val output = socket.getOutputStream()

    /** What it was told last, as it was written. */
    var lastText: String = ""
        private set

    /** The code of the close it was sent, once there was one. */
    var closeCode: Int? = null
        private set
    var closeReason: String = ""
        private set

    fun raw(text: String) {
        output.write(text.encodeToByteArray())
        output.flush()
    }

    fun shake(
        host: String = "x",
        origin: String? = null,
    ): RawClient {
        ask(host, origin)
        val head = generateSequence { line() }.takeWhile { it.isNotEmpty() }.toList()
        assertEquals("HTTP/1.1 101 Switching Protocols", head.first())
        return this
    }

    fun ask(
        host: String,
        origin: String?,
    ) {
        val from = origin?.let { "Origin: $it\r\n" }.orEmpty()
        raw(
            "GET / HTTP/1.1\r\nHost: $host\r\n${from}Upgrade: websocket\r\nSec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==\r\n\r\n",
        )
    }

    /** The first line of an answer that is not a WebSocket's. */
    fun answer(): String = line()

    private fun line(): String =
        buildString {
            while (true) {
                val next = input.readByte().toInt().toChar()
                if (next == '\n') break
                if (next != '\r') append(next)
            }
        }

    /** A frame's head, with whatever length it claims, and as much of a payload as is given. */
    fun frame(
        opcode: Int,
        payload: ByteArray,
        fin: Boolean = true,
        claims: Long = payload.size.toLong(),
    ) {
        val head = mutableListOf(((if (fin) 0x80 else 0) or opcode).toByte())
        when {
            claims < 126 -> {
                head += (0x80 or claims.toInt()).toByte()
            }

            claims <= 0xFFFF -> {
                head += (0x80 or 126).toByte()
                head += (claims shr 8).toByte()
                head += claims.toByte()
            }

            else -> {
                head += (0x80 or 127).toByte()
                (56 downTo 0 step 8).forEach { head += (claims shr it).toByte() }
            }
        }
        // A mask of zeroes is a mask, and leaves the payload readable in a dump.
        output.write(head.toByteArray() + ByteArray(4) + payload)
        output.flush()
    }

    fun send(text: String): Unit = frame(TEXT, text.encodeToByteArray())

    fun send(request: Request): Unit = send(json.encodeToString<Request>(request))

    /** The next thing it was told, or null when the other side hung up, however it did. */
    fun next(): Reply? {
        try {
            while (true) {
                val opcode = input.readUnsignedByte() and 0x0F
                val short = input.readUnsignedByte()
                val length =
                    when (short) {
                        126 -> input.readUnsignedShort()
                        127 -> input.readLong().toInt()
                        else -> short
                    }
                val payload = ByteArray(length).also(input::readFully)
                when (opcode) {
                    TEXT -> {
                        lastText = payload.decodeToString()
                        return json.decodeFromString<Reply>(lastText)
                    }

                    CLOSE -> {
                        closeCode = (payload[0].toInt() and 0xFF shl 8) or (payload[1].toInt() and 0xFF)
                        closeReason = payload.decodeToString(startIndex = 2)
                    }
                }
            }
        } catch (still: SocketTimeoutException) {
            throw AssertionError("neither told anything nor hung up on", still)
        } catch (over: EOFException) {
            return null
        } catch (reset: IOException) {
            return null
        }
    }

    inline fun <reified T : Reply> expect(): T = assertIs<T>(next())

    /** Everything it is told until it is hung up on. */
    fun untilTheEnd(): List<Reply> = generateSequence { next() }.toList()

    override fun close(): Unit = socket.close()

    companion object {
        const val CONTINUATION = 0
        const val TEXT = 1
        const val CLOSE = 8
        const val PING = 9
    }
}

package io.github.youndie.kachok.control

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.io.BufferedReader
import java.io.Flushable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.Socket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** One connection to a running client, after it has said that it has an engine. */
internal class McpLink(
    private val socket: Socket,
    private val incoming: BufferedReader,
    private val outgoing: OutputStream,
) {
    /** The next frame from the client, or null when it has gone. */
    fun receive(): String? =
        try {
            incoming.readLine()
        } catch (gone: IOException) {
            null
        }

    /** A client that has gone is not reported here: [receive] is at the same socket and ends. */
    @Synchronized
    fun send(line: String) {
        try {
            outgoing.write("$line\n".encodeToByteArray())
            outgoing.flush()
        } catch (gone: IOException) {
            close()
        }
    }

    fun finishSending() {
        try {
            if (!socket.isClosed) socket.shutdownOutput()
        } catch (ignored: IOException) {
            // Already gone, and [receive] ends on its own.
        }
    }

    fun close() {
        try {
            socket.close()
        } catch (ignored: IOException) {
            // Closing a socket that is already shut is not news.
        }
    }
}

/**
 * An MCP session running in the client that was already up: the agent's frames go in, that
 * client's answers come back, and no engine is built in this process
 * ([B-117](../../../../../../../../../docs/backlog/B-117-one-client-for-the-window-and-the-agent.md)).
 *
 * **The session outlives the client it runs in**
 * ([B-269](../../../../../../../../../docs/backlog/B-269-an-attached-agent-outlives-its-engine.md)). A
 * headless client gives its engine to a window that starts, and the agents attached to it are carried on
 * to that window by [again]. The server keeps nothing from `initialize`, so nothing has to be said twice.
 */
public class McpRelay internal constructor(
    first: McpLink,
    /** Another connection to whoever holds the lock now, or null while nobody with an engine does. */
    private val again: () -> McpLink?,
) : AutoCloseable {
    private val state = Any()

    /** Null while the client has gone and no other has been found. Guarded by [state], as the next three are. */
    private var link: McpLink? = first

    /** Requests a client has been sent and has not answered, by id. */
    private val asked = LinkedHashMap<JsonElement, Request>()

    /** Frames no client has been sent. */
    private val unsent = ArrayDeque<String>()
    private var agentLeft = false

    /**
     * Carries frames both ways, and returns when the agent's [input] closes, or when the client has gone and
     * no other was found in [waitMillis].
     *
     * **[input] is read on a daemon thread, and is left behind there when no client is found.** A read of
     * stdin cannot be interrupted, and closing the socket does not wake it: that is how this process used to
     * stay up, attached to nothing, until the agent's next frame failed.
     */
    public fun pump(
        input: InputStream,
        out: Appendable,
        waitMillis: Long = NEXT_CLIENT_MILLIS,
        tell: (String) -> Unit = {},
    ) {
        val over = CountDownLatch(1)
        thread(isDaemon = true, name = "kachok-mcp-relay-stdin") {
            try {
                input.bufferedReader().useLines { lines -> lines.forEach { if (it.isNotBlank()) carry(it) } }
            } catch (gone: IOException) {
                // A pipe that broke is an agent that left.
            }
            // **Half-closed, and not closed.** An agent that says goodbye right after a request is still owed
            // the answer: the client reads the end of this direction, finishes what it owes and closes the other.
            synchronized(state) {
                agentLeft = true
                link
            }?.finishSending()
            // Bounded: a client that neither answers nor closes must not keep this process after its agent.
            if (!over.await(SingleInstance.GOODBYE_MILLIS, TimeUnit.MILLISECONDS)) close()
        }
        try {
            var client = synchronized(state) { link }
            while (client != null) {
                answersFrom(client, out)
                client.close()
                lost().forEach { out.frame(refusal(it, STOPPED)) }
                client = nextClient(waitMillis)
                if (client != null) tell("the client this was attached to has gone; attached to the one in its place")
            }
            synchronized(state) { unsent.mapNotNull(::requestIn).filter { it.isToolCall } }
                .forEach { out.frame(refusal(it, NOBODY)) }
        } finally {
            over.countDown()
        }
    }

    private fun answersFrom(
        client: McpLink,
        out: Appendable,
    ) {
        while (true) {
            val line = client.receive() ?: return
            idIn(line)?.let { id -> synchronized(state) { asked.remove(id) } }
            out.frame(line)
        }
    }

    /** From the agent to the client, or kept for the next one. */
    private fun carry(line: String) {
        // Written outside the lock: a client that is slow to read must not hold up its own answers.
        synchronized(state) {
            link?.also { note(line) } ?: run {
                unsent += line
                null
            }
        }?.send(line)
    }

    private fun note(line: String) {
        requestIn(line)?.let { asked[it.id] = it }
    }

    /**
     * The client has gone. The tool calls it did not answer, for the agent to be told; what else it did not
     * answer changes nothing in a client, and is asked of the next one.
     */
    private fun lost(): List<Request> =
        synchronized(state) {
            link = null
            val (calls, questions) = asked.values.partition { it.isToolCall }
            asked.clear()
            unsent.addAll(0, questions.map { it.line })
            // With the agent gone the link was closed on a client that is there and slow, and that is no stop.
            if (agentLeft) emptyList() else calls
        }

    private fun nextClient(waitMillis: Long): McpLink? {
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(waitMillis)
        while (!synchronized(state) { agentLeft }) {
            again()?.let {
                handOver(it)
                return it
            }
            if (System.nanoTime() >= deadline) return null
            Thread.sleep(POLL_MILLIS)
        }
        return null
    }

    /** What was kept goes first and in order: [link] is set once there is nothing left, and [carry] waits for that. */
    private fun handOver(client: McpLink) {
        while (true) {
            val line =
                synchronized(state) {
                    unsent.removeFirstOrNull()?.also(::note) ?: run {
                        link = client
                        if (agentLeft) client.finishSending()
                        null
                    }
                } ?: return
            client.send(line)
        }
    }

    override fun close() {
        synchronized(state) { link }?.close()
    }

    private class Request(
        val id: JsonElement,
        val isToolCall: Boolean,
        val line: String,
    )

    private companion object {
        /** The same ten seconds `kachok mcp` gives a window that has the lock and no engine yet. */
        const val NEXT_CLIENT_MILLIS = 10_000L
        const val POLL_MILLIS = 100L

        const val STOPPED =
            "The kachok that was doing this has stopped, and whether it was done is not known. " +
                "Ask list_torrents before asking for it again."
        const val NOBODY = "The kachok this was attached to has stopped and no other has started. This was not done."

        fun Appendable.frame(line: String) {
            append(line).append('\n')
            (this as? Flushable)?.flush()
        }

        /** The frame as an object, or null: what is not one is the server's to refuse, and is carried as it is. */
        fun objectIn(line: String): JsonObject? =
            try {
                Json.parseToJsonElement(line) as? JsonObject
            } catch (unreadable: SerializationException) {
                null
            }

        fun idIn(line: String): JsonElement? = objectIn(line)?.get("id")

        fun requestIn(line: String): Request? {
            val frame = objectIn(line) ?: return null
            val method = (frame["method"] as? JsonPrimitive)?.contentOrNull
            return frame["id"]?.let { Request(it, method == "tools/call", line) }
        }

        /** In the shape of every other refusal: a tool's result, with the sentence and `isError`. */
        fun refusal(
            request: Request,
            sentence: String,
        ): String =
            buildJsonObject {
                put("jsonrpc", "2.0")
                put("id", request.id)
                putJsonObject("result") {
                    putJsonArray("content") {
                        addJsonObject {
                            put("type", "text")
                            put("text", sentence)
                        }
                    }
                    put("isError", true)
                }
            }.toString()
    }
}

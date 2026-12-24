package io.github.youndie.kachok.remote.net

import io.github.youndie.kachok.wire.Refusal
import io.github.youndie.kachok.wire.Reply
import io.github.youndie.kachok.wire.Request
import io.github.youndie.kachok.wire.Version
import io.ktor.client.plugins.websocket.DefaultClientWebSocketSession
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocketSession
import io.ktor.websocket.Frame
import io.ktor.websocket.close
import io.ktor.websocket.readText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * The phone's end of the `:wire` socket
 * ([B-203](../../../../../../../../../../docs/backlog/B-203-the-module-the-phone-s-app-is.md)).
 *
 * It is let in, it listens, and it sends what a person asks for ([Connection.Connected.line]).
 */
public class BackendClient(
    private val localNetwork: LocalNetwork = LocalNetwork.Open,
    private val timing: Timing = Timing(),
) : Backend,
    AutoCloseable {
    /** How long this end waits, for each thing it waits for. */
    public class Timing(
        /** For the whole of connecting and being let in. */
        public val answer: Duration = 5.seconds,
        /** For the next frame of a connection that sends one every second: a phone that changed networks is told nothing. */
        public val silence: Duration = 10.seconds,
        /** Before the first retry. Each that brings nothing waits twice as long as the one before it. */
        public val retry: Duration = 1.seconds,
        public val longestRetry: Duration = 15.seconds,
    )

    private val http = directClient { install(WebSockets) }
    private val dialling = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val json = Json { ignoreUnknownKeys = true }

    override fun connection(pairing: Pairing): Flow<Connection> =
        flow {
            var wait = timing.retry
            emit(Connection.Connecting)
            while (true) {
                val ended = if (localNetwork.isPermitted()) attempt(pairing) else Connection.NotPermitted
                emit(ended)
                if (ended is Connection.Refused && ended.reason in FINAL) return@flow
                // Only after a connection that was one, so a computer that hangs up on everybody is not
                // asked every second for ever.
                if (ended is Connection.Connecting) wait = timing.retry
                delay(wait)
                wait = (wait * 2).coerceAtMost(timing.longestRetry)
            }
        }

    /**
     * The new pairing is handed over once the computer has said welcome to it. An answer to `pair` that
     * got here and nothing after it is no pairing yet, and the caller still has the one it had.
     */
    override suspend fun pair(request: PairingRequest): PairingAnswer {
        if (!localNetwork.ask()) return PairingAnswer.NotPermitted
        var session: DefaultClientWebSocketSession? = null
        try {
            return withTimeoutOrNull(timing.answer) {
                firstToAnswer(request.hosts, request.port)?.let {
                    session = it
                    it.pair(request)
                }
            } ?: PairingAnswer.Unanswered
        } finally {
            session?.hangUp()
        }
    }

    private suspend fun DefaultClientWebSocketSession.pair(request: PairingRequest): PairingAnswer? {
        val ask = Request.Pair(request.code, request.phone, Version.CURRENT, request.deviceId)
        val paired =
            when (val answer = answerTo(ask) { it is Reply.Paired }) {
                is Reply.Paired -> answer
                is Reply.Refused -> return PairingAnswer.Refused(answer.why)
                else -> return null
            }
        val pairing = Pairing(request.hosts, request.port, paired.deviceId, paired.token, paired.name)
        return when (val answer = greet(pairing)) {
            is Reply.Welcome -> PairingAnswer.Paired(pairing)
            is Reply.Refused -> PairingAnswer.Refused(answer.why)
            else -> null
        }
    }

    /** One connection from its beginning to its end, and what is so after it. */
    private suspend fun FlowCollector<Connection>.attempt(pairing: Pairing): Connection {
        var session: DefaultClientWebSocketSession? = null
        // Asked before the socket: one that was just closed takes what it will never send.
        val going = Job()
        try {
            val answer =
                withTimeoutOrNull(timing.answer) {
                    firstToAnswer(pairing.hosts, pairing.port)?.let {
                        session = it
                        it.greet(pairing)
                    }
                }
            return when (answer) {
                is Reply.Welcome -> {
                    val open = checkNotNull(session)
                    val line = Line { request -> going.isActive && open.say(request) }
                    emit(Connection.Connected(answer.name, snapshot = null, line))
                    follow(open, answer.name, line)
                    Connection.Connecting
                }

                is Reply.Refused -> {
                    Connection.Refused(answer.reason, answer.why)
                }

                else -> {
                    Connection.Unanswered
                }
            }
        } finally {
            going.cancel()
            session?.hangUp()
        }
    }

    private suspend fun DefaultClientWebSocketSession.greet(pairing: Pairing): Reply? =
        answerTo(Request.Hello(pairing.deviceId, pairing.token, Version.CURRENT)) { it is Reply.Welcome }

    private suspend fun DefaultClientWebSocketSession.say(request: Request): Boolean =
        quietly { send(Frame.Text(json.encodeToString<Request>(request))) } != null

    /** The reply that [isAnswer], or a refusal; null when the connection ended without either. */
    private suspend fun DefaultClientWebSocketSession.answerTo(
        request: Request,
        isAnswer: (Reply) -> Boolean,
    ): Reply? {
        if (!say(request)) return null
        while (true) {
            val reply = next() ?: return null
            if (isAnswer(reply) || reply is Reply.Refused) return reply
        }
    }

    /**
     * Every answer, and every snapshot newer than the one before it. The count is of this connection: a computer that was
     * restarted begins again at one, and against the last connection's number everything it says would
     * be old.
     */
    private suspend fun FlowCollector<Connection>.follow(
        session: DefaultClientWebSocketSession,
        name: String,
        line: Line,
    ) {
        var newest = 0L
        while (true) {
            val reply = withTimeoutOrNull(timing.silence) { session.next() } ?: return
            when (reply) {
                is Reply.State -> {
                    if (reply.snapshot.sequence <= newest) continue
                    newest = reply.snapshot.sequence
                    emit(Connection.Connected(name, reply.snapshot, line))
                }

                is Reply.Added, is Reply.Refused -> {
                    emit(Connection.Answered(reply))
                }

                is Reply.Welcome, is Reply.Paired -> {
                    // Said once, before this.
                }
            }
        }
    }

    /** The next reply this side can read, or null when the connection has ended. */
    private suspend fun DefaultClientWebSocketSession.next(): Reply? {
        while (true) {
            val frame = quietly { incoming.receive() } ?: return null
            if (frame is Frame.Text) read(frame.readText())?.let { return it }
        }
    }

    /** Null for a reply of a newer computer: what this side needs has a name it knows. */
    private fun read(text: String): Reply? =
        try {
            json.decodeFromString<Reply>(text)
        } catch (unknown: IllegalArgumentException) {
            null
        }

    /**
     * A socket to the first of the addresses that takes one, all of them asked at once: one that is on
     * another network answers nothing for as long as anybody waits.
     *
     * The others are left to finish and are hung up on then. One that is cancelled half-way is a socket
     * that stays open at the computer's end with nobody to close it.
     */
    private suspend fun firstToAnswer(
        hosts: List<String>,
        port: Int,
    ): DefaultClientWebSocketSession? {
        val first = CompletableDeferred<DefaultClientWebSocketSession?>()
        val asked =
            hosts.map { host ->
                dialling.launch {
                    val session = quietly { http.webSocketSession(host = host, port = port) }
                    if (session != null && !first.complete(session)) session.hangUp()
                }
            }
        dialling.launch {
            asked.joinAll()
            first.complete(null)
        }
        try {
            return first.await()
        } catch (late: CancellationException) {
            first.complete(null)
            withContext(NonCancellable) { first.await()?.hangUp() }
            throw late
        }
    }

    /** Also when what asks for it was itself cancelled: the computer is told rather than left to notice. */
    private suspend fun DefaultClientWebSocketSession.hangUp(): Unit =
        withContext(NonCancellable) {
            withTimeoutOrNull(1.seconds) { quietly { close() } }
        }

    /**
     * Null when [act] failed. A session that was cancelled throws a cancellation, though nobody
     * cancelled this coroutine, which is why it is asked and not the exception.
     */
    @Suppress(
        "ktlint:kapkan:swallowed-failure",
        "a client engine throws what its platform does, and all of it means the connection is not there: Unanswered says so",
    )
    private suspend fun <T : Any> quietly(act: suspend () -> T): T? =
        try {
            act()
        } catch (failed: Exception) {
            currentCoroutineContext().ensureActive()
            null
        }

    override fun close() {
        dialling.cancel()
        http.close()
    }

    private companion object {
        /** Asking again with the same token, or with the same app, is the same question. */
        val FINAL = setOf(Refusal.NOT_PAIRED, Refusal.VERSION)
    }
}

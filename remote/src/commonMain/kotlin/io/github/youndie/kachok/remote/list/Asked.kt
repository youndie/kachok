package io.github.youndie.kachok.remote.list

import io.github.youndie.kachok.remote.net.Line
import io.github.youndie.kachok.wire.Reply
import io.github.youndie.kachok.wire.Request
import io.github.youndie.kachok.wire.Snapshot
import io.github.youndie.kachok.wire.wireName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/** What the computer said to a request, when that was not to do it. */
public class Answer(
    /** For the person: the computer's sentence, or that there was none. */
    public val why: String,
    /** What was asked. Null where the computer spoke of something that nobody waited for. */
    internal val to: Request? = null,
    /** The computer said nothing to it. */
    internal val isNone: Boolean = false,
)

/**
 * What this phone asked for and does not know yet whether it was done.
 *
 * The phone never draws what it asked for as if it were so: what is so is in a snapshot, and until one shows it, or a
 * refusal comes, or [within] is over, the request is in [waiting]. Nothing is sent again by itself: the second one
 * would be of a torrent that somebody else may have changed in between.
 */
internal class Asked(
    private val scope: CoroutineScope,
    private val within: Duration = 5.seconds,
    private val changed: () -> Unit,
) {
    private class Waiting(
        val request: Request,
        val deadline: Job,
    )

    private val asked = mutableListOf<Waiting>()

    val waiting: List<Request> get() = asked.map { it.request }

    var answer: Answer? = null
        private set

    /** Not while the same thing is waited for already: the control that asks for it waits too. */
    fun ask(
        line: Line,
        request: Request,
    ) {
        if (asked.any { it.request.about == request.about }) return
        // Lazy, because a line that is gone says so before this function has written the request down.
        val deadline =
            scope.launch(start = CoroutineStart.LAZY) {
                withTimeoutOrNull(within) { if (line.send(request)) awaitCancellation() }
                asked.removeAll { it.request === request }
                answer = Answer(UNANSWERED, request, isNone = true)
                changed()
            }
        asked += Waiting(request, deadline)
        changed()
        deadline.start()
    }

    /** Says what is done by now. Whoever calls this shows what came of it, together with [snapshot]. */
    fun see(snapshot: Snapshot): List<Request> {
        val done = asked.filter { it.request.isShownBy(snapshot) }
        // It was done after all, after the phone had said that there was no answer.
        val late = answer?.takeIf { it.isNone }?.to?.takeIf { it.isShownBy(snapshot) }
        settle(done)
        if (late != null) answer = null
        return done.map { it.request } + listOfNotNull(late)
    }

    /** Says which request it was the answer to. It may come late, after the phone had said that there was none. */
    fun hearAdded(): Request? {
        val done = asked.firstOrNull { it.request.isAdding }
        val late = answer?.takeIf { done == null && it.isNone && it.to?.isAdding == true }
        settle(listOfNotNull(done))
        if (late != null) answer = null
        changed()
        return done?.request ?: late?.to
    }

    /**
     * It names the kind of request and not its torrent, so of two that wait it is taken for the first. Where that was the
     * other's, a snapshot or the five seconds settle the one that is left. One about nothing that waits is said too:
     * files that could not be deleted are, after the torrent has gone.
     */
    fun hear(refused: Reply.Refused) {
        val refusedOne = asked.firstOrNull { it.request.wireName == refused.request }
        settle(listOfNotNull(refusedOne))
        answer = Answer(refused.why, refusedOne?.request)
        changed()
    }

    /**
     * The connection they were sent over is gone, and with it whatever would have been said. Whoever calls this shows
     * what came of it, together with that.
     */
    fun end() {
        val last = asked.lastOrNull() ?: return
        settle(asked.toList())
        answer = Answer(UNANSWERED, last.request, isNone = true)
    }

    fun dismiss() {
        answer = null
        changed()
    }

    private fun settle(done: List<Waiting>) {
        done.forEach { it.deadline.cancel() }
        asked.removeAll(done)
    }

    private companion object {
        const val UNANSWERED = "The computer did not answer."
    }
}

/** What two requests have to share for one to wait for the other: the torrent, or their kind when it has none. */
private val Request.about: Any
    get() = torrent ?: this::class

internal val Request.isAdding: Boolean get() = this is Request.AddMagnet || this is Request.AddTorrent

internal val Request.torrent: String?
    get() =
        when (this) {
            is Request.Pause -> infoHash
            is Request.Resume -> infoHash
            is Request.Remove -> infoHash
            is Request.RemoveWithData -> infoHash
            else -> null
        }

/** Whether it is so now, whoever did it. What was added is answered with a word of its own. */
private fun Request.isShownBy(snapshot: Snapshot): Boolean {
    val torrent = snapshot.torrents.firstOrNull { it.infoHash == torrent }
    return when (this) {
        is Request.Pause -> {
            torrent?.paused == true
        }

        is Request.Resume -> {
            torrent?.paused == false
        }

        is Request.Remove, is Request.RemoveWithData -> {
            torrent == null && snapshot.fetching.none { it.infoHash == this.torrent }
        }

        is Request.SetLimits -> {
            downloadBytesPerSecond in setOf(null, snapshot.downloadLimitBytesPerSecond) &&
                uploadBytesPerSecond in setOf(null, snapshot.uploadLimitBytesPerSecond) &&
                maxActiveDownloads in setOf(null, snapshot.maxActiveDownloads)
        }

        else -> {
            false
        }
    }
}

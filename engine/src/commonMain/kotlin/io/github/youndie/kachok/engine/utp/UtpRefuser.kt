package io.github.youndie.kachok.engine.utp

import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/**
 * Says no to a peer that dials over µTP (BEP 29), which this client does not speak.
 *
 * libtorrent, and so qBittorrent, dials µTP first and turns to TCP when that has failed. Silence
 * costs it three seconds of timeouts; an `ST_RESET` sends it to TCP at once
 * ([B-262](../../../../../../../../../../docs/backlog/B-262-a-utp-syn-is-refused-and-not-ignored.md)).
 *
 * Not thread-safe: it belongs to the one coroutine that reads the socket.
 */
public class UtpRefuser(
    private val clock: TimeSource = TimeSource.Monotonic,
) {
    private var windowStarted: TimeMark? = null
    private var refusedInWindow = 0

    /**
     * The reset that answers the [length] bytes in [datagram], or null when nothing should be sent.
     *
     * Only a SYN is answered. A reset that answered a reset would be two clients talking for ever,
     * and data for a connection nobody opened is somebody's stale state.
     */
    public fun refusalOf(
        datagram: ByteArray,
        length: Int,
    ): ByteArray? {
        if (length < HEADER_SIZE || datagram[0] != SYN) return null
        if (!allowed()) return null
        val reset = ByteArray(HEADER_SIZE)
        reset[0] = RESET
        // The id goes back unchanged: a SYN carries the one its sender receives on.
        datagram.copyInto(reset, CONNECTION_ID, CONNECTION_ID, CONNECTION_ID + 2)
        datagram.copyInto(reset, SEQ_NR, SEQ_NR, SEQ_NR + 2)
        // libtorrent ignores a reset that acknowledges what it never sent.
        datagram.copyInto(reset, ACK_NR, SEQ_NR, SEQ_NR + 2)
        return reset
    }

    private fun allowed(): Boolean {
        if (windowStarted?.let { it.elapsedNow() < 1.seconds } != true) {
            windowStarted = clock.markNow()
            refusedInWindow = 0
        }
        if (refusedInWindow == MAX_PER_SECOND) return false
        refusedInWindow++
        return true
    }

    public companion object {
        public const val HEADER_SIZE: Int = 20

        /**
         * A refusal is no longer than the SYN it answers, so a forged source gains nothing by it;
         * this bounds what a flood costs. Assumed, not measured: far above how often peers dial.
         */
        public const val MAX_PER_SECOND: Int = 100

        /** Type in the high four bits, version 1 in the low. A KRPC message starts with `d`. */
        private const val SYN: Byte = 0x41
        private const val RESET: Byte = 0x31

        private const val CONNECTION_ID = 2
        private const val SEQ_NR = 16
        private const val ACK_NR = 18
    }
}

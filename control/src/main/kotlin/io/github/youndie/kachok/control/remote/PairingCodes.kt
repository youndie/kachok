package io.github.youndie.kachok.control.remote

import io.github.youndie.kachok.wire.Refusal
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.SecureRandom
import java.util.Locale
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/** The code on the screen, and how long it still opens anything. */
public class PairingCode internal constructor(
    /** What is compared, and what a QR code carries: eight characters and nothing between them. */
    public val value: String,
    private val until: TimeMark,
) {
    /** What a person reads: `K7Q2-M4XD`. */
    public val text: String get() = "${value.take(HALF)}-${value.drop(HALF)}"

    /** Never below zero. By the clock that a corrected system time does not move. */
    public val left: Duration get() = (-until.elapsedNow()).coerceAtLeast(Duration.ZERO)

    internal val expired: Boolean get() = until.hasPassedNow()

    internal var wrongOnes = 0

    /** A phone presented it. Of the ways a code leaves the screen, the one that is not a reason for another. */
    @Volatile
    public var isUsed: Boolean = false
        internal set

    private companion object {
        const val HALF = PairingCodes.LENGTH / 2
    }
}

/** Why a code did not let somebody in: [reason] for the program, [why] for the person. */
public class CodeRefusal internal constructor(
    public val reason: Refusal,
    public val why: String,
)

/**
 * The one code a phone may present, held in memory and nowhere else
 * ([B-198](../../../../../../../../../../docs/backlog/B-198-the-devices-codes-tokens-and-revoking.md)).
 *
 * One at a time, two minutes, used once, and [WRONG_ONES] wrong guesses cancel it. Anybody on the
 * network can therefore cancel a code; the person sees a new one appear, which is the cheaper of the
 * two outcomes.
 */
public class PairingCodes(
    private val random: SecureRandom = SecureRandom(),
    private val time: TimeSource = TimeSource.Monotonic,
) {
    private val lock = Any()

    /**
     * Codes that were on the screen and are not any more, with what to say about each. A phone that
     * typed the last one while it was replaced is told that it expired, not that it mistyped.
     */
    private val ended =
        object : LinkedHashMap<String, CodeRefusal>() {
            override fun removeEldestEntry(eldest: Map.Entry<String, CodeRefusal>): Boolean = size > REMEMBERED
        }

    private val current = MutableStateFlow<PairingCode?>(null)

    /**
     * The code to draw. Null when none was asked for, and again once it was used or cancelled. One
     * that ran out stays here at zero: whoever draws it decides whether another takes its place.
     */
    public val shown: StateFlow<PairingCode?> = current.asStateFlow()

    /** A new code; the one before it, if any, opens nothing from here on. */
    public fun show(): PairingCode =
        synchronized(lock) {
            end(EXPIRED)
            val value = String(CharArray(LENGTH) { ALPHABET[random.nextInt(ALPHABET.length)] })
            PairingCode(value, time.markNow() + LIFE).also { current.value = it }
        }

    /** Nobody can see the code any more, so nobody may use it. */
    public fun cancel(): Unit = synchronized(lock) { end(EXPIRED) }

    /**
     * Null when [typed] is the code on the screen, which is then spent. Checking and spending are one
     * step under one lock: of two phones that present it at once, one is let in.
     */
    public fun use(typed: String): CodeRefusal? =
        synchronized(lock) {
            val value = normalised(typed)
            val code = current.value
            if (code != null && code.value == value) {
                if (code.expired) return EXPIRED
                code.isUsed = true
                end(USED)
                return null
            }
            ended[value]?.let { return it }
            if (code != null && ++code.wrongOnes == WRONG_ONES) end(GUESSED)
            WRONG
        }

    private fun end(because: CodeRefusal) {
        current.value?.let { ended[it.value] = because }
        current.value = null
    }

    public companion object {
        internal const val LENGTH = 8

        /** No 0 and O, 1, I and L, and of 2 and Z, 5 and S, 8 and B the digit; no U beside V. */
        internal const val ALPHABET = "23456789ACDEFGHJKMNPQRTVWXY"

        private const val WRONG_ONES = 5
        private const val REMEMBERED = 16
        private val LIFE = 2.minutes

        private val EXPIRED = CodeRefusal(Refusal.CODE_EXPIRED, "this code has expired; show a new one")
        private val USED = CodeRefusal(Refusal.CODE_USED, "this code has already been used; show a new one")
        private val WRONG =
            CodeRefusal(Refusal.CODE_WRONG, "this is not the code on the screen; check it and try again")

        /** The same reason as an old one, because what the phone does about it is the same. */
        private val GUESSED =
            CodeRefusal(
                Refusal.CODE_EXPIRED,
                "too many wrong codes were tried and this one was cancelled; show a new one",
            )

        /** Case, spaces and any dash a phone's keyboard makes of `-` do not matter. */
        internal fun normalised(typed: String): String =
            typed
                .filterNot { it.isWhitespace() || it.category == CharCategory.DASH_PUNCTUATION }
                .uppercase(Locale.ROOT)
    }
}

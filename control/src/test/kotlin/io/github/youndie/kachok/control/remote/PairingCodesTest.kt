package io.github.youndie.kachok.control.remote

import io.github.youndie.kachok.wire.Refusal
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.nanoseconds
import kotlin.time.TestTimeSource

class PairingCodesTest {
    private val time = TestTimeSource()
    private val codes = PairingCodes(time = time)

    private fun refusal(typed: String): Pair<Refusal, String> =
        assertNotNull(codes.use(typed), "let in").let { it.reason to it.why }

    /** A code of the same alphabet that is not [value]. */
    private fun notThe(value: String): String = (if (value.first() == 'A') "C" else "A") + value.drop(1)

    private val expired = Refusal.CODE_EXPIRED to "this code has expired; show a new one"
    private val used = Refusal.CODE_USED to "this code has already been used; show a new one"
    private val mistyped = Refusal.CODE_WRONG to "this is not the code on the screen; check it and try again"
    private val guessed =
        Refusal.CODE_EXPIRED to "too many wrong codes were tried and this one was cancelled; show a new one"

    @Test
    fun aCodeIsEightCharactersNobodyMistakes() {
        repeat(200) {
            val code = codes.show()
            assertEquals(8, code.value.length)
            assertTrue(code.value.none { it in "0O1ILUZBS" }, code.value)
            assertEquals("${code.value.take(4)}-${code.value.drop(4)}", code.text)
        }
    }

    @Test
    fun twoCodesAreNotTheSame() {
        assertNotEquals(codes.show().value, codes.show().value)
    }

    @Test
    fun aCodeWorksOnce() {
        val code = codes.show()
        assertEquals(code, codes.shown.value)
        assertFalse(code.isUsed)
        assertNull(codes.use(code.value))
        assertTrue(code.isUsed)
        assertNull(codes.shown.value, "a used code is not drawn")
        assertEquals(used, refusal(code.value))
    }

    @Test
    fun caseSpacesAndDashesDoNotMatter() {
        listOf<(PairingCode) -> String>(
            { it.text },
            { it.text.lowercase() },
            { " ${it.value.take(2)} ${it.value.drop(2)}\t" },
            { it.text.replace('-', '–') },
        ).forEach { typed -> assertNull(codes.use(typed(codes.show()))) }
    }

    @Test
    fun aCodeLivesTwoMinutesAndNotLonger() {
        val code = codes.show()
        assertEquals(2.minutes, code.left)
        time += 2.minutes - 1.nanoseconds
        assertEquals(1.nanoseconds, code.left)
        assertNull(codes.use(code.value))

        val late = codes.show()
        time += 2.minutes
        assertEquals(Duration.ZERO, late.left)
        assertEquals(expired, refusal(late.value))
        time += 1.minutes
        assertEquals(Duration.ZERO, late.left, "never below zero")
        assertEquals(late, codes.shown.value, "whoever draws it replaces it")
    }

    @Test
    fun anOldCodeIsExpiredAndNotMistyped() {
        val first = codes.show()
        val second = codes.show()
        assertEquals(expired, refusal(first.value))
        assertNull(codes.use(second.value))
    }

    @Test
    fun aCodeNobodyCanSeeIsCancelled() {
        val code = codes.show()
        codes.cancel()
        assertFalse(code.isUsed, "it was taken away, and no phone had it")
        assertNull(codes.shown.value)
        assertEquals(expired, refusal(code.value))
    }

    @Test
    fun aCodeThatWasNeverShownIsMistyped() {
        assertEquals(mistyped, refusal("ACDEFGHJ"), "with no code on the screen")
        val code = codes.show()
        assertEquals(mistyped, refusal(notThe(code.value)))
        assertNull(codes.use(code.value), "the one that is shown is still good")
    }

    @Test
    fun fiveWrongCodesCancelTheOneThatIsShown() {
        val code = codes.show()
        repeat(5) {
            assertEquals(code, codes.shown.value)
            assertEquals(mistyped, refusal(notThe(code.value)))
        }
        assertNull(codes.shown.value)
        assertEquals(guessed, refusal(code.value))
    }

    @Test
    fun wrongCodesAreCountedAgainForANewOne() {
        repeat(4) { refusal(notThe(codes.show().value)) }
        val code = codes.show()
        repeat(4) { refusal(notThe(code.value)) }
        assertNull(codes.use(code.value))
    }

    /** A phone that types the code it was shown last is not guessing. */
    @Test
    fun anOldCodeIsNotAGuess() {
        val old = codes.show()
        val code = codes.show()
        repeat(6) { refusal(old.value) }
        assertNull(codes.use(code.value))
    }

    @Test
    fun theOldestCodesAreForgotten() {
        val oldest = codes.show()
        val next = codes.show()
        repeat(16) { codes.show() }
        assertEquals(mistyped, refusal(oldest.value))
        assertEquals(expired, refusal(next.value))
    }

    @Test
    fun ofTwoPhonesAtOnceOneIsLetIn() {
        repeat(200) {
            val code = codes.show().value
            val start = CountDownLatch(1)
            val letIn = AtomicInteger()
            val phones =
                List(2) {
                    thread {
                        start.await()
                        if (codes.use(code) == null) letIn.incrementAndGet()
                    }
                }
            start.countDown()
            phones.forEach(Thread::join)
            assertEquals(1, letIn.get())
        }
    }
}

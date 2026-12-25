package io.github.youndie.kachok.engine.utp

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource

/** B-262: what is answered with a reset, and what is met with silence. */
class UtpRefuserTest {
    private val clock = TestTimeSource()
    private val refuser = UtpRefuser(clock)

    /** Every field of the header is its own bytes, so a copy from the wrong offset shows. */
    private fun packet(type: Int): ByteArray =
        ByteArray(UtpRefuser.HEADER_SIZE) { (0xA0 + it).toByte() }.also {
            it[0] = (type shl 4 or 1).toByte()
            it[1] = 0
        }

    private fun refusalOf(datagram: ByteArray): ByteArray? = refuser.refusalOf(datagram, datagram.size)

    @Test
    fun aSynIsAnsweredWithItsOwnIdAndItsNumberAcknowledged() {
        val expected = ByteArray(UtpRefuser.HEADER_SIZE)
        expected[0] = 0x31
        expected[2] = 0xA2.toByte()
        expected[3] = 0xA3.toByte()
        expected[16] = 0xB0.toByte()
        expected[17] = 0xB1.toByte()
        expected[18] = 0xB0.toByte()
        expected[19] = 0xB1.toByte()

        assertContentEquals(expected, refusalOf(packet(SYN)))
    }

    @Test
    fun aSynWithAnExtensionBehindItIsStillASyn() {
        assertNotNull(refusalOf(packet(SYN) + ByteArray(10)))
    }

    @Test
    fun nothingButASynIsAnswered() {
        listOf(DATA, FIN, STATE, RESET).forEach { type ->
            assertNull(refusalOf(packet(type)), "a packet of type $type was answered")
        }
    }

    @Test
    fun aHeaderCutShortIsNotAnswered() {
        // The buffer is longer than the datagram, as the reader's is: only `length` may be believed.
        assertNull(refuser.refusalOf(packet(SYN), UtpRefuser.HEADER_SIZE - 1))
        assertNull(refuser.refusalOf(packet(SYN), 0))
    }

    @Test
    fun aFloodIsAnsweredOnlySoManyTimesASecond() {
        repeat(UtpRefuser.MAX_PER_SECOND) { assertNotNull(refusalOf(packet(SYN)), "refusal $it") }
        clock += 999.milliseconds
        assertNull(refusalOf(packet(SYN)), "the limit let one more through")

        clock += 1.seconds
        assertNotNull(refusalOf(packet(SYN)), "the limit never let go")
    }

    private companion object {
        const val DATA = 0
        const val FIN = 1
        const val STATE = 2
        const val RESET = 3
        const val SYN = 4
    }
}

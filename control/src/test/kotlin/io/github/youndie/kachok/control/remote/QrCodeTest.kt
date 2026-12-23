package io.github.youndie.kachok.control.remote

import com.google.zxing.common.BitMatrix
import com.google.zxing.qrcode.decoder.Decoder
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.google.zxing.qrcode.encoder.Encoder
import io.github.youndie.kachok.wire.PairingLink
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals

/** Read back, module by module, by a decoder that shares nothing with what drew it. */
class QrCodeTest {
    private fun matrix(code: QrCode): BitMatrix =
        BitMatrix(code.size).also { matrix ->
            for (row in 0..<code.size) {
                for (column in 0..<code.size) if (code.isDark(column, row)) matrix.set(column, row)
            }
        }

    private fun text(length: Int) = String(CharArray(length) { 'a' + it * 7 % 26 })

    /** The most each of the ten sizes holds, the least, and what comes between. */
    @Test
    fun everyLengthOfEverySizeIsReadBack() {
        val capacities = listOf(14, 26, 42, 62, 84, 106, 122, 152, 180, 213)
        for (length in 0..capacities.last()) {
            val code = QrCode.of(text(length))
            val version = capacities.indexOfFirst { length <= it } + 1
            assertEquals(17 + 4 * version, code.size, "the size for $length bytes")
            val read = Decoder().decode(matrix(code))
            assertEquals(text(length), read.text, "$length bytes")
            assertEquals("M", read.ecLevel)
            assertEquals(0, read.errorsCorrected ?: 0, "nothing had to be corrected at $length bytes")
        }
    }

    @Test
    fun aTextLongerThanTheLargestIsRefusedWithBothNumbers() {
        val refused = assertFailsWith<IllegalArgumentException> { QrCode.of(text(214)) }
        assertEquals("a QR code here holds 213 bytes, and this is 214", refused.message)
    }

    /** The same picture as another encoder's, the choice of the mask included. */
    @Test
    fun itIsDrawnAsTheStandardsOtherReadersDrawIt() {
        for (length in listOf(1, 14, 27, 60, 84, 100, 122, 150, 180, 213)) {
            val ours = QrCode.of(text(length))
            val theirs = Encoder.encode(text(length), ErrorCorrectionLevel.M).matrix
            assertEquals(theirs.width, ours.size)
            for (row in 0..<ours.size) {
                for (column in 0..<ours.size) {
                    assertEquals(
                        theirs.get(column, row).toInt() == 1,
                        ours.isDark(column, row),
                        "$length: $column, $row",
                    )
                }
            }
        }
    }

    @Test
    fun outsideOfItIsLight() {
        val code = QrCode.of("k")
        for (at in -QrCode.BORDER..<code.size + QrCode.BORDER) {
            for (outside in listOf(-1, code.size)) {
                assertFalse(code.isDark(at, outside))
                assertFalse(code.isDark(outside, at))
            }
        }
    }

    @Test
    fun aPairingWithEightAddressesFits() {
        val link = PairingLink(List(8) { "192.168.100.10$it" }, 65_535, "K7Q2M4XD")
        val read = PairingLink.parse(Decoder().decode(matrix(QrCode.of(link.text))).text)
        assertEquals(link.hosts, read?.hosts)
        assertNotEquals(0, link.hosts.size)
    }
}

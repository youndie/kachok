package io.github.youndie.kachok.engine.mse

import java.math.BigInteger
import kotlin.test.Test
import kotlin.test.assertContentEquals

/**
 * A key that is a small number is 96 bytes on the wire like any other, with its zeros in front
 * ([B-248](../../../../../../../../../docs/backlog/B-248-a-short-key-of-the-handshake-is-not-tested.md)).
 *
 * One key in 256 is shorter than that, so the random ones of `CryptoTest` do not come to it. The generator is 2, so the
 * public key of a small secret is a power of two and can be read off.
 */
class ShortKeyTest {
    private fun pair(secret: Long) = JvmDhKeyPair(BigInteger.valueOf(secret))

    private fun wide(vararg last: Int) = ByteArray(MseHandshake.KEY_SIZE - last.size) + last.map { it.toByte() }

    @Test
    fun aShortPublicKeyHasItsZerosInFront() {
        assertContentEquals(wide(2), pair(1).publicKey)
        assertContentEquals(wide(1, 0), pair(8).publicKey)
    }

    /** 2^3 to the fifth, and 2^5 to the third. */
    @Test
    fun aShortSecretHasThemTooAndBothSidesReachIt() {
        assertContentEquals(wide(0x80, 0), pair(3).agree(pair(5).publicKey))
        assertContentEquals(wide(0x80, 0), pair(5).agree(pair(3).publicKey))
    }

    /** One byte short of the width, and a top bit that is set, for which `BigInteger` puts a zero in front itself. */
    @Test
    fun theWidestOnesAreNotMoved() {
        assertContentEquals(
            wide(1, *IntArray(MseHandshake.KEY_SIZE - 2)),
            pair(8L * (MseHandshake.KEY_SIZE - 2)).publicKey,
        )
        val top = pair(8L * MseHandshake.KEY_SIZE - 1).publicKey
        assertContentEquals(wide(0x80, *IntArray(MseHandshake.KEY_SIZE - 1)), top)
    }
}

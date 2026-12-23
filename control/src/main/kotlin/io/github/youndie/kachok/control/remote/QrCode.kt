package io.github.youndie.kachok.control.remote

import kotlin.math.abs

/**
 * A QR code of a short text, for the window to draw and for a terminal to print
 * ([B-200](../../../../../../../../../../docs/backlog/B-200-serve-remote-prints-how-to-pair.md)).
 *
 * Written here and not taken from a library because all that is needed of ISO/IEC 18004 is its byte
 * mode, one level of correction and ten of its forty sizes, and a library would be the first
 * dependency of the headless image that is not Kotlin's or this project's. What it draws is read back
 * in the tests by a decoder that shares nothing with it.
 *
 * Level M, which survives the loss of about fifteen per cent: a screen is not a crumpled label.
 */
public class QrCode private constructor(
    private val version: Int,
) {
    /** Modules on a side, without the light border that has to be around it ([BORDER]). */
    public val size: Int = version * 4 + 17

    private val dark = BooleanArray(size * size)

    /** What is part of the pattern and not of the message, so that no mask touches it. */
    private val fixed = BooleanArray(size * size)

    /** Light outside of the code, so that whoever draws the border may ask for it too. */
    public fun isDark(
        column: Int,
        row: Int,
    ): Boolean = column in 0..<size && row in 0..<size && dark[row * size + column]

    private fun fix(
        column: Int,
        row: Int,
        isDark: Boolean,
    ) {
        dark[row * size + column] = isDark
        fixed[row * size + column] = true
    }

    private fun drawPatterns() {
        for (at in 0..<size) {
            fix(TIMING, at, at % 2 == 0)
            fix(at, TIMING, at % 2 == 0)
        }
        finder(FINDER_CENTRE, FINDER_CENTRE)
        finder(size - 1 - FINDER_CENTRE, FINDER_CENTRE)
        finder(FINDER_CENTRE, size - 1 - FINDER_CENTRE)
        val centres = alignmentCentres()
        for (row in centres) {
            for (column in centres) {
                val underAFinder =
                    (row == TIMING && column == TIMING) ||
                        (row == TIMING && column == centres.last()) ||
                        (row == centres.last() && column == TIMING)
                if (!underAFinder) alignment(column, row)
            }
        }
        // Reserved here and written once the mask is known.
        drawFormat(mask = 0)
        drawVersion()
    }

    /** With the light line around it, where there is room for one. */
    private fun finder(
        column: Int,
        row: Int,
    ) {
        for (down in -4..4) {
            for (across in -4..4) {
                val ring = maxOf(abs(down), abs(across))
                if (column + across in 0..<size && row + down in 0..<size) {
                    fix(column + across, row + down, ring != 2 && ring != 4)
                }
            }
        }
    }

    private fun alignment(
        column: Int,
        row: Int,
    ) {
        for (down in -2..2) {
            for (across in -2..2) fix(column + across, row + down, maxOf(abs(down), abs(across)) != 1)
        }
    }

    private fun alignmentCentres(): List<Int> =
        when {
            version == 1 -> emptyList()
            version < FIRST_WITH_VERSION -> listOf(TIMING, size - 7)
            else -> listOf(TIMING, (size - 1) / 2, size - 7)
        }

    /** Fifteen bits, twice: the level and the mask, which a reader needs before anything else. */
    private fun drawFormat(mask: Int) {
        val bits = withRemainder(mask, FORMAT_GENERATOR, FORMAT_CHECK_BITS) xor FORMAT_MASK
        for (at in 0..<FORMAT_BITS) {
            val isDark = bits shr at and 1 == 1
            when {
                at < 6 -> fix(8, at, isDark)
                at < 8 -> fix(8, at + 1, isDark)
                at == 8 -> fix(7, 8, isDark)
                else -> fix(14 - at, 8, isDark)
            }
            if (at < 8) fix(size - 1 - at, 8, isDark) else fix(8, size - 15 + at, isDark)
        }
        fix(8, size - 8, isDark = true)
    }

    private fun drawVersion() {
        if (version < FIRST_WITH_VERSION) return
        val bits = withRemainder(version, VERSION_GENERATOR, VERSION_CHECK_BITS)
        for (at in 0..<VERSION_BITS) {
            val isDark = bits shr at and 1 == 1
            val along = at / 3
            val across = size - 11 + at % 3
            fix(across, along, isDark)
            fix(along, across, isDark)
        }
    }

    /** [value], followed by what makes it divisible by [generator]. */
    private fun withRemainder(
        value: Int,
        generator: Int,
        checkBits: Int,
    ): Int {
        var remainder = value
        repeat(checkBits) { remainder = (remainder shl 1) xor ((remainder shr (checkBits - 1)) * generator) }
        return (value shl checkBits) or remainder
    }

    /** Two columns at a time from the right, up and then down, past the column of the timing line. */
    private fun drawMessage(codewords: ByteArray) {
        var bit = 0
        var right = size - 1
        while (right > 0) {
            if (right == TIMING) right--
            val isUpward = (right + 1) and 2 == 0
            for (step in 0..<size) {
                val row = if (isUpward) size - 1 - step else step
                for (column in listOf(right, right - 1)) {
                    if (fixed[row * size + column] || bit >= codewords.size * 8) continue
                    dark[row * size + column] = codewords[bit / 8].toInt() shr (7 - bit % 8) and 1 == 1
                    bit++
                }
            }
            right -= 2
        }
    }

    private fun apply(mask: Int) {
        for (row in 0..<size) {
            for (column in 0..<size) {
                val at = row * size + column
                if (!fixed[at] && isInverted(mask, column, row)) dark[at] = !dark[at]
            }
        }
    }

    private fun isInverted(
        mask: Int,
        column: Int,
        row: Int,
    ): Boolean =
        when (mask) {
            0 -> (row + column) % 2
            1 -> row % 2
            2 -> column % 3
            3 -> (row + column) % 3
            4 -> (row / 2 + column / 3) % 2
            5 -> row * column % 2 + row * column % 3
            6 -> (row * column % 2 + row * column % 3) % 2
            else -> ((row + column) % 2 + row * column % 3) % 2
        } == 0

    /** How hard this is to read, by the four rules of the standard. The lowest of eight masks is drawn. */
    private fun penalty(): Int {
        var penalty = 0
        for (line in 0..<size) {
            penalty += penaltyOf { isDark(it, line) }
            penalty += penaltyOf { isDark(line, it) }
        }
        for (row in 0..<size - 1) {
            for (column in 0..<size - 1) {
                val colour = isDark(column, row)
                if (isDark(column + 1, row) == colour && isDark(column, row + 1) == colour &&
                    isDark(column + 1, row + 1) == colour
                ) {
                    penalty += 3
                }
            }
        }
        val percent = dark.count { it } * 100 / dark.size
        return penalty + abs(percent - 50) / 5 * 10
    }

    private fun penaltyOf(isDark: (Int) -> Boolean): Int {
        var penalty = 0
        var run = 0
        var recent = 0
        for (at in 0..<size) {
            run = if (at > 0 && isDark(at) == isDark(at - 1)) run + 1 else 1
            if (run == 5) {
                penalty += 3
            } else if (run > 5) {
                penalty++
            }
            recent = (recent shl 1 or (if (isDark(at)) 1 else 0)) and 0x7FFF
            // What looks like a finder with light on either side of it, and once when it has both.
            val isBefore = at >= 10 && recent and 0x7FF == 0b00001011101
            val isAfter = at >= 10 && recent and 0x7FF == 0b10111010000
            val isBoth = at >= 14 && recent == 0b000010111010000
            if (isBefore || (isAfter && !isBoth)) penalty += 40
        }
        return penalty
    }

    public companion object {
        /** Light modules on every side, without which a reader does not find the code. */
        public const val BORDER: Int = 4

        /** @throws IllegalArgumentException when [text] is longer than the largest size here holds. */
        public fun of(text: String): QrCode {
            val bytes = text.encodeToByteArray()
            val version =
                requireNotNull((1..SIZES.size).firstOrNull { bytes.size <= capacity(it) }) {
                    "a QR code here holds ${capacity(SIZES.size)} bytes, and this is ${bytes.size}"
                }
            val codewords = codewordsOf(bytes, version)
            return (0..7).map { mask -> drawn(version, codewords, mask) }.minBy { it.penalty() }
        }

        private fun drawn(
            version: Int,
            codewords: ByteArray,
            mask: Int,
        ): QrCode =
            QrCode(version).apply {
                drawPatterns()
                drawMessage(codewords)
                apply(mask)
                drawFormat(mask)
            }

        /** The bytes that fit beside the mode and the length, which has two bytes from version 10 on. */
        private fun capacity(version: Int): Int = SIZES[version - 1].data - if (version < 10) 2 else 3

        /** The message with its corrections, block by block and then taken in turns. */
        private fun codewordsOf(
            bytes: ByteArray,
            version: Int,
        ): ByteArray {
            val shape = SIZES[version - 1]
            val short = shape.data / shape.blocks
            val long = shape.data % shape.blocks
            val message = messageOf(bytes, version, shape.data)
            var from = 0
            val data =
                List(shape.blocks) { block ->
                    val length = if (block < shape.blocks - long) short else short + 1
                    message.copyOfRange(from, from + length).also { from += length }
                }
            val generator = generatorOf(shape.corrections)
            val corrections = data.map { correctionsOf(it, generator) }
            return (inTurns(data) + inTurns(corrections)).toByteArray()
        }

        private fun inTurns(blocks: List<ByteArray>): List<Byte> =
            (0..<blocks.maxOf { it.size }).flatMap { at -> blocks.mapNotNull { it.getOrNull(at) } }

        /** Byte mode, the length, the bytes, and the standard's filling up to the end. */
        private fun messageOf(
            bytes: ByteArray,
            version: Int,
            size: Int,
        ): ByteArray {
            // Half a byte of mode in front puts everything after it across two bytes.
            val nibbles = ArrayList<Int>(size * 2)
            nibbles += BYTE_MODE
            val lengthNibbles = if (version < 10) 2 else 4
            for (at in lengthNibbles - 1 downTo 0) nibbles += bytes.size shr (at * 4) and 0xF
            bytes.forEach {
                nibbles += it.toInt() shr 4 and 0xF
                nibbles += it.toInt() and 0xF
            }
            nibbles += 0
            return ByteArray(size) { at ->
                val written = nibbles.size / 2
                if (at < written) {
                    (nibbles[at * 2] shl 4 or nibbles[at * 2 + 1]).toByte()
                } else {
                    FILLING[(at - written) % 2]
                }
            }
        }

        /** Reed-Solomon's, over the field of 256 that the standard names. */
        private fun generatorOf(degree: Int): IntArray {
            val generator = IntArray(degree).also { it[degree - 1] = 1 }
            var root = 1
            repeat(degree) {
                for (at in generator.indices) {
                    generator[at] = times(generator[at], root) xor (generator.getOrNull(at + 1) ?: 0)
                }
                root = times(root, 2)
            }
            return generator
        }

        private fun correctionsOf(
            data: ByteArray,
            generator: IntArray,
        ): ByteArray {
            val remainder = IntArray(generator.size)
            data.forEach { byte ->
                val factor = (byte.toInt() and 0xFF) xor remainder[0]
                remainder.copyInto(remainder, 0, 1)
                remainder[remainder.size - 1] = 0
                for (at in remainder.indices) remainder[at] = remainder[at] xor times(generator[at], factor)
            }
            return ByteArray(remainder.size) { remainder[it].toByte() }
        }

        private fun times(
            left: Int,
            right: Int,
        ): Int {
            var product = 0
            for (bit in 7 downTo 0) {
                product = (product shl 1) xor ((product shr 7) * FIELD)
                product = product xor ((right shr bit and 1) * left)
            }
            return product
        }

        /** One size at level M: codewords of data, the blocks they are in, corrections for each block. */
        private class Shape(
            val data: Int,
            val blocks: Int,
            val corrections: Int,
        )

        /** Versions 1 to 10 at level M (ISO/IEC 18004, table 9). */
        private val SIZES =
            listOf(
                Shape(16, 1, 10),
                Shape(28, 1, 16),
                Shape(44, 1, 26),
                Shape(64, 2, 18),
                Shape(86, 2, 24),
                Shape(108, 4, 16),
                Shape(124, 4, 18),
                Shape(154, 4, 22),
                Shape(182, 5, 22),
                Shape(216, 5, 26),
            )

        private val FILLING = byteArrayOf(0xEC.toByte(), 0x11)
        private const val FIELD = 0x11D
        private const val BYTE_MODE = 4
        private const val TIMING = 6
        private const val FINDER_CENTRE = 3
        private const val FIRST_WITH_VERSION = 7
        private const val FORMAT_BITS = 15
        private const val FORMAT_CHECK_BITS = 10
        private const val FORMAT_GENERATOR = 0x537

        /** The standard's own. Level M is two zero bits, so nothing has to be added for it. */
        private const val FORMAT_MASK = 0x5412
        private const val VERSION_BITS = 18
        private const val VERSION_CHECK_BITS = 12
        private const val VERSION_GENERATOR = 0x1F25
    }
}

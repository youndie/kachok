package io.github.youndie.kachok.remote.list

import kotlin.math.roundToLong

/** A figure as the window writes it: `wire/src/tables/resources/figures.tsv` goes through both sides' tests. */
internal object Figures {
    /** Three significant figures and a unit; of bytes there is no part to give. */
    fun bytes(value: Long): String {
        var scaled = value.toDouble()
        var unit = 0
        while (scaled >= KIB && unit < UNITS.lastIndex) {
            scaled /= KIB
            unit++
        }
        if (unit == 0) return "$value ${UNITS[0]}"
        val decimals =
            when {
                scaled >= 100 -> 0
                scaled >= 10 -> 1
                else -> 2
            }
        val factor = FACTORS[decimals]
        val rounded = (scaled * factor).roundToLong()
        val part = if (decimals == 0) "" else ".${(rounded % factor).toString().padStart(decimals, '0')}"
        return "${rounded / factor}$part ${UNITS[unit]}"
    }

    fun rate(bytesPerSecond: Long): String = "${bytes(bytesPerSecond)}/s"

    private const val KIB = 1024

    /** Ten to the power of its index. */
    private val FACTORS = listOf(1L, 10L, 100L)
    private val UNITS = listOf("B", "KiB", "MiB", "GiB", "TiB")
}

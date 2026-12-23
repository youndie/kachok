package io.github.youndie.kachok.cli.serve

import io.github.youndie.kachok.control.remote.PairingCode
import io.github.youndie.kachok.control.remote.QrCode
import io.github.youndie.kachok.wire.PairingLink
import java.io.PrintStream

/**
 * How to pair a phone, for a terminal
 * ([B-200](../../../../../../../../../docs/backlog/B-200-serve-remote-prints-how-to-pair.md)).
 */
internal object PairingPrint {
    /**
     * The addresses, the code and the picture.
     *
     * Two rows of modules in a line, because a character is about twice as high as it is wide. A
     * terminal may write light on dark or dark on light, and a reader wants the code dark on light
     * inside a light border: [inColour] says both colours outright. Without colours the light
     * modules are the ones that are drawn, which is right where text is light, and most phones read
     * the other way round too.
     */
    fun text(
        addresses: List<String>,
        link: PairingLink,
        code: PairingCode,
        inColour: Boolean,
    ): String =
        buildString {
            appendLine("kachok: remotes may connect to ${addresses.joinToString(" or ") { "$it:${link.port}" }}")
            appendLine("kachok: to pair a phone, point it at this, or type the address and the code ${code.text}")
            append(picture(QrCode.of(link.text), inColour))
            appendLine("kachok: the code works once and for ${code.left.inWholeSeconds + 1} seconds")
        }

    private fun picture(
        qr: QrCode,
        inColour: Boolean,
    ): String =
        buildString {
            val all = -QrCode.BORDER..<qr.size + QrCode.BORDER
            for (row in all step 2) {
                if (inColour) append(BLACK_ON_WHITE)
                for (column in all) {
                    val isUpperDrawn = qr.isDark(column, row) == inColour
                    // Past the last row there is no border to draw, and nothing is what is under it.
                    val isLowerDrawn = if (row + 1 in all) qr.isDark(column, row + 1) == inColour else false
                    append(
                        when {
                            isUpperDrawn && isLowerDrawn -> '█'
                            isUpperDrawn -> '▀'
                            isLowerDrawn -> '▄'
                            else -> ' '
                        },
                    )
                }
                if (inColour) append(PLAIN)
                appendLine()
            }
        }

    /**
     * Where the picture goes: [out] when it can write the blocks, and UTF-8 on the same descriptor
     * when it cannot. A container has no locale, which makes `stdout.encoding` ASCII and every
     * block a question mark, while the terminal at its other end reads UTF-8.
     */
    fun into(out: Appendable): Appendable =
        if (out is PrintStream &&
            !out.charset().newEncoder().canEncode('█')
        ) {
            PrintStream(out, true, Charsets.UTF_8)
        } else {
            out
        }

    private const val BLACK_ON_WHITE = "\u001B[30;107m"
    private const val PLAIN = "\u001B[0m"
}

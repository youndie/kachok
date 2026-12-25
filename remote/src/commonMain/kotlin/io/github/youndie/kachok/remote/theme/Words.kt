package io.github.youndie.kachok.remote.theme

import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth

/**
 * Draws a text that the app's own faces have no letters for, with whatever the system has. A phone and a desk do that by themselves;
 * in a browser Compose knows only the faces it was given, and the rest are boxes (B-256).
 */
internal fun interface ForeignWords {
    /**
     * Broken into lines no wider than [width] pixels, at most [maxLines] of them. It may read a state: it is asked again when that
     * changes.
     */
    fun Density.drawn(
        text: String,
        style: TextStyle,
        face: Face,
        width: Int,
        maxLines: Int,
    ): Picture

    /** Which of the app's own the letters it does have are in. */
    enum class Face { SANS, SERIF, MONO }

    /** [image] is larger than the lines by [bleed] on every side: a letter may reach out of its line. */
    class Picture(
        val image: ImageBitmap,
        val bleed: Int,
        val isRightToLeft: Boolean,
    ) {
        val width: Int get() = image.width - 2 * bleed
        val height: Int get() = image.height - 2 * bleed
    }
}

/** What was drawn when it was last measured. */
private class Drawn {
    var picture: ForeignWords.Picture? by mutableStateOf(null)
}

@Composable
private fun faceOf(style: TextStyle): ForeignWords.Face {
    val type = LocalRemoteType.current
    return when (style.fontFamily) {
        type.figure.fontFamily -> ForeignWords.Face.MONO
        type.headline.fontFamily -> ForeignWords.Face.SERIF
        else -> ForeignWords.Face.SANS
    }
}

/** Null where the system's own faces are used without being asked for. */
internal val LocalForeignWords = staticCompositionLocalOf<ForeignWords?> { null }

/** What came from outside of the app, a name above all: it can be in any script. */
@Composable
internal fun Words(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle,
    maxLines: Int = Int.MAX_VALUE,
): Unit =
    Words(
        // The other faces have their Cyrillic.
        if (faceOf(style) == ForeignWords.Face.SANS) inBothScripts(text) else AnnotatedString(text),
        modifier,
        style,
        maxLines,
    )

/** Drawn by the system, it is without the styles inside [text]. */
@Composable
internal fun Words(
    text: AnnotatedString,
    modifier: Modifier = Modifier,
    style: TextStyle,
    maxLines: Int = Int.MAX_VALUE,
) {
    val system = LocalForeignWords.current
    if (system == null || FOREIGN !in text.text) {
        val overflow = if (maxLines == Int.MAX_VALUE) TextOverflow.Clip else TextOverflow.Ellipsis
        BasicText(text, modifier, style, overflow = overflow, maxLines = maxLines)
        return
    }
    val density = LocalDensity.current
    val face = faceOf(style)
    val drawn = remember(system, text.text, style, maxLines, density) { Drawn() }
    Layout(
        modifier
            .semantics { this.text = AnnotatedString(text.text) }
            .drawBehind {
                val picture = drawn.picture ?: return@drawBehind
                val left = if (picture.isRightToLeft) size.width - picture.width else 0f
                drawImage(picture.image, Offset(left - picture.bleed, -picture.bleed.toFloat()))
            },
    ) { _, constraints ->
        val width = if (constraints.hasBoundedWidth) constraints.maxWidth else Constraints.Infinity
        val picture = with(system) { density.drawn(text.text, style, face, width, maxLines) }
        drawn.picture = picture
        layout(constraints.constrainWidth(picture.width), constraints.constrainHeight(picture.height)) {}
    }
}

/**
 * What at least one of the faces of a style has no letter for: the complement of what all of them have. A letter that only some of them
 * have is among these too, which costs a picture and not a box.
 */
private val FOREIGN =
    Regex(
        "[^" +
            "\u0000-\u007E\u00A0-\u012B\u012E-\u0131\u0134-\u0165\u0168-\u017F\u018F\u0192\u01A0-\u01A1" +
            "\u01AF-\u01B0\u01CD-\u01CE\u01E6-\u01E7\u0218-\u021B\u0237\u0259\u02BC\u02C6-\u02C7\u02C9" +
            "\u02D8-\u02DD\u0300-\u0304\u0306-\u030C\u031B\u0323\u0326-\u0328\u0394\u03A9\u03BC\u03C0" +
            "\u0401-\u040C\u040E-\u044F\u0451-\u045C\u045E-\u045F\u0490-\u0491\u04AE-\u04AF\u04E8-\u04E9" +
            "\u1E80-\u1E85\u1E9E\u1EA0-\u1EF9\u200B-\u2010\u2013-\u2014\u2018-\u201A\u201C-\u201E" +
            "\u2020-\u2022\u2026\u2028-\u202E\u2030\u2032-\u2033\u2039-\u203A\u2044\u2060-\u2070\u2074-\u2079" +
            "\u2080-\u2089\u20AB-\u20AC\u20BD\u2113\u2116\u2122\u212E\u2190-\u2193\u2202\u220F\u2211-\u2212" +
            "\u2215\u2219-\u221A\u221E\u222B\u2248\u2260\u2264-\u2265\u25CA\uFE00-\uFE0F\uFEFF" +
            "]",
    )

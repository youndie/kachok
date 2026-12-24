package io.github.youndie.kachok.remote.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.youndie.kachok.remote.resources.Res
import io.github.youndie.kachok.remote.resources.archivo
import io.github.youndie.kachok.remote.resources.jetbrains_mono
import io.github.youndie.kachok.remote.resources.onest_cyrillic
import io.github.youndie.kachok.remote.resources.source_serif_4
import org.jetbrains.compose.resources.Font

/**
 * The design's colours, dark, as `docs/design/design-tokens.md` §1 has them.
 *
 * **Said again here and not shared with the window** (research D20): the window's theme comes with two
 * kits, a seeded scheme and the libraries of both, and the phone has one skin. `RemoteThemeTest` reads
 * the document and compares, so the two cannot drift apart unseen.
 */
internal val RemoteColours: ColorScheme =
    darkColorScheme(
        primary = Color(0xFF4FD9C2),
        primaryContainer = Color(0xFF005046),
        secondary = Color(0xFFB0CCC6),
        tertiary = Color(0xFFAEC6E8),
        error = Color(0xFFFFB4AB),
        surface = Color(0xFF0F1513),
        onSurface = Color(0xFFDDE4E1),
    )

/** The one role Material does not ship: something is being checked or stopped, and is not broken. */
internal val Warning: Color = Color(0xFFF3C46B)

/** What the design uses beside its named roles, by what each is for (`docs/design/design-tokens.md` §1). */
internal object Ink {
    val onPrimary = Color(0xFF00382F)
    val body = Color(0xFFBEC9C6)
    val hint = Color(0xFF889390)
    val rule = Color(0xFF2A3331)
    val outline = Color(0xFF3A4442)
    val errorRule = Color(0xFF4A2A27)
    val errorTint = Color(0xFF1F1614)
    val badge = Color(0xFF0B100F)
    val onError = Color(0xFF561E19)

    /** What an error says beside its name, which is in the error colour itself. */
    val errorDetail = Color(0xFFE5A9A1)
    val errorTrack = Color(0xFF3A2320)
    val errorBand = Color(0xFF2A1A18)
    val band = Color(0xFF161D1B)

    /** What stands over a page, and the hairline between two rows. */
    val raised = Color(0xFF1A2220)
    val raisedRule = Color(0xFF303836)
    val card = Color(0xFF141A19)
    val scrim = Color(0x73000000)
}

/** The phone's type, as its canvases say it: the calibration of the window is a desktop's. */
@Immutable
internal class RemoteType(
    serif: FontFamily,
    sans: FontFamily,
    mono: FontFamily,
    /** Archivo has no Cyrillic, and without a face for it the phone's own is drawn ([inBothScripts]). */
    val cyrillic: FontFamily,
) {
    val headline = style(serif, FontWeight.SemiBold, 28.sp, 34.sp)
    val body = style(sans, FontWeight.Normal, 16.sp, 24.sp)
    val title = style(sans, FontWeight.Medium, 20.sp, 28.sp)
    val strong = style(sans, FontWeight.Medium, 16.sp, 24.sp)
    val button = style(sans, FontWeight.SemiBold, 16.sp, 24.sp)
    val label = style(sans, FontWeight.Medium, 14.sp, 20.sp)
    val hint = style(sans, FontWeight.Normal, 14.sp, 20.sp)
    val address = style(mono, FontWeight.Normal, 20.sp, 28.sp)
    val field = style(mono, FontWeight.Normal, 18.sp, 24.sp)
    val refusal = style(mono, FontWeight.Normal, 16.sp, 24.sp)
    val number = style(mono, FontWeight.Medium, 16.sp, 24.sp)
    val hash = style(mono, FontWeight.Normal, 16.sp, 24.sp)
    val figure = style(mono, FontWeight.Normal, 14.sp, 20.sp)
    val share = style(mono, FontWeight.Medium, 14.sp, 24.sp)
    val rowError = style(mono, FontWeight.Normal, 13.sp, 20.sp)
    val rowErrorOnTwoLines = style(mono, FontWeight.Normal, 13.sp, 18.sp)

    private fun style(
        family: FontFamily,
        weight: FontWeight,
        size: TextUnit,
        line: TextUnit,
    ) = TextStyle(
        fontFamily = family,
        fontWeight = weight,
        fontSize = size,
        lineHeight = line,
        // JetBrains Mono redraws `://` and `::` with its alternates, and an address is full of them. The others have none.
        fontFeatureSettings = NO_ALTERNATES,
        // Every line has the whole of its height, the first and the last too, as the canvas's do.
        lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
    )
}

/** Without the quotes that CSS has: Skia, which draws the pictures, takes them for a part of the name. Android reads both. */
internal const val NO_ALTERNATES: String = "calt 0"

internal val LocalRemoteType: ProvidableCompositionLocal<RemoteType> =
    staticCompositionLocalOf { error("outside RemoteTheme") }

@Composable
internal fun RemoteTheme(content: @Composable () -> Unit) {
    // The design has this face cut for text of 14, which is what Google Fonts hands out unasked, at every size.
    val headline = FontVariation.Settings(FontWeight.SemiBold, FontStyle.Normal, FontVariation.Setting("opsz", 14f))
    val serif = FontFamily(Font(Res.font.source_serif_4, FontWeight.SemiBold, variationSettings = headline))
    val sans =
        FontFamily(
            Font(Res.font.archivo, FontWeight.Normal),
            Font(Res.font.archivo, FontWeight.Medium),
            Font(Res.font.archivo, FontWeight.SemiBold),
        )
    val mono =
        FontFamily(
            Font(Res.font.jetbrains_mono, FontWeight.Normal),
            Font(Res.font.jetbrains_mono, FontWeight.Medium),
        )
    val cyrillic =
        FontFamily(
            Font(Res.font.onest_cyrillic, FontWeight.Normal),
            Font(Res.font.onest_cyrillic, FontWeight.Medium),
        )
    val type = remember(serif, sans, mono, cyrillic) { RemoteType(serif, sans, mono, cyrillic) }
    MaterialTheme(
        colorScheme = RemoteColours,
        // 4 dp everywhere. The heights of the design's calibration are a desktop's and stay there.
        shapes = RoundedCornerShape(4.dp).let { Shapes(it, it, it, it, it) },
    ) {
        CompositionLocalProvider(LocalRemoteType provides type, content = content)
    }
}

/** [text] for Archivo, its Cyrillic letters in the face that has them; what stands between them stays. */
@Composable
internal fun inBothScripts(text: String): AnnotatedString {
    val cyrillic = SpanStyle(fontFamily = LocalRemoteType.current.cyrillic)
    return buildAnnotatedString {
        append(text)
        for (run in CYRILLIC.findAll(text)) addStyle(cyrillic, run.range.first, run.range.last + 1)
    }
}

/** What `scripts/subset_cyrillic_font.py` keeps of Onest: a letter, and the marks that stand on it. */
private val CYRILLIC = Regex("[\u0400-\u04FF][\u0300-\u036F\u0400-\u04FF]*")

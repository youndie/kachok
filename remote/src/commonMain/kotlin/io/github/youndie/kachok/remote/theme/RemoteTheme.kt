package io.github.youndie.kachok.remote.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.youndie.kachok.remote.resources.Res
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

@Composable
internal fun RemoteTheme(content: @Composable () -> Unit) {
    val serif = FontFamily(Font(Res.font.source_serif_4, FontWeight.Normal))
    val typography = Typography()
    MaterialTheme(
        colorScheme = RemoteColours,
        // 4 dp everywhere. The heights of the design's calibration are a desktop's and stay there.
        shapes = RoundedCornerShape(4.dp).let { Shapes(it, it, it, it, it) },
        typography = typography.copy(headlineMedium = typography.headlineMedium.copy(fontFamily = serif)),
        content = content,
    )
}

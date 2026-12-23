package io.github.youndie.kachok.remote.theme

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics

/** kachok's mark, in the units of the design's drawing of it: a square of 1024. */
@Composable
internal fun Mark(modifier: Modifier = Modifier) {
    Canvas(modifier.semantics { contentDescription = "kachok" }) {
        scale(size.width / SIDE, size.height / SIDE, Offset.Zero) {
            val plate = Size(1008f, 1008f)
            drawRoundRect(Ink.badge, Offset(8f, 8f), plate, CornerRadius(176f))
            drawRoundRect(Ink.rule, Offset(8f, 8f), plate, CornerRadius(176f), Stroke(16f))
            bar(238f, 211f, 84f, 179f, 29f)
            bar(351f, 266f, 322f, 69f, 34.5f)
            bar(702f, 211f, 84f, 179f, 29f)
            bar(477.5f, 390f, 69f, 118f, 0f)
            drawCircle(RemoteColours.primary, 139.5f, Offset(512f, 674f), style = Stroke(79f))
        }
    }
}

private fun DrawScope.bar(
    x: Float,
    y: Float,
    width: Float,
    height: Float,
    corner: Float,
): Unit = drawRoundRect(RemoteColours.primary, Offset(x, y), Size(width, height), CornerRadius(corner))

private const val SIDE = 1024f

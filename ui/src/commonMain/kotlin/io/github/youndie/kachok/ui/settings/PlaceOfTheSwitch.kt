package io.github.youndie.kachok.ui.settings

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize

/**
 * Where the switch of *Remote control* is on the screen while it is pressed
 * ([B-228](../../../../../../../../../../docs/backlog/B-228-the-code-is-below-the-edge-when-it-is-asked-for.md)).
 *
 * **On**: what it brings is under it, and under the edge of the window when the switch was near it, so
 * the section is scrolled into sight once. **Off**: the settings are as long as they were until
 * somebody scrolls away. Shorter, they would move down, and the next press would hit something else.
 */
internal class PlaceOfTheSwitch(
    private val scroll: ScrollState,
) {
    private val requester = BringIntoViewRequester()
    private var size = IntSize.Zero
    private var isAwaited by mutableStateOf(false)

    /** Pixels the settings do not get shorter than. */
    private var kept by mutableIntStateOf(0)

    val section: Modifier = Modifier.bringIntoViewRequester(requester).onSizeChanged { size = it }

    val room: Modifier =
        Modifier.layout { measurable, constraints ->
            val placeable = measurable.measure(constraints)
            layout(placeable.width, maxOf(placeable.height, kept)) { placeable.place(0, 0) }
        }

    fun pressed(isOn: Boolean) {
        isAwaited = isOn
        if (!isOn) kept = scroll.value + scroll.viewportSize
    }

    /** What the switch brings comes a moment after the press: the port is opened first. */
    suspend fun show(body: RemoteBody?) {
        if (!isAwaited || body == null || body is RemoteBody.Nothing || body is RemoteBody.Off) return
        isAwaited = false
        // The switch and what is under it. Of more than there is room for, the beginning.
        val height = minOf(size.height, scroll.viewportSize)
        requester.bringIntoView(Rect(Offset.Zero, Size(size.width.toFloat(), height.toFloat())))
    }

    suspend fun giveBack(): Unit =
        snapshotFlow { scroll.value + scroll.viewportSize }.collect { if (it < kept) kept = it }
}

@Composable
internal fun rememberPlaceOfTheSwitch(
    scroll: ScrollState,
    body: RemoteBody?,
): PlaceOfTheSwitch {
    val place = remember(scroll) { PlaceOfTheSwitch(scroll) }
    LaunchedEffect(place, body?.let { it::class }) { place.show(body) }
    LaunchedEffect(place) { place.giveBack() }
    return place
}

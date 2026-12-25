package io.github.youndie.kachok.remote.theme

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier

/**
 * A line of text that somebody else than Compose edits, and draws, inside the frame of a [Field]. In a browser it is the browser's
 * own, because over a cleartext address nothing else is given what was copied (B-258).
 */
internal fun interface LineInput {
    @Composable
    fun Line(
        line: Line,
        modifier: Modifier,
    )

    /** What is typed goes into [state], and what is changed there is shown. */
    class Line(
        val name: String,
        val state: TextFieldState,
        val isReadOnly: Boolean,
        val onFocus: (Boolean) -> Unit,
        /** The keyboard's own key for having finished. */
        val onDone: () -> Unit,
    )
}

/** Null where Compose does it. */
internal val LocalLineInput = staticCompositionLocalOf<LineInput?> { null }

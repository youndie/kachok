package io.github.youndie.kachok.ui.theme.material

import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldBuffer
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.text.TextRange

/**
 * A [TextFieldState] that a caller's `value` and `onValueChange` stay in charge of.
 *
 * Compose 1.13 deprecated the `BasicTextField(value: String, onValueChange)` overload, and these
 * fields keep that controlled API. The field edits [state]; [input] hands every edit to the
 * caller in the same call that makes it, so the caller's state has it before anything recomposes;
 * and whatever the caller then holds is written back into the field. An edit the caller refuses or
 * rewrites (a filter, a length limit, upper case) is therefore undone or rewritten on the next
 * frame, as it was with the old overload, and a value the caller changes on its own (a clear button)
 * shows up in the field with the cursor at its end.
 */
internal class ControlledText(
    val state: TextFieldState,
    val input: InputTransformation,
)

@Composable
internal fun rememberControlledText(
    value: String,
    onValueChange: (String) -> Unit,
): ControlledText {
    // The caret starts where the value-based field started it: before the text.
    val state = remember { TextFieldState(value, TextRange.Zero) }
    val current = rememberUpdatedState(onValueChange)
    val controlled = remember(state) { ControlledText(state, ReportEdits(current)) }
    // Read in composition on purpose: an edit the caller did not take changes the text and not the
    // caller's value, and this read is what brings the field back here to be corrected.
    val shown = state.text.toString()
    SideEffect {
        if (shown != value) state.setTextAndPlaceCursorAtEnd(value)
    }
    return controlled
}

private class ReportEdits(
    private val onValueChange: State<(String) -> Unit>,
) : InputTransformation {
    override fun TextFieldBuffer.transformInput() {
        val next = asCharSequence().toString()
        if (next != originalText.toString()) onValueChange.value(next)
    }
}

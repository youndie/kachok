@file:OptIn(ExperimentalWasmJsInterop::class)

package io.github.youndie.kachok.remote.adding

import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.viewinterop.HtmlElementView
import io.github.youndie.kachok.remote.theme.LineInput
import org.w3c.dom.HTMLInputElement

/**
 * The browser's own field: its menu has *Paste*, and so has what a phone shows after a long press. A page may not read what was
 * copied over a cleartext address, and Compose's field could offer nothing.
 */
@OptIn(ExperimentalComposeUiApi::class)
internal val BrowserLine =
    LineInput { line, modifier ->
        val now by rememberUpdatedState(line)
        val input =
            remember(line.state) {
                lineInput(
                    { now.state.setTextAndPlaceCursorAtEnd(it) },
                    { now.onFocus(it) },
                    { now.onDone() },
                )
            }
        LaunchedEffect(input) { snapshotFlow { line.state.text.toString() }.collect { input.show(it) } }
        HtmlElementView(
            factory = { input },
            modifier = modifier,
            update = {
                it.setAttribute("aria-label", line.name)
                it.readOnly = line.isReadOnly
            },
        )
    }

/** Not while it says the same: the caret would go to the end of it. */
private fun HTMLInputElement.show(text: String) {
    if (value != text) value = text
}

/** Looks as `RemoteType.field` does. Its face is named in `index.html`, whose other styles do not reach what stands inside Compose. */
@JsFun(
    """(typed, focused, done) => {
        const input = document.createElement('input');
        input.type = 'text';
        input.style.cssText = 'display: block; box-sizing: border-box; width: 100%; height: 100%; margin: 0; padding: 0; border: 0; '
            + 'outline: none; background: transparent; color: #DDE4E1; caret-color: #4FD9C2; appearance: none; border-radius: 0; '
            + 'font: 400 18px/24px "kachok mono", monospace; font-feature-settings: "calt" 0;';
        input.inputMode = 'url';
        input.enterKeyHint = 'done';
        input.autocapitalize = 'off';
        input.autocomplete = 'off';
        input.spellcheck = false;
        input.oninput = () => typed(input.value);
        input.onfocus = () => focused(true);
        input.onblur = () => focused(false);
        input.onkeydown = (event) => {
            if (event.key !== 'Enter' || event.isComposing) return;
            input.blur();
            done();
        };
        return input;
    }""",
)
private external fun lineInput(
    typed: (String) -> Unit,
    focused: (Boolean) -> Unit,
    done: () -> Unit,
): HTMLInputElement

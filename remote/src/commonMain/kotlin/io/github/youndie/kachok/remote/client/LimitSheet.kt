package io.github.youndie.kachok.remote.client

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.youndie.kachok.remote.RemoteAction
import io.github.youndie.kachok.remote.RemoteState
import io.github.youndie.kachok.remote.RemoteState.Over
import io.github.youndie.kachok.remote.theme.Field
import io.github.youndie.kachok.remote.theme.Headline
import io.github.youndie.kachok.remote.theme.Ink
import io.github.youndie.kachok.remote.theme.LocalRemoteType
import io.github.youndie.kachok.remote.theme.Note
import io.github.youndie.kachok.remote.theme.PhoneButton
import io.github.youndie.kachok.remote.theme.Press
import io.github.youndie.kachok.remote.theme.Said
import io.github.youndie.kachok.wire.Request

/** What is in the sheet where a limit is typed. It stands on the keyboard. */
@Composable
internal fun LimitSheet(
    state: RemoteState.Client,
    sheet: Over.Editing,
    onAction: (RemoteAction) -> Unit,
) {
    val limit = sheet.limit
    val typed = limit.read(sheet.field.text)
    val isSending = state.waiting.any { it is Request.SetLimits }
    val canSend = state.takesCommands && !isSending

    fun set() {
        if (canSend && typed != null) onAction(RemoteAction.SetLimit(typed))
    }
    val focus = remember { FocusRequester() }
    LaunchedEffect(focus) { focus.requestFocus() }
    Column(Modifier.padding(start = 24.dp, end = 24.dp, bottom = 8.dp)) {
        Headline(limit.title, Modifier.padding(bottom = 20.dp))
        Field(
            if (limit.isRate) "${limit.title}, ${limit.unit}" else limit.title,
            sheet.field,
            KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
            onDone = { set() },
            isReadOnly = isSending,
            isNamed = false,
            unit = limit.unit,
            only = Digits,
            focus = focus,
        ) {
            if (limit.isRate && typed != null) {
                val said = limit.inWords(typed)
                BasicText(
                    when {
                        typed == 0L -> said

                        // The unit it is typed in. The line keeps its place, so nothing jumps at the fourth digit.
                        said.endsWith(limit.unit) -> ""

                        else -> "${sheet.field.text} ${limit.unit} = $said"
                    },
                    Modifier.padding(top = 8.dp),
                    LocalRemoteType.current.figure.copy(color = Ink.hint),
                )
            }
        }
        state.answer?.takeIf { it.to != null && it.to === sheet.sent }?.let {
            val above = Modifier.padding(top = 24.dp)
            if (it.isNone) Note(it.why, above) else Said(it.why, above)
        }
        PhoneButton(
            if (isSending) "Sending" else "Set",
            { set() },
            Modifier.padding(top = 24.dp),
            isEnabled = canSend && typed != null,
            disabledGround = Ink.card,
        )
        PhoneButton(
            Limit.NONE,
            { onAction(RemoteAction.SetLimit(0)) },
            Modifier.padding(top = 8.dp),
            Press.TEXT,
            isEnabled = canSend,
        )
    }
}

private val Digits =
    InputTransformation {
        val isNumber = length <= Limit.MOST_DIGITS && asCharSequence().all { it in '0'..'9' }
        if (!isNumber) revertAllChanges()
    }

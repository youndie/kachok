package io.github.youndie.kachok.ui.remove

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.youndie.kachok.ui.settings.RemoteDeviceRow
import io.github.youndie.kachok.ui.theme.ChromeText
import io.github.youndie.kachok.ui.theme.DialogButton
import io.github.youndie.kachok.ui.theme.KachokTheme
import io.github.youndie.kachok.ui.theme.MonoSmall
import io.github.youndie.kachok.ui.theme.RowName
import io.github.youndie.kachok.ui.theme.Text

/**
 * Asked before a phone is thrown out: letting it in again takes a person at this computer and the
 * phone in their hand ([B-202](../../../../../../../../../../docs/backlog/B-202-the-window-s-section-remote-control.md)).
 */
@Composable
internal fun RevokeDeviceDialog(
    device: RemoteDeviceRow,
    modifier: Modifier = Modifier,
    onCancel: () -> Unit = {},
    onRevoke: () -> Unit = {},
) {
    val scheme = KachokTheme.colors
    // The window's keys go to what has the focus, and a dialog of text and two buttons has none.
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    KachokTheme.kit.DialogFrame(
        "Revoke device",
        DIALOG_WIDTH,
        modifier
            .onKeyEvent { event ->
                val isEscape = event.key == Key.Escape && event.type == KeyEventType.KeyDown
                if (isEscape) onCancel()
                isEscape
            }.focusRequester(focus)
            .focusable(),
    ) { edge ->
        Column(
            Modifier
                .padding(horizontal = edge)
                .fillMaxWidth()
                .background(scheme.neutralCard, RoundedCornerShape(4.dp))
                .border(1.dp, scheme.outline, RoundedCornerShape(4.dp))
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(device.name, style = RowName, color = scheme.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                "paired ${device.paired}, " +
                    if (device.isConnected) "connected now" else "last connected ${device.lastConnected}",
                style = MonoSmall.copy(fontSize = 11.sp),
                color = scheme.textMuted,
                maxLines = 1,
            )
        }
        Text(
            "It can no longer see or control this client, and any open connection closes at once. " +
                "To let it back in, pair it again with a new code.",
            style = BODY,
            color = scheme.textMuted,
            modifier = Modifier.padding(start = edge, end = edge, top = 16.dp),
        )
        Row(
            Modifier.fillMaxWidth().padding(start = edge, end = edge, top = 20.dp, bottom = edge),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DialogButton("Cancel", primary = false, onClick = onCancel)
            DialogButton("Revoke", primary = true, destructive = true, onClick = onRevoke)
        }
    }
}

private val DIALOG_WIDTH = 420.dp

/** Whole lines, the first and the last too: trimmed, the paragraph is four pixels closer to what is around it. */
private val BODY =
    ChromeText.copy(
        fontSize = 12.5.sp,
        lineHeight = 19.sp,
        lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
    )

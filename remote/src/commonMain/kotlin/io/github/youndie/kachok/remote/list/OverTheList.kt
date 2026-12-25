package io.github.youndie.kachok.remote.list

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.youndie.kachok.remote.LocalDevice
import io.github.youndie.kachok.remote.RemoteAction
import io.github.youndie.kachok.remote.RemoteState
import io.github.youndie.kachok.remote.RemoteState.Over
import io.github.youndie.kachok.remote.client.LimitSheet
import io.github.youndie.kachok.remote.theme.Body
import io.github.youndie.kachok.remote.theme.Corner
import io.github.youndie.kachok.remote.theme.Glyph
import io.github.youndie.kachok.remote.theme.Glyphs
import io.github.youndie.kachok.remote.theme.Headline
import io.github.youndie.kachok.remote.theme.Ink
import io.github.youndie.kachok.remote.theme.LocalRemoteType
import io.github.youndie.kachok.remote.theme.PhoneButton
import io.github.youndie.kachok.remote.theme.Press
import io.github.youndie.kachok.remote.theme.RemoteColours
import io.github.youndie.kachok.remote.theme.Said
import io.github.youndie.kachok.remote.theme.Words
import io.github.youndie.kachok.remote.theme.inBothScripts
import io.github.youndie.kachok.wire.Request
import androidx.compose.foundation.layout.Row as Across

/** Drawn over the page and not in a window of its own: it is what the page's model says, back button and all. */
@Composable
internal fun Over(
    state: RemoteState.Client,
    over: Over,
    onAction: (RemoteAction) -> Unit,
) {
    fun row(infoHash: String) = state.list?.rows?.firstOrNull { it.infoHash == infoHash }
    Box(
        Modifier.fillMaxSize(),
        if (over is Over.Actions || over is Over.Editing) Alignment.BottomCenter else Alignment.Center,
    ) {
        // Beside what is over it and not around it: a button is one thing to whoever listens, with all that is in it.
        Box(
            Modifier
                .fillMaxSize()
                .background(Ink.scrim)
                .semantics { contentDescription = "Close" }
                .clickable(null, null, role = Role.Button) { onAction(RemoteAction.Back) },
        )
        when (over) {
            is Over.Actions -> row(over.infoHash)?.let { Actions(state, it, onAction) }
            is Over.Removing -> row(over.infoHash)?.let { Removing(state, it, over.withData, onAction) }
            is Over.Editing -> Sheet(over.limit.title) { LimitSheet(state, over, onAction) }
            Over.Forgetting -> Forgetting(state.name, onAction)
        }
    }
}

/** The page under a sheet hears nothing of a finger on it. */
private fun Modifier.holdsTaps(): Modifier = pointerInput(Unit) { }

/** It stands on the lower edge, or on the keyboard. */
@Composable
private fun Sheet(
    title: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        Modifier
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
            .fillMaxWidth()
            .background(Ink.raisedRule, SheetCorner)
            .padding(top = 1.dp)
            .background(Ink.raised, SheetCorner)
            .holdsTaps()
            .semantics { paneTitle = title }
            .verticalScroll(rememberScrollState())
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))
            .padding(top = 23.dp, bottom = 16.dp),
        content = content,
    )
}

@Composable
private fun Actions(
    state: RemoteState.Client,
    row: Row,
    onAction: (RemoteAction) -> Unit,
) {
    val type = LocalRemoteType.current
    val sent = state.sent(row)
    val canAsk = state.takesCommands && sent == null
    Sheet(row.name) {
        Column(Modifier.padding(start = 24.dp, end = 24.dp, bottom = 15.dp)) {
            Words(
                if (row.isNamed) row.name else row.infoHash,
                Modifier.semantics { heading() },
                (if (row.isNamed) type.strong else type.hash).copy(color = RemoteColours.onSurface),
            )
            Standing(row, sent)
            if (row.torrent == null) {
                if (row.isNamed) {
                    BasicText(
                        row.infoHash,
                        Modifier.padding(top = 8.dp),
                        type.figure.copy(color = Ink.body),
                    )
                }
                row.why?.let { Said(it, Modifier.padding(top = 16.dp)) }
            }
        }
        Hairline(Ink.raisedRule)
        Column(Modifier.padding(top = 8.dp)) {
            if (row.torrent != null && row.state != RowState.CHECKING) {
                if (row.torrent.paused) {
                    Action(Glyphs.Resume, "Resume", canAsk) { onAction(RemoteAction.Ask(Request.Resume(row.infoHash))) }
                } else {
                    Action(Glyphs.Pause, "Pause", canAsk) { onAction(RemoteAction.Ask(Request.Pause(row.infoHash))) }
                }
            }
            Action(Glyphs.TakeOff, "Remove", canAsk) {
                onAction(RemoteAction.AskToRemove(row.infoHash, withData = false))
            }
            if (row.torrent != null) {
                Action(Glyphs.Delete, "Remove with data", canAsk, isDangerous = true) {
                    onAction(RemoteAction.AskToRemove(row.infoHash, withData = true))
                }
            }
        }
    }
}

/** The row's second line, whole. */
@Composable
private fun Standing(
    row: Row,
    sent: String?,
) {
    val type = LocalRemoteType.current
    val look = row.state.look
    val ink = if (sent == null) look.wordsInk else Ink.hint
    Across(Modifier.padding(top = 4.dp), Arrangement.spacedBy(6.dp)) {
        Glyph(look.glyph, look.ink, Modifier.padding(top = 2.dp).size(16.dp))
        // The computer's own words where there are any; a magnet's are in a box of their own.
        val why = row.why.takeIf { sent == null && row.torrent != null }
        Words(
            why ?: sent ?: look.words,
            Modifier.weight(1f, fill = false),
            (if (why == null) type.hint else type.figure).copy(color = ink),
        )
        row.percent?.let {
            BasicText("$it%", Modifier.padding(start = 6.dp), type.figure.copy(color = Ink.body))
        }
    }
}

@Composable
private fun Action(
    glyph: ImageVector,
    text: String,
    isEnabled: Boolean,
    isDangerous: Boolean = false,
    onPress: () -> Unit,
) {
    fun ink(usual: Color) =
        when {
            !isEnabled -> Ink.hint
            isDangerous -> RemoteColours.error
            else -> usual
        }
    Across(
        Modifier
            .fillMaxWidth()
            .clickable(isEnabled, role = Role.Button, onClick = onPress)
            .heightIn(min = 52.dp)
            .padding(horizontal = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Glyph(glyph, ink(Ink.body), Modifier.size(24.dp))
        BasicText(text, style = LocalRemoteType.current.body.copy(color = ink(RemoteColours.onSurface)))
    }
}

@Composable
private fun Removing(
    state: RemoteState.Client,
    row: Row,
    withData: Boolean,
    onAction: (RemoteAction) -> Unit,
) {
    val type = LocalRemoteType.current
    val request = if (withData) Request.RemoveWithData(row.infoHash) else Request.Remove(row.infoHash)
    Question(
        asks = if (withData) "Remove with data" else "Remove from the list",
        confirm = if (withData) "Remove and delete" else "Remove",
        isDangerous = withData,
        canConfirm = state.takesCommands && state.sent(row) == null,
        onConfirm = { onAction(RemoteAction.Ask(request)) },
        refuse = "Cancel",
        onRefuse = { onAction(RemoteAction.Back) },
    ) {
        Column(
            Modifier
                .padding(top = 16.dp)
                .fillMaxWidth()
                .background(Ink.card, Corner)
                .border(1.dp, Ink.outline, Corner)
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            Words(
                if (row.isNamed) row.name else row.infoHash,
                style = (if (row.isNamed) type.body else type.hash).copy(color = RemoteColours.onSurface),
            )
            row.torrent?.let {
                BasicText(
                    "${Figures.bytes(it.downloaded)} of ${Figures.bytes(it.totalLength)}",
                    Modifier.padding(top = 2.dp),
                    type.figure.copy(color = Ink.body),
                )
            }
        }
        Body(
            when {
                withData -> "Its files are deleted from ${state.name}. This cannot be undone."
                row.hasFiles -> "Its files stay on ${state.name}."
                else -> "Nothing of it has been downloaded yet."
            },
            Modifier.padding(top = 16.dp),
        )
    }
}

@Composable
private fun Forgetting(
    name: String,
    onAction: (RemoteAction) -> Unit,
) {
    Question(
        asks = "Forget this client?",
        confirm = "Forget",
        isDangerous = true,
        canConfirm = true,
        onConfirm = { onAction(RemoteAction.ConfirmForget) },
        refuse = "Keep it",
        onRefuse = { onAction(RemoteAction.Back) },
    ) {
        Body(
            "This ${LocalDevice.current} will have to be paired with $name again. The computer still lists it, until it is revoked there.",
            Modifier.padding(top = 16.dp),
        )
    }
}

@Composable
private fun Question(
    asks: String,
    confirm: String,
    isDangerous: Boolean,
    canConfirm: Boolean,
    onConfirm: () -> Unit,
    refuse: String,
    onRefuse: () -> Unit,
    about: @Composable ColumnScope.() -> Unit,
) {
    Column(
        Modifier
            .safeDrawingPadding()
            .padding(24.dp)
            .widthIn(max = 342.dp)
            .fillMaxWidth()
            .background(Ink.raised, CardCorner)
            .border(1.dp, Ink.raisedRule, CardCorner)
            .holdsTaps()
            .semantics { paneTitle = asks }
            .verticalScroll(rememberScrollState())
            .padding(start = 24.dp, top = 24.dp, end = 24.dp, bottom = 16.dp),
    ) {
        Headline(asks)
        about()
        PhoneButton(
            confirm,
            onConfirm,
            Modifier.padding(top = 24.dp),
            press = if (isDangerous) Press.DANGER else Press.FILLED,
            isEnabled = canConfirm,
            disabledGround = Ink.card,
        )
        PhoneButton(refuse, onRefuse, Modifier.padding(top = 8.dp), press = Press.QUIET)
    }
}

private val CardCorner = RoundedCornerShape(6.dp)
private val SheetCorner = RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp)

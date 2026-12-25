package io.github.youndie.kachok.remote.adding

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import io.github.youndie.kachok.remote.RemoteAction
import io.github.youndie.kachok.remote.RemoteState
import io.github.youndie.kachok.remote.list.Figures
import io.github.youndie.kachok.remote.list.GlyphButton
import io.github.youndie.kachok.remote.list.StandingBand
import io.github.youndie.kachok.remote.list.isAdding
import io.github.youndie.kachok.remote.theme.Body
import io.github.youndie.kachok.remote.theme.Corner
import io.github.youndie.kachok.remote.theme.Field
import io.github.youndie.kachok.remote.theme.Glyphs
import io.github.youndie.kachok.remote.theme.Headline
import io.github.youndie.kachok.remote.theme.Hint
import io.github.youndie.kachok.remote.theme.Ink
import io.github.youndie.kachok.remote.theme.LocalRemoteType
import io.github.youndie.kachok.remote.theme.NO_ALTERNATES
import io.github.youndie.kachok.remote.theme.Note
import io.github.youndie.kachok.remote.theme.PhoneButton
import io.github.youndie.kachok.remote.theme.Press
import io.github.youndie.kachok.remote.theme.RemoteColours
import io.github.youndie.kachok.remote.theme.Said
import io.github.youndie.kachok.remote.theme.inBothScripts
import io.github.youndie.kachok.wire.MagnetCheck
import kotlinx.coroutines.flow.drop

/** A magnet link or a file, for the computer to download. */
@Composable
internal fun AddScreen(
    state: RemoteState.Client,
    adding: Adding,
    onAction: (RemoteAction) -> Unit,
) {
    val say by rememberUpdatedState(onAction)
    LaunchedEffect(adding.link) {
        snapshotFlow { adding.link.text.toString() }.drop(1).collect { say(RemoteAction.LinkTyped) }
    }
    // The phone's own way out of a field is to put the keyboard away, and that leaves it where it was.
    val focus = LocalFocusManager.current
    val hasKeyboard = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    LaunchedEffect(hasKeyboard) { if (!hasKeyboard) focus.clearFocus() }
    val isSending = state.waiting.any { it.isAdding }
    val canSend = state.takesCommands && !isSending && adding.request() != null
    Column(Modifier.fillMaxSize().background(RemoteColours.surface).safeDrawingPadding()) {
        Row(Modifier.padding(start = 12.dp, top = 8.dp)) {
            GlyphButton(Glyphs.Back, Ink.body, "Back") { onAction(RemoteAction.Back) }
        }
        StandingBand(state, onAction)
        Column(
            Modifier
                .weight(1f)
                .pointerInput(Unit) { detectTapGestures { focus.clearFocus() } }
                .verticalScroll(rememberScrollState())
                .padding(start = 24.dp, top = 4.dp, end = 24.dp, bottom = 24.dp),
        ) {
            Headline("Add a torrent")
            Body("${state.name} downloads it into its own folder.", Modifier.padding(top = 12.dp, bottom = 28.dp))
            Field(
                "Magnet link",
                adding.link,
                LinkKeyboard,
                onDone = { focus.clearFocus() },
                placeholder = MAGNET,
                isWrong = adding.isJudged,
                isReadOnly = isSending,
                onLeave = { onAction(RemoteAction.LinkLeft) },
                isPlain = true,
            ) { UnderTheLink(adding) }
            if (adding.file == null) {
                PhoneButton(
                    "Choose a .torrent file",
                    { onAction(RemoteAction.ChooseFile) },
                    Modifier.padding(top = 24.dp),
                    Press.OUTLINED,
                    isEnabled = !isSending,
                )
            } else {
                Card(adding.file, Modifier.padding(top = 24.dp), if (isSending) null else onAction)
            }
            WhatIsWrong(state, adding, Modifier.padding(top = 24.dp))
            PhoneButton(
                if (isSending) "Sending" else "Add",
                { onAction(RemoteAction.Send) },
                Modifier.padding(top = 24.dp),
                isEnabled = canSend,
            )
        }
    }
}

private val LinkKeyboard =
    KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done)

/** What the link says it is, or what is wrong with it, or what can be done instead. */
@Composable
private fun UnderTheLink(adding: Adding) {
    val type = LocalRemoteType.current
    val link =
        adding.link.text
            .trim()
            .toString()
    val check = MagnetCheck.of(link)
    when {
        check is MagnetCheck.Usable -> {
            BasicText("Info hash", Modifier.padding(top = 12.dp), type.label.copy(color = Ink.body))
            BasicText(check.infoHash, Modifier.padding(top = 4.dp), type.figure.copy(color = RemoteColours.onSurface))
        }

        adding.isJudged && check is MagnetCheck.Unusable -> {
            val sentence = check.why
            val mono = SpanStyle(fontFamily = type.figure.fontFamily, fontFeatureSettings = NO_ALTERNATES)
            BasicText(
                buildAnnotatedString {
                    append(sentence.removeSuffix(MAGNET))
                    if (sentence.endsWith(MAGNET)) withStyle(mono) { append(MAGNET) }
                },
                Modifier.padding(top = 8.dp),
                type.hint.copy(color = RemoteColours.error),
            )
        }

        adding.file != null -> {
            Hint("A link pasted here takes the place of the file.")
        }

        else -> {
            Hint("Paste it here, or choose a file below.")
        }
    }
}

/** [onAction] is null while the file cannot be taken back. */
@Composable
private fun Card(
    file: TorrentFile,
    modifier: Modifier,
    onAction: ((RemoteAction) -> Unit)?,
) {
    val type = LocalRemoteType.current
    Row(
        modifier
            .fillMaxWidth()
            .background(Ink.band, Corner)
            .border(1.dp, Ink.outline, Corner)
            .padding(start = 16.dp, top = 12.dp, end = 1.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            BasicText(
                inBothScripts(file.name),
                style = type.label.copy(color = RemoteColours.onSurface),
                overflow = TextOverflow.Ellipsis,
                maxLines = 4,
            )
            file.size?.let {
                BasicText(Figures.bytes(it), Modifier.padding(top = 4.dp), type.figure.copy(color = Ink.body))
            }
        }
        onAction?.let { GlyphButton(Glyphs.Close, Ink.body, "Take the file back") { it(RemoteAction.TakeFileBack) } }
    }
}

/** The app's own about the file, or whatever came of what was sent from here. */
@Composable
private fun WhatIsWrong(
    state: RemoteState.Client,
    adding: Adding,
    modifier: Modifier,
) {
    val answer = state.answer?.takeIf { it.to != null && it.to === adding.sent }
    when {
        adding.file?.wrong != null -> Note(adding.file.wrong, modifier)
        answer == null -> Unit
        answer.isNone -> Note(answer.why, modifier)
        else -> Said(answer.why, modifier)
    }
}

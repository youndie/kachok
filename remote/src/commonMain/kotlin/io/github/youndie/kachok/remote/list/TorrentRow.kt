package io.github.youndie.kachok.remote.list

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.youndie.kachok.remote.RemoteState
import io.github.youndie.kachok.remote.theme.Glyph
import io.github.youndie.kachok.remote.theme.Glyphs
import io.github.youndie.kachok.remote.theme.Ink
import io.github.youndie.kachok.remote.theme.LocalRemoteType
import io.github.youndie.kachok.remote.theme.RemoteColours
import io.github.youndie.kachok.remote.theme.Travelling
import io.github.youndie.kachok.remote.theme.Warning
import io.github.youndie.kachok.remote.theme.inBothScripts
import io.github.youndie.kachok.wire.Request
import androidx.compose.foundation.layout.Row as Across

/** How a state is said and drawn. The glyph is never alone: the words say the same. */
internal class Look(
    val glyph: ImageVector,
    val words: String,
    val ink: Color,
    /** Of the words, which are for reading where the glyph is for finding. */
    val wordsInk: Color = ink,
    val nameInk: Color = RemoteColours.onSurface,
    val shareInk: Color = ink,
)

internal val RowState.look: Look
    get() =
        when (this) {
            RowState.METADATA -> {
                Look(Glyphs.Link, "Getting the metadata", Ink.hint, wordsInk = Ink.body, nameInk = Ink.body)
            }

            RowState.DOWNLOADING -> {
                Look(
                    Glyphs.Down,
                    "Downloading",
                    RemoteColours.primary,
                    wordsInk = RemoteColours.onSurface,
                    shareInk = RemoteColours.onSurface,
                )
            }

            RowState.CHECKING -> {
                Look(Glyphs.Checking, "Checking", Warning)
            }

            RowState.SEEDING -> {
                Look(Glyphs.Up, "Seeding", RemoteColours.primary, shareInk = Ink.body)
            }

            RowState.QUEUED -> {
                Look(Glyphs.Queued, "Waiting for its turn", Ink.hint, nameInk = Ink.hint)
            }

            RowState.PAUSED -> {
                Look(Glyphs.Pause, "Paused", Ink.hint, nameInk = Ink.hint)
            }

            RowState.ERROR -> {
                Look(Glyphs.Failed, "Error", RemoteColours.error, Ink.errorDetail, nameInk = RemoteColours.error)
            }
        }

/** What stands in the place of the state's words while the computer has not said that it was done, or null. */
internal fun RemoteState.Client.sent(row: Row): String? =
    when (waiting.firstOrNull { it.torrent == row.infoHash }) {
        null -> null
        is Request.Pause -> "Pause sent"
        is Request.Resume -> "Resume sent"
        else -> "Removal sent"
    }

@Composable
internal fun TorrentRow(
    row: Row,
    sent: String?,
    onPress: () -> Unit,
    onLongPress: () -> Unit,
) {
    val type = LocalRemoteType.current
    val look = row.state.look
    val isError = row.state == RowState.ERROR
    Across(
        Modifier
            .fillMaxWidth()
            .background(if (isError) Ink.errorTint else Color.Transparent)
            .combinedClickable(onLongClickLabel = "What can be done", onLongClick = onLongPress, onClick = onPress)
            .onRightClick(onLongPress)
            .heightIn(min = 81.dp)
            .padding(start = 24.dp, top = 11.dp, end = 24.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Glyph(look.glyph, look.ink, Modifier.padding(top = 2.dp).size(20.dp), if (isError) look.words else null)
        Column(Modifier.weight(1f)) {
            Across(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                BasicText(
                    inBothScripts(row.name),
                    Modifier.weight(1f),
                    (if (row.isNamed) type.body else type.hash).copy(color = look.nameInk),
                    overflow = TextOverflow.Ellipsis,
                    maxLines = 1,
                )
                row.percent?.let {
                    BasicText(
                        "$it%",
                        Modifier.widthIn(min = 34.dp),
                        type.share.copy(color = look.shareInk, textAlign = TextAlign.End),
                    )
                }
            }
            // A magnet that failed has no bar, and its sentence has the bar's place too.
            val isBarless = isError && row.torrent == null
            if (!isBarless) Bar(row, look, Modifier.padding(top = 6.dp))
            if (isError && sent == null) {
                BasicText(
                    row.why.orEmpty(),
                    Modifier.padding(top = if (isBarless) 2.dp else 6.dp),
                    (if (isBarless) type.rowErrorOnTwoLines else type.rowError).copy(color = Ink.errorDetail),
                    overflow = TextOverflow.Ellipsis,
                    maxLines = if (isBarless) 2 else 1,
                )
            } else {
                Across(Modifier.padding(top = 6.dp), Arrangement.spacedBy(12.dp)) {
                    BasicText(
                        sent ?: look.words,
                        Modifier.weight(1f),
                        type.hint.copy(color = if (sent == null) look.wordsInk else Ink.hint),
                        overflow = TextOverflow.Ellipsis,
                        maxLines = 1,
                    )
                    Progress(row)
                }
            }
        }
    }
}

/** What a long press does, for whoever has a mouse: nobody holds its button down to see what comes. */
@Composable
private fun Modifier.onRightClick(act: () -> Unit): Modifier {
    val latest by rememberUpdatedState(act)
    return pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent()
                if (event.type == PointerEventType.Press && event.buttons.isSecondaryPressed) latest()
            }
        }
    }
}

@Composable
internal fun Bar(
    row: Row,
    look: Look,
    modifier: Modifier,
) {
    if (row.state == RowState.METADATA) {
        return Travelling(says = null, modifier, RemoteColours.primary.copy(alpha = 0.55f), piece = 0.34f)
    }
    val track = if (row.state == RowState.ERROR) Ink.errorTrack else Ink.rule
    Box(
        modifier
            .fillMaxWidth()
            .height(4.dp)
            .clip(CircleShape)
            .background(track),
    ) {
        Box(
            Modifier
                .fillMaxWidth((row.percent ?: 0) / 100f)
                .height(4.dp)
                .background(look.ink, CircleShape),
        )
    }
}

/** At the end of the second line: the pieces while they are read, the rates after that. */
@Composable
private fun Progress(row: Row) {
    if (row.state == RowState.CHECKING) {
        row.torrent?.let {
            BasicText(
                "${it.verifiedPieces} of ${it.verifyingOf} pieces",
                style = LocalRemoteType.current.figure.copy(color = Ink.body),
            )
        }
        return
    }
    val rates = row.rates?.takeIf { it.downBytesPerSecond + it.upBytesPerSecond > 0 } ?: return
    Across(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        val isDownloading = row.state == RowState.DOWNLOADING
        RateInItsPlace(isDown = true, rates.downBytesPerSecond, isMain = isDownloading)
        RateInItsPlace(isDown = false, rates.upBytesPerSecond, isMain = !isDownloading)
    }
}

/** Nothing is not said, and its place stays: the other one does not move into it. */
@Composable
private fun RateInItsPlace(
    isDown: Boolean,
    bytesPerSecond: Long,
    isMain: Boolean,
) {
    val ink = if (isMain) RemoteColours.onSurface else Ink.body
    if (bytesPerSecond == 0L) {
        // Its place is a glyph, the gap and the figure.
        if (!isDown) Spacer(Modifier.width(18.dp + RATE))
    } else {
        Rate(isDown, bytesPerSecond, ink, TextAlign.End)
    }
}

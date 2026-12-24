package io.github.youndie.kachok.remote.list

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.youndie.kachok.remote.RemoteAction
import io.github.youndie.kachok.remote.RemoteState
import io.github.youndie.kachok.remote.RemoteState.Standing
import io.github.youndie.kachok.remote.theme.Body
import io.github.youndie.kachok.remote.theme.Corner
import io.github.youndie.kachok.remote.theme.Glyph
import io.github.youndie.kachok.remote.theme.Glyphs
import io.github.youndie.kachok.remote.theme.Headline
import io.github.youndie.kachok.remote.theme.Ink
import io.github.youndie.kachok.remote.theme.LocalRemoteType
import io.github.youndie.kachok.remote.theme.PhoneButton
import io.github.youndie.kachok.remote.theme.RemoteColours
import io.github.youndie.kachok.remote.theme.Ring
import io.github.youndie.kachok.remote.theme.Travelling
import io.github.youndie.kachok.remote.theme.inBothScripts

/** The computer's torrents, and what stands over them. */
@Composable
internal fun ListScreen(
    state: RemoteState.Client,
    onAction: (RemoteAction) -> Unit,
) {
    Box(Modifier.fillMaxSize().background(RemoteColours.surface)) {
        Column(
            Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                // Nobody who listens to the page is led to what is under a sheet.
                .then(if (state.over == null) Modifier else Modifier.clearAndSetSemantics {}),
        ) {
            Header(state, onAction)
            Hairline(Ink.rule)
            StandingBand(state, onAction)
            state.answer?.let { AnswerBand(it) { onAction(RemoteAction.Dismiss) } }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                val list = state.list
                when {
                    list != null && list.rows.isEmpty() -> Nothing(state.name)
                    list != null -> Rows(state, list, onAction)
                    !state.needsSomebody -> Travelling("Connecting", Modifier.padding(24.dp))
                }
            }
            Hairline(Ink.rule)
            PhoneButton(
                "Add a torrent",
                { onAction(RemoteAction.Add) },
                Modifier.padding(start = 24.dp, top = 15.dp, end = 24.dp, bottom = 24.dp),
                glyph = Glyphs.Add,
                isEnabled = state.takesCommands,
            )
        }
        state.over?.let { Over(state, it, onAction) }
    }
}

/** The phone cannot get to the computer by trying again. */
internal val RemoteState.Client.needsSomebody: Boolean get() = standing == Standing.NOT_PERMITTED || isLost

/** Whether [StandingBand] has something to say. Before there is a list its bar says it, and says it still. */
internal val RemoteState.Client.isToldOf: Boolean
    get() = needsSomebody || said != null || (isOutOfDate && list != null)

@Composable
private fun Header(
    state: RemoteState.Client,
    onAction: (RemoteAction) -> Unit,
) {
    val figure = LocalRemoteType.current.figure
    Column(Modifier.heightIn(min = 88.dp).padding(start = 24.dp, top = 8.dp, end = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BasicText(
                state.name,
                Modifier.weight(1f).semantics { heading() },
                LocalRemoteType.current.headline.copy(color = RemoteColours.onSurface),
                overflow = TextOverflow.Ellipsis,
                maxLines = 1,
            )
            GlyphButton(Glyphs.Settings, Ink.body, "${state.name}: its limits, and forgetting it") {
                onAction(RemoteAction.OpenClient)
            }
        }
        val totals = state.list?.totals
        if (totals == null) {
            BasicText(state.address, style = figure.copy(color = Ink.hint))
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                for ((isDown, rate) in listOf(true to totals.downBytesPerSecond, false to totals.upBytesPerSecond)) {
                    Rate(isDown, rate, if (rate == 0L) Ink.hint else RemoteColours.onSurface, TextAlign.Start)
                }
            }
        }
    }
}

@Composable
internal fun Rate(
    isDown: Boolean,
    bytesPerSecond: Long,
    ink: Color,
    align: TextAlign,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
        Glyph(if (isDown) Glyphs.Down else Glyphs.Up, ink, Modifier.size(16.dp), if (isDown) "down" else "up")
        BasicText(
            Figures.rate(bytesPerSecond),
            // Ten characters, so that nothing beside a rate moves when it changes.
            Modifier.widthIn(min = RATE),
            LocalRemoteType.current.figure.copy(color = ink, textAlign = align),
        )
    }
}

@Composable
internal fun GlyphButton(
    glyph: ImageVector,
    ink: Color,
    says: String,
    onPress: () -> Unit,
) {
    Box(
        Modifier.size(48.dp).clip(Corner).clickable(role = Role.Button, onClick = onPress),
        contentAlignment = Alignment.Center,
    ) { Glyph(glyph, ink, Modifier.size(24.dp), says) }
}

@Composable
internal fun Hairline(ink: Color): Unit = Box(Modifier.fillMaxWidth().height(1.dp).background(ink))

/** That what is under it is not of now, and what to do about it where there is something. */
@Composable
internal fun StandingBand(
    state: RemoteState.Client,
    onAction: (RemoteAction) -> Unit,
) {
    when {
        state.standing == Standing.NOT_PERMITTED -> {
            Band(
                "This phone may not reach the local network. Allow it in the phone's settings, under Permissions, " +
                    "where Android calls it Nearby devices.",
                "Open settings",
            ) { onAction(RemoteAction.OpenSettings) }
        }

        state.isLost -> {
            Band("${state.name} has not answered for a while. Its address may have changed.", "Pair again") {
                onAction(RemoteAction.PairAgain)
            }
        }

        state.isToldOf -> {
            Column(Modifier.fillMaxWidth().background(Ink.band).semantics { liveRegion = LiveRegionMode.Polite }) {
                Row(Modifier.padding(horizontal = 24.dp, vertical = 14.dp), Arrangement.spacedBy(12.dp)) {
                    Glyph(Glyphs.Unlinked, Ink.body, Modifier.padding(top = 2.dp).size(20.dp))
                    Column(Modifier.weight(1f)) {
                        val type = LocalRemoteType.current
                        BasicText(
                            "Not connected — trying again",
                            style = type.body.copy(color = RemoteColours.onSurface),
                        )
                        state.said?.let { BasicText(it, style = type.figure.copy(color = Ink.body)) }
                    }
                }
                Hairline(Ink.rule)
            }
        }
    }
}

@Composable
private fun Band(
    sentence: String,
    button: String,
    onPress: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().background(Ink.errorBand).semantics { liveRegion = LiveRegionMode.Polite }) {
        Row(Modifier.padding(horizontal = 24.dp, vertical = 16.dp), Arrangement.spacedBy(12.dp)) {
            Glyph(Glyphs.Unlinked, RemoteColours.error, Modifier.padding(top = 2.dp).size(20.dp))
            BasicText(
                inBothScripts(sentence),
                Modifier.weight(1f),
                LocalRemoteType.current.body.copy(color = RemoteColours.error),
            )
        }
        PhoneButton(button, onPress, Modifier.padding(start = 24.dp, end = 24.dp, bottom = 16.dp))
        Hairline(Ink.errorRule)
    }
}

/** What came of a request, until somebody has read it. */
@Composable
internal fun AnswerBand(
    answer: Answer,
    onDismiss: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().background(Ink.errorBand).semantics { liveRegion = LiveRegionMode.Polite }) {
        Row(Modifier.padding(start = 24.dp, top = 8.dp, end = 12.dp, bottom = 8.dp), Arrangement.spacedBy(12.dp)) {
            Row(Modifier.weight(1f).align(Alignment.CenterVertically), Arrangement.spacedBy(12.dp)) {
                Glyph(Glyphs.Failed, RemoteColours.error, Modifier.padding(top = 6.dp).size(20.dp))
                val type = LocalRemoteType.current
                // The face says whose words they are: that there was no answer is the app's own.
                BasicText(
                    answer.why,
                    Modifier.weight(1f).padding(vertical = 4.dp),
                    (if (answer.isNone) type.body else type.figure).copy(color = RemoteColours.error),
                )
            }
            GlyphButton(Glyphs.Close, Ink.errorDetail, "Dismiss", onDismiss)
        }
        Hairline(Ink.errorRule)
    }
}

@Composable
private fun Nothing(name: String) {
    Column(Modifier.padding(start = 24.dp, top = 40.dp, end = 24.dp)) {
        Ring(Glyphs.Down, RemoteColours.primary, Ink.rule)
        Headline("Nothing here yet", Modifier.padding(top = 24.dp))
        Body("Add a magnet link or a .torrent file, and $name starts downloading it.", Modifier.padding(top = 12.dp))
    }
}

@Composable
private fun Rows(
    state: RemoteState.Client,
    list: TorrentList,
    onAction: (RemoteAction) -> Unit,
) {
    LazyColumn(Modifier.fillMaxSize().alpha(if (state.isOutOfDate) 0.6f else 1f)) {
        items(list.rows, key = { it.infoHash }) { row ->
            val actions = RemoteAction.OpenActions(row.infoHash)
            // All there is to know of a magnet is on its sheet.
            val press = if (row.torrent == null) actions else RemoteAction.Open(row.infoHash)
            TorrentRow(row, state.sent(row), onPress = { onAction(press) }, onLongPress = { onAction(actions) })
            Hairline(Ink.raised)
        }
    }
}

internal val RATE = 84.dp

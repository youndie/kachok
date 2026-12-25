package io.github.youndie.kachok.remote.details

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.youndie.kachok.remote.RemoteAction
import io.github.youndie.kachok.remote.RemoteState
import io.github.youndie.kachok.remote.RemoteState.Tab
import io.github.youndie.kachok.remote.list.AnswerBand
import io.github.youndie.kachok.remote.list.Bar
import io.github.youndie.kachok.remote.list.Figures
import io.github.youndie.kachok.remote.list.GlyphButton
import io.github.youndie.kachok.remote.list.Hairline
import io.github.youndie.kachok.remote.list.Rate
import io.github.youndie.kachok.remote.list.Rates
import io.github.youndie.kachok.remote.list.RowState
import io.github.youndie.kachok.remote.list.StandingBand
import io.github.youndie.kachok.remote.list.isRecheck
import io.github.youndie.kachok.remote.list.isToldOf
import io.github.youndie.kachok.remote.list.look
import io.github.youndie.kachok.remote.list.sent
import io.github.youndie.kachok.remote.theme.Body
import io.github.youndie.kachok.remote.theme.Corner
import io.github.youndie.kachok.remote.theme.Glyph
import io.github.youndie.kachok.remote.theme.Glyphs
import io.github.youndie.kachok.remote.theme.Headline
import io.github.youndie.kachok.remote.theme.Ink
import io.github.youndie.kachok.remote.theme.LocalRemoteType
import io.github.youndie.kachok.remote.theme.Page
import io.github.youndie.kachok.remote.theme.PhoneButton
import io.github.youndie.kachok.remote.theme.RemoteColours
import io.github.youndie.kachok.remote.theme.Ring
import io.github.youndie.kachok.remote.theme.Words
import io.github.youndie.kachok.remote.theme.inBothScripts
import io.github.youndie.kachok.wire.Request
import io.github.youndie.kachok.wire.TorrentState
import io.github.youndie.kachok.remote.list.Row as Listed

/** One torrent, from its row. */
@Composable
internal fun DetailsScreen(
    state: RemoteState.Client,
    details: RemoteState.Details,
    onAction: (RemoteAction) -> Unit,
) {
    val row = state.list?.rows?.firstOrNull { it.infoHash == details.infoHash }
    val torrent = row?.torrent
    if (details.isGone || torrent == null) return Gone(state.name, onAction)
    val ofNow = Modifier.alpha(if (state.isOutOfDate) 0.6f else 1f)
    BoxWithConstraints(Modifier.fillMaxSize().background(RemoteColours.surface)) {
        // A name or a sentence of any length leaves something for what is under the tabs.
        val most = maxHeight * 0.6f
        Column {
            Column(
                Modifier
                    .background(if (row.state == RowState.ERROR) Ink.errorTint else Color.Transparent)
                    .windowInsetsPadding(
                        WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
                    ),
            ) {
                TopRow(state, row, onAction)
                StandingBand(state, onAction)
                state.answer?.let { AnswerBand(it) { onAction(RemoteAction.Dismiss) } }
                Column(ofNow.heightIn(max = most).verticalScroll(rememberScrollState())) {
                    // Under a band the name keeps the distance it has from the way back.
                    val isUnderBand = state.isToldOf || state.answer != null
                    Head(row, torrent, if (isUnderBand) 16.dp else 4.dp)
                }
            }
            Column(
                Modifier
                    .weight(1f)
                    .windowInsetsPadding(
                        WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal),
                    ),
            ) {
                Tabs(details.tab, ofNow) { onAction(RemoteAction.Show(it)) }
                Hairline(Ink.rule)
                when (details.tab) {
                    Tab.FILES -> Files(torrent.files, ofNow)
                    Tab.PEERS -> Peers(torrent.peers.fastestFirst(), hasRates = row.rates != null, ofNow)
                    Tab.TRACKERS -> Trackers(torrent.trackers, ofNow)
                }
            }
        }
    }
}

/** The way back, and the one thing that can be asked for here. */
@Composable
private fun TopRow(
    state: RemoteState.Client,
    row: Listed,
    onAction: (RemoteAction) -> Unit,
) {
    val sent = state.sent(row)
    val canAsk = state.takesCommands && sent == null && !row.isRecheck
    val isPaused = row.state == RowState.PAUSED || (row.state == RowState.CHECKING && row.torrent?.paused == true)
    val ink = if (canAsk) RemoteColours.primary else Ink.hint
    Row(
        Modifier.fillMaxWidth().padding(start = 12.dp, top = 8.dp, end = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        GlyphButton(Glyphs.Back, Ink.body, "Back") { onAction(RemoteAction.Back) }
        Row(
            Modifier
                .height(48.dp)
                .clip(Corner)
                .clickable(canAsk, role = Role.Button) {
                    val hash = row.infoHash
                    onAction(RemoteAction.Ask(if (isPaused) Request.Resume(hash) else Request.Pause(hash)))
                }.padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Glyph(if (isPaused) Glyphs.Resume else Glyphs.Pause, ink, Modifier.size(22.dp))
            BasicText(
                sent ?: if (isPaused) "Resume" else "Pause",
                style = LocalRemoteType.current.strong.copy(color = ink),
            )
        }
    }
}

@Composable
private fun Head(
    row: Listed,
    torrent: TorrentState,
    top: Dp,
) {
    val type = LocalRemoteType.current
    val look = row.state.look
    val isError = row.state == RowState.ERROR
    Column(Modifier.fillMaxWidth().padding(start = 24.dp, top = top, end = 24.dp, bottom = 16.dp)) {
        Words(
            row.name,
            Modifier.semantics { heading() },
            type.title.copy(color = if (isError) RemoteColours.error else RemoteColours.onSurface),
        )
        Row(
            Modifier.padding(top = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Glyph(look.glyph, look.ink, Modifier.size(20.dp))
            BasicText(
                look.words,
                Modifier.weight(1f),
                type.strong.copy(color = if (isError) look.ink else look.wordsInk),
            )
            row.percent?.let { BasicText("$it%", style = type.number.copy(color = look.shareInk)) }
        }
        Bar(row, look, Modifier.padding(top = 8.dp))
        row.why?.let {
            Words(it, Modifier.padding(top = 10.dp), type.refusal.copy(color = RemoteColours.error))
        }
        BasicText(
            row.howMuch(torrent),
            Modifier.padding(top = 10.dp),
            type.figure.copy(color = if (isError) Ink.errorDetail else Ink.body),
        )
        // Their place stays without them, so that the tabs do not move when the computer stops answering.
        Row(Modifier.padding(top = 4.dp).heightIn(min = 20.dp), Arrangement.spacedBy(12.dp)) {
            row.rates?.let { BothRates(it, row.state) }
        }
    }
}

@Composable
private fun BothRates(
    rates: Rates,
    state: RowState,
) {
    val isSeeding = state == RowState.SEEDING
    for ((isDown, rate) in listOf(true to rates.downBytesPerSecond, false to rates.upBytesPerSecond)) {
        val ink =
            when {
                state == RowState.ERROR -> Ink.errorDetail
                rate == 0L -> Ink.hint
                isDown != isSeeding -> RemoteColours.onSurface
                else -> Ink.body
            }
        Rate(isDown, rate, ink, TextAlign.Start)
    }
}

@Composable
private fun Tabs(
    chosen: Tab,
    modifier: Modifier,
    onChoose: (Tab) -> Unit,
) {
    Row(modifier.fillMaxWidth().padding(horizontal = 24.dp).selectableGroup()) {
        for (tab in Tab.entries) {
            val isChosen = tab == chosen
            Row(
                Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .selectable(isChosen, role = Role.Tab) { onChoose(tab) }
                    .drawBehind {
                        val line = 2.dp.toPx()
                        if (isChosen) {
                            drawRect(RemoteColours.primary, Offset(0f, size.height - line), Size(size.width, line))
                        }
                    },
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BasicText(
                    tab.words,
                    style =
                        LocalRemoteType.current.strong.copy(
                            color = if (isChosen) RemoteColours.onSurface else Ink.hint,
                        ),
                )
            }
        }
    }
}

private val Tab.words: String
    get() =
        when (this) {
            Tab.FILES -> "Files"
            Tab.PEERS -> "Peers"
            Tab.TRACKERS -> "Trackers"
        }

private fun Listed.howMuch(torrent: TorrentState): String =
    if (state == RowState.CHECKING) {
        "${torrent.verifiedPieces} of ${torrent.verifyingOf} pieces"
    } else {
        "${Figures.bytes(torrent.downloaded)} of ${Figures.bytes(torrent.totalLength)}"
    }

@Composable
private fun Gone(
    computer: String,
    onAction: (RemoteAction) -> Unit,
) {
    Page(buttons = { PhoneButton("Back to the list", { onAction(RemoteAction.Back) }) }) {
        Ring(Glyphs.TakeOff, Ink.body, Ink.rule)
        Headline("This torrent was removed", Modifier.padding(top = 24.dp))
        Body("It is no longer in the list on $computer.", Modifier.padding(top = 16.dp))
    }
}

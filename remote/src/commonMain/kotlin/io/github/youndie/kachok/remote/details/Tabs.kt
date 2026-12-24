package io.github.youndie.kachok.remote.details

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import io.github.youndie.kachok.remote.list.Figures
import io.github.youndie.kachok.remote.list.Hairline
import io.github.youndie.kachok.remote.list.percent
import io.github.youndie.kachok.remote.theme.Ink
import io.github.youndie.kachok.remote.theme.LocalRemoteType
import io.github.youndie.kachok.remote.theme.RemoteColours
import io.github.youndie.kachok.remote.theme.inBothScripts
import io.github.youndie.kachok.wire.FileState
import io.github.youndie.kachok.wire.PeerState
import io.github.youndie.kachok.wire.TrackerState

// None of the three lists has a key: a path, an address and a url may each be there twice.

@Composable
internal fun Files(
    files: List<FileState>,
    modifier: Modifier,
) {
    val type = LocalRemoteType.current
    LazyColumn(modifier.fillMaxSize()) {
        items(files) { file ->
            val ink = if (file.wanted) Ink.body else Ink.hint
            Line {
                BasicText(
                    inBothScripts(file.path),
                    style = type.body.copy(color = if (file.wanted) RemoteColours.onSurface else Ink.hint),
                )
                Row(Modifier.fillMaxWidth().padding(top = 2.dp), Arrangement.SpaceBetween) {
                    BasicText(Figures.bytes(file.length), style = type.figure.copy(color = ink))
                    BasicText(file.share, style = (if (file.wanted) type.figure else type.hint).copy(color = ink))
                }
            }
        }
    }
}

/** Rounded down, as a torrent's is. There is nothing to fetch of an empty file. */
internal val FileState.share: String get() = if (wanted) "${percent(verifiedBytes, length) ?: 100}%" else "Not wanted"

@Composable
internal fun Peers(
    peers: List<PeerState>,
    hasRates: Boolean,
    modifier: Modifier,
) {
    val type = LocalRemoteType.current
    LazyColumn(modifier.fillMaxSize()) {
        item { FirstLine(peers.size) }
        items(peers) { peer ->
            Line {
                BasicText(
                    peer.address,
                    style = type.figure.copy(color = RemoteColours.onSurface),
                    // Both ends stay, and the port is one of them.
                    overflow = TextOverflow.MiddleEllipsis,
                    maxLines = 1,
                )
                Row(Modifier.fillMaxWidth().padding(top = 6.dp), Arrangement.spacedBy(12.dp)) {
                    BasicText(
                        peer.client.ifBlank { "—" },
                        Modifier.weight(1f),
                        type.hint.copy(color = if (peer.client.isBlank()) Ink.hint else Ink.body),
                        overflow = TextOverflow.Ellipsis,
                        maxLines = 1,
                    )
                    if (hasRates) {
                        val ink = if (peer.downBytesPerSecond == 0L) Ink.hint else RemoteColours.onSurface
                        BasicText(Figures.rate(peer.downBytesPerSecond), style = type.figure.copy(color = ink))
                    }
                }
            }
        }
    }
}

@Composable
private fun FirstLine(count: Int) {
    val type = LocalRemoteType.current
    val figure = SpanStyle(fontFamily = type.figure.fontFamily)
    BasicText(
        if (count == 0) {
            buildAnnotatedString { append("No peers connected.") }
        } else {
            buildAnnotatedString {
                withStyle(figure) { append("$count") }
                append(" connected, the fastest first")
            }
        },
        Modifier.padding(start = 24.dp, top = 10.dp, end = 24.dp, bottom = 10.dp),
        type.hint.copy(color = Ink.hint),
    )
    Hairline(Ink.raised)
}

/** Of one rate by address, so that they do not change places every second. */
internal fun List<PeerState>.fastestFirst(): List<PeerState> =
    sortedWith(compareByDescending<PeerState> { it.downBytesPerSecond }.thenBy { it.address })

@Composable
internal fun Trackers(
    trackers: List<TrackerState>,
    modifier: Modifier,
) {
    val type = LocalRemoteType.current
    LazyColumn(modifier.fillMaxSize()) {
        if (trackers.isEmpty()) {
            item {
                BasicText(
                    "It names no trackers.",
                    Modifier.padding(start = 24.dp, top = 10.dp, end = 24.dp, bottom = 9.dp),
                    type.hint.copy(color = Ink.hint),
                )
                Hairline(Ink.raised)
            }
        }
        items(trackers) { tracker ->
            val isFailed = tracker.status == "Failed"
            Line {
                BasicText(tracker.url, style = type.figure.copy(color = RemoteColours.onSurface))
                BasicText(
                    tracker.words,
                    Modifier.padding(top = 4.dp),
                    type.hint.copy(
                        color =
                            when {
                                isFailed -> RemoteColours.error
                                tracker.status == "Working" -> RemoteColours.primary
                                else -> Ink.hint
                            },
                    ),
                )
                tracker.message?.let {
                    BasicText(
                        it,
                        Modifier.padding(top = 4.dp),
                        type.figure.copy(color = if (isFailed) Ink.errorDetail else Ink.body),
                    )
                }
            }
        }
    }
}

/** The contract sends the engine's names; one that this app does not know is shown as it came. */
internal val TrackerState.words: String get() = if (status == "NotTried") "Not tried" else status

@Composable
private fun Line(content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(start = 24.dp, top = 12.dp, end = 24.dp, bottom = 11.dp)) { content() }
    Hairline(Ink.raised)
}

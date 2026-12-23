package io.github.youndie.kachok.remote

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import io.github.youndie.kachok.remote.RemoteState.Standing
import io.github.youndie.kachok.remote.pairing.NOT_PERMITTED
import io.github.youndie.kachok.remote.theme.Body
import io.github.youndie.kachok.remote.theme.Corner
import io.github.youndie.kachok.remote.theme.Glyphs
import io.github.youndie.kachok.remote.theme.Headline
import io.github.youndie.kachok.remote.theme.Ink
import io.github.youndie.kachok.remote.theme.LocalRemoteType
import io.github.youndie.kachok.remote.theme.Page
import io.github.youndie.kachok.remote.theme.PhoneButton
import io.github.youndie.kachok.remote.theme.Press
import io.github.youndie.kachok.remote.theme.RemoteColours
import io.github.youndie.kachok.remote.theme.Ring
import io.github.youndie.kachok.remote.theme.Said

/**
 * The computer this phone is paired with. It has no artboard: [B-207](../../../../../../../../../docs/backlog/B-207-the-list-on-the-phone.md)
 * puts the list in its place and [B-210](../../../../../../../../../docs/backlog/B-210-this-client-its-limits-and-forgetting-it.md)
 * what is left of it on a page of its own.
 */
@Composable
internal fun ClientScreen(
    state: RemoteState.Client,
    onAction: (RemoteAction) -> Unit,
) {
    Page(
        buttons = {
            if (state.standing == Standing.NOT_PERMITTED) {
                PhoneButton("Open the phone's settings", { onAction(RemoteAction.OpenSettings) })
            } else if (state.isLost) {
                PhoneButton("Pair again", { onAction(RemoteAction.PairAgain) })
            }
            PhoneButton("Forget this client", { onAction(RemoteAction.Forget) }, press = Press.OUTLINED)
        },
    ) {
        when (state.standing) {
            Standing.CONNECTED, Standing.CONNECTING -> Ring(Glyphs.Link, RemoteColours.primary, Ink.rule)
            Standing.UNANSWERED, Standing.NOT_PERMITTED -> Ring(Glyphs.Unlinked, RemoteColours.error, Ink.errorRule)
        }
        Headline(state.name, Modifier.padding(top = 24.dp))
        BasicText(
            when (state.standing) {
                Standing.CONNECTED -> "connected"
                Standing.CONNECTING -> "connecting"
                Standing.UNANSWERED -> if (state.said == null) "no answer, still trying" else "it refused, still trying"
                Standing.NOT_PERMITTED -> "not allowed to ask"
            },
            Modifier.padding(top = 16.dp),
            LocalRemoteType.current.address.copy(color = RemoteColours.onSurface),
        )
        if (state.standing == Standing.CONNECTED) {
            state.torrents?.let { Body(if (it == 1) "1 torrent" else "$it torrents", Modifier.padding(top = 8.dp)) }
        }
        state.said?.let { Said(it, Modifier.padding(top = 16.dp)) }
        if (state.standing == Standing.NOT_PERMITTED) {
            Body(NOT_PERMITTED, Modifier.padding(top = 16.dp))
        } else if (state.isLost) {
            Body(LOST, Modifier.padding(top = 16.dp))
        }
    }
    if (state.isForgetting) Forgetting(state.name, onAction)
}

private const val LOST =
    "It has not answered for a while. It may be off, or the router gave it another address. If kachok on the " +
        "computer shows another address than before, pair again: this pairing stays until there is a new one."

@Composable
private fun Forgetting(
    name: String,
    onAction: (RemoteAction) -> Unit,
) {
    Dialog(onDismissRequest = { onAction(RemoteAction.KeepClient) }) {
        Column(
            Modifier.background(RemoteColours.surface, Corner).border(1.dp, Ink.outline, Corner).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Headline("Forget this client?")
            Body(
                "This phone will have to be paired with $name again. The computer still lists it, until it is revoked there.",
                Modifier.padding(top = 4.dp, bottom = 16.dp),
            )
            PhoneButton("Forget", { onAction(RemoteAction.ConfirmForget) })
            PhoneButton("Keep it", { onAction(RemoteAction.KeepClient) }, press = Press.TEXT)
        }
    }
}

package io.github.youndie.kachok.remote.pairing

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.StartOffset
import androidx.compose.animation.core.StartOffsetType
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.youndie.kachok.remote.RemoteAction
import io.github.youndie.kachok.remote.RemoteState
import io.github.youndie.kachok.remote.theme.Body
import io.github.youndie.kachok.remote.theme.Corner
import io.github.youndie.kachok.remote.theme.Field
import io.github.youndie.kachok.remote.theme.Glyph
import io.github.youndie.kachok.remote.theme.Glyphs
import io.github.youndie.kachok.remote.theme.Headline
import io.github.youndie.kachok.remote.theme.Ink
import io.github.youndie.kachok.remote.theme.LocalRemoteType
import io.github.youndie.kachok.remote.theme.Mark
import io.github.youndie.kachok.remote.theme.Note
import io.github.youndie.kachok.remote.theme.Page
import io.github.youndie.kachok.remote.theme.PhoneButton
import io.github.youndie.kachok.remote.theme.Press
import io.github.youndie.kachok.remote.theme.RemoteColours
import io.github.youndie.kachok.remote.theme.Ring
import io.github.youndie.kachok.remote.theme.Ruled
import io.github.youndie.kachok.remote.theme.Said
import io.github.youndie.kachok.remote.theme.named

@Composable
internal fun WelcomeScreen(
    state: RemoteState.Welcome,
    onAction: (RemoteAction) -> Unit,
) {
    Page(
        buttons = {
            PhoneButton("Scan the code", { onAction(RemoteAction.Scan) }, glyph = Glyphs.ScanCode)
            PhoneButton("Type it instead", { onAction(RemoteAction.TypeInstead) }, press = Press.TEXT)
            // Only for somebody who has a pairing still, which is not in the design.
            if (state.goesBack) PhoneButton("Keep the old pairing", { onAction(RemoteAction.Back) }, press = Press.TEXT)
        },
    ) {
        Mark(Modifier.size(64.dp))
        Headline(
            "This app is a remote for kachok, the torrent client on your computer.",
            Modifier.padding(top = 24.dp),
        )
        state.said?.let { Said(it, Modifier.padding(top = 24.dp)) }
        BasicText(
            "The code is on the computer",
            Modifier.padding(top = 32.dp, bottom = 12.dp),
            LocalRemoteType.current.strong.copy(color = RemoteColours.onSurface),
        )
        WHERE_THE_CODE_IS.forEachIndexed { index, step ->
            Ruled(isLast = index == WHERE_THE_CODE_IS.lastIndex) {
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    BasicText(
                        "${index + 1}",
                        style = LocalRemoteType.current.number.copy(color = RemoteColours.primary),
                    )
                    Body(named(step), Modifier.weight(1f))
                }
            }
        }
        // `kachok serve --remote` has no settings, and the code it printed is over after two minutes (B-230).
        Body(named("No window there? Run *kachok\u00A0remote\u00A0code*."), Modifier.padding(top = 16.dp))
    }
}

// The name of the section does not break in two.
private val WHERE_THE_CODE_IS =
    listOf(
        "In kachok, open *Settings* and find *Remote\u00A0control*.",
        "Turn on *Allow phones to control this client*.",
        "A QR code appears. If a phone is paired already, press *Pair another device*.",
    )

@Composable
internal fun ManualScreen(
    state: RemoteState.Manual,
    address: TextFieldState,
    code: TextFieldState,
    onAction: (RemoteAction) -> Unit,
) {
    val pair = { onAction(RemoteAction.Pair(address.text.toString(), code.text.toString())) }
    Column(
        Modifier
            .fillMaxSize()
            .background(RemoteColours.surface)
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState()),
    ) {
        Box(
            Modifier
                .padding(start = 12.dp, top = 8.dp)
                .size(48.dp)
                .clip(Corner)
                .clickable(role = Role.Button) { onAction(RemoteAction.Back) },
            contentAlignment = Alignment.Center,
        ) { Glyph(Glyphs.Back, Ink.body, Modifier.size(24.dp), says = "Back") }
        Column(Modifier.padding(start = 24.dp, top = 12.dp, end = 24.dp, bottom = 24.dp)) {
            Headline("Type it in")
            state.said?.let { Note(it, Modifier.padding(top = 12.dp)) }
            Body(
                named("The address and the code are on the computer, in kachok's *Settings*, under *Remote control*."),
                Modifier.padding(top = 12.dp, bottom = 28.dp),
            )
            Column(verticalArrangement = Arrangement.spacedBy(24.dp)) {
                Field(
                    "Address",
                    "Without a port, the usual one is tried.",
                    address,
                    KeyboardOptions(
                        autoCorrectEnabled = false,
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Next,
                    ),
                )
                Field(
                    "Code",
                    "Capitals and the dash do not matter.",
                    code,
                    KeyboardOptions(
                        KeyboardCapitalization.Characters,
                        autoCorrectEnabled = false,
                        KeyboardType.Ascii,
                        ImeAction.Go,
                    ),
                    onDone = { pair() },
                )
                PhoneButton("Pair", pair)
            }
        }
    }
}

@Composable
internal fun ConnectingScreen(
    state: RemoteState.Connecting,
    onAction: (RemoteAction) -> Unit,
) {
    Page(buttons = { PhoneButton("Cancel", { onAction(RemoteAction.Back) }, press = Press.OUTLINED) }) {
        Ring(Glyphs.Link, RemoteColours.primary, Ink.rule)
        Headline("Connecting to the computer", Modifier.padding(top = 24.dp))
        Where(state.where)
        Travelling(Modifier.padding(top = 20.dp))
        Body("If there is no answer in five seconds, this stops by itself.", Modifier.padding(top = 20.dp))
    }
}

@Composable
internal fun RefusedScreen(
    state: RemoteState.Refused,
    onAction: (RemoteAction) -> Unit,
) {
    Page(buttons = { PhoneButton("Try again", { onAction(RemoteAction.Back) }) }) {
        Ring(Glyphs.Failed, RemoteColours.error, Ink.errorRule)
        Headline("The computer refused", Modifier.padding(top = 24.dp))
        Body("kachok on the computer answered:", Modifier.padding(top = 16.dp, bottom = 12.dp))
        Said(state.why)
    }
}

@Composable
internal fun UnreachableScreen(
    state: RemoteState.Unreachable,
    onAction: (RemoteAction) -> Unit,
) {
    Page(
        buttons = {
            PhoneButton("Try again", { onAction(RemoteAction.Back) })
            if (!state.isPermitted) {
                PhoneButton("Open the phone's settings", { onAction(RemoteAction.OpenSettings) }, press = Press.TEXT)
            }
        },
    ) {
        Ring(Glyphs.Unlinked, RemoteColours.error, Ink.errorRule)
        Headline(
            if (state.isPermitted) "No answer from the computer" else "The phone does not let the app ask",
            Modifier.padding(top = 24.dp),
        )
        Where(state.where)
        Spacer(Modifier.height(24.dp))
        if (state.isPermitted) {
            WHAT_TO_LOOK_AT.forEachIndexed { index, (what, why) ->
                Ruled(isLast = index == WHAT_TO_LOOK_AT.lastIndex) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        BasicText(what, style = LocalRemoteType.current.strong.copy(color = RemoteColours.onSurface))
                        Body(why)
                    }
                }
            }
        } else {
            Body(NOT_PERMITTED)
        }
    }
}

/** Also what the page of a paired computer says. */
internal const val NOT_PERMITTED: String =
    "This app may not use the local network. Allow it in the phone's settings, under Permissions, where Android " +
        "calls it Nearby devices."

private val WHAT_TO_LOOK_AT =
    listOf(
        "Network" to "The phone and the computer must both be on one network.",
        "Switch" to "Remote control must be on, in kachok's Settings on the computer.",
        "Firewall" to "The computer's firewall must let kachok through.",
    )

@Composable
private fun Where(address: String) {
    BasicText(
        address,
        Modifier.padding(top = 16.dp),
        LocalRemoteType.current.address.copy(color = RemoteColours.onSurface),
    )
}

/** Nobody knows how long: a piece of the bar goes along its track, and starts where the design drew it. */
@Composable
private fun Travelling(modifier: Modifier = Modifier) {
    val start by rememberInfiniteTransition().animateFloat(
        initialValue = -PIECE,
        targetValue = 1f,
        animationSpec =
            infiniteRepeatable(
                tween(ONCE_MILLIS, easing = LinearEasing),
                initialStartOffset =
                    StartOffset((ONCE_MILLIS * (DRAWN_AT + PIECE) / (1f + PIECE)).toInt(), StartOffsetType.FastForward),
            ),
    )
    Box(
        modifier
            .fillMaxWidth()
            .height(4.dp)
            .clip(androidx.compose.foundation.shape.CircleShape)
            .semantics {
                contentDescription = "Connecting"
                progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate
            }.drawBehind {
                drawRect(Ink.rule)
                drawRoundRect(
                    RemoteColours.primary,
                    Offset(size.width * start, 0f),
                    Size(size.width * PIECE, size.height),
                    CornerRadius(size.height / 2),
                )
            },
    )
}

private const val PIECE = 0.38f
private const val DRAWN_AT = 0.24f
private const val ONCE_MILLIS = 1_400

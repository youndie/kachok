package io.github.youndie.kachok.remote.client

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import io.github.youndie.kachok.remote.RemoteAction
import io.github.youndie.kachok.remote.RemoteState
import io.github.youndie.kachok.remote.RemoteState.Over
import io.github.youndie.kachok.remote.list.AnswerBand
import io.github.youndie.kachok.remote.list.GlyphButton
import io.github.youndie.kachok.remote.list.Hairline
import io.github.youndie.kachok.remote.list.Over
import io.github.youndie.kachok.remote.list.StandingBand
import io.github.youndie.kachok.remote.list.isToldOf
import io.github.youndie.kachok.remote.list.needsSomebody
import io.github.youndie.kachok.remote.theme.Body
import io.github.youndie.kachok.remote.theme.Glyph
import io.github.youndie.kachok.remote.theme.Glyphs
import io.github.youndie.kachok.remote.theme.Headline
import io.github.youndie.kachok.remote.theme.Ink
import io.github.youndie.kachok.remote.theme.LocalRemoteType
import io.github.youndie.kachok.remote.theme.PhoneButton
import io.github.youndie.kachok.remote.theme.Press
import io.github.youndie.kachok.remote.theme.RemoteColours
import io.github.youndie.kachok.remote.theme.Travelling

/** The computer this phone is paired with: where it is, its limits, and forgetting it. */
@Composable
internal fun ClientScreen(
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
            Row(Modifier.padding(start = 12.dp, top = 8.dp)) {
                GlyphButton(Glyphs.Back, Ink.body, "Back") { onAction(RemoteAction.Back) }
            }
            StandingBand(state, onAction)
            // What was said to the open sheet is said in it.
            val sent = (state.over as? Over.Editing)?.sent
            state.answer?.takeIf { sent == null || it.to !== sent }?.let {
                AnswerBand(it) { onAction(RemoteAction.Dismiss) }
            }
            Column(
                Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    // Under a band the name keeps the distance it has from the way back.
                    .padding(
                        start = 24.dp,
                        top = if (state.isToldOf || state.answer != null) 16.dp else 4.dp,
                        end = 24.dp,
                    ),
            ) {
                Headline(state.name)
                BasicText(
                    state.address,
                    Modifier.padding(top = 8.dp, bottom = 28.dp),
                    LocalRemoteType.current.address.copy(color = RemoteColours.onSurface),
                )
                val limits = state.list?.limits
                if (limits != null) {
                    Column(Modifier.alpha(if (state.isOutOfDate) 0.6f else 1f)) {
                        for (limit in Limit.entries) {
                            Hairline(Ink.rule)
                            Limited(limit, limits.getValue(limit), state.takesCommands) {
                                onAction(RemoteAction.Edit(limit))
                            }
                        }
                        Hairline(Ink.rule)
                    }
                    Body(
                        "These are the limits of kachok on ${state.name}, for all its torrents together.",
                        Modifier.padding(top = 16.dp),
                    )
                } else if (!state.needsSomebody) {
                    Travelling("Connecting")
                }
            }
            PhoneButton(
                "Forget this client",
                { onAction(RemoteAction.Forget) },
                Modifier.padding(start = 24.dp, top = 16.dp, end = 24.dp, bottom = 24.dp),
                Press.OUTLINED,
            )
        }
        state.over?.let { Over(state, it, onAction) }
    }
}

@Composable
private fun Limited(
    limit: Limit,
    value: Long,
    isEnabled: Boolean,
    onPress: () -> Unit,
) {
    val type = LocalRemoteType.current
    Row(
        Modifier
            .clickable(isEnabled, role = Role.Button, onClick = onPress)
            .heightIn(min = 55.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(limit.title, Modifier.weight(1f), type.body.copy(color = RemoteColours.onSurface))
        BasicText(
            limit.inWords(value),
            style =
                if (value ==
                    0L
                ) {
                    type.body.copy(color = Ink.hint)
                } else {
                    type.refusal.copy(color = RemoteColours.onSurface)
                },
        )
        // The outline does not fill its square, and it is the outline that stands on the edge.
        Glyph(
            Glyphs.Next,
            Ink.hint,
            Modifier.width(16.dp).wrapContentWidth(Alignment.Start, unbounded = true).size(20.dp),
        )
    }
}

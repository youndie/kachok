package io.github.youndie.kachok.remote.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.KeyboardActionHandler
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp

internal val Corner = RoundedCornerShape(4.dp)

/** A page of the phone: what it says, which scrolls when it does not fit, over what can be pressed. */
@Composable
internal fun Page(
    buttons: @Composable ColumnScope.() -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(Modifier.fillMaxSize().background(RemoteColours.surface).safeDrawingPadding()) {
        Column(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 24.dp, top = 40.dp, end = 24.dp),
            content = content,
        )
        Column(
            Modifier.fillMaxWidth().padding(start = 24.dp, top = 16.dp, end = 24.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            content = buttons,
        )
    }
}

@Composable
internal fun Headline(
    text: String,
    modifier: Modifier = Modifier,
) {
    BasicText(
        text,
        modifier.semantics { heading() },
        LocalRemoteType.current.headline.copy(color = RemoteColours.onSurface),
    )
}

@Composable
internal fun Body(
    text: AnnotatedString,
    modifier: Modifier = Modifier,
) {
    BasicText(text, modifier, LocalRemoteType.current.body.copy(color = Ink.body))
}

@Composable
internal fun Body(
    text: String,
    modifier: Modifier = Modifier,
): Unit = Body(AnnotatedString(text), modifier)

/** [text] with what stands between asterisks as the design has the names of things on the computer. */
internal fun named(text: String): AnnotatedString =
    buildAnnotatedString {
        text.split('*').forEachIndexed { part, words ->
            if (part % 2 == 0) {
                append(words)
            } else {
                withStyle(SpanStyle(RemoteColours.onSurface, fontWeight = FontWeight.Medium)) { append(words) }
            }
        }
    }

/** A glyph in a ring, which is how a page says what became of the connection. */
@Composable
internal fun Ring(
    glyph: ImageVector,
    ink: Color,
    rule: Color,
) {
    Box(Modifier.size(64.dp).border(1.dp, rule, CircleShape), contentAlignment = Alignment.Center) {
        Glyph(glyph, ink, Modifier.size(28.dp))
    }
}

@Composable
internal fun Glyph(
    glyph: ImageVector,
    ink: Color,
    modifier: Modifier = Modifier,
    says: String? = null,
) {
    Image(glyph, says, modifier, colorFilter = ColorFilter.tint(ink))
}

/** The computer's own words, in the face that only what a computer says has. */
@Composable
internal fun Said(
    sentence: String,
    modifier: Modifier = Modifier,
): Unit = Boxed(sentence, LocalRemoteType.current.refusal, modifier)

/** The app's: why this page and not the one that was asked for. */
@Composable
internal fun Note(
    sentence: String,
    modifier: Modifier = Modifier,
): Unit = Boxed(sentence, LocalRemoteType.current.body, modifier)

@Composable
private fun Boxed(
    sentence: String,
    style: TextStyle,
    modifier: Modifier,
) {
    BasicText(
        sentence,
        modifier
            .fillMaxWidth()
            .background(Ink.errorTint, Corner)
            .border(1.dp, Ink.errorRule, Corner)
            .padding(16.dp),
        style.copy(color = RemoteColours.error),
    )
}

/** Something between two hairlines; the last one has the lower one too. */
@Composable
internal fun Ruled(
    isLast: Boolean,
    content: @Composable () -> Unit,
) {
    Box(
        Modifier
            .fillMaxWidth()
            .drawBehind {
                val line = 1.dp.toPx()
                drawLine(Ink.rule, Offset(0f, line / 2), Offset(size.width, line / 2), line)
                if (isLast) {
                    drawLine(
                        Ink.rule,
                        Offset(0f, size.height - line / 2),
                        Offset(size.width, size.height - line / 2),
                        line,
                    )
                }
            }.padding(top = 15.dp, bottom = if (isLast) 15.dp else 14.dp),
    ) { content() }
}

/** The three weights a button has on the phone. */
internal enum class Press { FILLED, OUTLINED, TEXT }

@Composable
internal fun PhoneButton(
    text: String,
    onPress: () -> Unit,
    modifier: Modifier = Modifier,
    press: Press = Press.FILLED,
    glyph: ImageVector? = null,
) {
    val ink =
        when (press) {
            Press.FILLED -> Ink.onPrimary
            Press.OUTLINED -> RemoteColours.onSurface
            Press.TEXT -> RemoteColours.primary
        }
    val type = LocalRemoteType.current
    val look =
        when (press) {
            Press.FILLED -> Modifier.background(RemoteColours.primary)
            Press.OUTLINED -> Modifier.border(BorderStroke(1.dp, Ink.outline), Corner)
            Press.TEXT -> Modifier
        }
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = if (press == Press.TEXT) 48.dp else 52.dp)
            .clip(Corner)
            .then(look)
            .clickable(role = Role.Button, onClick = onPress)
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        glyph?.let { Glyph(it, ink, Modifier.size(22.dp)) }
        BasicText(
            text,
            style =
                (
                    if (press ==
                        Press.FILLED
                    ) {
                        type.button
                    } else {
                        type.strong
                    }
                ).copy(color = ink, textAlign = TextAlign.Center),
        )
    }
}

/** A line to type into, under its name and over what to know about it. */
@Composable
internal fun Field(
    name: String,
    hint: String,
    state: TextFieldState,
    keyboard: KeyboardOptions,
    onDone: KeyboardActionHandler? = null,
) {
    val type = LocalRemoteType.current
    val touches = remember { MutableInteractionSource() }
    val isFocused by touches.collectIsFocusedAsState()
    Column {
        // Said by the field itself, once.
        BasicText(name, Modifier.clearAndSetSemantics {}, type.label.copy(color = Ink.body))
        BasicTextField(
            state,
            Modifier.padding(top = 8.dp).fillMaxWidth().semantics { contentDescription = name },
            textStyle = type.field.copy(color = RemoteColours.onSurface),
            keyboardOptions = keyboard,
            onKeyboardAction = onDone,
            lineLimits = TextFieldLineLimits.SingleLine,
            interactionSource = touches,
            cursorBrush = SolidColor(RemoteColours.primary),
            decorator = { typed ->
                Box(
                    Modifier
                        .heightIn(min = 52.dp)
                        .border(1.dp, if (isFocused) RemoteColours.primary else Ink.outline, Corner)
                        .padding(horizontal = 15.dp),
                    contentAlignment = Alignment.CenterStart,
                ) { typed() }
            },
        )
        BasicText(hint, Modifier.padding(top = 8.dp), type.hint.copy(color = Ink.hint))
    }
}

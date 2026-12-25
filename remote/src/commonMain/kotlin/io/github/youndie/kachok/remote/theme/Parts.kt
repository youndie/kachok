package io.github.youndie.kachok.remote.theme

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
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
import androidx.compose.foundation.layout.height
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
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.KeyboardActionHandler
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.progressBarRangeInfo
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
): Unit = Body(inBothScripts(text), modifier)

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

/** The weights a button has on the phone. */
internal enum class Press {
    FILLED,
    OUTLINED,
    TEXT,

    /** What cannot be undone. */
    DANGER,

    /** The way out of a question. */
    QUIET,
}

@Composable
internal fun PhoneButton(
    text: String,
    onPress: () -> Unit,
    modifier: Modifier = Modifier,
    press: Press = Press.FILLED,
    glyph: ImageVector? = null,
    isEnabled: Boolean = true,
    /** Over something that is raised itself, the usual one is not seen. */
    disabledGround: Color = Ink.raised,
) {
    val isPlain = press == Press.TEXT || press == Press.QUIET
    val isSolid = press == Press.FILLED || press == Press.DANGER
    val ink =
        when {
            !isEnabled -> Ink.hint
            press == Press.FILLED -> Ink.onPrimary
            press == Press.DANGER -> Ink.onError
            press == Press.OUTLINED -> RemoteColours.onSurface
            press == Press.QUIET -> Ink.body
            else -> RemoteColours.primary
        }
    val type = LocalRemoteType.current
    val look =
        when {
            isSolid && !isEnabled -> Modifier.background(disabledGround)
            press == Press.FILLED -> Modifier.background(RemoteColours.primary)
            press == Press.DANGER -> Modifier.background(RemoteColours.error)
            press == Press.OUTLINED -> Modifier.border(BorderStroke(1.dp, Ink.outline), Corner)
            else -> Modifier
        }
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = if (isPlain) 48.dp else 52.dp)
            .clip(Corner)
            .then(look)
            .clickable(isEnabled, role = Role.Button, onClick = onPress)
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        glyph?.let { Glyph(it, ink, Modifier.size(22.dp)) }
        BasicText(
            text,
            style = (if (isSolid) type.button else type.strong).copy(color = ink, textAlign = TextAlign.Center),
        )
    }
}

/** A line to type into, under its name and over what there is to say [under] it. */
@Composable
internal fun Field(
    name: String,
    state: TextFieldState,
    keyboard: KeyboardOptions,
    onDone: KeyboardActionHandler? = null,
    placeholder: String = "",
    isWrong: Boolean = false,
    isReadOnly: Boolean = false,
    /** False where what stands over it says what it is. */
    isNamed: Boolean = true,
    /** At its end, for what a number in it is of. */
    unit: String = "",
    /** What can be typed into it, if not everything. */
    only: InputTransformation? = null,
    focus: FocusRequester = remember { FocusRequester() },
    /** It had the keyboard and has not any more. */
    onLeave: () -> Unit = {},
    /** Any text and nothing said about it, so that [LocalLineInput] can have it. */
    isPlain: Boolean = false,
    under: @Composable () -> Unit,
) {
    val type = LocalRemoteType.current
    val touches = remember { MutableInteractionSource() }
    val hasFocus by touches.collectIsFocusedAsState()
    var isTyping by remember { mutableStateOf(false) }
    val isFocused = hasFocus || isTyping
    val leave by rememberUpdatedState(onLeave)
    if (isFocused) DisposableEffect(Unit) { onDispose { leave() } }
    val rule =
        when {
            isWrong -> RemoteColours.error
            isFocused -> RemoteColours.primary
            else -> Ink.outline
        }
    Column {
        // Said by the field itself, once.
        if (isNamed) {
            BasicText(
                name,
                Modifier.padding(bottom = 8.dp).clearAndSetSemantics {},
                type.label.copy(color = Ink.body),
            )
        }
        val theirs = if (isPlain) LocalLineInput.current else null
        if (theirs != null) {
            FieldFrame(rule, if (state.text.isEmpty()) placeholder else "", unit) {
                val line = LineInput.Line(name, state, isReadOnly, { isTyping = it }) { onDone?.onKeyboardAction {} }
                theirs.Line(line, Modifier.fillMaxWidth().height(LINE))
            }
        } else {
            BasicTextField(
                state,
                Modifier.fillMaxWidth().focusRequester(focus).semantics { contentDescription = name },
                readOnly = isReadOnly,
                inputTransformation = only,
                textStyle = type.field.copy(color = RemoteColours.onSurface),
                keyboardOptions = keyboard,
                onKeyboardAction = onDone,
                lineLimits = TextFieldLineLimits.SingleLine,
                interactionSource = touches,
                cursorBrush = SolidColor(RemoteColours.primary),
                decorator = { FieldFrame(rule, if (state.text.isEmpty()) placeholder else "", unit, it) },
            )
        }
        under()
    }
}

/** All that is inside the frame, so that a press beside the letters is one on the field. */
private val LINE = 50.dp

/** The line round a field, with what stands in it beside what is typed. */
@Composable
private fun FieldFrame(
    rule: Color,
    placeholder: String,
    unit: String,
    typed: @Composable () -> Unit,
) {
    val hint = LocalRemoteType.current.field.copy(color = Ink.hint)
    val beside = Modifier.clearAndSetSemantics {}
    Row(
        Modifier
            .heightIn(min = 52.dp)
            .border(1.dp, rule, Corner)
            .padding(horizontal = 15.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f), Alignment.CenterStart) {
            if (placeholder.isNotEmpty()) BasicText(placeholder, beside, hint)
            typed()
        }
        if (unit.isNotEmpty()) BasicText(unit, beside.padding(start = 12.dp), hint)
    }
}

/** Under a field: what to know about it. */
@Composable
internal fun Hint(text: String) {
    BasicText(text, Modifier.padding(top = 8.dp), LocalRemoteType.current.hint.copy(color = Ink.hint))
}

/**
 * Nobody knows how long: a piece of the bar goes along its track, and starts where the design drew it.
 * It [says] what is going on only where no words beside it do.
 */
@Composable
internal fun Travelling(
    says: String?,
    modifier: Modifier = Modifier,
    ink: Color = RemoteColours.primary,
    piece: Float = PIECE,
) {
    // From where the design drew it, off the end, and in again at the beginning: in a row of a list the first picture is
    // of the first value, and an animation that is started further along shows nothing there.
    val start by rememberInfiniteTransition().animateFloat(
        initialValue = DRAWN_AT,
        targetValue = DRAWN_AT,
        animationSpec =
            infiniteRepeatable(
                keyframes {
                    val out = (ONCE_MILLIS * (1f - DRAWN_AT) / (1f + piece)).toInt()
                    durationMillis = ONCE_MILLIS
                    DRAWN_AT at 0 using LinearEasing
                    1f at out using LinearEasing
                    -piece at out + 1 using LinearEasing
                },
            ),
    )
    Box(
        modifier
            .fillMaxWidth()
            .height(4.dp)
            .clip(CircleShape)
            .semantics {
                says?.let { contentDescription = it }
                progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate
            }.drawBehind {
                drawRect(Ink.rule)
                drawRoundRect(
                    ink,
                    Offset(size.width * start, 0f),
                    Size(size.width * piece, size.height),
                    CornerRadius(size.height / 2),
                )
            },
    )
}

private const val PIECE = 0.38f
private const val DRAWN_AT = 0.24f
private const val ONCE_MILLIS = 1_400

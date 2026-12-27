package io.github.efrul.ozersheli.designsystem.component

import androidx.compose.animation.animateColor
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.efrul.ozersheli.designsystem.R
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme

/** What the command bar shows. */
enum class CommandBarState { IDLE, LISTENING, TYPING, THINKING }

/**
 * The floating command pill: [+] "מה לעשות?" [mic] (docs/design/screens.md §1, §3). 56dp high, elevation level 3,
 * reused by the home dashboard, the assistant overlay and (as a picture) the widget.
 *
 * - IDLE: placeholder; tapping it calls [onFieldClick]. [plusOpen] fills "+" and turns it into "×" while the menu it
 *   opened ([CreateMenu]) is shown.
 *   [plusLabel] names "+" for TalkBack where it does something else, such as adding a list item.
 * - TYPING: a text field of up to 4 lines; the mic turns into "send" once there is text.
 * - LISTENING: the live transcript ([text]), ending in a cursor, and bars that follow [level]; the mic turns into
 *   "stop", and "+" into a keyboard that switches to typing ([onFieldClick]).
 * - THINKING: the request text and the expressive loading indicator.
 */
@Composable
fun CommandBar(
    state: CommandBarState,
    text: String,
    onTextChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onFieldClick: () -> Unit,
    onPlusClick: () -> Unit,
    onMicClick: () -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = stringResource(R.string.ds_command_placeholder),
    level: () -> Float = { 0f },
    elevated: Boolean = true,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    plusOpen: Boolean = false,
    plusLabel: String? = null,
) {
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(state) {
        if (state == CommandBarState.TYPING) {
            try {
                focusRequester.requestFocus()
            } catch (_: IllegalStateException) {
                // The field is not attached yet; the user can still tap it.
            }
        }
    }
    val colors = MaterialTheme.colorScheme
    val textStyle = MaterialTheme.typography.bodyLarge
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp),
        shape = OzerTheme.shapes.bar,
        color = containerColor,
        shadowElevation = if (elevated) 6.dp else 0.dp,
    ) {
        Row(
            modifier = Modifier
                .padding(horizontal = 4.dp, vertical = 4.dp)
                .animateContentSize(MaterialTheme.motionScheme.defaultSpatialSpec()),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            // "+" opens the ways to create something; while they are open it closes them. While listening it is a
            // keyboard that switches to typing, like a tap on the pill (the design review, D38).
            if (state == CommandBarState.LISTENING) {
                IconButton(onClick = onFieldClick) {
                    Icon(
                        painter = painterResource(OzerIcons.Keyboard),
                        contentDescription = stringResource(R.string.ds_command_keyboard),
                        tint = colors.onSurface,
                    )
                }
            } else {
                PlusButton(plusOpen, plusLabel, onPlusClick)
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                when (state) {
                    CommandBarState.IDLE -> {
                        val fieldLabel = stringResource(R.string.ds_command_field)
                        Text(
                            text = placeholder,
                            style = textStyle,
                            color = colors.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(onClickLabel = fieldLabel, role = Role.Button, onClick = onFieldClick)
                                .padding(horizontal = 4.dp, vertical = 12.dp),
                        )
                    }

                    CommandBarState.TYPING -> CommandField(
                        text = text,
                        onTextChange = onTextChange,
                        onSubmit = onSubmit,
                        placeholder = placeholder,
                        modifier = Modifier.focusRequester(focusRequester),
                    )

                    CommandBarState.LISTENING -> Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(horizontal = 4.dp),
                    ) {
                        var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
                        val caret = colors.primary
                        // As Text has it: a large font enlarges a big size less, and a line grows as its letters do.
                        val lines = LISTENING_LINES * (textStyle.lineHeight.value / textStyle.fontSize.value)
                        val twoLines = with(LocalDensity.current) { textStyle.fontSize.toDp() } * lines
                        // Of a long request its end shows: the words that are being said now.
                        Box(
                            Modifier
                                .weight(1f)
                                .heightIn(max = twoLines)
                                .clipToBounds()
                                .wrapContentHeight(Alignment.Bottom, unbounded = true),
                        ) {
                            Text(
                                text = text.ifEmpty { stringResource(R.string.ds_command_listening) },
                                style = textStyle.copy(textDirection = TextDirection.Content),
                                color = if (text.isEmpty()) colors.onSurfaceVariant else colors.onSurface,
                                onTextLayout = { layout = it },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    // The live transcript ends in a cursor, as typed text would (the design review, D38).
                                    .drawWithContent {
                                        drawContent()
                                        val result = layout
                                        if (text.isNotEmpty() && result != null) {
                                            val end = result.getCursorRect(text.length)
                                            val width = 2.dp.toPx()
                                            drawRect(
                                                color = caret,
                                                topLeft = Offset(end.left - width / 2, end.top),
                                                size = Size(width, end.height),
                                            )
                                        }
                                    },
                            )
                        }
                        ListeningIndicator(level = level)
                    }

                    CommandBarState.THINKING -> Text(
                        text = text.ifEmpty { stringResource(R.string.ds_command_thinking) },
                        style = textStyle.copy(textDirection = TextDirection.Content),
                        color = colors.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                }
            }
            when {
                state == CommandBarState.THINKING -> ThinkingIndicator(Modifier.size(48.dp))

                state == CommandBarState.TYPING && text.isNotBlank() -> MicButton(
                    icon = OzerIcons.Send,
                    description = stringResource(R.string.ds_command_send),
                    onClick = onSubmit,
                )

                state == CommandBarState.LISTENING -> MicButton(
                    icon = OzerIcons.Stop,
                    description = stringResource(R.string.ds_command_stop),
                    onClick = onMicClick,
                )

                else -> MicButton(
                    icon = OzerIcons.MicFilled,
                    description = stringResource(R.string.ds_command_mic),
                    onClick = onMicClick,
                )
            }
        }
    }
}

/** How many lines of what is being said are shown. */
private const val LISTENING_LINES = 2

/**
 * "+". [open], it is filled with primary and turns into "×", as in the sketch's FAB menu. Its colors change with the
 * menu's dim ([createMenuEffects]). On its own, so that while it turns only the button is composed again, and not the
 * whole bar.
 */
@Composable
private fun PlusButton(open: Boolean, label: String?, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val plus = updateTransition(open, label = "plus")
    val turn by plus.animateFloat(
        transitionSpec = { MaterialTheme.motionScheme.fastSpatialSpec() },
        label = "turn",
    ) { if (it) 45f else 0f }
    val container by plus.animateColor({ createMenuEffects() }, label = "container") {
        if (it) colors.primary else colors.primary.copy(alpha = 0f)
    }
    val content by plus.animateColor({ createMenuEffects() }, label = "content") {
        if (it) colors.onPrimary else colors.onSurface
    }
    IconButton(
        onClick = onClick,
        colors = IconButtonDefaults.iconButtonColors(containerColor = container, contentColor = content),
    ) {
        Icon(
            painter = painterResource(OzerIcons.Add),
            contentDescription = label ?: stringResource(
                if (open) R.string.ds_command_plus_close else R.string.ds_command_plus,
            ),
            modifier = Modifier.graphicsLayer { rotationZ = turn },
        )
    }
}

/**
 * The bar's field while typing. The text is hoisted in the request flow's state holder, which also drives the
 * transcript while listening; the cursor and what the keyboard is composing stay here.
 *
 * Text that was not typed here, such as the "פתק: " of the "+" menu or a request opened to be fixed, gets the cursor
 * after it, so that typing goes on from there. The String overload of [BasicTextField] leaves it before the first
 * letter.
 */
@Composable
private fun CommandField(
    text: String,
    onTextChange: (String) -> Unit,
    onSubmit: () -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val textStyle = MaterialTheme.typography.bodyLarge
    val label = stringResource(R.string.ds_command_field)
    var typed by remember { mutableStateOf(TextFieldValue(text, TextRange(text.length))) }
    // The text as it was last given or reported: a move of the cursor alone is not a change of the text.
    var reported by remember(text) { mutableStateOf(text) }
    @Suppress("DEPRECATION")
    BasicTextField(
        value = if (typed.text == text) typed else TextFieldValue(text, TextRange(text.length)),
        onValueChange = { value ->
            typed = value
            if (value.text != reported) {
                reported = value.text
                onTextChange(value.text)
            }
        },
        textStyle = textStyle.copy(color = colors.onSurface, textDirection = TextDirection.Content),
        cursorBrush = SolidColor(colors.primary),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
        keyboardActions = KeyboardActions(onSend = { if (text.isNotBlank()) onSubmit() }),
        maxLines = 4,
        modifier = modifier
            .fillMaxWidth()
            .semantics { contentDescription = label }
            .padding(horizontal = 4.dp, vertical = 12.dp),
        decorationBox = { inner ->
            Box {
                if (text.isEmpty()) Text(placeholder, style = textStyle, color = colors.onSurfaceVariant)
                inner()
            }
        },
    )
}

/** The 48dp primary button at the end of the bar; it squares up while pressed (M3E shape morph). */
@Composable
private fun MicButton(icon: Int, description: String, onClick: () -> Unit) {
    FilledIconButton(
        onClick = onClick,
        shapes = IconButtonDefaults.shapes(),
        modifier = Modifier.size(48.dp),
    ) {
        Icon(painter = painterResource(icon), contentDescription = description)
    }
}

package io.github.efrul.ozersheli.ui.common

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.relocation.BringIntoViewModifierNode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.collectLatest

/**
 * A text field with nothing around it: what is written stands on its paper. With [inSight] the line that has the cursor
 * is kept in sight, for a field that is long or stands low on a screen that scrolls; [after] is what stands before the
 * field, when a change in it can push the field out of sight. A [cursor] takes the writing to that place in this field,
 * and then [onCursor] is called; [onSelection] tells where the cursor is.
 */
@Composable
internal fun PlainField(
    value: String,
    onValue: (String) -> Unit,
    hint: String,
    style: TextStyle,
    modifier: Modifier = Modifier,
    singleLine: Boolean = false,
    minLines: Int = 1,
    readOnly: Boolean = false,
    enabled: Boolean = true,
    inSight: Boolean = false,
    after: Any? = null,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    cursor: Int? = null,
    onCursor: () -> Unit = {},
    onSelection: (TextRange) -> Unit = {},
) {
    val color = LocalContentColor.current
    // The cursor beside the text, as BasicTextField keeps it for a String, to know which line it is in.
    var field by remember { mutableStateOf(TextFieldValue(value)) }
    val shown = field.copy(text = value)
    SideEffect { if (shown.selection != field.selection || shown.composition != field.composition) field = shown }
    val focus = remember { FocusRequester() }
    LaunchedEffect(cursor) {
        if (cursor == null) return@LaunchedEffect
        val at = TextRange(cursor.coerceIn(0, value.length))
        field = TextFieldValue(value, at)
        onSelection(at)
        focus.requestFocus()
        onCursor()
    }
    var last by remember(value) { mutableStateOf(value) }
    var focused by remember { mutableStateOf(false) }
    val sight = remember { BringIntoViewRequester() }
    val lines = remember { mutableStateOf<TextLayoutResult?>(null) }
    if (inSight && focused) CursorInSight(sight, shown.selection.max, lines, after)
    BasicTextField(
        value = shown,
        onValueChange = { new ->
            field = new
            onSelection(new.selection)
            val changed = last != new.text
            last = new.text
            if (changed) onValue(new.text)
        },
        onTextLayout = { lines.value = it },
        textStyle = style.copy(color = color),
        cursorBrush = SolidColor(color),
        singleLine = singleLine,
        minLines = minLines,
        readOnly = readOnly,
        enabled = enabled,
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        modifier = modifier
            .fillMaxWidth()
            .bringIntoViewRequester(sight)
            .onFocusChanged { focused = it.isFocused }
            .focusRequester(focus)
            .then(if (inSight) SightElement else Modifier)
            .semantics { contentDescription = hint },
        decorationBox = { text ->
            Box {
                if (value.isEmpty()) {
                    Text(
                        text = hint,
                        style = style,
                        color = color.copy(alpha = 0.6f),
                        maxLines = 1,
                        modifier = Modifier.clearAndSetSemantics {},
                    )
                }
                text()
            }
        },
    )
}

/**
 * Keeps the line of the character [at] in sight: a tap low on the screen brings up the keyboard over the very line that
 * was tapped.
 */
@Composable
private fun CursorInSight(sight: BringIntoViewRequester, at: Int, lines: State<TextLayoutResult?>, after: Any?) {
    val density = LocalDensity.current
    val keyboard = WindowInsets.ime
    val cursor by rememberUpdatedState(at)
    LaunchedEffect(sight, density, after) {
        snapshotFlow { Triple(cursor, lines.value, keyboard.getBottom(density)) }.collectLatest { (at, text, _) ->
            if (text == null) return@collectLatest
            val line = text.getCursorRect(at.coerceAtMost(text.layoutInput.text.length))
                .inflate(with(density) { LINE_ROOM.toPx() })
            sight.bringIntoView(line)
            // And again when the screen has been laid out with the keyboard, or with what was added.
            withFrameNanos { }
            sight.bringIntoView(line)
        }
    }
}

/** The room that is left around the line with the cursor. */
private val LINE_ROOM = 10.dp

/**
 * Stops what a field asks for by itself. When it gets the focus, that is the place where its cursor was before the tap,
 * and all of the field: a long note jumped to its beginning, away from the line that was tapped.
 */
private data object SightElement : ModifierNodeElement<SightNode>() {
    override fun create() = SightNode()

    override fun update(node: SightNode) = Unit

    override fun InspectorInfo.inspectableProperties() {
        name = "ownSight"
    }
}

private class SightNode :
    Modifier.Node(),
    BringIntoViewModifierNode {
    override suspend fun bringIntoView(childCoordinates: LayoutCoordinates, boundsProvider: () -> Rect?) = Unit
}

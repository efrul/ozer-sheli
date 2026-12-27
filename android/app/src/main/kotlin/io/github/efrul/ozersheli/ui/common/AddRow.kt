package io.github.efrul.ozersheli.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.designsystem.component.ListeningIndicator
import io.github.efrul.ozersheli.designsystem.component.rowTitleStyle
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme

/**
 * The row at the end of a list that adds to it: the next one is typed right after it, and what is in it when the writing
 * ends is added too, so that it is not lost with the screen. While nothing is typed, [end] is at its end (a microphone),
 * and while [heard] is not null what is heard is in it instead of what is typed, beside bars that follow the voice
 * ([level]). In a list that is not lazy, [after] is how many rows stand before it, and it stays in sight as they are
 * added. [onBackspace] is "delete" while nothing is typed, and says whether it did something.
 */
@Composable
internal fun AddRow(
    container: Color,
    focus: FocusRequester,
    onAdd: (String) -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(OzerTheme.shapes.segmentInner),
    hint: String = stringResource(R.string.note_item_new),
    heard: String? = null,
    level: () -> Float = { 0f },
    after: Int? = null,
    onBackspace: () -> Boolean = { false },
    end: (@Composable () -> Unit)? = null,
) {
    var text by rememberSaveable { mutableStateOf("") }
    fun add() {
        if (text.isBlank()) return
        onAdd(text)
        text = ""
    }
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier = modifier
            // In the shape, and not only clipped to it: before Android 13 a clip may stay in the old one.
            .background(container, shape)
            .clip(shape)
            .heightIn(min = 48.dp)
            .padding(horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
            if (heard == null) {
                Icon(painterResource(OzerIcons.Add), contentDescription = null, modifier = Modifier.size(22.dp))
            } else {
                ListeningIndicator(level, Modifier.size(26.dp, 18.dp), LocalContentColor.current)
            }
        }
        BackspaceAtStart(atStart = { text.isEmpty() }, onBackspace = onBackspace, modifier = Modifier.weight(1f)) {
            PlainField(
                value = heard ?: text,
                onValue = { text = it },
                hint = if (heard == null) hint else stringResource(R.string.note_dictating),
                style = rowTitleStyle.copy(textDirection = TextDirection.Content),
                // What is heard is seen to its end: a line that nobody types in does not scroll there.
                singleLine = heard == null,
                readOnly = heard != null,
                inSight = after != null,
                after = after,
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Sentences,
                    imeAction = ImeAction.Next,
                ),
                keyboardActions = KeyboardActions(onNext = { add() }),
                modifier = Modifier
                    .onFocusChanged {
                        if (focused && !it.isFocused) add()
                        focused = it.isFocused
                    }
                    .focusRequester(focus)
                    .padding(vertical = 8.dp),
            )
        }
        if (heard == null && text.isNotBlank()) {
            ActionIcon(OzerIcons.Check, stringResource(R.string.list_add), ::add)
        } else {
            end?.invoke()
        }
    }
}

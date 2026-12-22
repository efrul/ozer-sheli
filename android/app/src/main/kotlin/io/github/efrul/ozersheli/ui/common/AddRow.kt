package io.github.efrul.ozersheli.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.designsystem.component.rowTitleStyle
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme

/** A text field with nothing around it: what is written stands on its paper. */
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
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
) {
    val color = LocalContentColor.current
    BasicTextField(
        value = value,
        onValueChange = onValue,
        textStyle = style.copy(color = color),
        cursorBrush = SolidColor(color),
        singleLine = singleLine,
        minLines = minLines,
        readOnly = readOnly,
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        modifier = modifier
            .fillMaxWidth()
            .semantics { contentDescription = hint },
        decorationBox = { field ->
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
                field()
            }
        },
    )
}

/**
 * The row at the end of a list that adds to it: the next one is typed right after it. While nothing is typed, [end] is
 * at its end (a microphone), and while [heard] is not null what is heard is in it instead of what is typed.
 */
@Composable
internal fun AddRow(
    container: Color,
    focus: FocusRequester,
    onAdd: (String) -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(OzerTheme.shapes.segmentInner),
    heard: String? = null,
    end: (@Composable () -> Unit)? = null,
) {
    var text by rememberSaveable { mutableStateOf("") }
    fun add() {
        if (text.isBlank()) return
        onAdd(text)
        text = ""
    }
    Row(
        modifier = modifier
            .clip(shape)
            .background(container)
            .heightIn(min = 48.dp)
            .padding(horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
            Icon(painterResource(OzerIcons.Add), contentDescription = null, modifier = Modifier.size(22.dp))
        }
        PlainField(
            value = heard ?: text,
            onValue = { text = it },
            hint = stringResource(if (heard == null) R.string.note_item_new else R.string.note_dictating),
            style = rowTitleStyle.copy(textDirection = TextDirection.Content),
            singleLine = true,
            readOnly = heard != null,
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.Sentences,
                imeAction = ImeAction.Next,
            ),
            keyboardActions = KeyboardActions(onNext = { add() }),
            modifier = Modifier
                .weight(1f)
                .focusRequester(focus)
                .padding(vertical = 8.dp),
        )
        if (heard == null && text.isNotBlank()) {
            ActionIcon(OzerIcons.Check, stringResource(R.string.list_add), ::add)
        } else {
            end?.invoke()
        }
    }
}

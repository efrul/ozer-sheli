package io.github.efrul.ozersheli.designsystem.component

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme

/**
 * The name of what an editor makes, in the large field on its top; with [focus] the keyboard opens on it. A field that
 * reads more than a name out of its words has them [marked], and [trailing] is a button at its end, such as a
 * microphone. Even when it is not a [singleLine], Enter closes the keyboard.
 */
@Composable
fun TitleField(
    value: String,
    label: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    focus: Boolean = false,
    singleLine: Boolean = true,
    readOnly: Boolean = false,
    marked: List<IntRange> = emptyList(),
    trailing: (@Composable () -> Unit)? = null,
) {
    val requester = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (focus && value.isEmpty()) runCatching { requester.requestFocus() } }
    val colors = MaterialTheme.colorScheme
    val style = rowTitleStyle.copy(fontSize = 18.sp, lineHeight = 24.sp, color = colors.onSurface)
    val mark = SpanStyle(color = colors.onPrimaryContainer, background = colors.primaryContainer)
    BasicTextField(
        value = value,
        onValueChange = { onChange(if (singleLine) it else it.replace('\n', ' ')) },
        readOnly = readOnly,
        textStyle = style,
        singleLine = singleLine,
        cursorBrush = SolidColor(colors.primary),
        visualTransformation = remember(marked, mark) { Marked(marked, mark) },
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.Sentences,
            imeAction = ImeAction.Done,
        ),
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = OzerTheme.spacing.screen)
            .focusRequester(requester)
            .semantics { contentDescription = label },
        decorationBox = { field ->
            Row(
                modifier = Modifier
                    .background(colors.surfaceContainerHigh, OzerTheme.shapes.card)
                    .heightIn(min = 60.dp)
                    .padding(start = 18.dp, end = if (trailing == null) 18.dp else 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .weight(1f)
                        .padding(vertical = 12.dp),
                    Alignment.CenterStart,
                ) {
                    if (value.isEmpty()) {
                        Text(
                            label,
                            style = style,
                            color = colors.onSurfaceVariant,
                            modifier = Modifier.clearAndSetSemantics {},
                        )
                    }
                    field()
                }
                trailing?.invoke()
            }
        },
    )
}

/** Marks the words at [ranges] with [style]; a range past the end of a text that has just changed is left out. */
private class Marked(private val ranges: List<IntRange>, private val style: SpanStyle) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val marked = AnnotatedString.Builder(text)
        for (range in ranges) if (range.last < text.length) marked.addStyle(style, range.first, range.last + 1)
        return TransformedText(marked.toAnnotatedString(), OffsetMapping.Identity)
    }
}

/** A line of text to fill in, as a row of a [RowGroup]; it grows with its text unless it is a [singleLine]. */
@Composable
fun GroupFieldRow(
    value: String,
    label: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    @DrawableRes plainIcon: Int? = null,
    singleLine: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    val style = rowTitleStyle.copy(color = colors.onSurface)
    BasicTextField(
        value = value,
        onValueChange = onChange,
        textStyle = style,
        singleLine = singleLine,
        cursorBrush = SolidColor(colors.primary),
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.Sentences,
            imeAction = if (singleLine) ImeAction.Done else ImeAction.Default,
        ),
        modifier = modifier
            .fillMaxWidth()
            .semantics { contentDescription = label },
        decorationBox = { field ->
            Row(
                modifier = Modifier
                    .background(colors.surfaceContainer, RoundedCornerShape(OzerTheme.shapes.segmentInner))
                    .heightIn(min = OzerTheme.spacing.listItemMinHeight)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (plainIcon != null) {
                    Box(Modifier.size(width = 40.dp, height = 24.dp), Alignment.Center) {
                        Icon(painterResource(plainIcon), contentDescription = null, tint = colors.onSurfaceVariant)
                    }
                }
                Box(Modifier.weight(1f), Alignment.CenterStart) {
                    if (value.isEmpty()) {
                        Text(
                            label,
                            style = style,
                            color = colors.onSurfaceVariant,
                            modifier = Modifier.clearAndSetSemantics {},
                        )
                    }
                    field()
                }
            }
        },
    )
}

/**
 * A line of a form with many of them, as a row of a [RowGroup]: its [label] stays over what is written, and [example]
 * shows what is written there. What is written is for a machine to read (a package, a link), so it goes from left to
 * right, under the label. [trailing] is a button at the end of the row.
 */
@Composable
fun GroupCodeRow(
    value: String,
    label: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    example: String = "",
    keyboardType: KeyboardType = KeyboardType.Uri,
    trailing: (@Composable () -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val style = rowTitleStyle.copy(
        color = colors.onSurface,
        textDirection = TextDirection.Ltr,
        textAlign = if (LocalLayoutDirection.current == LayoutDirection.Rtl) TextAlign.Right else TextAlign.Left,
    )
    BasicTextField(
        value = value,
        onValueChange = { onChange(it.replace('\n', ' ')) },
        textStyle = style,
        cursorBrush = SolidColor(colors.primary),
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.None,
            autoCorrectEnabled = false,
            keyboardType = keyboardType,
            imeAction = ImeAction.Next,
        ),
        modifier = modifier
            .fillMaxWidth()
            .semantics { contentDescription = label },
        decorationBox = { field ->
            Row(
                modifier = Modifier
                    .background(colors.surfaceContainer, RoundedCornerShape(OzerTheme.shapes.segmentInner))
                    .heightIn(min = OzerTheme.spacing.listItemMinHeight)
                    .padding(start = 18.dp, end = if (trailing == null) 18.dp else 6.dp)
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        label,
                        style = rowDetailStyle,
                        color = colors.onSurfaceVariant,
                        modifier = Modifier.clearAndSetSemantics {},
                    )
                    Box(Modifier.fillMaxWidth()) {
                        if (value.isEmpty()) {
                            Text(
                                example,
                                style = style,
                                color = colors.outline,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clearAndSetSemantics {},
                            )
                        }
                        field()
                    }
                }
                trailing?.invoke()
            }
        },
    )
}

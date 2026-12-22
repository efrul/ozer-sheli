package io.github.efrul.ozersheli.designsystem.component

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme

/** The name of what an editor makes, in the large field on its top; with [focus] the keyboard opens on it. */
@Composable
fun TitleField(
    value: String,
    label: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    focus: Boolean = false,
    singleLine: Boolean = true,
) {
    val requester = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (focus && value.isEmpty()) runCatching { requester.requestFocus() } }
    val colors = MaterialTheme.colorScheme
    val style = rowTitleStyle.copy(fontSize = 18.sp, lineHeight = 24.sp, color = colors.onSurface)
    BasicTextField(
        value = value,
        onValueChange = onChange,
        textStyle = style,
        singleLine = singleLine,
        cursorBrush = SolidColor(colors.primary),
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
            Box(
                modifier = Modifier
                    .background(colors.surfaceContainerHigh, OzerTheme.shapes.card)
                    .heightIn(min = 60.dp)
                    .padding(horizontal = 18.dp, vertical = 12.dp),
                contentAlignment = Alignment.CenterStart,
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
        },
    )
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

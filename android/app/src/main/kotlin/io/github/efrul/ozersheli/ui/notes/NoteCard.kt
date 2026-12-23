package io.github.efrul.ozersheli.ui.notes

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.data.model.Note
import io.github.efrul.ozersheli.data.model.NoteItem
import io.github.efrul.ozersheli.designsystem.component.rowDetailStyle
import io.github.efrul.ozersheli.designsystem.component.rowTitleStyle
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.designsystem.theme.OzerColors
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme

/**
 * A note in its tint (the tint follows the style preset), for the dashboard grid and the notes screen: its title, which a
 * pin follows when it is pinned, and its text. A checklist shows its first [items] with their checks, open ones first. At
 * the end come its [reminder] ("מחר 17:30") and its [labels]. A long press is [onPick]; while notes are being chosen,
 * [chosen] says whether this one is.
 */
@Composable
fun NoteCard(
    note: Note,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    maxLines: Int = 8,
    items: List<NoteItem> = emptyList(),
    labels: List<String> = emptyList(),
    reminder: String? = null,
    chosen: Boolean? = null,
    onPick: (() -> Unit)? = null,
) {
    val tint = OzerTheme.noteTint(note.color)
    val deeper = remember(tint) { OzerColors.chosen(tint) }
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = OzerTheme.shapes.note,
        color = if (chosen == true) deeper else tint.container,
        contentColor = tint.content,
    ) {
        Box(
            Modifier
                .combinedClickable(
                    role = if (chosen == null) Role.Button else Role.Checkbox,
                    onLongClickLabel = stringResource(R.string.notes_pick).takeIf { onPick != null },
                    onLongClick = onPick,
                    onClick = onClick,
                )
                .semantics { if (chosen != null) toggleableState = ToggleableState(chosen) },
        ) {
            NoteCardContent(note, maxLines, items, labels, reminder)
            if (chosen == true) {
                Icon(
                    painter = painterResource(OzerIcons.CheckCircle),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp)
                        // The check is cut out of the circle, and the card would be seen through it.
                        .background(MaterialTheme.colorScheme.onPrimary, CircleShape)
                        .size(24.dp),
                )
            }
        }
    }
}

@Composable
private fun NoteCardContent(
    note: Note,
    maxLines: Int,
    items: List<NoteItem>,
    labels: List<String>,
    reminder: String?,
) {
    Column(
        Modifier.padding(horizontal = 15.dp, vertical = 13.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (note.title.isNotBlank() || note.pinned) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (note.title.isNotBlank()) {
                    Text(
                        text = note.title,
                        style = rowTitleStyle.copy(
                            fontWeight = FontWeight.SemiBold,
                            textDirection = TextDirection.Content,
                        ),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }
                if (note.pinned) CardIcon(OzerIcons.PinFilled, stringResource(R.string.note_pinned))
                if (note.reminderId != null && reminder == null) {
                    CardIcon(OzerIcons.Reminder, stringResource(R.string.note_has_reminder))
                }
            }
        }
        if (note.body.isNotBlank()) {
            Text(
                text = note.body,
                style = bodyStyle.copy(textDirection = TextDirection.Content),
                maxLines = maxLines,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (note.checklist) {
            val shown = items.sortedBy { it.done }.take(maxLines.coerceAtMost(MAX_ROWS))
            shown.forEach { item ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 2.dp)) {
                    CardIcon(
                        icon = if (item.done) OzerIcons.CheckBox else OzerIcons.CheckBoxBlank,
                        description = stringResource(
                            if (item.done) R.string.note_item_done else R.string.note_item_open,
                        ),
                    )
                    Text(
                        text = item.text,
                        style = bodyStyle.copy(
                            textDirection = TextDirection.Content,
                            textDecoration = if (item.done) TextDecoration.LineThrough else null,
                        ),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.alpha(if (item.done) 0.65f else 1f),
                    )
                }
            }
            if (items.size > shown.size) {
                Text(stringResource(R.string.note_more_items, items.size - shown.size), style = rowDetailStyle)
            }
        }
        if (reminder != null || labels.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
                modifier = Modifier.padding(top = 4.dp),
            ) {
                if (reminder != null) {
                    CardMark(OzerIcons.Reminder, reminder, stringResource(R.string.note_has_reminder))
                }
                labels.forEach { CardMark(OzerIcons.Label, it) }
            }
        }
    }
}

private val bodyStyle: TextStyle
    @Composable get() = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.5.sp, lineHeight = 20.sp)

@Composable
private fun CardIcon(@DrawableRes icon: Int, description: String?) {
    Icon(
        painter = painterResource(icon),
        contentDescription = description,
        modifier = Modifier
            .padding(top = 2.dp)
            .size(18.dp),
    )
}

/** A small line at the end of a card: its reminder's time, or a label. */
@Composable
private fun CardMark(@DrawableRes icon: Int, text: String, description: String? = null) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Icon(painterResource(icon), contentDescription = description, modifier = Modifier.size(16.dp))
        Text(text, style = rowDetailStyle, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

private const val MAX_ROWS = 5

/** The Hebrew name of a note color ([NotesUiState.NOTE_COLORS]), for TalkBack and the filter chips. */
@StringRes
fun noteColorName(id: String?): Int = when (id) {
    "primary" -> R.string.note_color_primary
    "secondary" -> R.string.note_color_secondary
    "tertiary" -> R.string.note_color_tertiary
    "red" -> R.string.note_color_red
    "orange" -> R.string.note_color_orange
    "yellow" -> R.string.note_color_yellow
    "green" -> R.string.note_color_green
    "teal" -> R.string.note_color_teal
    "blue" -> R.string.note_color_blue
    "purple" -> R.string.note_color_purple
    "pink" -> R.string.note_color_pink
    else -> R.string.note_color_neutral
}

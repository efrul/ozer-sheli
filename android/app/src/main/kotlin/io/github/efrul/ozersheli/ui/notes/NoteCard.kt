package io.github.efrul.ozersheli.ui.notes

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.data.model.Note
import io.github.efrul.ozersheli.data.model.NoteItem
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme

/**
 * A note in its tint (the tint follows the style preset), for the dashboard grid and the notes screen. A checklist shows
 * its first [items] with their checks (the sketch `notes`), and under it the note's [labels]; a bell when it has a
 * reminder.
 */
@Composable
fun NoteCard(
    note: Note,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    maxLines: Int = 8,
    items: List<NoteItem> = emptyList(),
    labels: List<String> = emptyList(),
) {
    val tint = OzerTheme.noteTint(note.color)
    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        shape = OzerTheme.shapes.note,
        color = tint.container,
        contentColor = tint.content,
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (note.title.isNotBlank() || note.pinned) {
                Row(verticalAlignment = Alignment.Top) {
                    Text(
                        text = note.title,
                        style = MaterialTheme.typography.titleSmallEmphasized.copy(
                            textDirection = TextDirection.Content,
                        ),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (note.reminderId != null) {
                        Icon(
                            painter = painterResource(OzerIcons.Alarm),
                            contentDescription = stringResource(R.string.note_has_reminder),
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    if (note.pinned) {
                        Icon(
                            painter = painterResource(OzerIcons.PinFilled),
                            contentDescription = stringResource(R.string.note_pinned),
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
            if (note.body.isNotBlank()) {
                Text(
                    text = note.body,
                    style = MaterialTheme.typography.bodyMedium.copy(textDirection = TextDirection.Content),
                    maxLines = maxLines,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (note.checklist) {
                val shown = items.take(maxLines.coerceAtMost(MAX_ROWS))
                shown.forEach { item ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            painter = painterResource(if (item.done) OzerIcons.CheckBox else OzerIcons.CheckBoxBlank),
                            contentDescription = stringResource(
                                if (item.done) R.string.note_item_done else R.string.note_item_open,
                            ),
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = item.text,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                textDirection = TextDirection.Content,
                                textDecoration = if (item.done) TextDecoration.LineThrough else null,
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (items.size > shown.size) {
                    Text(
                        text = stringResource(R.string.note_more_items, items.size - shown.size),
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }
            if (labels.isNotEmpty()) {
                Text(
                    text = labels.joinToString(" · "),
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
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

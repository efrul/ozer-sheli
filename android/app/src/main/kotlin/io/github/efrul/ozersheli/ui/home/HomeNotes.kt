package io.github.efrul.ozersheli.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.data.model.Note
import io.github.efrul.ozersheli.data.model.NoteItem
import io.github.efrul.ozersheli.designsystem.component.rowDetailStyle
import io.github.efrul.ozersheli.designsystem.component.rowTitleStyle
import io.github.efrul.ozersheli.designsystem.component.segmentShape
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.ui.common.ActionIcon

/** A new note and a new list, beside the title of the section, where they take no line of their own. */
@Composable
internal fun NewNoteButtons(actions: HomeActions) {
    ActionIcon(OzerIcons.NoteAdd, stringResource(R.string.home_new_note), actions.onNewNote)
    ActionIcon(OzerIcons.PlaylistAdd, stringResource(R.string.home_new_list), actions.onNewList)
}

/**
 * The first of the notes and the lists, a line for each: as much as it takes to know it and to open it. What is written in
 * them is on their own screen.
 */
@Composable
internal fun NoteLines(notes: List<Note>, items: Map<Long, List<NoteItem>>, actions: HomeActions) {
    Column(
        modifier = Modifier.padding(horizontal = OzerTheme.spacing.screen),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        if (notes.isEmpty()) {
            Surface(
                shape = segmentShape(0, 1),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    stringResource(R.string.home_notes_empty),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp),
                )
            }
        }
        notes.forEachIndexed { index, note ->
            key(note.id) {
                NoteLine(
                    note = note,
                    rows = items[note.id].orEmpty(),
                    shape = segmentShape(index, notes.size),
                    onClick = { actions.onOpenNote(note.id) },
                    onAdd = { actions.onAddToList(note.id) },
                )
            }
        }
    }
}

/**
 * [note] in one line: its name, or how it starts. A list also says how many of its [rows] are still open, and its "+" opens
 * it to add to it.
 */
@Composable
private fun NoteLine(note: Note, rows: List<NoteItem>, shape: Shape, onClick: () -> Unit, onAdd: () -> Unit) {
    val tint = OzerTheme.noteTint(note.color)
    val name = note.title.ifBlank { note.body.lineSequence().firstOrNull(String::isNotBlank).orEmpty() }.trim()
        .ifEmpty { if (note.checklist) stringResource(R.string.note_unnamed_list) else "" }
    Surface(
        onClick = onClick,
        shape = shape,
        color = tint.container,
        contentColor = tint.content,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .heightIn(min = 52.dp)
                .padding(start = 16.dp, end = if (note.checklist) 2.dp else 16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LineIcon(if (note.checklist) OzerIcons.Checklist else OzerIcons.Note, null)
            Text(
                text = name,
                style = rowTitleStyle.copy(textDirection = TextDirection.Content),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (note.pinned) LineIcon(OzerIcons.PinFilled, stringResource(R.string.note_pinned))
            if (note.reminderId != null) LineIcon(OzerIcons.Reminder, stringResource(R.string.note_has_reminder))
            if (note.checklist) {
                Text(rowsLeft(rows), style = rowDetailStyle, maxLines = 1)
                ActionIcon(OzerIcons.Add, stringResource(R.string.list_card_add, name), onAdd)
            }
        }
    }
}

@Composable
private fun LineIcon(icon: Int, description: String?) =
    Icon(painterResource(icon), contentDescription = description, modifier = Modifier.size(18.dp))

/** "נשארו 5", "הכול מסומן", or that there is nothing in the list. */
@Composable
private fun rowsLeft(rows: List<NoteItem>): String {
    val open = rows.count { !it.done }
    return when {
        rows.isEmpty() -> stringResource(R.string.home_list_empty)
        open == 0 -> stringResource(R.string.home_list_done)
        else -> pluralStringResource(R.plurals.home_list_left, open, open)
    }
}

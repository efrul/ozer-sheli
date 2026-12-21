@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package io.github.efrul.ozersheli.ui.notes

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldColors
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.data.model.NoteItem
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.platform.HebrewDates
import io.github.efrul.ozersheli.ui.common.ActionIcon
import io.github.efrul.ozersheli.ui.common.OzerTopBar
import io.github.efrul.ozersheli.ui.reminders.ReminderDraft
import io.github.efrul.ozersheli.ui.reminders.ReminderEditorDialog
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/** What the note editor does besides typing; each goes to [NoteEditorViewModel]. */
interface NoteEditorActions {
    fun change(transform: (NoteDraft) -> NoteDraft)

    fun setChecklist(on: Boolean)

    fun addItem(text: String)

    fun updateItem(item: NoteItem)

    fun deleteItem(item: NoteItem)

    fun addLabel(label: String)

    fun removeLabel(label: String)

    /** The reminder dialog's draft, as it was saved (with its priority and the rule of a yearly Hebrew repeat). */
    fun setReminder(draft: ReminderDraft)

    fun removeReminder()

    /** The microphone: dictation into the body, or as a row in checklist mode. */
    fun dictate()

    fun delete()

    fun back()
}

/**
 * The note editor (docs/design/screens.md §4): title and body, or a checklist with its rows; a reminder on the note;
 * labels, which the notes screen filters by; dictation; color and pin. It saves by itself.
 *
 * [labelsInUse] are offered when adding a label. [listening] and [heard] are the dictation's state.
 */
@Composable
fun NoteEditorScreen(
    draft: NoteDraft,
    actions: NoteEditorActions,
    now: LocalDateTime,
    zone: ZoneId,
    modifier: Modifier = Modifier,
    labelsInUse: List<String> = emptyList(),
    listening: Boolean = false,
    heard: String = "",
    canDictate: Boolean = true,
) {
    val tint = OzerTheme.noteTint(draft.color)
    var confirmDelete by remember { mutableStateOf(false) }
    var addingLabel by remember { mutableStateOf(false) }
    var editingReminder by remember { mutableStateOf<ReminderDraft?>(null) }
    val tomorrow = stringResource(R.string.time_tomorrow)
    Scaffold(
        modifier = modifier,
        containerColor = tint.container,
        contentColor = tint.content,
        topBar = {
            OzerTopBar(
                title = stringResource(if (draft.id == 0L) R.string.note_new_title else R.string.note_edit_title),
                onBack = actions::back,
                actions = {
                    ActionIcon(
                        icon = OzerIcons.Checklist,
                        description = stringResource(
                            if (draft.checklist) R.string.note_checklist_off else R.string.note_checklist_on,
                        ),
                        onClick = { actions.setChecklist(!draft.checklist) },
                    )
                    ActionIcon(
                        icon = if (draft.pinned) OzerIcons.PinFilled else OzerIcons.Pin,
                        description = stringResource(if (draft.pinned) R.string.note_unpin else R.string.note_pin),
                        onClick = { actions.change { it.copy(pinned = !it.pinned) } },
                    )
                    ActionIcon(OzerIcons.Delete, stringResource(R.string.note_delete), { confirmDelete = true })
                },
            )
        },
        bottomBar = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .navigationBarsPadding()
                    .imePadding(),
            ) {
                if (canDictate) {
                    IconButton(onClick = actions::dictate, modifier = Modifier.padding(start = 8.dp)) {
                        Icon(
                            painterResource(if (listening) OzerIcons.Stop else OzerIcons.Mic),
                            contentDescription = stringResource(
                                if (listening) R.string.note_dictate_stop else R.string.note_dictate,
                            ),
                        )
                    }
                }
                ColorRow(
                    selected = draft.color,
                    onSelect = { color -> actions.change { it.copy(color = color) } },
                    modifier = Modifier.weight(1f),
                )
            }
        },
    ) { padding ->
        val fieldColors = TextFieldDefaults.colors(
            focusedContainerColor = Color.Transparent,
            unfocusedContainerColor = Color.Transparent,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
            focusedTextColor = tint.content,
            unfocusedTextColor = tint.content,
        )
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 4.dp),
        ) {
            TextField(
                value = draft.title,
                onValueChange = { v -> actions.change { it.copy(title = v) } },
                placeholder = {
                    Text(stringResource(R.string.note_title_hint), style = MaterialTheme.typography.headlineSmall)
                },
                textStyle = MaterialTheme.typography.headlineSmall.copy(textDirection = TextDirection.Content),
                colors = fieldColors,
                modifier = Modifier.fillMaxWidth(),
            )
            if (!draft.checklist || draft.body.isNotEmpty()) {
                TextField(
                    value = draft.body,
                    onValueChange = { v -> actions.change { it.copy(body = v) } },
                    placeholder = { Text(stringResource(R.string.note_body_hint)) },
                    textStyle = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Content),
                    colors = fieldColors,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = if (draft.checklist) 0.dp else 160.dp),
                )
            }
            if (draft.checklist) {
                draft.items.forEach { item ->
                    ItemRow(item, fieldColors, actions)
                }
                NewItemRow(fieldColors, onAdd = actions::addItem)
            }
            if (listening) {
                Text(
                    text = heard.ifEmpty { stringResource(R.string.note_dictating) },
                    style = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Content),
                    color = tint.content.copy(alpha = 0.7f),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                val reminder = draft.reminder
                if (reminder != null) {
                    val at = LocalDateTime.ofInstant(Instant.ofEpochMilli(reminder.triggerAt), zone)
                    InputChip(
                        selected = true,
                        onClick = {
                            editingReminder = ReminderDraft(
                                id = reminder.id,
                                text = reminder.text,
                                date = at.toLocalDate(),
                                time = at.toLocalTime(),
                                repeat = reminder.repeat,
                                priority = reminder.priority,
                                hebrewRule = reminder.hebrewRule,
                                hebrewDay = reminder.hebrewDay,
                                hebrewMonth = reminder.hebrewMonth,
                            )
                        },
                        label = { Text(HebrewDates.relative(at, now, tomorrow), maxLines = 1) },
                        leadingIcon = { Icon(painterResource(OzerIcons.Alarm), null, Modifier.size(18.dp)) },
                        trailingIcon = {
                            IconButton(onClick = actions::removeReminder, modifier = Modifier.size(24.dp)) {
                                Icon(
                                    painterResource(OzerIcons.Close),
                                    contentDescription = stringResource(R.string.note_reminder_remove),
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        },
                    )
                } else {
                    AssistChip(
                        onClick = {
                            editingReminder = ReminderDraft.new(now).copy(text = reminderText(draft))
                        },
                        label = { Text(stringResource(R.string.note_reminder_add)) },
                        leadingIcon = { Icon(painterResource(OzerIcons.Alarm), null, Modifier.size(18.dp)) },
                    )
                }
                draft.labels.forEach { label ->
                    InputChip(
                        selected = false,
                        onClick = { actions.removeLabel(label) },
                        label = { Text(label, maxLines = 1) },
                        leadingIcon = { Icon(painterResource(OzerIcons.Label), null, Modifier.size(18.dp)) },
                        trailingIcon = {
                            Icon(
                                painterResource(OzerIcons.Close),
                                contentDescription = stringResource(R.string.note_label_remove, label),
                                modifier = Modifier.size(18.dp),
                            )
                        },
                    )
                }
                AssistChip(
                    onClick = { addingLabel = true },
                    label = { Text(stringResource(R.string.note_label_add)) },
                    leadingIcon = { Icon(painterResource(OzerIcons.Add), null, Modifier.size(18.dp)) },
                )
            }
        }
    }
    if (addingLabel) {
        LabelDialog(
            suggestions = labelsInUse - draft.labels.toSet(),
            onAdd = {
                addingLabel = false
                actions.addLabel(it)
            },
            onDismiss = { addingLabel = false },
        )
    }
    editingReminder?.let { initial ->
        ReminderEditorDialog(
            initial = initial,
            now = now,
            onSave = {
                editingReminder = null
                actions.setReminder(it)
            },
            onDismiss = { editingReminder = null },
        )
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.note_delete_title)) },
            text = { Text(stringResource(R.string.note_delete_body)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    actions.delete()
                }) { Text(stringResource(R.string.action_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }
}

/** A reminder on a note says the note: its title, or its first line or row. */
internal fun reminderText(draft: NoteDraft): String = draft.title.ifBlank {
    draft.body.lineSequence().firstOrNull { it.isNotBlank() } ?: draft.items.firstOrNull()?.text.orEmpty()
}.trim()

@Composable
private fun ItemRow(item: NoteItem, colors: TextFieldColors, actions: NoteEditorActions) {
    val tint = OzerTheme.noteTint(null)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(
            checked = item.done,
            onCheckedChange = { actions.updateItem(item.copy(done = it)) },
            colors = CheckboxDefaults.colors(checkedColor = MaterialTheme.colorScheme.primary),
        )
        TextField(
            value = item.text,
            onValueChange = { v -> actions.updateItem(item.copy(text = v)) },
            textStyle = MaterialTheme.typography.bodyLarge.copy(
                textDirection = TextDirection.Content,
                textDecoration = if (item.done) TextDecoration.LineThrough else null,
            ),
            colors = colors,
            modifier = Modifier.weight(1f),
        )
        IconButton(onClick = { actions.deleteItem(item) }) {
            Icon(
                painterResource(OzerIcons.Close),
                contentDescription = stringResource(R.string.note_item_delete, item.text),
                tint = tint.content,
            )
        }
    }
}

@Composable
private fun NewItemRow(colors: TextFieldColors, onAdd: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            painterResource(OzerIcons.Add),
            contentDescription = null,
            modifier = Modifier.padding(horizontal = 12.dp),
        )
        TextField(
            value = text,
            onValueChange = { text = it },
            placeholder = { Text(stringResource(R.string.note_item_new)) },
            textStyle = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Content),
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
            keyboardActions = KeyboardActions(onNext = {
                onAdd(text)
                text = ""
            }),
            colors = colors,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun LabelDialog(suggestions: List<String>, onAdd: (String) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.note_label_add)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it.take(LABEL_MAX) },
                    label = { Text(stringResource(R.string.note_label_name)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { if (text.isNotBlank()) onAdd(text) }),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (suggestions.isNotEmpty()) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        suggestions.forEach { label ->
                            SuggestionChip(onClick = { onAdd(label) }, label = { Text(label) })
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onAdd(text) }, enabled = text.isNotBlank()) {
                Text(stringResource(R.string.note_label_save))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

private const val LABEL_MAX = 30

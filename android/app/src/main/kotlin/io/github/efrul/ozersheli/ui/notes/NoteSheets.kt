package io.github.efrul.ozersheli.ui.notes

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.data.model.Reminder
import io.github.efrul.ozersheli.designsystem.component.GroupRow
import io.github.efrul.ozersheli.designsystem.component.RowGroup
import io.github.efrul.ozersheli.designsystem.component.RowTone
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.platform.HebrewDates
import io.github.efrul.ozersheli.ui.common.Panel
import io.github.efrul.ozersheli.ui.common.PanelButtons
import io.github.efrul.ozersheli.ui.reminders.ReminderDraft
import io.github.efrul.ozersheli.ui.reminders.ReminderEditorDialog
import java.time.Instant
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/** What stands over the note: nothing, or one of the things its buttons open. */
internal enum class NoteSheet { NONE, REMINDER, REMINDER_TIME, LABELS, MOVE, DELETE_FOREVER }

@Composable
internal fun NoteSheets(
    sheet: NoteSheet,
    draft: NoteDraft,
    actions: NoteEditorActions,
    now: LocalDateTime,
    zone: ZoneId,
    labelsInUse: List<String>,
    onSheet: (NoteSheet) -> Unit,
) {
    val close = { onSheet(NoteSheet.NONE) }
    when (sheet) {
        // The rows to move are chosen on the page, which opens the panel.
        NoteSheet.NONE, NoteSheet.MOVE -> Unit

        NoteSheet.REMINDER -> ReminderPanel(
            draft = draft,
            now = now,
            onPick = { at ->
                close()
                val text = draft.reminder?.text ?: reminderText(draft)
                actions.setReminder(
                    ReminderDraft(
                        text = text,
                        date = at.toLocalDate(),
                        time = at.toLocalTime(),
                        alertStyle = draft.reminder?.alertStyle,
                    ),
                )
            },
            onOther = { onSheet(NoteSheet.REMINDER_TIME) },
            onRemove = {
                close()
                actions.removeReminder()
            },
            onDismiss = close,
        )

        NoteSheet.REMINDER_TIME -> ReminderEditorDialog(
            initial = remember {
                draft.reminder?.draft(zone) ?: ReminderDraft.new(now).copy(text = reminderText(draft))
            },
            now = now,
            onSave = {
                close()
                actions.setReminder(it)
            },
            onDismiss = close,
        )

        NoteSheet.LABELS -> LabelPanel(
            labels = (labelsInUse + draft.labels).distinct().sorted(),
            state = { ToggleableState(it in draft.labels) },
            onLabel = actions::setLabel,
            onChange = actions::changeLabel,
            onDismiss = close,
        )

        NoteSheet.DELETE_FOREVER -> DeleteForeverPanel(
            title = stringResource(R.string.notes_delete_forever_title),
            body = stringResource(R.string.notes_delete_forever_body),
            onDelete = {
                close()
                actions.deleteForever()
            },
            onDismiss = close,
        )
    }
}

/** Asks before what cannot be taken back. */
@Composable
internal fun DeleteForeverPanel(title: String, body: String, onDelete: () -> Unit, onDismiss: () -> Unit) {
    Panel(
        onDismiss = onDismiss,
        title = title,
        full = true,
        footer = {
            PanelButtons(
                confirm = stringResource(R.string.notes_delete_forever),
                dismiss = stringResource(R.string.action_cancel),
                onConfirm = onDelete,
                onDismiss = onDismiss,
            )
        },
    ) {
        Text(
            text = body,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.padding(horizontal = OzerTheme.spacing.screen + 6.dp),
        )
    }
}

internal fun Reminder.at(zone: ZoneId): LocalDateTime = LocalDateTime.ofInstant(Instant.ofEpochMilli(triggerAt), zone)

private fun Reminder.draft(zone: ZoneId) = ReminderDraft(
    id = id,
    text = text,
    date = at(zone).toLocalDate(),
    time = at(zone).toLocalTime(),
    repeat = repeat,
    priority = priority,
    hebrewRule = hebrewRule,
    hebrewDay = hebrewDay,
    hebrewMonth = hebrewMonth,
    alertStyle = alertStyle,
)

/** When to remind of the note: this evening, tomorrow morning or evening, or any other time. */
@Composable
private fun ReminderPanel(
    draft: NoteDraft,
    now: LocalDateTime,
    onPick: (LocalDateTime) -> Unit,
    onOther: () -> Unit,
    onRemove: () -> Unit,
    onDismiss: () -> Unit,
) {
    val today = now.toLocalDate()
    val times = listOf(
        R.string.note_remind_evening to today.atTime(EVENING),
        R.string.note_remind_tomorrow_morning to today.plusDays(1).atTime(MORNING),
        R.string.note_remind_tomorrow_evening to today.plusDays(1).atTime(EVENING),
    ).filter { (_, at) -> at > now }
    Panel(onDismiss = onDismiss, title = stringResource(R.string.note_reminder_title), full = true) {
        RowGroup {
            times.forEach { (label, at) ->
                GroupRow(
                    title = stringResource(label),
                    icon = OzerIcons.Reminder,
                    value = HebrewDates.time(at.toLocalTime()),
                    onClick = { onPick(at) },
                )
            }
            GroupRow(title = stringResource(R.string.note_remind_other), icon = OzerIcons.Event, onClick = onOther)
            if (draft.reminder != null) {
                GroupRow(
                    title = stringResource(R.string.note_reminder_remove),
                    icon = OzerIcons.Delete,
                    tone = RowTone.ACTION,
                    onClick = onRemove,
                )
            }
        }
    }
}

/** A reminder on a note says the note: its title, or its first line or row. */
internal fun reminderText(draft: NoteDraft): String = draft.title.ifBlank {
    draft.body.lineSequence().firstOrNull { it.isNotBlank() } ?: draft.items.firstOrNull()?.text.orEmpty()
}.trim()

private val MORNING = LocalTime.of(8, 0)
private val EVENING = LocalTime.of(19, 0)

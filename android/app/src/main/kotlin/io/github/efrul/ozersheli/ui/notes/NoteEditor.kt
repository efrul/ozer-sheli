package io.github.efrul.ozersheli.ui.notes

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.data.model.NoteItem
import io.github.efrul.ozersheli.data.model.Reminder
import io.github.efrul.ozersheli.designsystem.component.GroupRow
import io.github.efrul.ozersheli.designsystem.component.RowGroup
import io.github.efrul.ozersheli.designsystem.component.RowTone
import io.github.efrul.ozersheli.designsystem.component.rowTitleStyle
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.platform.HebrewDates
import io.github.efrul.ozersheli.ui.common.ActionIcon
import io.github.efrul.ozersheli.ui.common.MenuItem
import io.github.efrul.ozersheli.ui.common.OzerMenu
import io.github.efrul.ozersheli.ui.common.Panel
import io.github.efrul.ozersheli.ui.common.TOP_BAR_HEIGHT
import io.github.efrul.ozersheli.ui.reminders.ReminderDraft
import io.github.efrul.ozersheli.ui.reminders.ReminderEditorDialog
import java.time.Instant
import java.time.LocalDateTime
import java.time.LocalTime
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

/** What stands over the note: nothing, or one of the things its buttons open. */
private enum class NoteSheet { NONE, REMINDER, REMINDER_TIME, LABEL, DELETE }

/**
 * The note editor (docs/design/screens.md §4): the whole screen is the note, in its color. A title and text, or a
 * checklist; under them the note's reminder and labels. Its tools float in one bar at the bottom: checklist, color,
 * label and dictation. It saves by itself, and the top bar says so.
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
    // A note without a color is written on the screen itself.
    val paper = if (draft.color == null) MaterialTheme.colorScheme.surface else tint.container
    var sheet by rememberSaveable { mutableStateOf(NoteSheet.NONE) }
    var palette by rememberSaveable { mutableStateOf(false) }
    CompositionLocalProvider(LocalContentColor provides tint.content) {
        Box(
            modifier
                .fillMaxSize()
                .background(paper)
                .windowInsetsPadding(WindowInsets.safeDrawing),
        ) {
            Column(Modifier.fillMaxSize()) {
                EditorTopBar(draft, actions, onSheet = { sheet = it })
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        // The last line can be scrolled above the tools.
                        .padding(start = 16.dp, end = 16.dp, bottom = 92.dp),
                ) {
                    NoteText(draft, actions, paper)
                    if (listening) {
                        Text(
                            text = heard.ifEmpty { stringResource(R.string.note_dictating) },
                            style = bodyStyle,
                            color = tint.content.copy(alpha = 0.7f),
                            modifier = Modifier
                                .padding(horizontal = 6.dp, vertical = 8.dp)
                                .semantics { liveRegion = LiveRegionMode.Polite },
                        )
                    }
                    NoteChips(draft, actions, now, zone, paper, onSheet = { sheet = it })
                }
            }
            Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (palette) {
                    ColorTray(selected = draft.color, onSelect = { id -> actions.change { it.copy(color = id) } })
                }
                Tools(
                    draft = draft,
                    palette = palette,
                    listening = listening,
                    canDictate = canDictate,
                    onChecklist = { actions.setChecklist(!draft.checklist) },
                    onPalette = { palette = !palette },
                    onLabel = { sheet = NoteSheet.LABEL },
                    onDictate = actions::dictate,
                )
            }
        }
    }
    NoteSheets(sheet, draft, actions, now, zone, labelsInUse, onSheet = { sheet = it })
}

@Composable
private fun EditorTopBar(draft: NoteDraft, actions: NoteEditorActions, onSheet: (NoteSheet) -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = TOP_BAR_HEIGHT)
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ActionIcon(OzerIcons.Back, stringResource(R.string.nav_back), actions::back)
        Text(
            text = stringResource(
                when {
                    draft.isEmpty -> R.string.note_new_title
                    draft.saved -> R.string.note_saved
                    else -> R.string.note_saving
                },
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = LocalContentColor.current.copy(alpha = 0.75f),
            maxLines = 1,
            modifier = Modifier.weight(1f),
        )
        ActionIcon(
            icon = if (draft.pinned) OzerIcons.PinFilled else OzerIcons.Pin,
            description = stringResource(if (draft.pinned) R.string.note_unpin else R.string.note_pin),
            onClick = { actions.change { it.copy(pinned = !it.pinned) } },
        )
        ActionIcon(OzerIcons.ReminderAdd, stringResource(R.string.note_reminder_add), { onSheet(NoteSheet.REMINDER) })
        Box {
            ActionIcon(OzerIcons.More, stringResource(R.string.list_more), { menu = true })
            OzerMenu(open = menu, onDismiss = { menu = false }) {
                MenuItem(stringResource(R.string.note_delete), OzerIcons.Delete) {
                    menu = false
                    onSheet(NoteSheet.DELETE)
                }
            }
        }
    }
}

private val bodyStyle: TextStyle
    @Composable get() = MaterialTheme.typography.bodyLarge.copy(
        lineHeight = 25.sp,
        textDirection = TextDirection.Content,
    )

/** The title, and under it the text or the checklist. */
@Composable
private fun NoteText(draft: NoteDraft, actions: NoteEditorActions, paper: Color) {
    val next = remember { FocusRequester() }
    PlainField(
        value = draft.title,
        onValue = { v -> actions.change { it.copy(title = v) } },
        hint = stringResource(R.string.note_title_hint),
        style = MaterialTheme.typography.headlineSmall.copy(
            fontSize = 22.sp,
            lineHeight = 28.sp,
            fontWeight = FontWeight.Medium,
            textDirection = TextDirection.Content,
        ),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
        keyboardActions = KeyboardActions(onNext = { next.requestFocus() }),
        modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
    )
    if (!draft.checklist || draft.body.isNotEmpty()) {
        PlainField(
            value = draft.body,
            onValue = { v -> actions.change { it.copy(body = v) } },
            hint = stringResource(R.string.note_body_hint),
            style = bodyStyle,
            modifier = Modifier
                .padding(horizontal = 6.dp, vertical = 6.dp)
                .then(if (draft.checklist) Modifier else Modifier.focusRequester(next)),
            minLines = if (draft.checklist) 1 else 5,
        )
    }
    if (draft.checklist) {
        val row = LocalContentColor.current.copy(alpha = 0.07f).compositeOver(paper)
        RowGroup(Modifier.padding(top = 10.dp), inset = false) {
            // The checked ones go down, each kind in its order.
            draft.items.sortedBy { it.done }.forEach { item -> ItemRow(item, row, actions) }
            NewItemRow(row, next, onAdd = actions::addItem)
        }
    }
}

/** A text field with nothing around it: the note is written on its paper. */
@Composable
private fun PlainField(
    value: String,
    onValue: (String) -> Unit,
    hint: String,
    style: TextStyle,
    modifier: Modifier = Modifier,
    singleLine: Boolean = false,
    minLines: Int = 1,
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
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        modifier = modifier
            .fillMaxWidth()
            .semantics { contentDescription = hint },
        decorationBox = { field ->
            Box {
                if (value.isEmpty()) Text(hint, style = style, color = color.copy(alpha = 0.6f), maxLines = 1)
                field()
            }
        },
    )
}

@Composable
private fun ItemRow(item: NoteItem, container: Color, actions: NoteEditorActions) {
    val content = LocalContentColor.current
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(OzerTheme.shapes.segmentInner))
            .background(container)
            .padding(horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(
            checked = item.done,
            onCheckedChange = { actions.updateItem(item.copy(done = it)) },
            colors = CheckboxDefaults.colors(
                checkedColor = MaterialTheme.colorScheme.primary,
                uncheckedColor = content.copy(alpha = 0.8f),
            ),
        )
        CompositionLocalProvider(LocalContentColor provides content.copy(alpha = if (item.done) 0.65f else 1f)) {
            PlainField(
                value = item.text,
                onValue = { v -> actions.updateItem(item.copy(text = v)) },
                hint = stringResource(R.string.note_item),
                style = rowTitleStyle.copy(
                    textDirection = TextDirection.Content,
                    textDecoration = if (item.done) TextDecoration.LineThrough else null,
                ),
                modifier = Modifier
                    .weight(1f)
                    .padding(vertical = 8.dp),
            )
        }
        IconButton(onClick = { actions.deleteItem(item) }) {
            Icon(
                painterResource(OzerIcons.Close),
                contentDescription = stringResource(R.string.note_item_delete, item.text),
                tint = content.copy(alpha = 0.65f),
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

/** The row that adds: the next one is typed right after it. */
@Composable
private fun NewItemRow(container: Color, focus: FocusRequester, onAdd: (String) -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    fun add() {
        if (text.isBlank()) return
        onAdd(text)
        text = ""
    }
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(OzerTheme.shapes.segmentInner))
            .background(container)
            .heightIn(min = 48.dp)
            .padding(horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
            Icon(painterResource(OzerIcons.Add), contentDescription = null, modifier = Modifier.size(22.dp))
        }
        PlainField(
            value = text,
            onValue = { text = it },
            hint = stringResource(R.string.note_item_new),
            style = rowTitleStyle.copy(textDirection = TextDirection.Content),
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
            keyboardActions = KeyboardActions(onNext = { add() }),
            modifier = Modifier
                .weight(1f)
                .focusRequester(focus)
                .padding(vertical = 8.dp),
        )
        if (text.isNotBlank()) {
            ActionIcon(OzerIcons.Check, stringResource(R.string.list_add), ::add)
        }
    }
}

/** The reminder and the labels of the note, each opened by a tap and removed by its "×". */
@Composable
private fun NoteChips(
    draft: NoteDraft,
    actions: NoteEditorActions,
    now: LocalDateTime,
    zone: ZoneId,
    paper: Color,
    onSheet: (NoteSheet) -> Unit,
) {
    val reminder = draft.reminder
    if (reminder == null && draft.labels.isEmpty()) return
    val container = LocalContentColor.current.copy(alpha = 0.09f).compositeOver(paper)
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.padding(vertical = 12.dp),
    ) {
        if (reminder != null) {
            NoteChip(
                icon = OzerIcons.Alarm,
                text = HebrewDates.relative(reminder.at(zone), now, stringResource(R.string.time_tomorrow)),
                container = container,
                onClick = { onSheet(NoteSheet.REMINDER) },
                removeLabel = stringResource(R.string.note_reminder_remove),
                onRemove = actions::removeReminder,
            )
        }
        draft.labels.forEach { label ->
            NoteChip(
                icon = OzerIcons.Label,
                text = label,
                container = container,
                onClick = { onSheet(NoteSheet.LABEL) },
                removeLabel = stringResource(R.string.note_label_remove, label),
                onRemove = { actions.removeLabel(label) },
            )
        }
    }
}

private fun Reminder.at(zone: ZoneId): LocalDateTime = LocalDateTime.ofInstant(Instant.ofEpochMilli(triggerAt), zone)

@Composable
private fun NoteChip(
    @DrawableRes icon: Int,
    text: String,
    container: Color,
    onClick: () -> Unit,
    removeLabel: String,
    onRemove: () -> Unit,
) {
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(container)
            .heightIn(min = 44.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier
                .weight(1f, fill = false)
                .clickable(onClick = onClick, role = Role.Button)
                .heightIn(min = 44.dp)
                .padding(start = 14.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(19.dp))
            Text(text, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        IconButton(onClick = onRemove, modifier = Modifier.size(44.dp)) {
            Icon(painterResource(OzerIcons.Close), contentDescription = removeLabel, modifier = Modifier.size(19.dp))
        }
    }
}

/** The one bar of tools, over the end of the note. */
@Composable
private fun Tools(
    draft: NoteDraft,
    palette: Boolean,
    listening: Boolean,
    canDictate: Boolean,
    onChecklist: () -> Unit,
    onPalette: () -> Unit,
    onLabel: () -> Unit,
    onDictate: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = CircleShape,
        color = colors.surfaceBright,
        contentColor = colors.onSurface,
        shadowElevation = 3.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Tool(
                icon = OzerIcons.Checklist,
                label = stringResource(
                    if (draft.checklist) R.string.note_checklist_off else R.string.note_checklist_on,
                ),
                on = draft.checklist,
                onClick = onChecklist,
            )
            Tool(OzerIcons.Palette, stringResource(R.string.note_color_tool), palette, onPalette)
            Tool(OzerIcons.Label, stringResource(R.string.note_label_add), null, onLabel)
            if (canDictate) {
                Tool(
                    icon = if (listening) OzerIcons.Stop else OzerIcons.Mic,
                    label = stringResource(if (listening) R.string.note_dictate_stop else R.string.note_dictate),
                    on = listening,
                    onClick = onDictate,
                )
            }
        }
    }
}

/** A tool of the bar; [on] fills it, and null is a tool that only opens something. */
@Composable
private fun Tool(@DrawableRes icon: Int, label: String, on: Boolean?, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .size(width = 50.dp, height = 46.dp)
            .clip(CircleShape)
            .background(if (on == true) colors.primaryContainer else Color.Transparent)
            .clickable(onClick = onClick, role = Role.Button)
            .semantics {
                contentDescription = label
                if (on != null) toggleableState = ToggleableState(on)
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(icon),
            contentDescription = null,
            tint = if (on == true) colors.onPrimaryContainer else colors.onSurface,
        )
    }
}

/** The note colors, one tap each, over the tools; the last is the neutral one. */
@Composable
private fun ColorTray(selected: String?, onSelect: (String?) -> Unit) {
    val tints = OzerTheme.noteTints
    Surface(
        shape = RoundedCornerShape(26.dp),
        color = MaterialTheme.colorScheme.surfaceBright,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shadowElevation = 3.dp,
    ) {
        FlowRow(
            maxItemsInEachRow = COLORS_IN_ROW,
            modifier = Modifier.padding(8.dp),
        ) {
            tints.forEach { tint ->
                val isSelected = (selected ?: tints.last().id) == tint.id
                // "צבע: צהוב", not the color's id (TalkBack read "צבע: yellow").
                val label = stringResource(R.string.note_color, stringResource(noteColorName(tint.id)))
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .clickable { onSelect(if (tint == tints.last()) null else tint.id) }
                        .semantics {
                            this.selected = isSelected
                            contentDescription = label
                            role = Role.RadioButton
                        }
                        .padding(4.dp)
                        .background(tint.container, CircleShape)
                        .border(
                            width = if (isSelected) 2.5.dp else 1.dp,
                            color = if (isSelected) tint.content else tint.content.copy(alpha = 0.25f),
                            shape = CircleShape,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    if (isSelected) {
                        Icon(
                            painter = painterResource(OzerIcons.Check),
                            contentDescription = null,
                            tint = tint.content,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun NoteSheets(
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
        NoteSheet.NONE -> Unit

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

        NoteSheet.LABEL -> LabelDialog(
            suggestions = labelsInUse - draft.labels.toSet(),
            onAdd = {
                close()
                actions.addLabel(it)
            },
            onDismiss = close,
        )

        NoteSheet.DELETE -> AlertDialog(
            onDismissRequest = close,
            title = { Text(stringResource(R.string.note_delete_title)) },
            text = { Text(stringResource(R.string.note_delete_body)) },
            confirmButton = {
                TextButton(onClick = {
                    close()
                    actions.delete()
                }) { Text(stringResource(R.string.action_delete)) }
            },
            dismissButton = { TextButton(onClick = close) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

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
                    icon = OzerIcons.Alarm,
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

@Composable
private fun LabelDialog(suggestions: List<String>, onAdd: (String) -> Unit, onDismiss: () -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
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
private const val COLORS_IN_ROW = 6
private val MORNING = LocalTime.of(8, 0)
private val EVENING = LocalTime.of(19, 0)

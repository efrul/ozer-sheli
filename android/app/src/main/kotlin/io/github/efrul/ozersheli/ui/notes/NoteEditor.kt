package io.github.efrul.ozersheli.ui.notes

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.data.model.ListSummary
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.designsystem.theme.OzerColors
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.platform.HebrewDates
import io.github.efrul.ozersheli.ui.common.ActionIcon
import io.github.efrul.ozersheli.ui.common.MenuItem
import io.github.efrul.ozersheli.ui.common.OzerMenu
import io.github.efrul.ozersheli.ui.common.SelectionTopBar
import io.github.efrul.ozersheli.ui.common.TOOLS_ROOM
import io.github.efrul.ozersheli.ui.common.TOP_BAR_HEIGHT
import io.github.efrul.ozersheli.ui.common.Typing
import io.github.efrul.ozersheli.ui.common.rememberTyping
import io.github.efrul.ozersheli.ui.common.screenTools
import io.github.efrul.ozersheli.ui.common.typingArea
import io.github.efrul.ozersheli.ui.lists.ItemPanel
import io.github.efrul.ozersheli.ui.lists.MovePanel
import io.github.efrul.ozersheli.ui.reminders.ReminderDraft
import java.time.LocalDateTime
import java.time.ZoneId

/** What the note editor does; each goes to [NoteEditorViewModel]. */
interface NoteEditorActions {
    fun change(transform: (NoteDraft) -> NoteDraft)

    /** A change to several rows at once: the app says [said], with a "ביטול" that does [back]. */
    fun changeRows(said: String, back: (NoteDraft) -> NoteDraft, transform: (NoteDraft) -> NoteDraft) =
        change(transform)

    /** Moves the rows [ids] to the end of another list, with "ביטול" too. */
    fun move(ids: Set<Long>, to: ListSummary) = Unit

    /** Moves the rows [ids] to the list of this name, a new one when there is none. */
    fun moveToNew(ids: Set<Long>, name: String) = Unit

    /** Takes back the last change to what is written. While [writing], it goes on where the change was. */
    fun undo(writing: Boolean) = Unit

    fun redo(writing: Boolean) = Unit

    fun setLabel(label: String, on: Boolean) = Unit

    /** Calls a label by another name, or without one deletes it, in every note that has it. */
    fun changeLabel(from: String, to: String?) = Unit

    /** The reminder dialog's draft, as it was saved (with its priority and the rule of a yearly Hebrew repeat). */
    fun setReminder(draft: ReminderDraft) = Unit

    fun removeReminder() = Unit

    /** The microphone: dictation into the body, or as a row in checklist mode. */
    fun dictate() = Unit

    /** An icon on the phone's home screen that opens the note to dictate into it. */
    fun dictationIcon() = Unit

    fun share() = Unit

    fun copy() = Unit

    /** Puts the note away in the archive, or takes it back out. */
    fun archive(on: Boolean) = Unit

    /** Throws the note in the trash. */
    fun delete() = Unit

    /** Takes the note out of the trash. */
    fun takeOut() = Unit

    fun deleteForever() = Unit

    /** Writing has ended: it is kept now, without waiting. */
    fun save() = Unit

    fun back() = Unit
}

/**
 * The page of a note (docs/design/screens.md §4) and of a list (§6), which is a note with rows: the whole screen is the
 * note, in its color. A title and text, or the rows ([Checklist]); under them its reminder and labels. Its tools float in
 * one bar at the bottom ([NoteTools], [ListTools]), and what has no room there is in the menu. It saves by itself, and
 * the top bar says so. A note in the trash can only be read here, taken out, or deleted for good.
 *
 * While the keyboard is up the tools are away, since the little room that is left is for the text. One "back", or the
 * check that stands in place of the arrow, ends the writing and stays in the note ([Typing]). In the top bar "ביטול" and
 * "החזרה" stand in place of the pin and the reminder as long as it goes on.
 *
 * [labelsInUse] are all labels there are, and [otherLists] where the rows of this one can go. With [adding] the writing
 * starts in the row that adds, once the note is loaded. While it is dictated into, [heard] is what was heard so far, and [level] how
 * loud the voice is; it [goesOn] when something was already written in this dictation.
 */
@Composable
fun NoteEditorScreen(
    draft: NoteDraft,
    actions: NoteEditorActions,
    now: LocalDateTime,
    zone: ZoneId,
    modifier: Modifier = Modifier,
    labelsInUse: List<String> = emptyList(),
    otherLists: List<ListSummary> = emptyList(),
    adding: Boolean = false,
    heard: String? = null,
    level: () -> Float = { 0f },
    goesOn: Boolean = false,
    canDictate: Boolean = true,
) {
    val tint = OzerTheme.noteTint(draft.color)
    // A note without a color is written on the screen itself.
    val paper = if (draft.color == null) MaterialTheme.colorScheme.surface else tint.container
    val floating = if (draft.color == null) screenTools else remember(tint) { OzerColors.floatingOver(tint) }
    var sheet by rememberSaveable { mutableStateOf(NoteSheet.NONE) }
    var palette by rememberSaveable { mutableStateOf(false) }
    BackHandler(enabled = palette) { palette = false }
    val ui = rememberRows()
    val typing = rememberTyping(
        onEnd = {
            ui.writing = false
            actions.save()
        },
    )
    val keyboard = WindowInsets.isImeVisible
    val fields = remember { NoteFields() }
    val scroll = rememberScrollState()
    val latest by rememberUpdatedState(draft)
    val resources = LocalResources.current
    val changes = remember(actions, resources) { RowChanges({ latest }, actions, resources) }
    val chosen = draft.items.filter { it.id in ui.selection }
    var added by rememberSaveable { mutableStateOf(!adding) }
    LaunchedEffect(added, draft.loaded) {
        if (added || !draft.loaded) return@LaunchedEffect
        added = true
        ui.adding = draft.checklist && !draft.trashed
    }
    CompositionLocalProvider(LocalContentColor provides tint.content) {
        Box(
            modifier
                .fillMaxSize()
                .background(paper)
                // Without the keyboard: the tools stay where they are, under it, and are never seen over what was tapped.
                .windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout)),
        ) {
            Column(Modifier.fillMaxSize().imePadding().typingArea(typing)) {
                if (ui.selection.on) {
                    SelectionTopBar(ui.selection, chosen.size) {
                        ActionIcon(
                            icon = OzerIcons.SelectAll,
                            description = stringResource(R.string.selection_all),
                            onClick = { ui.selection.toggleAll(draft.items.map { it.id }) },
                        )
                    }
                } else {
                    EditorTopBar(
                        draft = draft,
                        actions = actions,
                        typing = typing,
                        ui = ui,
                        fields = fields,
                        changes = changes,
                        onPalette = { palette = true },
                        onSheet = { sheet = it },
                    )
                }
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(scroll)
                        // The last line can be scrolled above the tools.
                        .padding(start = 16.dp, end = 16.dp, bottom = if (keyboard) 12.dp else TOOLS_ROOM),
                ) {
                    NoteText(draft, actions, ui, fields, heard, level, goesOn) {
                        Checklist(draft, actions, changes, ui, paper, fields, scroll, heard, level, canDictate)
                    }
                    NoteChips(draft, actions, now, zone, paper, onSheet = { sheet = it })
                }
            }
            AnimatedVisibility(
                visible = !keyboard,
                modifier = Modifier.align(Alignment.BottomCenter),
                enter = fadeIn(),
                exit = ExitTransition.None,
            ) {
                Column(
                    Modifier.padding(horizontal = 12.dp, vertical = 14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    when {
                        draft.trashed ->
                            TrashedNoteTools(floating, actions::takeOut, onDelete = {
                                sheet = NoteSheet.DELETE_FOREVER
                            })

                        ui.selection.on -> ChosenRowTools(
                            chosen = chosen,
                            colors = floating,
                            onCheck = { done -> changes.check(chosen, done).also { ui.selection.end() } },
                            onEdit = { ui.editing = chosen.single().id },
                            onMove = { sheet = NoteSheet.MOVE },
                            onRemove = { changes.remove(chosen).also { ui.selection.end() } },
                        )

                        else -> {
                            if (palette) {
                                ColorTray(
                                    selected = listOf(draft.color),
                                    colors = floating,
                                    onSelect = { id -> actions.change { it.copy(color = id) } },
                                )
                            }
                            val dictate = actions::dictate.takeIf { canDictate }
                            val paint = { palette = !palette }
                            val label = { sheet = NoteSheet.LABELS }
                            if (draft.checklist) {
                                val write = { ui.write(draft, actions, fields) }
                                ListTools(draft, ui, floating, palette, heard != null, write, paint, label, dictate)
                            } else {
                                val rows = { actions.change { it.asChecklist(true) } }
                                NoteTools(floating, palette, heard != null, rows, paint, label, dictate)
                            }
                        }
                    }
                }
            }
        }
    }
    draft.items.firstOrNull { it.id == ui.editing }?.let { row ->
        ItemPanel(
            item = row,
            onSave = { changed ->
                ui.editing = null
                ui.selection.end()
                actions.change { it.setRow(changed) }
            },
            onDismiss = { ui.editing = null },
        )
    }
    if (sheet == NoteSheet.MOVE) {
        val ids = chosen.mapTo(HashSet()) { it.id }
        fun moved(move: () -> Unit) {
            sheet = NoteSheet.NONE
            move()
            ui.selection.end()
        }
        MovePanel(
            lists = otherLists,
            onList = { list -> moved { actions.move(ids, list) } },
            onNew = { name -> moved { actions.moveToNew(ids, name) } },
            onDismiss = { sheet = NoteSheet.NONE },
        )
    }
    NoteSheets(sheet, draft, actions, now, zone, labelsInUse, onSheet = { sheet = it })
}

@Composable
private fun EditorTopBar(
    draft: NoteDraft,
    actions: NoteEditorActions,
    typing: Typing,
    ui: RowsState,
    fields: NoteFields,
    changes: RowChanges,
    onPalette: () -> Unit,
    onSheet: (NoteSheet) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = TOP_BAR_HEIGHT)
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (typing.on) {
            ActionIcon(OzerIcons.Check, stringResource(R.string.note_done), typing::end)
        } else {
            ActionIcon(OzerIcons.Back, stringResource(R.string.nav_back), actions::back)
        }
        Text(
            text = stringResource(
                when {
                    draft.trashed -> R.string.note_trashed
                    draft.isEmpty -> if (draft.checklist) R.string.lists_new else R.string.note_new_title
                    draft.archived -> R.string.note_archived
                    draft.saved -> R.string.note_saved
                    else -> R.string.note_saving
                },
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = LocalContentColor.current.copy(alpha = 0.75f),
            maxLines = 1,
            modifier = Modifier.weight(1f),
        )
        when {
            draft.trashed -> Unit

            typing.on -> {
                // The writing goes to where the change was before a row that it was in goes away, or the keyboard would
                // close.
                fun go(to: Written?, step: (Boolean) -> Unit) {
                    val there = to?.changeFrom(draft.written)?.field?.takeIf { it !is NoteField.Row || ui.writing }
                    there?.let(fields::goTo)
                    step(there != null)
                }
                ActionIcon(
                    icon = OzerIcons.Undo,
                    description = stringResource(R.string.note_undo),
                    onClick = { go(draft.before, actions::undo) },
                    enabled = draft.before != null,
                )
                ActionIcon(
                    icon = OzerIcons.Redo,
                    description = stringResource(R.string.note_redo),
                    onClick = { go(draft.after, actions::redo) },
                    enabled = draft.after != null,
                )
            }

            else -> {
                ActionIcon(
                    icon = if (draft.pinned) OzerIcons.PinFilled else OzerIcons.Pin,
                    description = stringResource(if (draft.pinned) R.string.note_unpin else R.string.note_pin),
                    onClick = { actions.change { it.copy(pinned = !it.pinned) } },
                )
                ActionIcon(
                    icon = OzerIcons.ReminderAdd,
                    description = stringResource(R.string.note_reminder_add),
                    onClick = { onSheet(NoteSheet.REMINDER) },
                )
            }
        }
        if (!draft.trashed) {
            val rename = { fields.goTo(NoteField.Title) }
            EditorMenu(draft, actions, typing, changes, rename, onPalette, onLabels = { onSheet(NoteSheet.LABELS) })
        }
    }
}

/**
 * What is done to the whole note. "ביטול" is here when it is not in the bar, and of a list also what has no room in the
 * bar of its tools.
 */
@Composable
private fun EditorMenu(
    draft: NoteDraft,
    actions: NoteEditorActions,
    typing: Typing,
    changes: RowChanges,
    onRename: () -> Unit,
    onPalette: () -> Unit,
    onLabels: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    Box {
        ActionIcon(OzerIcons.More, stringResource(R.string.list_more), { menu = true })
        OzerMenu(open = menu, onDismiss = { menu = false }) {
            @Composable
            fun item(label: Int, @DrawableRes icon: Int, does: () -> Unit) = MenuItem(stringResource(label), icon) {
                menu = false
                does()
            }
            if (draft.before != null && !typing.on) {
                item(R.string.note_undo, OzerIcons.Undo) { actions.undo(writing = false) }
            }
            if (draft.done.isNotEmpty()) {
                item(R.string.list_tool_uncheck, OzerIcons.ClearDone) { changes.check(draft.done, false) }
            }
            if (draft.checklist) {
                item(R.string.list_rename, OzerIcons.Edit, onRename)
                item(R.string.note_color_tool, OzerIcons.Palette, onPalette)
                item(R.string.note_labels, OzerIcons.Label, onLabels)
                item(R.string.note_checklist_off, OzerIcons.Text) { actions.change { it.asChecklist(false) } }
            }
            if (!draft.isEmpty) {
                if (draft.id != 0L) item(R.string.dictation_icon, OzerIcons.Dictate, actions::dictationIcon)
                item(R.string.note_share, OzerIcons.Share, actions::share)
                item(R.string.note_copy, OzerIcons.Copy, actions::copy)
                if (draft.archived) {
                    item(R.string.notes_unarchive, OzerIcons.Unarchive) { actions.archive(false) }
                } else {
                    item(R.string.notes_archive, OzerIcons.Archive) { actions.archive(true) }
                }
            }
            item(R.string.note_delete, OzerIcons.Delete, actions::delete)
        }
    }
}

/** The reminder and the labels of the note, each opened by a tap and removed by its "×"; in the trash only shown. */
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
                icon = OzerIcons.Reminder,
                text = HebrewDates.relative(reminder.at(zone), now, stringResource(R.string.time_tomorrow)),
                container = container,
                removeLabel = stringResource(R.string.note_reminder_remove),
                enabled = !draft.trashed,
                onClick = { onSheet(NoteSheet.REMINDER) },
                onRemove = actions::removeReminder,
            )
        }
        draft.labels.forEach { label ->
            NoteChip(
                icon = OzerIcons.Label,
                text = label,
                container = container,
                removeLabel = stringResource(R.string.note_label_remove, label),
                enabled = !draft.trashed,
                onClick = { onSheet(NoteSheet.LABELS) },
                onRemove = { actions.setLabel(label, false) },
            )
        }
    }
}

@Composable
private fun NoteChip(
    @DrawableRes icon: Int,
    text: String,
    container: Color,
    removeLabel: String,
    enabled: Boolean,
    onClick: () -> Unit,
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
                .clickable(enabled = enabled, onClick = onClick, role = Role.Button)
                .heightIn(min = 44.dp)
                .padding(start = 14.dp, end = if (enabled) 4.dp else 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(19.dp))
            Text(text, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (enabled) {
            IconButton(onClick = onRemove, modifier = Modifier.size(44.dp)) {
                Icon(
                    painterResource(OzerIcons.Close),
                    contentDescription = removeLabel,
                    modifier = Modifier.size(19.dp),
                )
            }
        }
    }
}

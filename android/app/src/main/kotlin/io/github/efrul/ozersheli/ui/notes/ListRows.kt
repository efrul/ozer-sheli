package io.github.efrul.ozersheli.ui.notes

import android.content.res.Resources
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.data.model.NoteItem
import io.github.efrul.ozersheli.designsystem.component.GroupGap
import io.github.efrul.ozersheli.designsystem.component.rowShape
import io.github.efrul.ozersheli.designsystem.component.rowTitleStyle
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.ui.common.AddRow
import io.github.efrul.ozersheli.ui.common.BackspaceAtStart
import io.github.efrul.ozersheli.ui.common.DoneHeader
import io.github.efrul.ozersheli.ui.common.DragHandle
import io.github.efrul.ozersheli.ui.common.EmptyState
import io.github.efrul.ozersheli.ui.common.MicButton
import io.github.efrul.ozersheli.ui.common.PlainField
import io.github.efrul.ozersheli.ui.common.Reorder
import io.github.efrul.ozersheli.ui.common.Selection
import io.github.efrul.ozersheli.ui.common.TOOLS_ROOM
import io.github.efrul.ozersheli.ui.common.inSightWhile
import io.github.efrul.ozersheli.ui.common.lifted
import io.github.efrul.ozersheli.ui.common.rememberReorder
import io.github.efrul.ozersheli.ui.common.rememberSelection
import io.github.efrul.ozersheli.ui.common.reorderActions
import io.github.efrul.ozersheli.ui.common.reorderHost
import io.github.efrul.ozersheli.ui.common.reorderItem
import io.github.efrul.ozersheli.ui.common.reorderMoves
import io.github.efrul.ozersheli.ui.lists.ItemRow
import io.github.efrul.ozersheli.ui.lists.Quantity
import io.github.efrul.ozersheli.ui.lists.RowColors
import io.github.efrul.ozersheli.ui.lists.SwipeToRemove
import io.github.efrul.ozersheli.ui.lists.checkColors

/** What of an open list is not in the note: what is being chosen in it, and what a tap on a row does now. */
@Stable
internal class RowsState(val selection: Selection, counting: MutableState<Boolean>) {
    /** Its quantities are being set, with "−" and "+" in every row. */
    var counting by counting

    /** Its rows are written in, as lines of a text. */
    var writing by mutableStateOf(false)

    /** The row that adds was asked for by its button. */
    var adding by mutableStateOf(false)

    /** The row whose name and quantity are open in a panel. */
    var editing by mutableStateOf<Long?>(null)

    /** A row is only checked, swiped away and dragged. */
    val still: Boolean get() = !counting && !writing && !selection.on

    /** Starts writing in the rows: at the end of the first one, or in the row that adds. */
    fun write(draft: NoteDraft, actions: NoteEditorActions, fields: NoteFields) {
        val row = draft.open.firstOrNull() ?: return fields.goTo(NoteField.Add)
        counting = false
        writing = true
        actions.change { it.writeAfter(row.id) }
    }
}

/** The [RowsState] of a note; "back" ends what is being done in it. */
@Composable
internal fun rememberRows(): RowsState {
    val selection = rememberSelection()
    val counting = rememberSaveable { mutableStateOf(false) }
    val rows = remember(selection, counting) { RowsState(selection, counting) }
    BackHandler(enabled = rows.counting && !selection.on) { rows.counting = false }
    return rows
}

/** What is done to rows of the list at once, each with "ביטול". */
@Stable
internal class RowChanges(
    private val draft: () -> NoteDraft,
    private val actions: NoteEditorActions,
    private val resources: Resources,
) {
    /** One row, by a tap: another tap undoes it. */
    fun toggle(row: NoteItem) = actions.change { it.check(setOf(row.id), !row.done) }

    fun check(rows: List<NoteItem>, done: Boolean) {
        val said = if (done) {
            said(rows, R.string.list_item_checked, R.plurals.list_checked)
        } else {
            said(rows, R.string.list_item_unchecked, R.plurals.list_unchecked)
        }
        actions.changeRows(said, { it.checksOf(rows) }) { it.check(rows.ids(), done) }
    }

    fun remove(rows: List<NoteItem>) {
        val all = draft().items
        val said = said(rows, R.string.list_item_removed, R.plurals.list_items_removed)
        actions.changeRows(said, { it.putBack(rows, all) }) { it.removeRows(rows.ids()) }
    }

    private fun List<NoteItem>.ids() = mapTo(HashSet()) { it.id }

    /** One row is called by its name, several are counted. */
    private fun said(rows: List<NoteItem>, one: Int, several: Int): String = when (val row = rows.singleOrNull()) {
        null -> resources.getQuantityString(several, rows.size, rows.size)
        else -> resources.getString(one, row.text)
    }
}

/**
 * The rows of a list: those that are open, the row that adds to them, and under a heading of their own those that are
 * checked. A tap checks a row, and it goes to the others that are; the screen stays where it is, since all of the rows
 * are in one column that scrolls with the note, and nothing scrolls it but the finger and the writing. Taking the check
 * away puts the row back in its place.
 *
 * Rows are swiped away and dragged by their handles. What else a tap does goes by [ui]: it chooses rows, sets
 * quantities, or writes in the rows, where "Enter" starts the next one and "delete" at the start of one joins it to the
 * row before.
 */
@Composable
internal fun Checklist(
    draft: NoteDraft,
    actions: NoteEditorActions,
    changes: RowChanges,
    ui: RowsState,
    paper: Color,
    fields: NoteFields,
    scroll: ScrollState,
    heard: String?,
    level: () -> Float,
    canDictate: Boolean,
) {
    val colors = RowColors.on(paper, LocalContentColor.current)
    val writable = !draft.trashed
    val open = draft.open
    val done = draft.done
    val rows = open.associateBy { it.id }
    val saved = open.map { it.id }
    val reorder = rememberReorder(saved)
    val order = reorder.arrange(saved)
    val onDrop = { ids: List<Long> -> actions.change { it.reorder(ids) } }
    val adds = writable && !ui.selection.on
    LaunchedEffect(ui.adding) {
        if (!ui.adding) return@LaunchedEffect
        fields.goTo(NoteField.Add)
        ui.adding = false
    }
    Column(
        Modifier
            .padding(top = 10.dp)
            .reorderHost(reorder, scroll),
        verticalArrangement = Arrangement.spacedBy(GroupGap),
    ) {
        order.forEachIndexed { index, id ->
            key(id) {
                val dragged = reorder.held == id
                val shape = if (dragged) OzerTheme.shapes.card else rowShape(index, order.size + if (adds) 1 else 0)
                ListRow(
                    item = rows.getValue(id),
                    before = order.getOrNull(index - 1),
                    after = order.getOrNull(index + 1),
                    shape = shape,
                    colors = colors,
                    actions = actions,
                    changes = changes,
                    ui = ui,
                    fields = fields,
                    cursor = draft.cursorIn(NoteField.Row(id)),
                    enabled = writable,
                    modifier = Modifier
                        .reorderItem(reorder, id)
                        .lifted(dragged, shape),
                    drag = RowDrag(reorder, saved, onDrop).takeIf { writable && order.size > 1 },
                )
            }
        }
        if (adds) {
            AddRow(
                container = colors.container,
                focus = fields.of(NoteField.Add),
                onAdd = { text -> actions.change { it.addTyped(text) } },
                shape = rowShape(order.size, order.size + 1),
                heard = heard,
                level = level,
                after = order.size,
                modifier = Modifier
                    .inSightWhile(heard, TOOLS_ROOM)
                    .heightIn(min = OzerTheme.spacing.listItemMinHeight),
                onBackspace = {
                    val last = order.lastOrNull().takeIf { ui.writing }
                    last?.let { row -> actions.change { it.writeAfter(row) } } != null
                },
                end = if (canDictate) {
                    (
                        {
                            MicButton(heard != null, actions::dictate, tint = LocalContentColor.current)
                        }
                        )
                } else {
                    null
                },
            )
        }
    }
    if (draft.items.isEmpty() && writable) {
        EmptyState(
            icon = OzerIcons.PlaylistAdd,
            title = stringResource(R.string.list_empty_title),
            body = stringResource(R.string.list_empty_body),
        )
    }
    if (done.isEmpty()) return
    DoneHeader(
        count = done.size,
        onUncheck = { changes.check(done, false) },
        onClear = { changes.remove(done) },
        actions = writable && !ui.selection.on,
        modifier = Modifier.padding(top = 6.dp),
    )
    Column(verticalArrangement = Arrangement.spacedBy(GroupGap)) {
        done.forEachIndexed { index, item ->
            key(item.id) {
                ListRow(
                    item = item,
                    before = done.getOrNull(index - 1)?.id,
                    after = done.getOrNull(index + 1)?.id,
                    shape = rowShape(index, done.size),
                    colors = colors,
                    actions = actions,
                    changes = changes,
                    ui = ui,
                    fields = fields,
                    cursor = draft.cursorIn(NoteField.Row(item.id)),
                    enabled = writable,
                )
            }
        }
    }
}

/** How a row is dragged among the others, whose saved order is [saved]. */
private class RowDrag(val reorder: Reorder<Long>, val saved: List<Long>, val onDrop: (List<Long>) -> Unit)

/** One row, which is written in or [ItemRow]; [before] and [after] are the rows around it. */
@Composable
private fun ListRow(
    item: NoteItem,
    before: Long?,
    after: Long?,
    shape: Shape,
    colors: RowColors,
    actions: NoteEditorActions,
    changes: RowChanges,
    ui: RowsState,
    fields: NoteFields,
    cursor: Int?,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    drag: RowDrag? = null,
) {
    val held = drag?.reorder?.held == item.id
    val tint = LocalContentColor.current.copy(alpha = 0.6f)
    val handle: (@Composable () -> Unit)? = drag?.takeIf { ui.still || ui.writing }?.let {
        { DragHandle(it.reorder, item.id, it.saved, it.onDrop, ROW_HANDLE_TAG, tint) }
    }
    if (ui.writing) {
        WritingRow(
            item = item,
            shape = shape,
            container = if (held) colors.held else colors.container,
            actions = actions,
            fields = fields,
            cursor = cursor,
            onBackspace = {
                if (before != null) {
                    fields.goTo(NoteField.Row(before))
                    actions.change { it.joinRow(item.id) }
                }
                before != null
            },
            onRemove = {
                val next = before ?: after
                fields.goTo(next?.let { NoteField.Row(it) } ?: NoteField.Add)
                actions.change { d -> d.removeRow(item.id).let { if (next == null) it else it.writeAfter(next) } }
            },
            modifier = modifier,
            fieldModifier = drag?.run { Modifier.reorderActions(reorder, item.id, saved, onDrop) } ?: Modifier,
            handle = handle,
        )
        return
    }
    val choosing = ui.selection.on
    val moves = drag?.takeIf { ui.still }?.run { reorderMoves(reorder, item.id, saved, onDrop) }.orEmpty()
    val edit = action(stringResource(R.string.list_item_edit)) { ui.editing = item.id }
    val remove = action(stringResource(R.string.list_item_remove, item.text)) { changes.remove(listOf(item)) }
    SwipeToRemove(
        shape = shape,
        onRemove = { changes.remove(listOf(item)) },
        enabled = enabled && ui.still && drag?.reorder?.held == null,
        modifier = modifier,
    ) {
        ItemRow(
            item = item,
            shape = shape,
            colors = colors,
            onClick = { if (choosing) ui.selection.toggle(item.id) else changes.toggle(item) },
            actions = if (choosing || !enabled) emptyList() else moves + edit + remove,
            enabled = enabled,
            chosen = (item.id in ui.selection).takeIf { choosing },
            onPick = { ui.selection.start(item.id) }.takeIf { enabled && !choosing },
            onEdit = { ui.editing = item.id }.takeIf { enabled && !choosing },
            onStep = { up: Boolean ->
                actions.change { it.step(item.id, up) }
            }.takeIf { ui.counting && !choosing && !item.done },
            dragging = held,
            handle = handle,
        )
    }
}

/** A TalkBack action that runs [run] and reports that it was handled. */
private fun action(label: String, run: () -> Unit) = CustomAccessibilityAction(label) {
    run()
    true
}

/** A row that is written in: its check, its words, and at its end "×" while the cursor is in it, or else [handle]. */
@Composable
private fun WritingRow(
    item: NoteItem,
    shape: Shape,
    container: Color,
    actions: NoteEditorActions,
    fields: NoteFields,
    cursor: Int?,
    onRemove: () -> Unit,
    onBackspace: () -> Boolean,
    modifier: Modifier = Modifier,
    fieldModifier: Modifier = Modifier,
    handle: (@Composable () -> Unit)? = null,
) {
    val content = LocalContentColor.current
    val name = item.text.ifBlank { stringResource(R.string.note_item) }
    var writing by remember { mutableStateOf(false) }
    var selection by remember { mutableStateOf(TextRange.Zero) }
    Row(
        modifier = modifier
            .background(container, shape)
            .heightIn(min = OzerTheme.spacing.listItemMinHeight)
            .padding(horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(
            checked = item.done,
            onCheckedChange = { done -> actions.change { it.setRow(item.copy(done = done)) } },
            colors = checkColors(content, container),
            modifier = Modifier.semantics { contentDescription = name },
        )
        CompositionLocalProvider(LocalContentColor provides content.copy(alpha = if (item.done) 0.65f else 1f)) {
            BackspaceAtStart(
                atStart = { selection.max == 0 || item.text.isEmpty() },
                onBackspace = onBackspace,
                modifier = Modifier.weight(1f),
            ) {
                PlainField(
                    value = item.text,
                    onValue = { v -> actions.change { it.setRow(item.copy(text = v)) } },
                    hint = stringResource(R.string.note_item),
                    style = rowTitleStyle.copy(
                        textDirection = TextDirection.Content,
                        textDecoration = if (item.done) TextDecoration.LineThrough else null,
                    ),
                    inSight = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    cursor = cursor,
                    onCursor = actions::cursorTaken,
                    onSelection = { selection = it },
                    modifier = fieldModifier
                        .onFocusChanged { writing = it.isFocused }
                        .focusRequester(fields.of(NoteField.Row(item.id)))
                        .padding(vertical = 8.dp),
                )
            }
        }
        item.quantity?.let { Quantity(it, last = false, onEdit = null) }
        Box(Modifier.size(48.dp), Alignment.Center) {
            if (writing) {
                IconButton(onClick = onRemove) {
                    Icon(
                        painterResource(OzerIcons.Close),
                        contentDescription = stringResource(R.string.note_item_delete, item.text),
                        tint = content.copy(alpha = 0.65f),
                        modifier = Modifier.size(20.dp),
                    )
                }
            } else {
                handle?.invoke()
            }
        }
    }
}

/** The drag handle of a row, for tests. */
internal const val ROW_HANDLE_TAG = "list-row-handle"

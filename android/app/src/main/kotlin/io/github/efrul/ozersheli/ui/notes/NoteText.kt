package io.github.efrul.ozersheli.ui.notes

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.data.model.NoteItem
import io.github.efrul.ozersheli.designsystem.component.GroupGap
import io.github.efrul.ozersheli.designsystem.component.rowShape
import io.github.efrul.ozersheli.designsystem.component.rowTitleStyle
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.ui.common.AddRow
import io.github.efrul.ozersheli.ui.common.BackspaceAtStart
import io.github.efrul.ozersheli.ui.common.DictatedText
import io.github.efrul.ozersheli.ui.common.DoneHeader
import io.github.efrul.ozersheli.ui.common.DragHandle
import io.github.efrul.ozersheli.ui.common.PlainField
import io.github.efrul.ozersheli.ui.common.TOOLS_ROOM
import io.github.efrul.ozersheli.ui.common.inSightWhile
import io.github.efrul.ozersheli.ui.common.lifted
import io.github.efrul.ozersheli.ui.common.rememberReorder
import io.github.efrul.ozersheli.ui.common.reorderActions
import io.github.efrul.ozersheli.ui.common.reorderHost
import io.github.efrul.ozersheli.ui.common.reorderItem

/** The fields of the note on the screen, for the writing to go from one to another. */
@Stable
internal class NoteFields {
    private val focus = HashMap<NoteField, FocusRequester>()

    fun of(field: NoteField): FocusRequester = focus.getOrPut(field, ::FocusRequester)

    /** Goes to [field] when it is on the screen: before the one that is written in goes, so that the keyboard stays. */
    fun goTo(field: NoteField) {
        focus[field]?.requestFocus()
    }
}

internal val noteBodyStyle: TextStyle
    @Composable get() = MaterialTheme.typography.bodyLarge.copy(
        lineHeight = 25.sp,
        textDirection = TextDirection.Content,
    )

/**
 * The title, and under it the text or the checklist. In the trash they can only be read. While it is dictated into,
 * [heard] is not null, and the words are written where they will stay, at the end of the text or in the row that adds.
 */
@Composable
internal fun NoteText(
    draft: NoteDraft,
    actions: NoteEditorActions,
    paper: Color,
    fields: NoteFields,
    scroll: ScrollState,
    heard: String?,
    level: () -> Float,
    goesOn: Boolean = false,
) {
    if (!draft.trashed || draft.title.isNotBlank()) {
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
            enabled = !draft.trashed,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
            keyboardActions = KeyboardActions(
                onNext = {
                    val row = draft.open.firstOrNull()
                    fields.goTo(
                        when {
                            !draft.checklist -> NoteField.Body
                            row != null -> NoteField.Row(row.id)
                            else -> NoteField.Add
                        },
                    )
                },
            ),
            cursor = draft.cursorIn(NoteField.Title),
            onCursor = actions::cursorTaken,
            modifier = Modifier
                .padding(horizontal = 6.dp, vertical = 4.dp)
                .focusRequester(fields.of(NoteField.Title)),
        )
    }
    val body = if (draft.checklist || draft.trashed) draft.body.isNotEmpty() else true
    if (heard != null && !draft.checklist) {
        DictatedText(
            written = draft.body,
            heard = heard,
            level = level,
            style = noteBodyStyle,
            minLines = TEXT_LINES,
            room = TOOLS_ROOM,
            goesOn = goesOn,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp),
        )
    } else if (body) {
        PlainField(
            value = draft.body,
            onValue = { v -> actions.change { it.copy(body = v) } },
            hint = stringResource(R.string.note_body_hint),
            style = noteBodyStyle,
            enabled = !draft.trashed,
            minLines = if (draft.checklist) 1 else TEXT_LINES,
            inSight = true,
            cursor = draft.cursorIn(NoteField.Body),
            onCursor = actions::cursorTaken,
            modifier = Modifier
                .padding(horizontal = 6.dp, vertical = 6.dp)
                .focusRequester(fields.of(NoteField.Body)),
        )
    }
    if (draft.checklist) Checklist(draft, actions, paper, fields, scroll, heard, level)
}

/** An empty note has room for these many lines, to be tapped anywhere in them. */
private const val TEXT_LINES = 5

private fun NoteDraft.cursorIn(field: NoteField): Int? = writeIn?.takeIf { it.field == field }?.at

private fun NoteEditorActions.cursorTaken() = change { it.copy(writeIn = null) }

/**
 * The rows of a checklist: the open ones, which are dragged by their handles, the row that adds, and the checked ones,
 * which fold away. "Enter" in a row starts the next one, and "delete" at its start joins it to the one before.
 */
@Composable
private fun Checklist(
    draft: NoteDraft,
    actions: NoteEditorActions,
    paper: Color,
    fields: NoteFields,
    scroll: ScrollState,
    heard: String?,
    level: () -> Float,
) {
    val content = LocalContentColor.current
    val container = content.copy(alpha = 0.07f).compositeOver(paper)
    val held = content.copy(alpha = 0.14f).compositeOver(paper)
    val open = draft.open.associateBy { it.id }
    val saved = open.keys.toList()
    val reorder = rememberReorder(saved)
    val order = reorder.arrange(saved)
    val onDrop = { ids: List<Long> -> actions.change { it.reorder(ids) } }
    val writable = !draft.trashed
    Column(
        Modifier
            .padding(top = 10.dp)
            .reorderHost(reorder, scroll),
        verticalArrangement = Arrangement.spacedBy(GroupGap),
    ) {
        order.forEachIndexed { index, id ->
            key(id) {
                val shape = rowShape(index, order.size + if (writable) 1 else 0)
                val dragged = reorder.held == id
                val before = order.getOrNull(index - 1)
                ItemRow(
                    item = open.getValue(id),
                    shape = shape,
                    container = if (dragged) held else container,
                    actions = actions,
                    fields = fields,
                    cursor = draft.cursorIn(NoteField.Row(id)),
                    enabled = writable,
                    onBackspace = {
                        if (before != null) {
                            fields.goTo(NoteField.Row(before))
                            actions.change { it.joinRow(id) }
                        }
                        before != null
                    },
                    onRemove = {
                        val next = before ?: order.getOrNull(1)
                        fields.goTo(next?.let { NoteField.Row(it) } ?: NoteField.Add)
                        actions.change { d -> d.removeRow(id).let { if (next == null) it else it.writeAfter(next) } }
                    },
                    modifier = Modifier
                        .reorderItem(reorder, id)
                        .lifted(dragged, shape),
                    fieldModifier = Modifier.reorderActions(reorder, id, saved, onDrop),
                ) {
                    if (writable && order.size > 1) {
                        DragHandle(reorder, id, saved, onDrop, NOTE_ROW_HANDLE_TAG, tint = content.copy(alpha = 0.6f))
                    }
                }
            }
        }
        if (writable) {
            AddRow(
                container = container,
                focus = fields.of(NoteField.Add),
                onAdd = { text -> actions.change { it.addRow(text) } },
                shape = rowShape(order.size, order.size + 1),
                heard = heard,
                level = level,
                after = order.size,
                modifier = Modifier.inSightWhile(heard, TOOLS_ROOM),
                onBackspace = {
                    order.lastOrNull()?.let { last -> actions.change { it.writeAfter(last) } } != null
                },
            )
        }
    }
    val done = draft.done
    if (done.isEmpty()) return
    var shown by rememberSaveable { mutableStateOf(true) }
    val cleared = pluralStringResource(R.plurals.note_done_removed, done.size, done.size)
    DoneHeader(
        count = done.size,
        expanded = shown,
        onToggle = { shown = !shown },
        onClear = { actions.changeRows(cleared, { it.putBack(draft.items) }) { it.removeDone() } }.takeIf { writable },
        color = content,
        quiet = content.copy(alpha = 0.75f),
    )
    if (!shown) return
    Column(verticalArrangement = Arrangement.spacedBy(GroupGap)) {
        done.forEachIndexed { index, item ->
            key(item.id) {
                ItemRow(
                    item = item,
                    shape = rowShape(index, done.size),
                    container = container,
                    actions = actions,
                    fields = fields,
                    cursor = draft.cursorIn(NoteField.Row(item.id)),
                    enabled = writable,
                    onRemove = { actions.change { it.removeRow(item.id) } },
                )
            }
        }
    }
}

/** A row: its check, its text, and at its end "×" while it is written in, or else [handle]. */
@Composable
private fun ItemRow(
    item: NoteItem,
    shape: Shape,
    container: Color,
    actions: NoteEditorActions,
    fields: NoteFields,
    cursor: Int?,
    enabled: Boolean,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
    fieldModifier: Modifier = Modifier,
    onBackspace: () -> Boolean = { false },
    handle: @Composable () -> Unit = {},
) {
    val content = LocalContentColor.current
    val field = NoteField.Row(item.id)
    var writing by remember { mutableStateOf(false) }
    var selection by remember { mutableStateOf(TextRange.Zero) }
    Row(
        modifier = modifier
            .background(container, shape)
            .padding(horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val name = item.text.ifBlank { stringResource(R.string.note_item) }
        Checkbox(
            checked = item.done,
            onCheckedChange = { done: Boolean ->
                actions.change { it.setRow(item.copy(done = done)) }
            }.takeIf { enabled },
            // In the note's own color, as everything that is written on it.
            colors = CheckboxDefaults.colors(
                checkedColor = content.copy(alpha = 0.8f),
                uncheckedColor = content.copy(alpha = 0.8f),
                checkmarkColor = container,
            ),
            modifier = Modifier
                .padding(if (enabled) 0.dp else 14.dp)
                .semantics { contentDescription = name },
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
                    enabled = enabled,
                    inSight = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    cursor = cursor,
                    onCursor = actions::cursorTaken,
                    onSelection = { selection = it },
                    modifier = fieldModifier
                        .onFocusChanged { writing = it.isFocused }
                        .focusRequester(fields.of(field))
                        .padding(vertical = 8.dp),
                )
            }
        }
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
                handle()
            }
        }
    }
}

internal const val NOTE_ROW_HANDLE_TAG = "note-row-handle"

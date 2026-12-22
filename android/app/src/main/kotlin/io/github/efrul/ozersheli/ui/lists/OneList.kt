@file:OptIn(ExperimentalLayoutApi::class)

package io.github.efrul.ozersheli.ui.lists

import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.data.model.ListItem
import io.github.efrul.ozersheli.data.model.TaskListWithItems
import io.github.efrul.ozersheli.designsystem.component.GroupGap
import io.github.efrul.ozersheli.designsystem.component.GroupRow
import io.github.efrul.ozersheli.designsystem.component.RowGroup
import io.github.efrul.ozersheli.designsystem.component.rowShape
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.ui.common.AddRow
import io.github.efrul.ozersheli.ui.common.DictationHost
import io.github.efrul.ozersheli.ui.common.EmptyState
import io.github.efrul.ozersheli.ui.common.MicButton
import io.github.efrul.ozersheli.ui.common.Selection
import io.github.efrul.ozersheli.ui.common.TOOLS_ROOM
import io.github.efrul.ozersheli.ui.common.rememberSelection

/** What of the open list is not in its data: what is being chosen, and whether its quantities are being set. */
@Stable
internal class OpenList(val selection: Selection, counting: MutableState<Boolean>) {
    var counting by counting

    /** The add row was asked for by its button. */
    var adding by mutableStateOf(false)

    /** The checked items are shown under their header. */
    var showDone by mutableStateOf(false)
}

/** The [OpenList] of the list [id]; another list starts without a choice, and with its quantities at rest. */
@Composable
internal fun rememberOpenList(id: Long?): OpenList {
    val selection = rememberSelection(id)
    val counting = rememberSaveable(id) { mutableStateOf(false) }
    return remember(selection, counting) { OpenList(selection, counting) }
}

/** What the rows of the open list do, besides what goes straight to [ListsActions]. */
internal class RowActions(val onRemove: (ListItem) -> Unit, val onEdit: (ListItem) -> Unit)

/**
 * One list: its open items, which are checked, swiped away and dragged by their handles, the row that adds to them, and
 * the checked ones. The tools float over its end ([ListTools]).
 */
@Composable
internal fun OneList(
    state: ListsUiState,
    list: TaskListWithItems,
    ui: OpenList,
    actions: ListsActions,
    rows: RowActions,
    onClear: () -> Unit,
    dictation: DictationHost?,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    val drag = remember(listState) { ItemDrag(listState) }
    val open = drag.arrange(state.open)
    val latestOpen by rememberUpdatedState(state.open)
    LaunchedEffect(state.open) { drag.settle(state.open) }
    // Both stay the same when an item changes, for the rows that did not.
    val listId = list.list.id
    val onReorder: (List<Long>) -> Unit = { ids -> actions.onReorder(listId, ids) }
    val move: (ListItem, Int) -> Unit = { item, by ->
        val ids = drag.arrange(latestOpen).map { it.id }.toMutableList()
        val from = ids.indexOf(item.id)
        val to = (from + by).coerceIn(0, ids.lastIndex)
        if (from >= 0 && to != from) {
            ids.add(to, ids.removeAt(from))
            drag.hold(ids)
            onReorder(ids)
        }
    }
    val choosing = ui.selection.on
    val still = !choosing && !ui.counting
    val allDone = open.isEmpty() && state.done.isNotEmpty()
    val addField = remember { FocusRequester() }
    AddRowInSight(state, ui, actions, dictation, listState, addField, at = open.size + if (allDone) 1 else 0)

    val moveUp = stringResource(R.string.list_item_move_up)
    val moveDown = stringResource(R.string.list_item_move_down)
    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 4.dp, bottom = if (WindowInsets.isImeVisible) 12.dp else TOOLS_ROOM),
    ) {
        if (allDone) {
            item(key = "all-done") {
                RowGroup(Modifier.animateItem()) {
                    GroupRow(title = stringResource(R.string.list_all_done), icon = OzerIcons.Check)
                }
            }
        }
        itemsIndexed(open, key = { _, item -> item.id }) { index, read ->
            // One changed item reads them all again. An item that is the same is kept, and its row does not run again.
            val item = remember(read) { read }
            val dragging = drag.draggingId == item.id
            // The add row is the last of the group.
            val shape = rowShape(index, open.size + if (choosing) 0 else 1)
            val first = index == 0
            val last = index == open.lastIndex
            val moves = remember(item, first, last, still, moveUp, moveDown, move) {
                listOfNotNull(
                    action(moveUp) { move(item, -1) }.takeIf { still && !first },
                    action(moveDown) { move(item, 1) }.takeIf { still && !last },
                )
            }
            SwipeToRemove(
                shape = shape,
                onRemove = { rows.onRemove(item) },
                enabled = still && drag.draggingId == null,
                modifier = if (dragging) {
                    Modifier
                        .zIndex(1f)
                        .graphicsLayer { translationY = drag.offset }
                } else {
                    Modifier.animateItem()
                },
            ) {
                ListRow(
                    item = item,
                    shape = shape,
                    ui = ui,
                    actions = actions,
                    rows = rows,
                    moves = moves,
                    onStep = { up: Boolean -> actions.onStep(item, up) }.takeIf { ui.counting && !choosing },
                    dragging = dragging,
                    handle = Modifier.pointerInput(item.id) {
                        detectDragGestures(
                            onDragStart = { drag.start(item.id, latestOpen) },
                            onDrag = { change, amount ->
                                change.consume()
                                drag.drag(amount.y)
                            },
                            onDragEnd = { drag.end(latestOpen)?.let(onReorder) },
                            onDragCancel = { drag.end(latestOpen)?.let(onReorder) },
                        )
                    }.takeIf { still },
                )
            }
        }
        if (!choosing) {
            item(key = ADD_ROW) {
                ListAddRow(
                    first = open.isEmpty(),
                    focus = addField,
                    onAdd = actions.onAdd,
                    dictation = dictation,
                    modifier = Modifier.animateItem(),
                )
            }
        }
        if (list.items.isEmpty()) {
            item(key = "empty") {
                EmptyState(
                    icon = OzerIcons.PlaylistAdd,
                    title = stringResource(R.string.list_empty_title),
                    body = stringResource(R.string.list_empty_body),
                )
            }
        }
        if (state.done.isNotEmpty()) {
            item(key = "done-header") {
                DoneHeader(
                    count = state.done.size,
                    expanded = ui.showDone,
                    onToggle = { ui.showDone = !ui.showDone },
                    onClear = onClear.takeIf { still },
                    modifier = Modifier.animateItem(),
                )
            }
            if (ui.showDone) {
                itemsIndexed(state.done, key = { _, item -> item.id }) { index, read ->
                    val item = remember(read) { read }
                    val shape = rowShape(index, state.done.size)
                    SwipeToRemove(
                        shape = shape,
                        onRemove = { rows.onRemove(item) },
                        enabled = still,
                        modifier = Modifier.animateItem(),
                    ) { ListRow(item, shape, ui, actions, rows) }
                }
            }
        }
    }
}

/** A row of the open list, and what is done to it now: it is checked, or chosen among others. */
@Composable
private fun ListRow(
    item: ListItem,
    shape: Shape,
    ui: OpenList,
    actions: ListsActions,
    rows: RowActions,
    moves: List<CustomAccessibilityAction> = emptyList(),
    onStep: ((up: Boolean) -> Unit)? = null,
    dragging: Boolean = false,
    handle: Modifier? = null,
) {
    val choosing = ui.selection.on
    val edit = action(stringResource(R.string.list_item_edit)) { rows.onEdit(item) }
    val remove = action(stringResource(R.string.list_item_remove, item.text)) { rows.onRemove(item) }
    ItemRow(
        item = item,
        shape = shape,
        onClick = { if (choosing) ui.selection.toggle(item.id) else actions.onToggle(item) },
        actions = if (choosing) emptyList() else moves + edit + remove,
        chosen = (item.id in ui.selection).takeIf { choosing },
        onPick = { ui.selection.start(item.id) }.takeIf { !choosing },
        onEdit = { rows.onEdit(item) }.takeIf { !choosing },
        onStep = onStep,
        handle = handle,
        dragging = dragging,
    )
}

/** The row that adds, after the open items; the microphone is at its end while nothing is typed. */
@Composable
private fun ListAddRow(
    first: Boolean,
    focus: FocusRequester,
    onAdd: (String) -> Unit,
    dictation: DictationHost?,
    modifier: Modifier = Modifier,
) {
    val said = dictation?.state?.takeIf { it.available }
    AddRow(
        container = MaterialTheme.colorScheme.surfaceContainer,
        focus = focus,
        onAdd = onAdd,
        shape = rowShape(if (first) 0 else 1, if (first) 1 else 2),
        heard = said?.takeIf { it.listening }?.heard,
        end = said?.let { { MicButton(it.listening, dictation.toggle) } },
        modifier = modifier
            .padding(horizontal = OzerTheme.spacing.screen, vertical = GroupGap / 2)
            .heightIn(min = OzerTheme.spacing.listItemMinHeight),
    )
}

/**
 * Keeps the add row, the item [at] of [list], where it can be seen: when it is asked for its keyboard opens too, and it
 * stays in sight while things are added to it, typed or said.
 */
@Composable
private fun AddRowInSight(
    state: ListsUiState,
    ui: OpenList,
    actions: ListsActions,
    dictation: DictationHost?,
    list: LazyListState,
    field: FocusRequester,
    at: Int,
) {
    val asked = ui.adding || (state.addTo != null && state.addTo == state.current?.list?.id)
    val index by rememberUpdatedState(at)
    LaunchedEffect(asked) {
        if (!asked) return@LaunchedEffect
        list.reveal(index)
        // The row is there only after the list has been laid out with it.
        withFrameNanos { }
        runCatching { field.requestFocus() }
        ui.adding = false
        actions.onAddShown()
    }
    val typing = WindowInsets.isImeVisible
    val listening = dictation?.state?.listening == true
    LaunchedEffect(at, typing, listening) { if (typing || listening) list.reveal(index) }
}

/** Scrolls no more than is needed for the item [at] to be in sight, clear of what floats over the end. */
private suspend fun LazyListState.reveal(at: Int) {
    val item = layoutInfo.visibleItemsInfo.firstOrNull { it.index == at }
    if (item == null) {
        animateScrollToItem(at, scrollOffset = -layoutInfo.viewportSize.height / 3)
        return
    }
    val over = item.offset + item.size - (layoutInfo.viewportEndOffset - layoutInfo.afterContentPadding)
    if (over > 0) animateScrollBy(over.toFloat())
}

/** A TalkBack action that runs [run] and reports that it was handled. */
private fun action(label: String, run: () -> Unit) = CustomAccessibilityAction(label) {
    run()
    true
}

/** "סומנו (3)", which shows and hides them, with a labelled button that clears them (the design review, D29). */
@Composable
private fun DoneHeader(
    count: Int,
    expanded: Boolean,
    onToggle: () -> Unit,
    onClear: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        TextButton(onClick = onToggle) {
            Text(
                text = stringResource(R.string.list_done_header, count),
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                modifier = Modifier.semantics { heading() },
            )
            Icon(
                painter = painterResource(if (expanded) OzerIcons.ExpandLess else OzerIcons.ExpandMore),
                contentDescription = stringResource(if (expanded) R.string.list_done_hide else R.string.list_done_show),
                modifier = Modifier
                    .padding(start = 6.dp)
                    .size(20.dp),
            )
        }
        if (expanded && onClear != null) {
            TextButton(onClick = onClear) {
                Text(stringResource(R.string.list_clear_done), color = colors.onSurfaceVariant)
            }
        }
    }
}

private const val ADD_ROW = "add"

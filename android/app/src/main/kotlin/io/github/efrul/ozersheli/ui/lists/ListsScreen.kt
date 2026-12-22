@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package io.github.efrul.ozersheli.ui.lists

import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.data.model.ListItem
import io.github.efrul.ozersheli.data.model.TaskListWithItems
import io.github.efrul.ozersheli.data.repo.ItemQuantity
import io.github.efrul.ozersheli.designsystem.component.FilterPill
import io.github.efrul.ozersheli.designsystem.component.GroupRow
import io.github.efrul.ozersheli.designsystem.component.PillRow
import io.github.efrul.ozersheli.designsystem.component.RowGroup
import io.github.efrul.ozersheli.designsystem.component.rowDetailStyle
import io.github.efrul.ozersheli.designsystem.component.rowShape
import io.github.efrul.ozersheli.designsystem.component.rowTitleStyle
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.ui.addressedString
import io.github.efrul.ozersheli.ui.common.ActionIcon
import io.github.efrul.ozersheli.ui.common.AddBar
import io.github.efrul.ozersheli.ui.common.AddBarEvent
import io.github.efrul.ozersheli.ui.common.AddBarUi
import io.github.efrul.ozersheli.ui.common.EmptyState
import io.github.efrul.ozersheli.ui.common.MenuItem
import io.github.efrul.ozersheli.ui.common.OzerMenu
import io.github.efrul.ozersheli.ui.common.OzerSnackbarHost
import io.github.efrul.ozersheli.ui.common.OzerTopBar
import kotlinx.coroutines.launch

/** What the lists screen does; each goes to [ListsViewModel]. */
class ListsActions(
    val onShowAsCards: (Boolean) -> Unit = {},
    val onSelect: (Long) -> Unit = {},
    val onOpenCard: (Long) -> Unit = {},
    val onBackToCards: () -> Unit = {},
    val onCreate: (String) -> Unit = {},
    val onToggle: (ListItem) -> Unit = {},
    val onRemove: (ListItem) -> Unit = {},
    val onRestore: (ListItem) -> Unit = {},
    val onReorder: (Long, List<Long>) -> Unit = { _, _ -> },
    val onClearDone: (Long) -> Unit = {},
    val onRename: (Long, String) -> Unit = { _, _ -> },
    val onPin: (Long, Boolean) -> Unit = { _, _ -> },
    val onDelete: (Long) -> Unit = {},
    val onBack: () -> Unit = {},
)

/**
 * The lists (docs/design/screens.md §6), in one of two views. A button in the top bar switches between them, and the
 * choice stays: one list at a time, with a pill for each list above it; or a card for each list, whose items are checked
 * in the card. The pill at the bottom adds to the list that is open, or to the card that stands out.
 */
@Composable
fun ListsScreen(
    state: ListsUiState,
    actions: ListsActions,
    add: AddBarUi,
    onAddEvent: (AddBarEvent) -> Unit,
    modifier: Modifier = Modifier,
    level: () -> Float = { 0f },
    startCreating: Boolean = false,
) {
    var creating by rememberSaveable { mutableStateOf(startCreating) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val resources = LocalResources.current
    val undo = stringResource(R.string.action_undo)
    fun undoable(message: String, onUndo: () -> Unit) {
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            val result = snackbar.showSnackbar(message, actionLabel = undo, duration = SnackbarDuration.Short)
            if (result == SnackbarResult.ActionPerformed) onUndo()
        }
    }

    // A swiped item is removed at once, with "ביטול" in a snackbar to put it back (the design review, D9).
    val remove: (ListItem) -> Unit = { item ->
        actions.onRemove(item)
        undoable(resources.getString(R.string.list_item_removed, item.text)) { actions.onRestore(item) }
    }
    // An item checked in a card leaves it, so it can be put back too.
    val checkInCard: (ListItem) -> Unit = { item ->
        actions.onToggle(item)
        undoable(resources.getString(R.string.list_item_checked, item.text)) {
            actions.onToggle(item.copy(done = true))
        }
    }
    val error = add.error?.let { addressedString(it) }
    LaunchedEffect(error) {
        if (error != null) {
            snackbar.showSnackbar(error)
            onAddEvent(AddBarEvent.ErrorShown)
        }
    }
    BackHandler(enabled = state.fromCard, onBack = actions.onBackToCards)
    val current = state.current
    Scaffold(
        modifier = modifier,
        topBar = {
            OzerTopBar(
                title = stringResource(R.string.lists_title),
                onBack = if (state.fromCard) actions.onBackToCards else actions.onBack,
                actions = {
                    if (state.lists.isNotEmpty()) {
                        ActionIcon(
                            icon = if (state.asCards) OzerIcons.Agenda else OzerIcons.Grid,
                            description = stringResource(
                                if (state.asCards) R.string.lists_as_list else R.string.lists_as_cards,
                            ),
                            onClick = { actions.onShowAsCards(!state.asCards) },
                        )
                    }
                    if (current != null && !state.asCards) ListMenu(current, actions)
                },
            )
        },
        bottomBar = {
            if (current != null) {
                AddBar(
                    add = add,
                    placeholder = stringResource(R.string.list_card_add, current.list.name),
                    plusLabel = stringResource(R.string.list_add),
                    onEvent = onAddEvent,
                    level = level,
                )
            }
        },
        snackbarHost = { OzerSnackbarHost(snackbar) },
    ) { padding ->
        val content = Modifier
            .fillMaxSize()
            .padding(padding)
        when {
            state.loading -> Unit

            current == null -> EmptyState(
                icon = OzerIcons.Checklist,
                title = stringResource(R.string.lists_empty_title),
                body = stringResource(R.string.lists_empty_body),
                modifier = content,
                actionLabel = stringResource(R.string.lists_new),
                onAction = { creating = true },
            )

            state.asCards -> ListCards(
                state = state,
                onOpen = actions.onOpenCard,
                onToggle = checkInCard,
                onNew = { creating = true },
                modifier = content,
            )

            else -> Column(content) {
                ListPills(state, onSelect = actions.onSelect, onNew = { creating = true })
                // The place in the list and the drag are of this list.
                key(current.list.id) {
                    OneList(state, current, actions, onRemove = remove)
                }
            }
        }
    }
    if (creating) {
        NameDialog(
            title = stringResource(R.string.lists_new),
            initial = "",
            onDone = { name ->
                creating = false
                actions.onCreate(name)
            },
            onDismiss = { creating = false },
        )
    }
}

/** A pill for each list, with the number of its open items, and one that makes a new list. */
@Composable
private fun ListPills(state: ListsUiState, onSelect: (Long) -> Unit, onNew: () -> Unit) {
    val row = rememberLazyListState()
    val index = state.lists.indexOfFirst { it.list.id == state.current?.list?.id }
    LaunchedEffect(index) { if (index > 0) row.animateScrollToItem(index) }
    PillRow(state = row, modifier = Modifier.padding(bottom = 6.dp)) {
        items(state.lists, key = { it.list.id }) { list ->
            FilterPill(
                label = list.list.name,
                selected = list.list.id == state.current?.list?.id,
                onClick = { onSelect(list.list.id) },
                count = list.items.count { !it.done },
            )
        }
        item(key = "new") {
            FilterPill(
                label = stringResource(R.string.lists_new),
                selected = false,
                onClick = onNew,
                icon = OzerIcons.Add,
            )
        }
    }
}

/** One list: its open items, which are checked, swiped away and dragged by their handles, and the checked ones. */
@Composable
private fun OneList(
    state: ListsUiState,
    list: TaskListWithItems,
    actions: ListsActions,
    onRemove: (ListItem) -> Unit,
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
    var showDone by rememberSaveable { mutableStateOf(false) }
    if (list.items.isEmpty()) {
        EmptyState(
            icon = OzerIcons.PlaylistAdd,
            title = stringResource(R.string.list_empty_title),
            body = stringResource(R.string.list_empty_body),
        )
        return
    }
    val moveUp = stringResource(R.string.list_item_move_up)
    val moveDown = stringResource(R.string.list_item_move_down)
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 4.dp, bottom = 12.dp),
    ) {
        if (open.isEmpty()) {
            item(key = "all-done") {
                RowGroup { GroupRow(title = stringResource(R.string.list_all_done), icon = OzerIcons.Check) }
            }
        }
        itemsIndexed(open, key = { _, item -> item.id }) { index, read ->
            // One changed item reads them all again. An item that is the same is kept, and its row does not run again.
            val item = remember(read) { read }
            val dragging = drag.draggingId == item.id
            val shape = rowShape(index, open.size)
            val removeLabel = stringResource(R.string.list_item_remove, item.text)
            val first = index == 0
            val last = index == open.lastIndex
            val itemActions = remember(item, first, last, moveUp, moveDown, removeLabel, move, onRemove) {
                listOfNotNull(
                    action(moveUp) { move(item, -1) }.takeIf { !first },
                    action(moveDown) { move(item, 1) }.takeIf { !last },
                    action(removeLabel) { onRemove(item) },
                )
            }
            SwipeToRemove(
                shape = shape,
                onRemove = { onRemove(item) },
                enabled = drag.draggingId == null,
                modifier = if (dragging) {
                    Modifier
                        .zIndex(1f)
                        .graphicsLayer { translationY = drag.offset }
                } else {
                    Modifier.animateItem()
                },
            ) {
                ItemRow(
                    item = item,
                    shape = shape,
                    onToggle = actions.onToggle,
                    actions = itemActions,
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
                    },
                )
            }
        }
        if (state.done.isNotEmpty()) {
            item(key = "done-header") {
                DoneHeader(
                    count = state.done.size,
                    expanded = showDone,
                    onToggle = { showDone = !showDone },
                    onClear = { actions.onClearDone(list.list.id) },
                )
            }
            if (showDone) {
                itemsIndexed(state.done, key = { _, item -> item.id }) { index, read ->
                    val item = remember(read) { read }
                    val shape = rowShape(index, state.done.size)
                    val removeLabel = stringResource(R.string.list_item_remove, item.text)
                    val itemActions = remember(item, removeLabel, onRemove) {
                        listOf(action(removeLabel) { onRemove(item) })
                    }
                    SwipeToRemove(shape = shape, onRemove = { onRemove(item) }, modifier = Modifier.animateItem()) {
                        ItemRow(item = item, shape = shape, onToggle = actions.onToggle, actions = itemActions)
                    }
                }
            }
        }
    }
}

/** A TalkBack action that runs [run] and reports that it was handled. */
private fun action(label: String, run: () -> Unit) = CustomAccessibilityAction(label) {
    run()
    true
}

/** "סומנו (3)", which shows and hides them, with a labelled button that clears them (the design review, D29). */
@Composable
private fun DoneHeader(count: Int, expanded: Boolean, onToggle: () -> Unit, onClear: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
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
        if (expanded) {
            TextButton(onClick = onClear) {
                Text(stringResource(R.string.list_clear_done), color = colors.onSurfaceVariant)
            }
        }
    }
}

/** A card for each list, in two columns of cards as high as their lists; the last one makes a new list. */
@Composable
private fun ListCards(
    state: ListsUiState,
    onOpen: (Long) -> Unit,
    onToggle: (ListItem) -> Unit,
    onNew: () -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyVerticalStaggeredGrid(
        columns = StaggeredGridCells.Adaptive(minSize = 148.dp),
        contentPadding = PaddingValues(horizontal = OzerTheme.spacing.screen, vertical = 4.dp),
        verticalItemSpacing = 10.dp,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = modifier,
    ) {
        items(state.lists, key = { it.list.id }) { list ->
            ListCard(
                list = list,
                current = list.list.id == state.current?.list?.id,
                onOpen = { onOpen(list.list.id) },
                onToggle = onToggle,
                modifier = Modifier.animateItem(),
            )
        }
        item(key = "new") {
            Surface(
                onClick = onNew,
                shape = OzerTheme.shapes.note,
                color = Color.Transparent,
                contentColor = MaterialTheme.colorScheme.primary,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Row(
                    modifier = Modifier
                        .heightIn(min = 56.dp)
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(painterResource(OzerIcons.Add), contentDescription = null, modifier = Modifier.size(22.dp))
                    Text(stringResource(R.string.lists_new), style = rowTitleStyle)
                }
            }
        }
    }
}

/** A list in its card: its name, which opens it, and its first open items, which are checked here. */
@Composable
private fun ListCard(
    list: TaskListWithItems,
    current: Boolean,
    onOpen: () -> Unit,
    onToggle: (ListItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val open = list.open
    val shown = open.take(CARD_ITEMS)
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = OzerTheme.shapes.note,
        color = if (current) colors.primaryContainer else colors.surfaceContainer,
        contentColor = if (current) colors.onPrimaryContainer else colors.onSurface,
    ) {
        Column(Modifier.padding(vertical = 4.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onOpen, role = Role.Button)
                    .heightIn(min = 48.dp)
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = list.list.name,
                    style = rowTitleStyle.copy(fontWeight = FontWeight.SemiBold, textDirection = TextDirection.Content),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .semantics { heading() },
                )
                if (list.list.pinned) {
                    Icon(
                        painter = painterResource(OzerIcons.PinFilled),
                        contentDescription = stringResource(R.string.note_pinned),
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            shown.forEach { item -> CardItem(item, onToggle) }
            val rest = when {
                list.items.isEmpty() -> stringResource(R.string.list_empty_title)
                open.isEmpty() -> stringResource(R.string.list_all_done)
                open.size > shown.size -> stringResource(R.string.note_more_items, open.size - shown.size)
                else -> null
            }
            if (rest != null) {
                Text(
                    text = rest,
                    style = rowDetailStyle,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onOpen)
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                )
            }
        }
    }
}

@Composable
private fun CardItem(item: ListItem, onToggle: (ListItem) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(value = item.done, role = Role.Checkbox, onValueChange = { onToggle(item) })
            .heightIn(min = 44.dp)
            .padding(horizontal = 12.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        Icon(painterResource(OzerIcons.CheckBoxBlank), contentDescription = null, modifier = Modifier.size(22.dp))
        Text(
            text = ItemQuantity.inline(item),
            style = rowTitleStyle.copy(fontSize = 15.sp, lineHeight = 19.sp, textDirection = TextDirection.Content),
            // Half a small screen at a large font holds a word a line: "להחליף / נורה / במטבח".
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** What is done to a whole list: sharing it, its name, its pin, and deleting it. */
@Composable
private fun ListMenu(list: TaskListWithItems, actions: ListsActions) {
    val context = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    var renaming by rememberSaveable { mutableStateOf(false) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    val id = list.list.id
    val shareTitle = stringResource(R.string.list_share_header, list.list.name)
    Box {
        ActionIcon(OzerIcons.More, stringResource(R.string.list_more), { menu = true })
        OzerMenu(open = menu, onDismiss = { menu = false }) {
            MenuItem(stringResource(R.string.list_share), OzerIcons.Share) {
                menu = false
                context.shareList(shareTitle, list)
            }
            MenuItem(stringResource(R.string.list_rename), OzerIcons.Edit) {
                menu = false
                renaming = true
            }
            MenuItem(
                text = stringResource(if (list.list.pinned) R.string.list_unpin else R.string.list_pin),
                icon = if (list.list.pinned) OzerIcons.PinFilled else OzerIcons.Pin,
            ) {
                menu = false
                actions.onPin(id, !list.list.pinned)
            }
            MenuItem(stringResource(R.string.list_delete), OzerIcons.Delete) {
                menu = false
                confirmDelete = true
            }
        }
    }
    if (renaming) {
        NameDialog(
            title = stringResource(R.string.list_rename),
            initial = list.list.name,
            onDone = { name ->
                renaming = false
                actions.onRename(id, name)
            },
            onDismiss = { renaming = false },
        )
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.list_delete_title)) },
            text = { Text(stringResource(R.string.list_delete_body)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    actions.onDelete(id)
                }) { Text(stringResource(R.string.action_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }
}

private fun Context.shareList(title: String, list: TaskListWithItems) {
    val text = buildString {
        appendLine(title)
        list.open.forEach { appendLine("• ${ItemQuantity.inline(it)}") }
        list.done.forEach { appendLine("✓ ${ItemQuantity.inline(it)}") }
    }
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text.trim())
    startActivity(Intent.createChooser(send, null))
}

@Composable
private fun NameDialog(title: String, initial: String, onDone: (String) -> Unit, onDismiss: () -> Unit) {
    var name by rememberSaveable { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(stringResource(R.string.list_name_label)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(onClick = { onDone(name.trim()) }, enabled = name.isNotBlank()) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

/** How many open items a card shows; the rest are "ועוד 3". */
private const val CARD_ITEMS = 5

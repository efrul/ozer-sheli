@file:OptIn(ExperimentalLayoutApi::class)

package io.github.efrul.ozersheli.ui.lists

import android.content.Context
import android.content.res.Resources
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FabPosition
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.data.model.ListItem
import io.github.efrul.ozersheli.data.model.TaskList
import io.github.efrul.ozersheli.data.model.TaskListWithItems
import io.github.efrul.ozersheli.data.repo.ItemQuantity
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.ui.common.ActionIcon
import io.github.efrul.ozersheli.ui.common.DictateTool
import io.github.efrul.ozersheli.ui.common.DictationHost
import io.github.efrul.ozersheli.ui.common.FloatingTools
import io.github.efrul.ozersheli.ui.common.LocalMessages
import io.github.efrul.ozersheli.ui.common.MenuItem
import io.github.efrul.ozersheli.ui.common.Messages
import io.github.efrul.ozersheli.ui.common.OzerMenu
import io.github.efrul.ozersheli.ui.common.OzerSnackbarHost
import io.github.efrul.ozersheli.ui.common.OzerTopBar
import io.github.efrul.ozersheli.ui.common.SelectionTopBar
import io.github.efrul.ozersheli.ui.common.Tool
import io.github.efrul.ozersheli.ui.common.rememberTyping
import io.github.efrul.ozersheli.ui.common.shareText
import io.github.efrul.ozersheli.ui.common.typingArea

/** What the page of a list does; each goes to [ListViewModel]. */
class ListActions(
    val onAdd: (String) -> Unit = {},
    /** The add row that was asked for ([ListUiState.addTo]) has its keyboard. */
    val onAddShown: () -> Unit = {},
    val onToggle: (ListItem) -> Unit = {},
    val onCheck: (List<ListItem>, Boolean) -> Unit = { _, _ -> },
    val onRemove: (List<ListItem>) -> Unit = {},
    val onRestore: (List<ListItem>) -> Unit = {},
    val onStep: (ListItem, Boolean) -> Unit = { _, _ -> },
    val onSave: (ListItem) -> Unit = {},
    val onMove: (List<ListItem>, Long) -> Unit = { _, _ -> },
    val onMoveToNew: (List<ListItem>, String) -> Unit = { _, _ -> },
    /** Puts items as they were before a change, each in its list and its place. */
    val onPutBack: (List<ListItem>) -> Unit = {},
    val onReorder: (Long, List<Long>) -> Unit = { _, _ -> },
    val onRename: (Long, String) -> Unit = { _, _ -> },
    val onPin: (Long, Boolean) -> Unit = { _, _ -> },
    /** An icon on the phone's home screen that opens the list to dictate into it. */
    val onDictationIcon: (TaskList) -> Unit = {},
    val onDelete: (Long) -> Unit = {},
    val onBack: () -> Unit = {},
)

/**
 * The page of a list (docs/design/screens.md §6), as a note has its own; all of them are among the notes. Items are added
 * in the row at its end, typed or by [dictation], and the tools for all of it float at the bottom ([ListTools]).
 */
@Composable
fun ListScreen(
    state: ListUiState,
    actions: ListActions,
    modifier: Modifier = Modifier,
    dictation: DictationHost? = null,
) {
    var editing by rememberSaveable { mutableStateOf<Long?>(null) }
    var moving by rememberSaveable { mutableStateOf(false) }
    // The app's own, so that "ביטול" is still there once the page was left; a test of the page alone has none.
    val app = LocalMessages.current
    val scope = rememberCoroutineScope()
    val messages = app ?: remember(scope) { Messages(scope) }
    val resources = LocalResources.current
    val does = remember(actions, messages, resources) { UndoableActions(actions, messages, resources) }
    val rows = remember(does) { RowActions(onRemove = { does.onRemove(listOf(it)) }, onEdit = { editing = it.id }) }
    val current = state.current
    val ui = rememberOpenList(current?.list?.id)
    BackHandler(enabled = ui.counting && !ui.selection.on) { ui.counting = false }
    val typing = rememberTyping()
    val chosen = current?.sortedItems.orEmpty().filter { it.id in ui.selection }
    Scaffold(
        modifier = modifier,
        topBar = {
            if (ui.selection.on) {
                val all = state.open + if (ui.showDone) state.done else emptyList()
                SelectionTopBar(ui.selection, chosen.size) {
                    ActionIcon(
                        icon = OzerIcons.SelectAll,
                        description = stringResource(R.string.selection_all),
                        onClick = { ui.selection.toggleAll(all.map { it.id }) },
                    )
                }
            } else {
                ListTopBar(current, actions, onLeave = typing::end)
            }
        },
        floatingActionButton = {
            if (current != null && !WindowInsets.isImeVisible) {
                if (ui.selection.on) {
                    ChosenTools(
                        chosen = chosen,
                        onCheck = { done -> does.onCheck(chosen, done).also { ui.selection.end() } },
                        onEdit = { editing = chosen.single().id },
                        onMove = { moving = true },
                        onRemove = { does.onRemove(chosen).also { ui.selection.end() } },
                    )
                } else {
                    ListTools(state, ui, dictation, onUncheck = { does.onCheck(state.done, false) })
                }
            }
        },
        floatingActionButtonPosition = FabPosition.Center,
        snackbarHost = { if (app == null) OzerSnackbarHost(messages.host) },
    ) { padding ->
        if (current != null) {
            OneList(
                state = state,
                list = current,
                ui = ui,
                actions = actions,
                rows = rows,
                onClear = { does.onRemove(state.done) },
                dictation = dictation,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .consumeWindowInsets(padding)
                    .imePadding()
                    .typingArea(typing),
            )
        }
    }
    current?.items?.firstOrNull { it.id == editing }?.let { item ->
        ItemPanel(
            item = item,
            onSave = {
                editing = null
                ui.selection.end()
                actions.onSave(it)
            },
            onDismiss = { editing = null },
        )
    }
    if (moving && current != null) {
        MovePanel(
            lists = state.others,
            onList = { list ->
                moving = false
                does.onMove(chosen, list)
                ui.selection.end()
            },
            onNew = { name ->
                moving = false
                does.onMoveToNew(chosen, name)
                ui.selection.end()
            },
            onDismiss = { moving = false },
        )
    }
}

/** What changes several items at once, or takes one away: it is done at once, with "ביטול" in a snackbar. */
@Stable
private class UndoableActions(
    private val actions: ListActions,
    private val messages: Messages,
    private val resources: Resources,
) {
    fun onCheck(items: List<ListItem>, done: Boolean) {
        actions.onCheck(items, done)
        val said = if (done) {
            said(items, R.string.list_item_checked, R.plurals.list_checked)
        } else {
            said(items, R.string.list_item_unchecked, R.plurals.list_unchecked)
        }
        undoable(said) { actions.onPutBack(items) }
    }

    fun onRemove(items: List<ListItem>) {
        actions.onRemove(items)
        undoable(said(items, R.string.list_item_removed, R.plurals.list_items_removed)) { actions.onRestore(items) }
    }

    fun onMove(items: List<ListItem>, list: TaskList) {
        actions.onMove(items, list.id)
        undoable(resources.getString(R.string.list_moved, list.name)) { actions.onPutBack(items) }
    }

    fun onMoveToNew(items: List<ListItem>, name: String) {
        actions.onMoveToNew(items, name)
        undoable(resources.getString(R.string.list_moved, name)) { actions.onPutBack(items) }
    }

    /** One item is called by its name, several are counted. */
    private fun said(items: List<ListItem>, one: Int, several: Int): String = when (val item = items.singleOrNull()) {
        null -> resources.getQuantityString(several, items.size, items.size)
        else -> resources.getString(one, item.text)
    }

    private fun undoable(message: String, onUndo: () -> Unit) =
        messages.show(message, resources.getString(R.string.action_undo), onUndo)
}

@Composable
private fun ListTopBar(list: TaskListWithItems?, actions: ListActions, onLeave: () -> Unit) {
    OzerTopBar(
        title = list?.list?.name.orEmpty(),
        onBack = {
            onLeave()
            actions.onBack()
        },
        actions = { if (list != null) ListMenu(list, actions) },
    )
}

/**
 * The tools of the open list, over its end as over a note's: setting quantities, choosing several, unchecking all that is
 * checked, and the microphone. "+" beside them goes to the row that adds.
 */
@Composable
private fun ListTools(state: ListUiState, ui: OpenList, dictation: DictationHost?, onUncheck: () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        val said = dictation?.state?.takeIf { it.available }
        if (state.current?.items.orEmpty().isNotEmpty() || said != null) {
            FloatingTools {
                if (state.open.isNotEmpty()) {
                    Tool(
                        icon = OzerIcons.Quantity,
                        label = stringResource(R.string.list_tool_quantity),
                        on = ui.counting,
                        onClick = { ui.counting = !ui.counting },
                    )
                }
                if (state.current?.items.orEmpty().isNotEmpty()) {
                    Tool(
                        icon = OzerIcons.SelectSeveral,
                        label = stringResource(R.string.list_tool_select),
                        on = null,
                        onClick = { ui.selection.start() },
                    )
                }
                if (state.done.isNotEmpty()) {
                    Tool(OzerIcons.ClearDone, stringResource(R.string.list_tool_uncheck), on = null, onUncheck)
                }
                if (said != null) DictateTool(said.listening, dictation.toggle)
            }
        }
        FloatingActionButton(onClick = { ui.adding = true }, shape = RoundedCornerShape(18.dp)) {
            Icon(painterResource(OzerIcons.Add), contentDescription = stringResource(R.string.list_add_item))
        }
    }
}

/** What is done to the [chosen] items: checking or unchecking them, changing the only one, moving, removing. */
@Composable
private fun ChosenTools(
    chosen: List<ListItem>,
    onCheck: (Boolean) -> Unit,
    onEdit: () -> Unit,
    onMove: () -> Unit,
    onRemove: () -> Unit,
) {
    val any = chosen.isNotEmpty()
    val uncheck = any && chosen.all { it.done }
    FloatingTools {
        Tool(
            icon = if (uncheck) OzerIcons.ClearDone else OzerIcons.CheckBox,
            label = stringResource(if (uncheck) R.string.list_uncheck else R.string.list_check),
            on = null,
            onClick = { onCheck(!uncheck) },
            enabled = any,
        )
        Tool(OzerIcons.Edit, stringResource(R.string.list_item_edit), null, onEdit, enabled = chosen.size == 1)
        Tool(OzerIcons.MoveToList, stringResource(R.string.list_move), null, onMove, enabled = any)
        Tool(OzerIcons.Delete, stringResource(R.string.action_delete), null, onRemove, enabled = any)
    }
}

/** What is done to a whole list: sharing it, its name, its pin, and deleting it. */
@Composable
private fun ListMenu(list: TaskListWithItems, actions: ListActions) {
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
            MenuItem(stringResource(R.string.dictation_icon), OzerIcons.Dictate) {
                menu = false
                actions.onDictationIcon(list.list)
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

private fun Context.shareList(title: String, list: TaskListWithItems) = shareText(
    buildString {
        appendLine(title)
        list.open.forEach { appendLine("• ${ItemQuantity.inline(it)}") }
        list.done.forEach { appendLine("✓ ${ItemQuantity.inline(it)}") }
    },
)

@Composable
internal fun NameDialog(title: String, initial: String, onDone: (String) -> Unit, onDismiss: () -> Unit) {
    var name by rememberSaveable { mutableStateOf(initial) }
    // A name is all that is asked here, so the keyboard is there at once.
    val focus = remember { FocusRequester() }
    LaunchedEffect(focus) { focus.requestFocus() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(stringResource(R.string.list_name_label)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { if (name.isNotBlank()) onDone(name.trim()) }),
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focus),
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

@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package io.github.efrul.ozersheli.ui.lists

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.data.model.ListItem
import io.github.efrul.ozersheli.designsystem.component.CommandBar
import io.github.efrul.ozersheli.designsystem.component.WavyProgress
import io.github.efrul.ozersheli.designsystem.component.segmentShape
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.ui.common.ActionIcon
import io.github.efrul.ozersheli.ui.common.EmptyState
import io.github.efrul.ozersheli.ui.common.OzerTopBar
import io.github.efrul.ozersheli.ui.home.ListSummaryCard

/** Lists overview (docs/design/screens.md §6): cards with progress. */
@Composable
fun ListsScreen(
    state: ListsUiState,
    onOpen: (Long) -> Unit,
    onCreate: (String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    startCreating: Boolean = false,
) {
    var creating by rememberSaveable { mutableStateOf(startCreating) }
    Scaffold(
        modifier = modifier,
        topBar = { OzerTopBar(title = stringResource(R.string.lists_title), onBack = onBack) },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { creating = true },
                icon = { Icon(painterResource(OzerIcons.Add), contentDescription = null) },
                text = { Text(stringResource(R.string.lists_new)) },
            )
        },
    ) { padding ->
        Box(
            Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            if (!state.loading && state.lists.isEmpty()) {
                EmptyState(
                    icon = OzerIcons.Checklist,
                    title = stringResource(R.string.lists_empty_title),
                    body = stringResource(R.string.lists_empty_body),
                    actionLabel = stringResource(R.string.lists_new),
                    onAction = { creating = true },
                )
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 160.dp),
                    contentPadding = PaddingValues(
                        start = OzerTheme.spacing.screen,
                        end = OzerTheme.spacing.screen,
                        top = 8.dp,
                        bottom = 96.dp,
                    ),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(state.lists, key = { it.id }) { list ->
                        ListSummaryCard(list, onClick = { onOpen(list.id) }, modifier = Modifier.fillMaxWidth())
                    }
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
                onCreate(name)
            },
            onDismiss = { creating = false },
        )
    }
}

/** One list: check items, add at the bottom, clear checked, share as text. */
@Composable
fun ListDetailScreen(
    state: ListDetailUiState,
    add: ListAddUi,
    onAddEvent: (ListAddEvent) -> Unit,
    onToggle: (ListItem) -> Unit,
    onRemove: (ListItem) -> Unit,
    onClearDone: () -> Unit,
    onRename: (String) -> Unit,
    onPin: (Boolean) -> Unit,
    onDelete: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    level: () -> Float = { 0f },
) {
    val list = state.list
    val snackbar = remember { SnackbarHostState() }
    val error = add.error?.let { stringResource(it) }
    LaunchedEffect(error) {
        if (error != null) {
            snackbar.showSnackbar(error)
            onAddEvent(ListAddEvent.ErrorShown)
        }
    }
    val context = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val shareText = stringResource(R.string.list_share_header, list?.list?.name.orEmpty())
    Scaffold(
        modifier = modifier,
        topBar = {
            OzerTopBar(
                title = list?.list?.name.orEmpty(),
                onBack = onBack,
                actions = {
                    ActionIcon(OzerIcons.Share, stringResource(R.string.list_share), {
                        val text = buildString {
                            appendLine(shareText)
                            state.open.forEach { appendLine("• ${it.text}") }
                            state.done.forEach { appendLine("✓ ${it.text}") }
                        }
                        val send = Intent(
                            Intent.ACTION_SEND,
                        ).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text.trim())
                        context.startActivity(Intent.createChooser(send, null))
                    }, enabled = list != null)
                    Box {
                        ActionIcon(OzerIcons.More, stringResource(R.string.list_more), { menu = true })
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.list_rename)) },
                                onClick = {
                                    menu = false
                                    renaming = true
                                },
                            )
                            val pinned = list?.list?.pinned == true
                            DropdownMenuItem(
                                text = { Text(stringResource(if (pinned) R.string.list_unpin else R.string.list_pin)) },
                                onClick = {
                                    menu = false
                                    onPin(!pinned)
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.list_delete)) },
                                onClick = {
                                    menu = false
                                    confirmDelete = true
                                },
                            )
                        }
                    }
                },
            )
        },
        bottomBar = { ListAddBar(add = add, level = level, onEvent = onAddEvent) },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        if (!state.loading && list != null && list.items.isEmpty()) {
            EmptyState(
                icon = OzerIcons.PlaylistAdd,
                title = stringResource(R.string.list_empty_title),
                body = stringResource(R.string.list_empty_body),
                modifier = Modifier.padding(padding),
            )
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentPadding = PaddingValues(vertical = 8.dp),
            ) {
                if (list != null && list.items.isNotEmpty()) {
                    item(key = "progress") { ListProgress(done = state.done.size, total = list.items.size) }
                }
                itemsIndexed(state.open, key = { _, item -> item.id }) { index, item ->
                    ItemRow(item, index, state.open.size, onToggle, onRemove)
                }
                if (state.done.isNotEmpty()) {
                    item(key = "done-header") { DoneHeader(count = state.done.size, onClear = onClearDone) }
                    itemsIndexed(state.done, key = { _, item -> item.id }) { index, item ->
                        ItemRow(item, index, state.done.size, onToggle, onRemove)
                    }
                }
            }
        }
    }
    if (renaming && list != null) {
        NameDialog(
            title = stringResource(R.string.list_rename),
            initial = list.list.name,
            onDone = { name ->
                renaming = false
                onRename(name)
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
                    onDelete()
                }) { Text(stringResource(R.string.action_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }
}

@Composable
private fun ItemRow(
    item: ListItem,
    index: Int,
    count: Int,
    onToggle: (ListItem) -> Unit,
    onRemove: (ListItem) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = { onToggle(item) },
        shape = segmentShape(index, count),
        color = colors.surfaceContainerLow,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = OzerTheme.spacing.screen, vertical = 1.dp)
            .heightIn(min = OzerTheme.spacing.listItemMinHeight),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 4.dp)) {
            Checkbox(checked = item.done, onCheckedChange = { onToggle(item) })
            Text(
                text = item.text,
                style = MaterialTheme.typography.bodyLarge.copy(
                    textDecoration = if (item.done) TextDecoration.LineThrough else null,
                    textDirection = TextDirection.Content,
                ),
                color = if (item.done) colors.onSurfaceVariant else colors.onSurface,
                modifier = Modifier.weight(1f),
            )
            ActionIcon(OzerIcons.Close, stringResource(R.string.list_item_remove, item.text), { onRemove(item) })
        }
    }
}

/**
 * How much of the list is checked (the design review, D8): the count, large, "מתוך 12 סומנו", and a still wave across
 * the width. Read by TalkBack as one sentence.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ListProgress(done: Int, total: Int) {
    val description = stringResource(R.string.list_progress_description, done, total)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = OzerTheme.spacing.screen, vertical = 8.dp)
            .clearAndSetSemantics { contentDescription = description },
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "$done",
                style = MaterialTheme.typography.displaySmallEmphasized,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.alignByBaseline(),
            )
            Text(
                text = stringResource(R.string.list_progress_of, total),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.alignByBaseline(),
            )
        }
        WavyProgress(progress = { if (total == 0) 0f else done / total.toFloat() }, modifier = Modifier.fillMaxWidth())
    }
}

/** "סומנו (3)", with a labelled button that clears them next to it (the design review, D29). */
@Composable
private fun DoneHeader(count: Int, onClear: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = OzerTheme.spacing.screen, end = 8.dp, top = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(R.string.list_done_header, count),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .weight(1f)
                .semantics { heading() },
        )
        TextButton(onClick = onClear) {
            Icon(painterResource(OzerIcons.ClearDone), contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.list_clear_done))
        }
    }
}

/**
 * The add pill (the design review, D27): the command bar of the assistant, as a field for items. "+" or a tap opens
 * the keyboard, the microphone adds what is said, and the live transcript shows while listening.
 */
@Composable
private fun ListAddBar(add: ListAddUi, level: () -> Float, onEvent: (ListAddEvent) -> Unit) {
    CommandBar(
        state = add.bar,
        text = add.text,
        onTextChange = { onEvent(ListAddEvent.TextChange(it)) },
        onSubmit = { onEvent(ListAddEvent.Submit) },
        onFieldClick = { onEvent(ListAddEvent.Field) },
        onPlusClick = { onEvent(if (add.text.isBlank()) ListAddEvent.Field else ListAddEvent.Submit) },
        onMicClick = { onEvent(ListAddEvent.Mic) },
        placeholder = stringResource(R.string.list_add_hint),
        plusLabel = stringResource(R.string.list_add),
        level = level,
        modifier = Modifier
            .navigationBarsPadding()
            .imePadding()
            .padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

@Composable
private fun NameDialog(title: String, initial: String, onDone: (String) -> Unit, onDismiss: () -> Unit) {
    var name by rememberSaveable { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.list_name_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onDone(name.trim()) }, enabled = name.isNotBlank()) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

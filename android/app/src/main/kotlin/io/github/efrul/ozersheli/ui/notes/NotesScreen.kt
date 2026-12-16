@file:OptIn(ExperimentalMaterial3Api::class)

package io.github.efrul.ozersheli.ui.notes

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.data.model.Note
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.ui.common.ActionIcon
import io.github.efrul.ozersheli.ui.common.EmptyState
import io.github.efrul.ozersheli.ui.common.OzerTopBar

/** Notes overview (docs/design/screens.md §4): search and a two-column staggered grid, pinned first. */
@Composable
fun NotesScreen(
    state: NotesUiState,
    onQueryChange: (String) -> Unit,
    onOpen: (Note) -> Unit,
    onNew: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Scaffold(
        modifier = modifier,
        topBar = { OzerTopBar(title = stringResource(R.string.notes_title), onBack = onBack) },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onNew,
                icon = { Icon(painterResource(OzerIcons.Add), contentDescription = null) },
                text = { Text(stringResource(R.string.notes_new)) },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            SearchField(
                query = state.query,
                onQueryChange = onQueryChange,
                modifier = Modifier.padding(horizontal = OzerTheme.spacing.screen, vertical = 8.dp),
            )
            when {
                state.loading -> Unit

                state.notes.isEmpty() && state.query.isBlank() -> EmptyState(
                    icon = OzerIcons.Note,
                    title = stringResource(R.string.notes_empty_title),
                    body = stringResource(R.string.notes_empty_body),
                    actionLabel = stringResource(R.string.notes_new),
                    onAction = onNew,
                )

                state.notes.isEmpty() -> EmptyState(
                    icon = OzerIcons.Search,
                    title = stringResource(R.string.notes_no_results),
                    body = stringResource(R.string.notes_no_results_body),
                )

                else -> LazyVerticalStaggeredGrid(
                    columns = StaggeredGridCells.Fixed(2),
                    contentPadding = PaddingValues(
                        start = OzerTheme.spacing.screen,
                        end = OzerTheme.spacing.screen,
                        top = 8.dp,
                        bottom = 96.dp,
                    ),
                    verticalItemSpacing = 12.dp,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(state.notes, key = { it.id }) { note -> NoteCard(note, onClick = { onOpen(note) }) }
                }
            }
        }
    }
}

@Composable
private fun SearchField(query: String, onQueryChange: (String) -> Unit, modifier: Modifier = Modifier) {
    TextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp),
        placeholder = { Text(stringResource(R.string.notes_search)) },
        leadingIcon = { Icon(painterResource(OzerIcons.Search), contentDescription = null) },
        trailingIcon = if (query.isNotEmpty()) {
            { ActionIcon(OzerIcons.Close, stringResource(R.string.notes_search_clear), { onQueryChange("") }) }
        } else {
            null
        },
        singleLine = true,
        shape = OzerTheme.shapes.bar,
        colors = TextFieldDefaults.colors(
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ),
    )
}

/** The note editor: title, body, color and pin; saves by itself. */
@Composable
fun NoteEditorScreen(
    draft: NoteDraft,
    onChange: ((NoteDraft) -> NoteDraft) -> Unit,
    onDelete: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tint = OzerTheme.noteTint(draft.color)
    var confirmDelete by remember { mutableStateOf(false) }
    Scaffold(
        modifier = modifier,
        containerColor = tint.container,
        contentColor = tint.content,
        topBar = {
            OzerTopBar(
                title = stringResource(if (draft.id == 0L) R.string.note_new_title else R.string.note_edit_title),
                onBack = onBack,
                actions = {
                    ActionIcon(
                        icon = if (draft.pinned) OzerIcons.PinFilled else OzerIcons.Pin,
                        description = stringResource(if (draft.pinned) R.string.note_unpin else R.string.note_pin),
                        onClick = { onChange { it.copy(pinned = !it.pinned) } },
                    )
                    ActionIcon(OzerIcons.Delete, stringResource(R.string.note_delete), { confirmDelete = true })
                },
            )
        },
        bottomBar = {
            ColorRow(
                selected = draft.color,
                onSelect = { color -> onChange { it.copy(color = color) } },
                modifier = Modifier
                    .navigationBarsPadding()
                    .imePadding(),
            )
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 4.dp),
        ) {
            val fieldColors = TextFieldDefaults.colors(
                focusedContainerColor = Color.Transparent,
                unfocusedContainerColor = Color.Transparent,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
                focusedTextColor = tint.content,
                unfocusedTextColor = tint.content,
            )
            TextField(
                value = draft.title,
                onValueChange = { v -> onChange { it.copy(title = v) } },
                placeholder = {
                    Text(stringResource(R.string.note_title_hint), style = MaterialTheme.typography.headlineSmall)
                },
                textStyle = MaterialTheme.typography.headlineSmall.copy(textDirection = TextDirection.Content),
                colors = fieldColors,
                modifier = Modifier.fillMaxWidth(),
            )
            TextField(
                value = draft.body,
                onValueChange = { v -> onChange { it.copy(body = v) } },
                placeholder = { Text(stringResource(R.string.note_body_hint)) },
                textStyle = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Content),
                colors = fieldColors,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            )
        }
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.note_delete_title)) },
            text = { Text(stringResource(R.string.note_delete_body)) },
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
private fun ColorRow(selected: String?, onSelect: (String?) -> Unit, modifier: Modifier = Modifier) {
    val tints = OzerTheme.noteTints
    LazyRow(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items(tints, key = { it.id }) { tint ->
            val isSelected = (selected ?: tints.last().id) == tint.id
            val label = stringResource(R.string.note_color, tint.id)
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .background(tint.container, CircleShape)
                    .border(
                        width = if (isSelected) 3.dp else 1.dp,
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.outlineVariant
                        },
                        shape = CircleShape,
                    )
                    .clickable(role = Role.RadioButton) { onSelect(if (tint == tints.last()) null else tint.id) }
                    .semantics {
                        this.selected = isSelected
                        contentDescription = label
                        role = Role.RadioButton
                    },
                contentAlignment = Alignment.Center,
            ) {
                if (isSelected) {
                    Icon(
                        painterResource(OzerIcons.Check),
                        contentDescription = null,
                        tint = tint.content,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }
}

@file:OptIn(ExperimentalMaterial3Api::class)

package io.github.efrul.ozersheli.ui.notes

import androidx.annotation.StringRes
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.data.model.Note
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.ui.addressedString
import io.github.efrul.ozersheli.ui.common.ActionIcon
import io.github.efrul.ozersheli.ui.common.EmptyState
import io.github.efrul.ozersheli.ui.common.OzerTopBar

/**
 * Notes overview (docs/design/screens.md §4, the design review, D10 and D30): a top bar with the search pill (with a
 * microphone) and a grid/list toggle, filter chips (all, pinned, each color in use), and the notes in a two-column
 * staggered grid or a list, under "מוצמדים" and "אחרים" when there are both.
 */
@Composable
fun NotesScreen(
    state: NotesUiState,
    onQueryChange: (String) -> Unit,
    onOpen: (Note) -> Unit,
    onNew: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onFilter: (NotesFilter) -> Unit = {},
    onToggleLayout: () -> Unit = {},
    listening: Boolean = false,
    onMic: () -> Unit = {},
    @StringRes voiceError: Int? = null,
    onVoiceErrorShown: () -> Unit = {},
) {
    val snackbar = remember { SnackbarHostState() }
    val error = voiceError?.let { addressedString(it) }
    LaunchedEffect(error) {
        if (error != null) {
            snackbar.showSnackbar(error)
            onVoiceErrorShown()
        }
    }
    Scaffold(
        modifier = modifier,
        topBar = {
            NotesTopBar(
                query = state.query,
                onQueryChange = onQueryChange,
                onBack = onBack,
                asList = state.asList,
                onToggleLayout = onToggleLayout,
                listening = listening,
                onMic = onMic,
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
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
            if (state.hasPinned || state.colors.isNotEmpty()) {
                FilterChips(state, onFilter)
            }
            when {
                state.loading -> Unit

                state.notes.isEmpty() && state.query.isBlank() && state.filter == NotesFilter.All -> EmptyState(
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

                state.asList -> NotesList(state, onOpen)

                else -> NotesGrid(state, onOpen)
            }
        }
    }
}

@Composable
private fun NotesTopBar(
    query: String,
    onQueryChange: (String) -> Unit,
    onBack: () -> Unit,
    asList: Boolean,
    onToggleLayout: () -> Unit,
    listening: Boolean,
    onMic: () -> Unit,
) {
    Surface(color = MaterialTheme.colorScheme.surface) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 4.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ActionIcon(OzerIcons.Back, stringResource(R.string.nav_back), onBack)
            SearchField(
                query = query,
                onQueryChange = onQueryChange,
                listening = listening,
                onMic = onMic,
                modifier = Modifier.weight(1f),
            )
            ActionIcon(
                icon = if (asList) OzerIcons.Grid else OzerIcons.Agenda,
                description = stringResource(if (asList) R.string.notes_as_grid else R.string.notes_as_list),
                onClick = onToggleLayout,
            )
        }
    }
}

@Composable
private fun SearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    listening: Boolean,
    onMic: () -> Unit,
    modifier: Modifier = Modifier,
) {
    TextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = modifier.heightIn(min = 56.dp),
        placeholder = {
            Text(stringResource(if (listening) R.string.notes_search_listening else R.string.notes_search))
        },
        leadingIcon = { Icon(painterResource(OzerIcons.Search), contentDescription = null) },
        // Clear while there is text; otherwise the microphone, which stops while listening.
        trailingIcon = {
            when {
                listening -> ActionIcon(OzerIcons.Stop, stringResource(R.string.notes_search_stop), onMic)

                query.isNotEmpty() -> ActionIcon(
                    OzerIcons.Close,
                    stringResource(R.string.notes_search_clear),
                    { onQueryChange("") },
                )

                else -> ActionIcon(OzerIcons.Mic, stringResource(R.string.notes_search_voice), onMic)
            }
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

/** "הכל", "מוצמדים" and a chip for each color in use (the design review, D10). A selected color chip turns off. */
@Composable
private fun FilterChips(state: NotesUiState, onFilter: (NotesFilter) -> Unit) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = OzerTheme.spacing.screen, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item(key = "all") {
            FilterChip(
                selected = state.filter == NotesFilter.All,
                onClick = { onFilter(NotesFilter.All) },
                label = { Text(stringResource(R.string.notes_filter_all)) },
            )
        }
        if (state.hasPinned) {
            item(key = "pinned") {
                val selected = state.filter == NotesFilter.Pinned
                FilterChip(
                    selected = selected,
                    onClick = { onFilter(if (selected) NotesFilter.All else NotesFilter.Pinned) },
                    label = { Text(stringResource(R.string.notes_filter_pinned)) },
                    leadingIcon = {
                        Icon(painterResource(OzerIcons.Pin), contentDescription = null, Modifier.size(18.dp))
                    },
                )
            }
        }
        items(state.colors, key = { it }) { id ->
            val selected = state.filter == NotesFilter.Color(id)
            val tint = OzerTheme.noteTint(id)
            FilterChip(
                selected = selected,
                onClick = { onFilter(if (selected) NotesFilter.All else NotesFilter.Color(id)) },
                label = { Text(stringResource(noteColorName(id))) },
                leadingIcon = {
                    Box(
                        Modifier
                            .size(16.dp)
                            .background(tint.container, CircleShape)
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape),
                    )
                },
            )
        }
    }
}

@Composable
private fun SectionHeader(@StringRes title: Int) {
    Text(
        text = stringResource(title),
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier
            .padding(top = 8.dp)
            .semantics { heading() },
    )
}

@Composable
private fun NotesGrid(state: NotesUiState, onOpen: (Note) -> Unit) {
    LazyVerticalStaggeredGrid(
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
        if (state.sections) {
            item(key = "pinned-header", span = StaggeredGridItemSpan.FullLine) {
                SectionHeader(R.string.notes_section_pinned)
            }
            items(state.pinned, key = { it.id }) { note -> NoteCard(note, onClick = { onOpen(note) }) }
            item(key = "others-header", span = StaggeredGridItemSpan.FullLine) {
                SectionHeader(R.string.notes_section_others)
            }
            items(state.others, key = { it.id }) { note -> NoteCard(note, onClick = { onOpen(note) }) }
        } else {
            items(state.notes, key = { it.id }) { note -> NoteCard(note, onClick = { onOpen(note) }) }
        }
    }
}

@Composable
private fun NotesList(state: NotesUiState, onOpen: (Note) -> Unit) {
    LazyColumn(
        contentPadding = PaddingValues(
            start = OzerTheme.spacing.screen,
            end = OzerTheme.spacing.screen,
            top = 8.dp,
            bottom = 96.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        if (state.sections) {
            item(key = "pinned-header") { SectionHeader(R.string.notes_section_pinned) }
            items(state.pinned, key = { it.id }) { note -> NoteCard(note, onClick = { onOpen(note) }, maxLines = 3) }
            item(key = "others-header") { SectionHeader(R.string.notes_section_others) }
            items(state.others, key = { it.id }) { note -> NoteCard(note, onClick = { onOpen(note) }, maxLines = 3) }
        } else {
            items(state.notes, key = { it.id }) { note -> NoteCard(note, onClick = { onOpen(note) }, maxLines = 3) }
        }
    }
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
            // "צבע: צהוב", not the color's id (TalkBack read "צבע: yellow").
            val label = stringResource(R.string.note_color, stringResource(noteColorName(tint.id)))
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

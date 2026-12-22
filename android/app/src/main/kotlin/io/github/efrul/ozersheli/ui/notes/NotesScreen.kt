package io.github.efrul.ozersheli.ui.notes

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.data.model.Note
import io.github.efrul.ozersheli.designsystem.component.FilterPill
import io.github.efrul.ozersheli.designsystem.component.PillRow
import io.github.efrul.ozersheli.designsystem.component.SearchPill
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.platform.HebrewDates
import io.github.efrul.ozersheli.ui.addressedString
import io.github.efrul.ozersheli.ui.common.ActionIcon
import io.github.efrul.ozersheli.ui.common.EmptyState
import io.github.efrul.ozersheli.ui.common.OzerSnackbarHost
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Notes overview (docs/design/screens.md §4): the search pill (with a microphone) and a button that switches between two
 * columns and one, pills that filter, and the notes, the pinned ones first.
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
    now: LocalDateTime = LocalDateTime.now(),
    zone: ZoneId = ZoneId.systemDefault(),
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
        snackbarHost = { OzerSnackbarHost(snackbar) },
        floatingActionButton = {
            FloatingActionButton(onClick = onNew, shape = RoundedCornerShape(18.dp)) {
                Icon(painterResource(OzerIcons.Add), contentDescription = stringResource(R.string.notes_new))
            }
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            FilterPills(state, onFilter)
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

                // Each filter starts from its first note, wherever the one before it was scrolled to.
                else -> key(state.filter) { NoteCards(state, onOpen, now, zone) }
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
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 4.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ActionIcon(OzerIcons.Back, stringResource(R.string.nav_back), onBack)
        SearchPill(
            // What is heard is written in the search when it ends.
            query = if (listening) "" else query,
            onQuery = onQueryChange,
            placeholder = stringResource(if (listening) R.string.notes_search_listening else R.string.notes_search),
            clearLabel = stringResource(R.string.notes_search_clear),
            modifier = Modifier.weight(1f),
            trailing = {
                if (listening) {
                    ActionIcon(OzerIcons.Stop, stringResource(R.string.notes_search_stop), onMic)
                } else {
                    ActionIcon(OzerIcons.Mic, stringResource(R.string.notes_search_voice), onMic)
                }
            },
        )
        ActionIcon(
            icon = if (asList) OzerIcons.Grid else OzerIcons.Agenda,
            description = stringResource(if (asList) R.string.notes_as_grid else R.string.notes_as_list),
            onClick = onToggleLayout,
        )
    }
}

/**
 * "הכול", "רשימות סימון", "עם תזכורת", a pill for each label, "מוצמדים" and a pill for each color in use (the design
 * review, D10), each only when some note has it. A chosen pill turns off. Without any of them there is no row.
 */
@Composable
private fun FilterPills(state: NotesUiState, onFilter: (NotesFilter) -> Unit) {
    val filters = buildList {
        if (state.hasChecklists) add(NotesFilter.Checklists)
        if (state.hasReminders) add(NotesFilter.WithReminder)
        state.labels.forEach { add(NotesFilter.Label(it)) }
        if (state.hasPinned) add(NotesFilter.Pinned)
        state.colors.forEach { add(NotesFilter.Color(it)) }
    }
    if (filters.isEmpty()) return
    PillRow(modifier = Modifier.padding(bottom = 8.dp)) {
        items(listOf(NotesFilter.All) + filters) { filter ->
            val selected = state.filter == filter
            FilterPill(
                label = filter.label(),
                selected = selected,
                onClick = { onFilter(if (selected) NotesFilter.All else filter) },
                dot = (filter as? NotesFilter.Color)?.let { OzerTheme.noteTint(it.id).container },
            )
        }
    }
}

@Composable
private fun NotesFilter.label(): String = when (this) {
    NotesFilter.All -> stringResource(R.string.notes_filter_all)
    NotesFilter.Checklists -> stringResource(R.string.notes_filter_checklists)
    NotesFilter.WithReminder -> stringResource(R.string.notes_filter_reminders)
    NotesFilter.Pinned -> stringResource(R.string.notes_filter_pinned)
    is NotesFilter.Label -> name
    is NotesFilter.Color -> stringResource(noteColorName(id))
}

/** The notes in two columns, each card as high as its note, or in one with the first lines of each. */
@Composable
private fun NoteCards(state: NotesUiState, onOpen: (Note) -> Unit, now: LocalDateTime, zone: ZoneId) {
    val tomorrow = stringResource(R.string.time_tomorrow)
    LazyVerticalStaggeredGrid(
        columns = StaggeredGridCells.Fixed(if (state.asList) 1 else 2),
        contentPadding = PaddingValues(
            start = OzerTheme.spacing.screen,
            end = OzerTheme.spacing.screen,
            top = 2.dp,
            bottom = 88.dp,
        ),
        verticalItemSpacing = 10.dp,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        items(state.notes, key = { it.id }) { note ->
            NoteCard(
                note = note,
                onClick = { onOpen(note) },
                modifier = Modifier.animateItem(),
                maxLines = if (state.asList) 3 else 8,
                items = state.items[note.id].orEmpty(),
                labels = state.labelsByNote[note.id].orEmpty(),
                reminder = state.reminders[note.id]?.let {
                    HebrewDates.relative(LocalDateTime.ofInstant(Instant.ofEpochMilli(it), zone), now, tomorrow)
                },
            )
        }
    }
}

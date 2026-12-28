package io.github.efrul.ozersheli.ui.notes

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FabPosition
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.data.model.Note
import io.github.efrul.ozersheli.data.model.NoteItem
import io.github.efrul.ozersheli.data.repo.NotesRepository
import io.github.efrul.ozersheli.designsystem.component.FilterPill
import io.github.efrul.ozersheli.designsystem.component.GroupTitle
import io.github.efrul.ozersheli.designsystem.component.PillRow
import io.github.efrul.ozersheli.designsystem.component.SearchPill
import io.github.efrul.ozersheli.designsystem.component.rowDetailStyle
import io.github.efrul.ozersheli.designsystem.component.twoTilesFit
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.platform.HebrewDates
import io.github.efrul.ozersheli.ui.addressedString
import io.github.efrul.ozersheli.ui.common.ActionIcon
import io.github.efrul.ozersheli.ui.common.EmptyState
import io.github.efrul.ozersheli.ui.common.FloatingTools
import io.github.efrul.ozersheli.ui.common.MenuItem
import io.github.efrul.ozersheli.ui.common.OzerMenu
import io.github.efrul.ozersheli.ui.common.OzerSnackbarHost
import io.github.efrul.ozersheli.ui.common.Selection
import io.github.efrul.ozersheli.ui.common.SelectionTopBar
import io.github.efrul.ozersheli.ui.common.TOOLS_ROOM
import io.github.efrul.ozersheli.ui.common.Tool
import io.github.efrul.ozersheli.ui.common.rememberSelection
import io.github.efrul.ozersheli.ui.common.screenTools
import io.github.efrul.ozersheli.ui.lists.NameDialog
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/** What the notes screen does with notes and lists that were chosen, one or several, and with the items of a list. */
interface NotesActions {
    fun pin(notes: List<Note>, pinned: Boolean) = Unit

    fun color(notes: List<Note>, color: String?) = Unit

    fun label(notes: List<Note>, label: String, on: Boolean) = Unit

    /** Calls a label by another name, or without one deletes it, in every note that has it. */
    fun changeLabel(from: String, to: String?) = Unit

    /** Puts the notes away in the archive, or takes them out. */
    fun archive(notes: List<Note>, on: Boolean) = Unit

    /** Throws the notes in the trash. */
    fun delete(notes: List<Note>) = Unit

    /** Takes the notes out of the trash. */
    fun takeOut(notes: List<Note>) = Unit

    fun deleteForever(notes: List<Note>) = Unit

    fun emptyTrash() = Unit

    /** Checks a row of a list, or takes its mark away, in its card. */
    fun check(row: NoteItem, done: Boolean) = Unit
}

/** For pictures and tests. */
private object NoNotesActions : NotesActions

/**
 * The notes and the lists, in one place (docs/design/screens.md §4): the search pill (with a microphone) and a button that
 * switches between two columns and one, pills that filter, which a swipe to the side goes between ([FilterPages]), and a
 * card for each, the pinned ones first. The archive and the trash are pills too, at their end. A long press chooses cards, and the tools for them float at the bottom
 * ([ChosenTools]). "+" makes a note or a list, whose name is asked for; with [startCreating] it is asked for at once.
 *
 * [allLabels] are the labels that can be put on the chosen notes.
 *
 * "Back" goes from what a search or a pill left of them to where the screen opened ([home]: all of them, or the lists),
 * and only from there out of the screen.
 */
@Composable
fun NotesScreen(
    state: NotesUiState,
    onQueryChange: (String) -> Unit,
    onOpen: (Note) -> Unit,
    onNew: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    /** Opens a list, to add to it. */
    onAdd: (Note) -> Unit = {},
    onNewList: (String) -> Unit = {},
    startCreating: Boolean = false,
    home: NotesFilter = NotesFilter.All,
    actions: NotesActions = NoNotesActions,
    allLabels: List<String> = emptyList(),
    onFilter: (NotesFilter) -> Unit = {},
    onToggleLayout: () -> Unit = {},
    listening: Boolean = false,
    onStopListening: () -> Unit = {},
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
    val some = listening || state.query.isNotEmpty() || state.filter != home
    val back = {
        when {
            listening -> onStopListening()
            state.query.isNotEmpty() -> onQueryChange("")
            state.filter != home -> onFilter(home)
            else -> onBack()
        }
    }
    BackHandler(enabled = some, onBack = back)
    var naming by rememberSaveable { mutableStateOf(startCreating) }
    val selection = rememberSelection(state.filter.toString())
    val shown = state.shownIn(state.filter)
    val chosen = if (selection.on) shown.filter { it.id in selection } else emptyList()
    Scaffold(
        modifier = modifier,
        topBar = {
            if (selection.on) {
                SelectionTopBar(selection, chosen.size) {
                    ActionIcon(
                        icon = OzerIcons.SelectAll,
                        description = stringResource(R.string.selection_all),
                        onClick = { selection.toggleAll(shown.map { it.id }) },
                    )
                }
            } else {
                NotesTopBar(
                    query = state.query,
                    onQueryChange = onQueryChange,
                    onBack = back,
                    asList = state.asList,
                    onToggleLayout = onToggleLayout,
                    listening = listening,
                    onMic = onMic,
                )
            }
        },
        snackbarHost = { OzerSnackbarHost(snackbar) },
        floatingActionButton = {
            when {
                selection.on -> ChosenTools(chosen, state, allLabels, actions, onDone = selection::end)

                // What is new is in neither the archive nor the trash.
                state.filter != NotesFilter.Trash && state.filter != NotesFilter.Archived ->
                    AddButton(state.filter, onNote = onNew, onList = { naming = true })
            }
        },
        floatingActionButtonPosition = if (selection.on) FabPosition.Center else FabPosition.End,
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            FilterPills(state, onFilter)
            // While cards are chosen, the tools are for those of one pill.
            FilterPages(state, onFilter, Modifier.weight(1f), swipes = !selection.on) { filter ->
                val there = state.shownIn(filter)
                when {
                    state.loading -> Unit

                    there.isEmpty() && state.query.isBlank() && filter == NotesFilter.All -> EmptyState(
                        icon = OzerIcons.Note,
                        title = stringResource(R.string.notes_empty_title),
                        body = stringResource(R.string.notes_empty_body),
                        actionLabel = stringResource(R.string.notes_new),
                        onAction = onNew,
                    )

                    there.isEmpty() && state.query.isBlank() && filter == NotesFilter.Lists -> EmptyState(
                        icon = OzerIcons.Checklist,
                        title = stringResource(R.string.lists_empty_title),
                        body = stringResource(R.string.lists_empty_body),
                        actionLabel = stringResource(R.string.lists_new),
                        onAction = { naming = true },
                    )

                    there.isEmpty() -> EmptyState(
                        icon = OzerIcons.Search,
                        title = stringResource(R.string.notes_no_results),
                        body = stringResource(R.string.notes_no_results_body),
                    )

                    else -> Cards(state, filter, selection, onOpen, onAdd, actions, now, zone)
                }
            }
        }
    }
    if (naming) {
        NameDialog(
            title = stringResource(R.string.lists_new),
            initial = "",
            onDone = { name ->
                naming = false
                onNewList(name)
            },
            onDismiss = { naming = false },
        )
    }
}

/** "+": a note or a list, or at once the one that the pill above is about. */
@Composable
private fun AddButton(filter: NotesFilter, onNote: () -> Unit, onList: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val either = filter == NotesFilter.All || filter == NotesFilter.Pinned
    Box {
        FloatingActionButton(
            onClick = {
                when {
                    either -> menu = true
                    filter == NotesFilter.Lists -> onList()
                    else -> onNote()
                }
            },
            shape = RoundedCornerShape(18.dp),
        ) {
            val adds = when {
                either -> R.string.notes_add
                filter == NotesFilter.Lists -> R.string.lists_new
                else -> R.string.notes_new
            }
            Icon(painterResource(OzerIcons.Add), contentDescription = stringResource(adds))
        }
        OzerMenu(open = menu, onDismiss = { menu = false }) {
            MenuItem(stringResource(R.string.notes_new), OzerIcons.Note) {
                menu = false
                onNote()
            }
            MenuItem(stringResource(R.string.lists_new), OzerIcons.Checklist) {
                menu = false
                onList()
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
            query = query,
            onQuery = onQueryChange,
            keepTrailing = listening,
            placeholder = stringResource(if (listening) R.string.notes_search_listening else R.string.notes_search),
            label = stringResource(if (listening) R.string.notes_search_listening else R.string.notes_search_label),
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
 * A page for each of the pills, in their order: a swipe to the side goes to the one beside it, with the page under the
 * finger, and its pill is chosen. A pill that is tapped brings its page. [page] draws one.
 */
@Composable
private fun FilterPages(
    state: NotesUiState,
    onFilter: (NotesFilter) -> Unit,
    modifier: Modifier,
    swipes: Boolean,
    page: @Composable (NotesFilter) -> Unit,
) {
    val filters by rememberUpdatedState(state.filters)
    val at = filters.indexOf(state.filter).coerceAtLeast(0)
    val pages = rememberPagerState(initialPage = at) { filters.size }
    val choose by rememberUpdatedState { to: NotesFilter -> if (to != state.filter) onFilter(to) }
    // Only a finger chooses: a page that moved because a pill was added or tapped changes nothing.
    var swiped by remember { mutableStateOf(false) }
    LaunchedEffect(pages) {
        pages.interactionSource.interactions.collect { if (it is DragInteraction.Start) swiped = true }
    }
    LaunchedEffect(pages) {
        snapshotFlow { pages.settledPage to pages.isScrollInProgress }.collect { (settled, moving) ->
            if (swiped && !moving) {
                swiped = false
                filters.getOrNull(settled)?.let(choose)
            }
        }
    }
    var shown by remember { mutableStateOf(state.filter) }
    LaunchedEffect(state.filter, at) {
        // The same pill in another place, as when the first list is made, is not something to see.
        if (shown == state.filter) pages.scrollToPage(at) else pages.animateScrollToPage(at)
        shown = state.filter
    }
    HorizontalPager(
        state = pages,
        modifier = modifier,
        verticalAlignment = Alignment.Top,
        userScrollEnabled = swipes,
        key = { filters.getOrNull(it)?.toString() ?: it },
    ) { index -> filters.getOrNull(index)?.let { page(it) } }
}

/** The pills of [NotesUiState.filters]. A chosen one turns off. With nothing but "הכול" there is no row. */
@Composable
private fun FilterPills(state: NotesUiState, onFilter: (NotesFilter) -> Unit) {
    val pills = state.filters
    if (pills.size < 2) return
    PillRow(Modifier.padding(bottom = 8.dp), chosen = pills.indexOf(state.filter)) {
        items(pills) { filter ->
            val selected = state.filter == filter
            FilterPill(
                label = filter.label(),
                selected = selected,
                onClick = { onFilter(if (selected) NotesFilter.All else filter) },
                icon = when (filter) {
                    NotesFilter.Archived -> OzerIcons.Archive
                    NotesFilter.Trash -> OzerIcons.Delete
                    else -> null
                },
                dot = (filter as? NotesFilter.Color)?.let { OzerTheme.noteTint(it.id).container },
            )
        }
    }
}

@Composable
private fun NotesFilter.label(): String = when (this) {
    NotesFilter.All -> stringResource(R.string.notes_filter_all)
    NotesFilter.Lists -> stringResource(R.string.notes_filter_lists)
    NotesFilter.Notes -> stringResource(R.string.notes_filter_notes)
    NotesFilter.WithReminder -> stringResource(R.string.notes_filter_reminders)
    NotesFilter.Pinned -> stringResource(R.string.notes_filter_pinned)
    is NotesFilter.Label -> name
    is NotesFilter.Color -> stringResource(noteColorName(id))
    NotesFilter.Archived -> stringResource(R.string.notes_filter_archive)
    NotesFilter.Trash -> stringResource(R.string.notes_filter_trash)
}

/** The cards in two columns, each as high as what is in it, or in one with the first lines of each. */
@Composable
private fun Cards(
    state: NotesUiState,
    filter: NotesFilter,
    selection: Selection,
    onOpen: (Note) -> Unit,
    onAdd: (Note) -> Unit,
    actions: NotesActions,
    now: LocalDateTime,
    zone: ZoneId,
) {
    val tomorrow = stringResource(R.string.time_tomorrow)
    val ofNote: @Composable (Note, Modifier) -> Unit = { note, modifier ->
        NoteCard(
            note = note,
            onClick = { if (selection.on) selection.toggle(note.id) else onOpen(note) },
            modifier = modifier,
            maxLines = if (state.asList) LINES_IN_ONE else 8,
            items = state.items[note.id].orEmpty(),
            labels = state.labelsByNote[note.id].orEmpty(),
            reminder = state.reminders[note.id]?.let {
                HebrewDates.relative(LocalDateTime.ofInstant(Instant.ofEpochMilli(it), zone), now, tomorrow)
            },
            chosen = (note.id in selection).takeIf { selection.on },
            onPick = { selection.start(note.id) }.takeIf { !selection.on },
            onCheck = { row: NoteItem -> actions.check(row, !row.done) }.takeIf { filter != NotesFilter.Trash },
            onAdd = { onAdd(note) }.takeIf { filter != NotesFilter.Trash },
        )
    }
    // With a very large font on a small screen, half of the width breaks words in the middle.
    LazyVerticalStaggeredGrid(
        columns = StaggeredGridCells.Fixed(if (state.asList || !twoTilesFit()) 1 else 2),
        contentPadding = PaddingValues(
            start = OzerTheme.spacing.screen,
            end = OzerTheme.spacing.screen,
            top = 2.dp,
            bottom = TOOLS_ROOM,
        ),
        verticalItemSpacing = 10.dp,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        if (filter == NotesFilter.Trash && !selection.on) {
            item(key = "about", span = StaggeredGridItemSpan.FullLine) { AboutTrash(actions::emptyTrash) }
        }
        items(state.pages[filter].orEmpty(), key = { it.id }, contentType = { it.checklist }) { note ->
            ofNote(note, Modifier.animateItem())
        }
        if (filter == NotesFilter.All && state.foundInArchive.isNotEmpty()) {
            item(key = "archive", span = StaggeredGridItemSpan.FullLine) {
                GroupTitle(stringResource(R.string.notes_in_archive), inset = false)
            }
            items(state.foundInArchive, key = { it.id }) { note -> ofNote(note, Modifier.animateItem()) }
        }
    }
}

/** How long a note stays in the trash, and a button that empties it, after a question. */
@Composable
private fun AboutTrash(onEmpty: () -> Unit) {
    var asking by rememberSaveable { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.surfaceContainer, OzerTheme.shapes.card)
            .padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = stringResource(R.string.notes_trash_about, NotesRepository.TRASH_DAYS),
            style = rowDetailStyle,
            color = colors.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = { asking = true }) { Text(stringResource(R.string.notes_trash_empty)) }
    }
    if (asking) {
        DeleteForeverPanel(
            title = stringResource(R.string.notes_trash_empty_title),
            body = stringResource(R.string.notes_trash_empty_body),
            onDelete = {
                asking = false
                onEmpty()
            },
            onDismiss = { asking = false },
        )
    }
}

/**
 * What is done to the notes and the lists that are [chosen]. Among all of them: pinning, a color, labels, the archive and
 * the trash; in the archive: taking them out, and the trash; in the trash: taking them out, and deleting for good.
 */
@Composable
private fun ChosenTools(
    chosen: List<Note>,
    state: NotesUiState,
    allLabels: List<String>,
    actions: NotesActions,
    onDone: () -> Unit,
) {
    var palette by rememberSaveable { mutableStateOf(false) }
    var labels by rememberSaveable { mutableStateOf(false) }
    var asking by rememberSaveable { mutableStateOf(false) }
    val any = chosen.isNotEmpty()
    val tray = palette && any
    BackHandler(enabled = tray) { palette = false }
    fun does(what: () -> Unit) {
        what()
        onDone()
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (tray) {
            ColorTray(chosen.map { it.color }, screenTools, onSelect = { does { actions.color(chosen, it) } })
        }
        FloatingTools {
            when {
                state.filter == NotesFilter.Trash -> {
                    Tool(
                        icon = OzerIcons.TakeOut,
                        label = stringResource(R.string.notes_take_out),
                        on = null,
                        onClick = { does { actions.takeOut(chosen) } },
                        enabled = any,
                    )
                    Tool(
                        icon = OzerIcons.DeleteForever,
                        label = stringResource(R.string.notes_delete_forever),
                        on = null,
                        onClick = { asking = true },
                        enabled = any,
                    )
                    return@FloatingTools
                }

                else -> {
                    val pinned = any && chosen.all { it.pinned }
                    val archived = any && chosen.all { it.archivedAt != null }
                    if (!archived) {
                        Tool(
                            icon = if (pinned) OzerIcons.PinFilled else OzerIcons.Pin,
                            label = stringResource(if (pinned) R.string.notes_unpin else R.string.notes_pin),
                            on = null,
                            onClick = { does { actions.pin(chosen, !pinned) } },
                            enabled = any,
                        )
                    }
                    Tool(
                        icon = OzerIcons.Palette,
                        label = stringResource(R.string.note_color_tool),
                        on = palette,
                        onClick = { palette = !palette },
                        enabled = any,
                    )
                    Tool(
                        icon = OzerIcons.Label,
                        label = stringResource(R.string.note_labels),
                        on = null,
                        onClick = { labels = true },
                        enabled = any,
                    )
                    Tool(
                        icon = if (archived) OzerIcons.Unarchive else OzerIcons.Archive,
                        label = stringResource(if (archived) R.string.notes_unarchive else R.string.notes_archive),
                        on = null,
                        onClick = { does { actions.archive(chosen, !archived) } },
                        enabled = any,
                    )
                    Tool(
                        icon = OzerIcons.Delete,
                        label = stringResource(R.string.action_delete),
                        on = null,
                        onClick = { does { actions.delete(chosen) } },
                        enabled = any,
                    )
                }
            }
        }
    }
    if (labels) {
        val now = chosen.map { state.labelsByNote[it.id].orEmpty() }
        LabelPanel(
            labels = allLabels,
            state = { stateOf(it, now) },
            onLabel = { label, on -> actions.label(chosen, label, on) },
            onChange = actions::changeLabel,
            onDismiss = {
                labels = false
                onDone()
            },
        )
    }
    if (asking) {
        DeleteForeverPanel(
            title = pluralStringResource(R.plurals.notes_delete_forever_several, chosen.size, chosen.size),
            body = pluralStringResource(R.plurals.notes_delete_forever_several_body, chosen.size),
            onDelete = {
                asking = false
                does { actions.deleteForever(chosen) }
            },
            onDismiss = { asking = false },
        )
    }
}

/** How much of a card is shown in one column: the lines of a note, the rows of a list. */
private const val LINES_IN_ONE = 3

package io.github.efrul.ozersheli.ui.notes

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.background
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
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.data.model.ListItem
import io.github.efrul.ozersheli.data.model.Note
import io.github.efrul.ozersheli.data.model.NoteItem
import io.github.efrul.ozersheli.data.model.TaskList
import io.github.efrul.ozersheli.data.model.TaskListWithItems
import io.github.efrul.ozersheli.data.repo.NotesRepository
import io.github.efrul.ozersheli.designsystem.component.FilterPill
import io.github.efrul.ozersheli.designsystem.component.GroupTitle
import io.github.efrul.ozersheli.designsystem.component.PillRow
import io.github.efrul.ozersheli.designsystem.component.SearchPill
import io.github.efrul.ozersheli.designsystem.component.rowDetailStyle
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
import io.github.efrul.ozersheli.ui.lists.ListCard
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

    fun pinLists(lists: List<TaskList>, pinned: Boolean) = Unit

    /** Deletes the lists for good: only notes have a trash. */
    fun deleteLists(lists: List<TaskList>) = Unit

    /** Checks an item of a list, or takes its mark away, in its card. */
    fun check(item: ListItem, done: Boolean) = Unit

    /** Checks a row of a note that is a checklist, or takes its mark away, in its card. */
    fun check(row: NoteItem, done: Boolean) = Unit
}

/** For pictures and tests. */
private object NoNotesActions : NotesActions

/**
 * The notes and the lists, in one place (docs/design/screens.md §4): the search pill (with a microphone) and a button that
 * switches between two columns and one, pills that filter, and a card for each, the pinned ones first. The archive and
 * the trash are pills too, at their end. A long press chooses cards, and the tools for them float at the bottom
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
    /** Opens a list, to add to it when the second is true. */
    onOpenList: (Long, Boolean) -> Unit = { _, _ -> },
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
    val shown = state.cards + state.foundInArchive.map { NotesCard.OfNote(it) }
    val chosen = if (selection.on) shown.filter { it.key in selection } else emptyList()
    Scaffold(
        modifier = modifier,
        topBar = {
            if (selection.on) {
                SelectionTopBar(selection, chosen.size) {
                    ActionIcon(
                        icon = OzerIcons.SelectAll,
                        description = stringResource(R.string.selection_all),
                        onClick = { selection.toggleAll(shown.map { it.key }) },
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
            when {
                state.loading -> Unit

                shown.isEmpty() && state.query.isBlank() && state.filter == NotesFilter.All -> EmptyState(
                    icon = OzerIcons.Note,
                    title = stringResource(R.string.notes_empty_title),
                    body = stringResource(R.string.notes_empty_body),
                    actionLabel = stringResource(R.string.notes_new),
                    onAction = onNew,
                )

                shown.isEmpty() && state.query.isBlank() && state.filter == NotesFilter.Lists -> EmptyState(
                    icon = OzerIcons.Checklist,
                    title = stringResource(R.string.lists_empty_title),
                    body = stringResource(R.string.lists_empty_body),
                    actionLabel = stringResource(R.string.lists_new),
                    onAction = { naming = true },
                )

                shown.isEmpty() -> EmptyState(
                    icon = OzerIcons.Search,
                    title = stringResource(R.string.notes_no_results),
                    body = stringResource(R.string.notes_no_results_body),
                )

                // Each filter starts from its first note, wherever the one before it was scrolled to.
                else -> key(state.filter) {
                    Cards(state, selection, onOpen, onOpenList, actions, now, zone)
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
 * "הכול", "רשימות" and "פתקים" (while there are both), "עם תזכורת", a pill for each label, "מוצמדים" and a pill for each
 * color in use (the design review, D10), and then "ארכיון" and "אשפה", each only when something is there. A chosen pill
 * turns off. Without any of them there is no row.
 */
@Composable
private fun FilterPills(state: NotesUiState, onFilter: (NotesFilter) -> Unit) {
    val filters = buildList {
        // The one that is chosen is there also when the other is empty.
        if (state.hasLists || state.filter == NotesFilter.Lists) add(NotesFilter.Lists)
        if (state.hasBoth || state.filter == NotesFilter.Notes) add(NotesFilter.Notes)
        if (state.hasReminders) add(NotesFilter.WithReminder)
        state.labels.forEach { add(NotesFilter.Label(it)) }
        if (state.hasPinned) add(NotesFilter.Pinned)
        state.colors.forEach { add(NotesFilter.Color(it)) }
        if (state.hasArchived) add(NotesFilter.Archived)
        if (state.hasTrashed) add(NotesFilter.Trash)
    }
    if (filters.isEmpty()) return
    val pills = listOf(NotesFilter.All) + filters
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
    selection: Selection,
    onOpen: (Note) -> Unit,
    onOpenList: (Long, Boolean) -> Unit,
    actions: NotesActions,
    now: LocalDateTime,
    zone: ZoneId,
) {
    val tomorrow = stringResource(R.string.time_tomorrow)
    val ofList: @Composable (TaskListWithItems, Long, Modifier) -> Unit = { list, key, modifier ->
        ListCard(
            list = list,
            onOpen = { if (selection.on) selection.toggle(key) else onOpenList(list.list.id, false) },
            onAdd = { onOpenList(list.list.id, true) },
            onCheck = { actions.check(it, !it.done) },
            modifier = modifier,
            maxRows = if (state.asList) LIST_ROWS else CARD_ROWS,
            chosen = (key in selection).takeIf { selection.on },
            onPick = { selection.start(key) }.takeIf { !selection.on },
        )
    }
    val ofNote: @Composable (Note, Modifier) -> Unit = { note, modifier ->
        NoteCard(
            note = note,
            onClick = { if (selection.on) selection.toggle(note.id) else onOpen(note) },
            modifier = modifier,
            maxLines = if (state.asList) LIST_ROWS else 8,
            items = state.items[note.id].orEmpty(),
            labels = state.labelsByNote[note.id].orEmpty(),
            reminder = state.reminders[note.id]?.let {
                HebrewDates.relative(LocalDateTime.ofInstant(Instant.ofEpochMilli(it), zone), now, tomorrow)
            },
            chosen = (note.id in selection).takeIf { selection.on },
            onPick = { selection.start(note.id) }.takeIf { !selection.on },
            onCheck = { row: NoteItem -> actions.check(row, !row.done) }.takeIf { state.filter != NotesFilter.Trash },
        )
    }
    // With a very large font on a small screen, half of the width breaks words in the middle.
    val room = LocalConfiguration.current.screenWidthDp / LocalDensity.current.fontScale
    LazyVerticalStaggeredGrid(
        columns = StaggeredGridCells.Fixed(if (state.asList || room < TWO_CARDS) 1 else 2),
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
        if (state.filter == NotesFilter.Trash && !selection.on) {
            item(key = "about", span = StaggeredGridItemSpan.FullLine) { AboutTrash(actions::emptyTrash) }
        }
        items(state.cards, key = { it.key }, contentType = { it is NotesCard.OfList }) { card ->
            when (card) {
                is NotesCard.OfNote -> ofNote(card.note, Modifier.animateItem())
                is NotesCard.OfList -> ofList(card.list, card.key, Modifier.animateItem())
            }
        }
        if (state.foundInArchive.isNotEmpty()) {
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
 * What is done to the [cards] that are chosen. Among all of them: pinning, a color, labels, the archive and the trash; in
 * the archive: taking them out, and the trash; in the trash: taking them out, and deleting for good. Lists are only
 * pinned and deleted, for good and after a question, so with a list among the chosen there is no other tool.
 */
@Composable
private fun ChosenTools(
    cards: List<NotesCard>,
    state: NotesUiState,
    allLabels: List<String>,
    actions: NotesActions,
    onDone: () -> Unit,
) {
    var palette by rememberSaveable { mutableStateOf(false) }
    var labels by rememberSaveable { mutableStateOf(false) }
    var asking by rememberSaveable { mutableStateOf(false) }
    val chosen = cards.filterIsInstance<NotesCard.OfNote>().map { it.note }
    val lists = cards.filterIsInstance<NotesCard.OfList>().map { it.list.list }
    val any = cards.isNotEmpty()
    // A list that is chosen too has no color.
    val tray = palette && any && lists.isEmpty()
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
                    val pinned = any && cards.all { it.pinned }
                    val archived = any && lists.isEmpty() && chosen.all { it.archivedAt != null }
                    if (!archived) {
                        Tool(
                            icon = if (pinned) OzerIcons.PinFilled else OzerIcons.Pin,
                            label = stringResource(if (pinned) R.string.notes_unpin else R.string.notes_pin),
                            on = null,
                            onClick = {
                                does {
                                    if (chosen.isNotEmpty()) actions.pin(chosen, !pinned)
                                    if (lists.isNotEmpty()) actions.pinLists(lists, !pinned)
                                }
                            },
                            enabled = any,
                        )
                    }
                    if (lists.isEmpty()) {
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
                    }
                    Tool(
                        icon = OzerIcons.Delete,
                        label = stringResource(R.string.action_delete),
                        on = null,
                        onClick = { if (lists.isEmpty()) does { actions.delete(chosen) } else asking = true },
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
    if (asking && lists.isNotEmpty()) {
        val gone = pluralStringResource(R.plurals.lists_delete_body, lists.size)
        DeleteForeverPanel(
            title = pluralStringResource(R.plurals.lists_delete_title, lists.size, lists.size),
            body = if (chosen.isEmpty()) gone else gone + " " + stringResource(R.string.lists_delete_notes_too),
            onDelete = {
                asking = false
                does {
                    actions.deleteLists(lists)
                    if (chosen.isNotEmpty()) actions.delete(chosen)
                }
            },
            onDismiss = { asking = false },
        )
    } else if (asking) {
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
private const val LIST_ROWS = 3

/** The least width of a screen, in dp for a font of the usual size, that has room for two cards side by side. */
private const val TWO_CARDS = 200f

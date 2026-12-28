package io.github.efrul.ozersheli.ui.notes

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.data.model.Note
import io.github.efrul.ozersheli.data.model.NoteItem
import io.github.efrul.ozersheli.data.model.Reminder
import io.github.efrul.ozersheli.data.repo.HebrewText
import io.github.efrul.ozersheli.executors.NoteTrash
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * A filter chip of the notes screen (the design review, D10): all notes and lists, the lists, the notes, notes with a
 * reminder, one label, the pinned ones, or one color; and the two places that are not among all notes, the archive and
 * the trash.
 */
sealed interface NotesFilter {
    data object All : NotesFilter

    /** What has boxes to check: the lists, and the notes that are checklists. */
    data object Lists : NotesFilter

    /** The notes without the lists. */
    data object Notes : NotesFilter

    data object WithReminder : NotesFilter

    data class Label(val name: String) : NotesFilter

    data object Pinned : NotesFilter

    data class Color(val id: String) : NotesFilter

    /** The notes that were put away. */
    data object Archived : NotesFilter

    /** The notes that were thrown out, until they are deleted for good. */
    data object Trash : NotesFilter
}

data class NotesUiState(
    /** The notes and the lists of each filter there is something for, in the order of the pills. */
    val pages: Map<NotesFilter, List<Note>> = emptyMap(),
    /** What a search among all notes found in the archive, under the others of "הכול". */
    val foundInArchive: List<Note> = emptyList(),
    val query: String = "",
    val loading: Boolean = true,
    val filter: NotesFilter = NotesFilter.All,
    /** A list rather than a grid (the toggle in the top bar, D30). */
    val asList: Boolean = false,
    /** Each note's checklist rows and labels, by note id, for the cards. */
    val items: Map<Long, List<NoteItem>> = emptyMap(),
    val labelsByNote: Map<Long, List<String>> = emptyMap(),
    /** When each note's reminder is due, by note id, while it is pending. */
    val reminders: Map<Long, Long> = emptyMap(),
) {
    /** What there is of [filter]. */
    val notes: List<Note> get() = pages[filter].orEmpty()

    /** What is shown on the page of [filter]: its notes, and for a search among all of them, what it found in the archive. */
    fun shownIn(filter: NotesFilter): List<Note> =
        pages[filter].orEmpty() + if (filter == NotesFilter.All) foundInArchive else emptyList()

    /**
     * The pills, and the pages behind them: "הכול", "רשימות" and "פתקים" (while there are both), "עם תזכורת", one for each
     * label, "מוצמדים" and one for each color in use (the design review, D10), and then "ארכיון" and "אשפה", each only
     * when something is there. The one that is chosen is there also when nothing is in it.
     */
    val filters: List<NotesFilter> = pages.keys.toList().let {
        if (filter in
            it
        ) {
            it
        } else {
            listOf(NotesFilter.All, filter).distinct()
        }
    }

    companion object {
        /**
         * [notes], the lists among them, searched for [query] (the Hebrew normalized text of title, body, rows and labels) and
         * filtered by [filter]; the [archived] and the [trashed] have a filter each. [texts] keeps those texts from one
         * letter of the query to the next.
         */
        fun build(
            notes: List<Note>,
            query: String,
            filter: NotesFilter,
            asList: Boolean,
            items: Map<Long, List<NoteItem>> = emptyMap(),
            labels: Map<Long, List<String>> = emptyMap(),
            pending: List<Reminder> = emptyList(),
            archived: List<Note> = emptyList(),
            trashed: List<Note> = emptyList(),
            texts: NoteTexts = NoteTexts(),
        ): NotesUiState {
            val key = HebrewText.normalize(query)
            fun List<Note>.searched() = if (key.isEmpty()) {
                this
            } else {
                filter { note -> texts.of(note, items[note.id].orEmpty(), labels[note.id].orEmpty()).contains(key) }
            }
            val ids = notes.mapTo(HashSet()) { it.id }
            val inUse = labels.filterKeys(ids::contains).values.flatten().distinct().sorted()
            val colors = notes.mapNotNull { it.color }.distinct()
                .sortedBy { NOTE_COLORS.indexOf(it).takeIf { at -> at >= 0 } ?: NOTE_COLORS.size }
            // A filter on what no note has any more shows all notes. The lists are a place of their own, also empty.
            val active = when {
                filter == NotesFilter.Notes && notes.all { it.checklist } -> NotesFilter.All
                filter is NotesFilter.Color && filter.id !in colors -> NotesFilter.All
                filter is NotesFilter.Label && filter.name !in inUse -> NotesFilter.All
                filter == NotesFilter.Archived && archived.isEmpty() -> NotesFilter.All
                filter == NotesFilter.Trash && trashed.isEmpty() -> NotesFilter.All
                else -> filter
            }
            val found = notes.searched()
            val pages = LinkedHashMap<NotesFilter, List<Note>>()
            fun page(of: NotesFilter, there: Boolean, notes: List<Note>) {
                if (there || of == active) pages[of] = notes
            }
            val (lists, texts) = notes.partition { it.checklist }
            page(NotesFilter.All, true, found)
            page(NotesFilter.Lists, lists.isNotEmpty(), found.filter { it.checklist })
            page(NotesFilter.Notes, lists.isNotEmpty() && texts.isNotEmpty(), found.filterNot { it.checklist })
            val reminding = notes.any { it.reminderId != null }
            page(NotesFilter.WithReminder, reminding, found.filter { it.reminderId != null })
            for (label in inUse) page(NotesFilter.Label(label), true, found.filter { label in labels[it.id].orEmpty() })
            page(NotesFilter.Pinned, notes.any { it.pinned }, found.filter { it.pinned })
            for (color in colors) page(NotesFilter.Color(color), true, found.filter { it.color == color })
            page(NotesFilter.Archived, archived.isNotEmpty(), archived.searched())
            page(NotesFilter.Trash, trashed.isNotEmpty(), trashed.searched())
            return NotesUiState(
                pages = pages,
                // One that is just being put away may be in both for a moment, and it has one card.
                foundInArchive = if (key.isEmpty()) emptyList() else archived.filter { it.id !in ids }.searched(),
                query = query,
                loading = false,
                filter = active,
                asList = asList,
                items = items,
                labelsByNote = labels,
                reminders = pending.associate { it.id to it.triggerAt }.let { due ->
                    (notes + archived).mapNotNull { note -> due[note.reminderId]?.let { note.id to it } }.toMap()
                },
            )
        }

        /** The note colors in the order of the editor's color row (ColorSchemes.noteTints). */
        val NOTE_COLORS = listOf(
            "primary", "secondary", "tertiary", "red", "orange", "yellow", "green", "teal", "blue", "purple", "pink",
        )
    }
}

/**
 * What the search reads of each note, normalized once for as long as it stays the same: with a few hundred of them, doing
 * it again for each letter typed takes longer than a frame.
 */
class NoteTexts {
    /** By the note's id, with what the text was made of. */
    private val known = HashMap<Long, Pair<Any, String>>()

    /** The title, the text and the labels of [note], and all of its [rows], checked or not. */
    fun of(note: Note, rows: List<NoteItem>, labels: List<String>): String {
        val source = Triple(note, rows, labels)
        known[note.id]?.let { (of, text) -> if (of == source) return text }
        val words = listOf(note.title, note.body) + rows.map { it.text } + labels
        return HebrewText.normalize(words.joinToString(" ")).also { known[note.id] = source to it }
    }
}

/** The notes and the lists; the screen opens on [start]. */
class NotesViewModel(private val graph: AppGraph, start: NotesFilter = NotesFilter.All) : ViewModel() {
    private val query = MutableStateFlow("")
    private val filter = MutableStateFlow(start)

    private val extras = combine(graph.notes.items, graph.notes.labels, graph.reminders.pending, ::Triple)
    private val away = combine(graph.notes.archived, graph.notes.trashed, ::Pair)
    private val shown = combine(query, filter, graph.settings.notesAsList, ::Triple)
    private val texts = NoteTexts()

    /** What was thrown out last, for [takeBack]. */
    private var thrown: NoteTrash.Thrown? = null

    val state: StateFlow<NotesUiState> = combine(
        graph.notes.notes,
        away,
        shown,
        extras,
    ) { notes, (archived, trashed), (query, filter, asList), (items, labels, pending) ->
        NotesUiState.build(notes, query, filter, asList, items, labels, pending, archived, trashed, texts)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), NotesUiState(filter = start))

    /** Every label there is, to put on notes; the state has those of the notes that are shown. */
    val allLabels: StateFlow<List<String>> = graph.notes.labels
        .map { byNote -> byNote.values.flatten().distinct().sorted() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    init {
        viewModelScope.launch { graph.notes.purge() }
    }

    fun setQuery(value: String) {
        query.value = value
    }

    fun setFilter(value: NotesFilter) {
        filter.value = value
    }

    fun setAsList(asList: Boolean) {
        viewModelScope.launch { graph.settings.setNotesAsList(asList) }
    }

    fun setPinned(notes: List<Note>, pinned: Boolean) = change { graph.notes.setPinned(notes.ids(), pinned) }

    fun setColor(notes: List<Note>, color: String?) = change { graph.notes.setColor(notes.ids(), color) }

    fun setLabel(notes: List<Note>, label: String, on: Boolean) = change { graph.notes.label(notes.ids(), label, on) }

    /** Calls a label by another name, or without one takes it away, on every note that has it. */
    fun changeLabel(from: String, to: String?) = change {
        if (to == null) graph.notes.deleteLabel(from) else graph.notes.renameLabel(from, to)
    }

    fun archive(notes: List<Note>, on: Boolean) = change {
        if (on) graph.notes.archive(notes.ids()) else graph.notes.unarchive(notes.ids())
    }

    /** Each of [notes] is again as it is here, after a change to them. */
    fun putBack(notes: List<Note>) = change { graph.notes.putBack(notes) }

    fun throwOut(notes: List<Note>) = change { thrown = graph.noteTrash.throwOut(notes.ids()) }

    /** Takes back the last [throwOut], reminders too. */
    fun takeBack() = change {
        thrown?.let { graph.noteTrash.takeBack(it) }
        thrown = null
    }

    fun takeOut(notes: List<Note>) = change { graph.notes.takeOut(notes.ids()) }

    fun deleteForever(notes: List<Note>) = change { notes.forEach { graph.notes.delete(it.id) } }

    fun emptyTrash() = change { graph.notes.emptyTrash() }

    fun check(row: NoteItem, done: Boolean) = change { graph.notes.setDone(row.id, done) }

    /** Gives [onReady] the list of this name, a new one when there is none. */
    fun newList(name: String, onReady: (Long) -> Unit) {
        if (name.isBlank()) return
        viewModelScope.launch { onReady(graph.lists.named(name).id) }
    }

    /**
     * One after another, as they were asked for: what undoes a change waits for it. Not in the screen's scope, since
     * "ביטול" is still shown after the screen was left.
     */
    private fun change(block: suspend () -> Unit) {
        graph.appScope.launch { changing.withLock { block() } }
    }

    private val changing = Mutex()

    private fun List<Note>.ids(): List<Long> = map { it.id }
}

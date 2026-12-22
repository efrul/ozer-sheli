package io.github.efrul.ozersheli.ui.notes

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.data.model.Note
import io.github.efrul.ozersheli.data.model.NoteItem
import io.github.efrul.ozersheli.data.model.Reminder
import io.github.efrul.ozersheli.data.repo.HebrewText
import io.github.efrul.ozersheli.ui.reminders.ReminderDraft
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * A filter chip of the notes screen (the design review, D10): all notes, checklists, notes with a reminder, one label,
 * the pinned ones, or one color.
 */
sealed interface NotesFilter {
    data object All : NotesFilter

    data object Checklists : NotesFilter

    data object WithReminder : NotesFilter

    data class Label(val name: String) : NotesFilter

    data object Pinned : NotesFilter

    data class Color(val id: String) : NotesFilter
}

data class NotesUiState(
    val notes: List<Note> = emptyList(),
    val query: String = "",
    val loading: Boolean = true,
    val filter: NotesFilter = NotesFilter.All,
    /** The colors that notes have, in the editor's order, for the filter chips. */
    val colors: List<String> = emptyList(),
    /** Whether any note is pinned: then there is a "מוצמדים" chip. */
    val hasPinned: Boolean = false,
    /** A list rather than a grid (the toggle in the top bar, D30). */
    val asList: Boolean = false,
    /** Each note's checklist rows and labels, by note id, for the cards. */
    val items: Map<Long, List<NoteItem>> = emptyMap(),
    val labelsByNote: Map<Long, List<String>> = emptyMap(),
    /** The labels in use, for their chips. */
    val labels: List<String> = emptyList(),
    val hasChecklists: Boolean = false,
    val hasReminders: Boolean = false,
    /** When each note's reminder is due, by note id, while it is pending. */
    val reminders: Map<Long, Long> = emptyMap(),
) {
    companion object {
        /**
         * [notes] searched for [query] (the Hebrew normalized text of title, body, rows and labels) and filtered by
         * [filter]. [texts] keeps those texts from one letter of the query to the next.
         */
        fun build(
            notes: List<Note>,
            query: String,
            filter: NotesFilter,
            asList: Boolean,
            items: Map<Long, List<NoteItem>> = emptyMap(),
            labels: Map<Long, List<String>> = emptyMap(),
            pending: List<Reminder> = emptyList(),
            texts: NoteTexts = NoteTexts(),
        ): NotesUiState {
            val key = HebrewText.normalize(query)
            val searched = if (key.isEmpty()) {
                notes
            } else {
                notes.filter { note ->
                    texts.of(note, items[note.id].orEmpty(), labels[note.id].orEmpty()).contains(key)
                }
            }
            val ids = notes.mapTo(HashSet()) { it.id }
            val inUse = labels.filterKeys(ids::contains).values.flatten().distinct().sorted()
            val colors = notes.mapNotNull { it.color }.distinct().sortedBy {
                NOTE_COLORS.indexOf(it).let { i ->
                    if (i <
                        0
                    ) {
                        Int.MAX_VALUE
                    } else {
                        i
                    }
                }
            }
            // A filter on a color or a label that no note has any more shows all notes.
            val active = when {
                filter is NotesFilter.Color && filter.id !in colors -> NotesFilter.All
                filter is NotesFilter.Label && filter.name !in inUse -> NotesFilter.All
                else -> filter
            }
            val shown = when (active) {
                NotesFilter.All -> searched
                NotesFilter.Checklists -> searched.filter { it.checklist }
                NotesFilter.WithReminder -> searched.filter { it.reminderId != null }
                is NotesFilter.Label -> searched.filter { active.name in labels[it.id].orEmpty() }
                NotesFilter.Pinned -> searched.filter { it.pinned }
                is NotesFilter.Color -> searched.filter { it.color == active.id }
            }
            return NotesUiState(
                notes = shown,
                query = query,
                loading = false,
                filter = active,
                colors = colors,
                hasPinned = notes.any { it.pinned },
                asList = asList,
                items = items,
                labelsByNote = labels,
                labels = inUse,
                hasChecklists = notes.any { it.checklist },
                hasReminders = notes.any { it.reminderId != null },
                reminders = pending.associate { it.id to it.triggerAt }.let { due ->
                    notes.mapNotNull { note -> due[note.reminderId]?.let { note.id to it } }.toMap()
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
 * What the search reads of each note, normalized once for as long as the note stays the same: with a few hundred notes,
 * doing it again for each letter typed takes longer than a frame.
 */
class NoteTexts {
    private data class Source(val note: Note, val rows: List<NoteItem>, val labels: List<String>)

    private val known = HashMap<Long, Pair<Source, String>>()

    fun of(note: Note, rows: List<NoteItem>, labels: List<String>): String {
        val source = Source(note, rows, labels)
        known[note.id]?.let { (of, text) -> if (of == source) return text }
        val words = listOf(note.title, note.body) + rows.map { it.text } + labels
        return HebrewText.normalize(words.joinToString(" ")).also { known[note.id] = source to it }
    }
}

class NotesViewModel(private val graph: AppGraph) : ViewModel() {
    private val query = MutableStateFlow("")
    private val filter = MutableStateFlow<NotesFilter>(NotesFilter.All)

    private val extras = combine(graph.notes.items, graph.notes.labels, graph.reminders.pending, ::Triple)
    private val texts = NoteTexts()

    val state: StateFlow<NotesUiState> = combine(
        graph.notes.notes,
        query,
        filter,
        graph.settings.notesAsList,
        extras,
    ) { notes, q, f, asList, (items, labels, pending) ->
        NotesUiState.build(notes, q, f, asList, items, labels, pending, texts)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), NotesUiState())

    fun setQuery(value: String) {
        query.value = value
    }

    fun setFilter(value: NotesFilter) {
        filter.value = value
    }

    fun setAsList(asList: Boolean) {
        viewModelScope.launch { graph.settings.setNotesAsList(asList) }
    }
}

/** The note being edited. id 0 = not saved yet. */
data class NoteDraft(
    val id: Long = 0,
    val title: String = "",
    val body: String = "",
    val color: String? = null,
    val pinned: Boolean = false,
    val loaded: Boolean = false,
    /** Checklist mode (docs/design/screens.md §4): [items] are its rows. */
    val checklist: Boolean = false,
    val items: List<NoteItem> = emptyList(),
    val labels: List<String> = emptyList(),
    /** The reminder on the note, while it is pending. */
    val reminder: Reminder? = null,
    /** What was typed is written in the database. */
    val saved: Boolean = true,
) {
    val isEmpty: Boolean
        get() = title.isBlank() && body.isBlank() && items.isEmpty() && labels.isEmpty() && reminder == null
}

/**
 * Edits one note with autosave: title, body, color and pin are written half a second after typing stops, and when
 * leaving. Checklist rows, labels and the reminder are written at once, on a note that is saved first if it is new.
 */
class NoteEditorViewModel(private val graph: AppGraph, noteId: Long) : ViewModel() {
    private val mutableDraft = MutableStateFlow(NoteDraft(id = noteId, loaded = noteId == 0L))
    val draft: StateFlow<NoteDraft> = mutableDraft.asStateFlow()

    /** Every label in use, for the suggestions when adding one. */
    val allLabels: StateFlow<List<String>> = graph.notes.labels
        .map { byNote -> byNote.values.flatten().distinct().sorted() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private var saveJob: Job? = null
    private var saved: Note? = null

    /** A new note is created once, even when two changes come before the first creation returns. */
    private val creating = Mutex()

    init {
        if (noteId != 0L) {
            viewModelScope.launch {
                val note = graph.notes.get(noteId)
                saved = note
                mutableDraft.value = note?.let {
                    NoteDraft(
                        id = it.id,
                        title = it.title,
                        body = it.body,
                        color = it.color,
                        pinned = it.pinned,
                        loaded = true,
                        checklist = it.checklist,
                        items = graph.notes.items(it.id),
                        labels = graph.notes.labels(it.id),
                        reminder = it.reminderId?.let { r -> graph.reminders.get(r) }?.takeUnless { r -> r.done },
                    )
                } ?: NoteDraft(loaded = true)
            }
        }
    }

    fun update(transform: (NoteDraft) -> NoteDraft) {
        mutableDraft.value = transform(mutableDraft.value).copy(saved = false)
        saveAfter(SAVE_DELAY_MS)
    }

    /** Writes what is not written yet, without waiting for a pause: the writing has ended. */
    fun saveNow() {
        if (!mutableDraft.value.saved) saveAfter(0)
    }

    private fun saveAfter(wait: Long) {
        saveJob?.cancel()
        saveJob = viewModelScope.launch {
            delay(wait)
            save()
            mutableDraft.value = mutableDraft.value.copy(saved = true)
        }
    }

    /** Checklist mode on or off: the lines of the body become rows, or the rows go back to the body. */
    fun setChecklist(on: Boolean) = withNote { id ->
        saveJob?.cancel()
        save()
        val note = graph.notes.setChecklist(id, on) ?: return@withNote
        saved = note
        mutableDraft.value = mutableDraft.value.copy(
            checklist = note.checklist,
            body = note.body,
            items = graph.notes.items(id),
            saved = true,
        )
    }

    /** Adds a row at the end; in checklist mode, dictation adds rows too. */
    fun addItem(text: String) = withNote { id ->
        val item = graph.notes.addItem(id, text) ?: return@withNote
        mutableDraft.value = mutableDraft.value.let { it.copy(items = it.items + item) }
    }

    /** A row's text or its check: shown at once, written in the background. */
    fun updateItem(item: NoteItem) {
        mutableDraft.value =
            mutableDraft.value.let { d -> d.copy(items = d.items.map { if (it.id == item.id) item else it }) }
        viewModelScope.launch { graph.notes.updateItem(item) }
    }

    fun deleteItem(item: NoteItem) {
        mutableDraft.value = mutableDraft.value.let { d -> d.copy(items = d.items.filterNot { it.id == item.id }) }
        viewModelScope.launch { graph.notes.deleteItem(item) }
    }

    fun addLabel(label: String) = setLabels(mutableDraft.value.labels + label.trim())

    fun removeLabel(label: String) = setLabels(mutableDraft.value.labels - label)

    private fun setLabels(labels: List<String>) = withNote { id ->
        val clean = labels.map { it.trim() }.filter { it.isNotEmpty() }.distinct().sorted()
        mutableDraft.value = mutableDraft.value.copy(labels = clean)
        graph.notes.setLabels(id, clean)
    }

    /** Dictated words, at the end of the body on a line of their own. */
    fun append(text: String) = update { d ->
        d.copy(body = if (d.body.isBlank()) text else d.body.trimEnd() + "\n" + text)
    }

    /**
     * Sets the reminder on the note, in place of the one it had: all of what the reminder dialog edits, its priority and
     * the rule of a yearly Hebrew one included (the dialog has worked out the rule).
     */
    fun setReminder(draft: ReminderDraft) = withNote { id ->
        val d = mutableDraft.value
        val instant = draft.at.atZone(graph.clock.zone).toInstant()
        val reminder = d.reminder?.let {
            graph.reminders.edit(
                it.id,
                draft.text,
                instant,
                draft.repeat,
                draft.priority,
                draft.hebrewRule,
                draft.alertStyle,
            )
        } ?: graph.reminders.create(
            draft.text,
            instant,
            draft.repeat,
            priority = draft.priority,
            hebrewRule = draft.hebrewRule,
            alertStyle = draft.alertStyle,
        )
        graph.reminderScheduler.schedule(reminder)
        saved = graph.notes.setReminder(id, reminder.id)
        mutableDraft.value = mutableDraft.value.copy(reminder = reminder)
    }

    /** Deletes the note's reminder; the note goes back to having none. */
    fun removeReminder() {
        val reminder = mutableDraft.value.reminder ?: return
        mutableDraft.value = mutableDraft.value.copy(reminder = null)
        saved = saved?.copy(reminderId = null)
        viewModelScope.launch {
            graph.reminderScheduler.cancel(reminder.id)
            graph.reminders.delete(reminder.id)
        }
    }

    fun delete(onDone: () -> Unit) {
        saveJob?.cancel()
        viewModelScope.launch {
            val id = mutableDraft.value.id
            if (id != 0L) graph.notes.delete(id)
            mutableDraft.value = NoteDraft(loaded = true)
            onDone()
        }
    }

    /** Runs [block] on the note's id, saving a new note first, so that rows, labels and a reminder have a note. */
    private fun withNote(block: suspend (Long) -> Unit) {
        viewModelScope.launch {
            if (!mutableDraft.value.loaded) return@launch
            block(noteId())
        }
    }

    /** The note's id, creating the note first if it is new; one creation at a time. */
    private suspend fun noteId(): Long = creating.withLock {
        mutableDraft.value.id.takeIf { it != 0L } ?: run {
            val d = mutableDraft.value
            val note = graph.notes.create(d.title, d.body, d.color, d.pinned)
            saved = note
            mutableDraft.value = mutableDraft.value.copy(id = note.id)
            note.id
        }
    }

    /** Debounced save while editing. Leaving the editor is handled in [onCleared]. */
    private suspend fun save() {
        val d = mutableDraft.value
        if (!d.loaded) return
        if (d.id == 0L) {
            if (!d.isEmpty) noteId()
            return
        }
        if (d.isEmpty) return
        val base = saved ?: graph.notes.get(d.id) ?: return
        if (!d.differsFrom(base)) return
        saved = graph.notes.updateContent(d.id, d.title, d.body, d.color, d.pinned)
    }

    /**
     * Leaving the editor: the last edits are written on the app scope, since this scope is already cancelled. A note
     * that was emptied is deleted, and an empty new note is never created.
     */
    override fun onCleared() {
        val d = mutableDraft.value
        graph.appScope.launch {
            if (d.id != 0L && d.isEmpty) {
                graph.notes.delete(d.id)
            } else if (d.id != 0L) {
                val base = graph.notes.get(d.id) ?: return@launch
                if (d.differsFrom(base)) graph.notes.updateContent(d.id, d.title, d.body, d.color, d.pinned)
            } else if (!d.isEmpty && d.loaded) {
                graph.notes.create(d.title, d.body, d.color, d.pinned)
            }
        }
    }

    private fun NoteDraft.differsFrom(note: Note): Boolean =
        note.title != title || note.body != body || note.color != color || note.pinned != pinned

    private companion object {
        const val SAVE_DELAY_MS = 500L
    }
}

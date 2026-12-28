package io.github.efrul.ozersheli.ui.notes

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.data.model.ListSummary
import io.github.efrul.ozersheli.data.model.Note
import io.github.efrul.ozersheli.data.model.NoteItem
import io.github.efrul.ozersheli.data.model.NoteWithItems
import io.github.efrul.ozersheli.data.repo.NotesRepository
import io.github.efrul.ozersheli.executors.NoteTrash
import io.github.efrul.ozersheli.ui.common.Dictated
import io.github.efrul.ozersheli.ui.reminders.ReminderDraft
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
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
import kotlinx.coroutines.withContext

/**
 * Edits one note with autosave: what is written, its rows, color and pin are saved half a second after the last change,
 * and when leaving. Labels and the reminder are written at once, on a note that is saved first if it is new.
 *
 * What is done to the note elsewhere meanwhile (a request to the assistant, a check in a widget) comes in once nothing
 * here waits to be saved, and what is saved here leaves it as it is ([NotesRepository.edit]).
 */
class NoteEditorViewModel(private val graph: AppGraph, noteId: Long) : ViewModel() {
    private val mutableDraft = MutableStateFlow(NoteDraft(id = noteId, loaded = noteId == 0L))
    val draft: StateFlow<NoteDraft> = mutableDraft.asStateFlow()

    /** Every label in use, to choose from. */
    val allLabels: StateFlow<List<String>> = graph.notes.labels
        .map { byNote -> byNote.values.flatten().distinct().sorted() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val history = WritingHistory<Written>()
    private var saveJob: Job? = null
    private var following: Job? = null

    /** The note, and its content, as they were last read or written. */
    private var stored: Note? = null
    private var kept: Content? = null

    /**
     * The ids that rows have in the database by those that they have here. A row keeps the id that it got here when it was
     * new: what is written in it, and what brings it back, goes by it.
     */
    private val storedIds = HashMap<Long, Long>()

    /** A note is created once, even when two changes come before the first creation returns. */
    private val creating = Mutex()

    /** One save or one reading at a time: only once it is over is it known what the next save has to change ([kept]). */
    private val writing = Mutex()

    init {
        if (noteId != 0L) follow(noteId)
    }

    /** Reads the note, and reads it again when it is written elsewhere. */
    private fun follow(id: Long) {
        following?.cancel()
        following = viewModelScope.launch { graph.notes.observeWithItems(id).collect { refresh(id) } }
    }

    /**
     * Shows the note [id] as it is now, when that is not what is shown. Read here and not from what changed, which may
     * have been before the last save.
     */
    private suspend fun refresh(id: Long) = writing.withLock {
        val read = graph.notes.getWithItems(id)
        val draft = mutableDraft.value
        when {
            read == null -> mutableDraft.value = if (draft.loaded) draft.copy(gone = true) else NoteDraft(loaded = true)

            // Something is being written here, and is saved first.
            draft.loaded && !draft.saved -> Unit

            draft.loaded && read.note.isAway == stored?.isAway && read.content == draft.content -> kept = read.content

            else -> load(read)
        }
    }

    private suspend fun load(read: NoteWithItems) {
        val note = read.note
        val labels = graph.notes.labels(note.id)
        val reminder = note.reminderId?.let { graph.reminders.get(it) }?.takeUnless { it.done }
        val before = mutableDraft.value
        // Something was written here while it was read.
        if (before.loaded && !before.saved) return
        stored = note
        val draft = before.copy(
            id = note.id,
            title = note.title,
            body = note.body,
            color = note.color,
            pinned = note.pinned,
            loaded = true,
            checklist = note.checklist,
            items = read.rows,
            labels = labels,
            reminder = reminder,
            archived = note.archivedAt != null,
            trashed = note.deletedAt != null,
        )
        if (before.loaded && draft.written != before.written) history.changed(before.written)
        kept = draft.content
        mutableDraft.value = draft.withHistory()
    }

    /** Its rows in their order, with the ids that they have here. */
    private val NoteWithItems.rows: List<NoteItem>
        get() {
            val here = storedIds.entries.associate { (here, there) -> there to here }
            return items.sortedWith(compareBy(NoteItem::position, NoteItem::id))
                .map { it.copy(id = here[it.id] ?: it.id) }
        }

    private val NoteWithItems.content: Content
        get() = with(note) { Content(title, body, color, pinned, rows.takeIf { checklist }?.map { it.plain }) }

    /** [this] with the ids that they have in the database, 0 for a new one. */
    private fun List<NoteItem>.asStored(): List<NoteItem> =
        map { it.copy(id = storedIds[it.id] ?: it.id.coerceAtLeast(0)) }

    /** Where it is now: the notes screen, the archive or the trash. */
    private val Note.isAway: Pair<Boolean, Boolean> get() = (archivedAt != null) to (deletedAt != null)

    fun update(transform: (NoteDraft) -> NoteDraft) {
        val before = mutableDraft.value
        val after = transform(before)
        if (after == before || before.trashed || before.gone) return
        if (after.content == before.content) {
            mutableDraft.value = after
            return
        }
        val typed = typed(before, after)
        if (after.written != before.written) history.changed(before.written, typed)
        mutableDraft.value = after.copy(saved = false).withHistory()
        // A pause is waited for only in typing: a check is in the widgets at once.
        saveAfter(if (typed == null) 0 else SAVE_DELAY_MS)
    }

    /** Whether the editor was left: its scope is cancelled then, and nothing more is saved in it. */
    private var left = false
    private var leaving: Job? = null

    /** "ביטול" of a change to the rows, from its message, which is still there after the editor was left. */
    fun takeBack(back: (NoteDraft) -> NoteDraft) {
        if (!left) return update(back)
        graph.appScope.launch {
            // After what was written on leaving.
            leaving?.join()
            val d = back(asKept()).withoutBlankRows()
            // A note that was left empty is gone, and comes back as a new one.
            val rows = d.items.takeIf { d.checklist }?.asStored()
            graph.notes.write(d.id, d.title, d.body, d.color, d.pinned, rows) ?: create(d)
        }
    }

    /** What the note says now, after it was left, or the draft as it was left when it is gone. */
    private suspend fun asKept(): NoteDraft {
        val draft = mutableDraft.value
        val read = graph.notes.getWithItems(draft.id) ?: return draft
        return with(read.note) {
            draft.copy(
                title = title,
                body = body,
                color = color,
                pinned = pinned,
                checklist = checklist,
                items = read.rows,
            )
        }
    }

    /** The one field that was typed in between [before] and [after], or null for any other change. */
    private fun typed(before: NoteDraft, after: NoteDraft): Typed? {
        val was = before.written
        val row = after.items.zip(before.items).singleOrNull { (new, old) -> new != old }
        return when {
            after.written == was.copy(title = after.title) -> Typed.of(NoteField.Title, before.title, after.title)

            after.written == was.copy(body = after.body) -> Typed.of(NoteField.Body, before.body, after.body)

            after.items.size == before.items.size && row != null && row.first == row.second.copy(
                text = row.first.text,
            ) ->
                Typed.of(NoteField.Row(row.first.id), row.second.text, row.first.text)

            else -> null
        }
    }

    /** Takes back the last change to what is written. While [writing], it goes on where the change was. */
    fun undo(writing: Boolean) = show(history.undo(mutableDraft.value.written), writing)

    /** Does again what [undo] took back last. */
    fun redo(writing: Boolean) = show(history.redo(mutableDraft.value.written), writing)

    private fun show(written: Written?, writing: Boolean) {
        written ?: return
        val now = mutableDraft.value
        mutableDraft.value = now.copy(
            title = written.title,
            body = written.body,
            checklist = written.checklist,
            items = written.items,
            writeIn = if (writing) written.changeFrom(now.written) else null,
            saved = false,
        ).withHistory()
        saveAfter(SAVE_DELAY_MS)
    }

    private fun NoteDraft.withHistory() = copy(before = history.previous, after = history.next)

    /** The writing has ended: what is not saved yet is saved without waiting for a pause, and rows left blank go. */
    fun saveNow() {
        val draft = mutableDraft.value
        val written = draft.withoutBlankRows()
        if (written != draft) mutableDraft.value = written.copy(saved = false)
        if (!mutableDraft.value.saved) saveAfter(0)
    }

    private fun saveAfter(wait: Long) {
        saveJob?.cancel()
        saveJob = viewModelScope.launch {
            delay(wait)
            saveAndSee()
        }
    }

    /** Saves what is written, and shows what was done to the note elsewhere until now. */
    private suspend fun saveAndSee() {
        val written = mutableDraft.value.content
        save()
        val now = mutableDraft.value
        if (now.content != written) return
        mutableDraft.value = now.copy(saved = true)
        if (now.id != 0L) refresh(now.id)
    }

    /**
     * Moves the rows [ids] to the end of the list that [to] gives; [onDone] gets what puts them back where they were.
     * "ביטול" of what was written before it would bring them back here, and leave them there too: it starts over.
     */
    fun move(ids: Set<Long>, to: suspend () -> Long, onDone: (back: suspend () -> Unit) -> Unit) = withNote { id ->
        saveNowAndWait()
        val rows = mutableDraft.value.items.filter { it.id in ids }.asStored().map { it.id }
        val moved = graph.notes.items(id).filter { it.id in rows }.sortedBy { it.position }
        if (moved.isEmpty()) return@withNote
        graph.lists.moveItems(moved, to())
        refresh(id)
        history.clear()
        mutableDraft.value = mutableDraft.value.withHistory()
        onDone { graph.lists.putBack(moved) }
    }

    /** The other lists, which rows are moved to. */
    val otherLists: StateFlow<List<ListSummary>> = combine(graph.lists.summaries, draft) { lists, draft ->
        lists.filter { it.id != draft.id }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** What was dictated: words, or a correction of the last ones. */
    fun dictated(said: Dictated) = update { it.dictated(said) }

    fun setLabel(label: String, on: Boolean) = withNote { id ->
        val clean = label.trim().ifEmpty { return@withNote }
        val labels = mutableDraft.value.labels.let { if (on) it + clean else it - clean }.distinct().sorted()
        mutableDraft.value = mutableDraft.value.copy(labels = labels)
        graph.notes.label(listOf(id), clean, on)
    }

    /** Calls a label by another name, or without one takes it away, on every note that has it. */
    fun changeLabel(from: String, to: String?) {
        val name = to?.trim()?.ifEmpty { return }
        mutableDraft.value = mutableDraft.value.let { d ->
            if (from in d.labels) d.copy(labels = (d.labels - from + listOfNotNull(name)).distinct().sorted()) else d
        }
        viewModelScope.launch {
            if (name == null) graph.notes.deleteLabel(from) else graph.notes.renameLabel(from, name)
        }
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
        stored = graph.notes.setReminder(id, reminder.id)
        mutableDraft.value = mutableDraft.value.copy(reminder = reminder)
    }

    /** Deletes the note's reminder; the note goes back to having none. */
    fun removeReminder() {
        val reminder = mutableDraft.value.reminder ?: return
        mutableDraft.value = mutableDraft.value.copy(reminder = null)
        viewModelScope.launch {
            graph.reminderScheduler.cancel(reminder.id)
            graph.reminders.delete(reminder.id)
        }
    }

    /** Puts the note away in the archive, or takes it back out; [onDone] gets the note as it was. */
    fun archive(on: Boolean, onDone: (Note) -> Unit = {}) = withNote { id ->
        saveNowAndWait()
        val before = graph.notes.get(id) ?: return@withNote
        // It is left as it is: nothing on it changes on the way out.
        if (on) following?.cancel()
        if (on) graph.notes.archive(listOf(id)) else graph.notes.unarchive(listOf(id))
        onDone(before)
    }

    /** A new note that says the same; [onDone] gets its id. */
    fun copy(onDone: (Long) -> Unit) = withNote { id ->
        saveNowAndWait()
        graph.notes.copy(id)?.let { onDone(it.id) }
    }

    /** Throws the note in the trash; [onDone] gets what brings it back, or null when there was nothing in it. */
    fun delete(onDone: (NoteTrash.Thrown?) -> Unit) {
        saveJob?.cancel()
        viewModelScope.launch {
            if (mutableDraft.value.isEmpty) {
                onDone(null)
                return@launch
            }
            saveNowAndWait()
            following?.cancel()
            onDone(graph.noteTrash.throwOut(listOf(noteId())))
        }
    }

    /** Takes the note out of the trash. */
    fun takeOut() {
        viewModelScope.launch { graph.notes.takeOut(listOf(mutableDraft.value.id)) }
    }

    /** Deletes the note for good, from the trash. */
    fun deleteForever(onDone: () -> Unit) {
        viewModelScope.launch {
            following?.cancel()
            graph.notes.delete(mutableDraft.value.id)
            onDone()
        }
    }

    /** Runs [block] on the note's id, saving a new note first, so that a label and a reminder have a note. */
    private fun withNote(block: suspend (Long) -> Unit) {
        viewModelScope.launch {
            val draft = mutableDraft.value
            if (draft.loaded && !draft.trashed) block(noteId())
        }
    }

    /** The note's id, creating the note first if it is new; one creation at a time. */
    private suspend fun noteId(): Long = creating.withLock {
        mutableDraft.value.id.takeIf { it != 0L } ?: withContext(NonCancellable) {
            // Typing on cancels the save that creates the note, and the next one must know that it was created.
            val note = create(mutableDraft.value)
            mutableDraft.value = mutableDraft.value.copy(id = note.id)
            follow(note.id)
            note.id
        }
    }

    /** Makes the note of [draft], whose rows are known by their ids here from then on. */
    private suspend fun create(draft: NoteDraft): Note {
        val rows = draft.items.takeIf { draft.checklist }
        val note = graph.notes.create(draft.title, draft.body, draft.color, draft.pinned, rows)
        stored = note
        kept = draft.content.copy(title = note.title, body = note.body)
        graph.notes.items(note.id).sortedBy { it.position }.zip(rows.orEmpty()) { there, here ->
            storedIds[here.id] = there.id
        }
        return note
    }

    private suspend fun saveNowAndWait() {
        saveJob?.cancel()
        saveAndSee()
    }

    /** Debounced save while editing. Leaving the editor is handled in [onCleared]. */
    private suspend fun save() {
        val d = mutableDraft.value
        // One that was emptied is deleted when it is left.
        if (!d.loaded || d.trashed || d.gone || d.isEmpty) return
        // A creation that was already going on has what was in the note then, and not what was written since.
        if (d.id == 0L) noteId()
        write(mutableDraft.value)
    }

    private suspend fun write(draft: NoteDraft) = writing.withLock {
        val content = draft.content
        if (content == kept) return@withLock
        // Typing on cancels the save, and what it has written is still known here.
        withContext(NonCancellable) {
            val rows = draft.items.takeIf { draft.checklist }
            val was = kept?.rows?.asStored()
            val ids = with(draft) { graph.notes.edit(id, title, body, color, pinned, rows?.asStored(), was) }
            ids?.zip(rows.orEmpty()) { there, here -> if (there != null) storedIds[here.id] = there }
            stored = graph.notes.get(draft.id) ?: stored
            // What was written here, and not what is there now: what was added elsewhere meanwhile is not known here, and
            // the next save would take it for a row that was taken out.
            kept = content
        }
    }

    /**
     * Leaving the editor: the last edits are written on the app scope, since this scope is already cancelled. A note
     * that was emptied is deleted, and an empty new note is never created.
     */
    override fun onCleared() {
        left = true
        leaving = graph.appScope.launch {
            // After a creation that is still going on, for its id.
            creating.withLock {}
            val d = mutableDraft.value.withoutBlankRows()
            when {
                !d.loaded || d.trashed || d.gone -> Unit
                d.id != 0L && d.isEmpty -> graph.notes.delete(d.id)
                d.id != 0L -> write(d)
                !d.isEmpty -> mutableDraft.value = d.copy(id = create(d).id)
            }
        }
    }

    /** What the editor saves: null [rows] for a note that is not a checklist, and else each of them as it is [plain]. */
    private data class Content(
        val title: String,
        val body: String,
        val color: String?,
        val pinned: Boolean,
        val rows: List<NoteItem>?,
    )

    private val NoteDraft.content: Content
        get() = Content(title, body, color, pinned, items.takeIf { checklist }?.map { it.plain })

    /** A row without what the database knows of it: its note, its place, which is among the others, and its age. */
    private val NoteItem.plain: NoteItem get() = copy(noteId = 0, position = 0, createdAt = 0)

    private companion object {
        const val SAVE_DELAY_MS = 500L
    }
}

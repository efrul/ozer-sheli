package io.github.efrul.ozersheli.ui.notes

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.data.model.Note
import io.github.efrul.ozersheli.data.repo.HebrewText
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class NotesUiState(val notes: List<Note> = emptyList(), val query: String = "", val loading: Boolean = true)

class NotesViewModel(graph: AppGraph) : ViewModel() {
    private val query = MutableStateFlow("")

    val state: StateFlow<NotesUiState> = combine(graph.notes.notes, query) { notes, q ->
        val key = HebrewText.normalize(q)
        val filtered = if (key.isEmpty()) {
            notes
        } else {
            notes.filter {
                HebrewText.normalize(it.title + " " + it.body).contains(key)
            }
        }
        NotesUiState(filtered, q, loading = false)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), NotesUiState())

    fun setQuery(value: String) {
        query.value = value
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
) {
    val isEmpty: Boolean get() = title.isBlank() && body.isBlank()
}

/** Edits one note with autosave: changes are written half a second after typing stops, and when leaving. */
class NoteEditorViewModel(private val graph: AppGraph, noteId: Long) : ViewModel() {
    private val mutableDraft = MutableStateFlow(NoteDraft(id = noteId, loaded = noteId == 0L))
    val draft: StateFlow<NoteDraft> = mutableDraft.asStateFlow()
    private var saveJob: Job? = null
    private var saved: Note? = null

    init {
        if (noteId != 0L) {
            viewModelScope.launch {
                val note = graph.notes.get(noteId)
                saved = note
                mutableDraft.value = note?.let {
                    NoteDraft(it.id, it.title, it.body, it.color, it.pinned, loaded = true)
                } ?: NoteDraft(loaded = true)
            }
        }
    }

    fun update(transform: (NoteDraft) -> NoteDraft) {
        mutableDraft.value = transform(mutableDraft.value)
        saveJob?.cancel()
        saveJob = viewModelScope.launch {
            delay(SAVE_DELAY_MS)
            save()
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

    /** Debounced save while editing. Leaving the editor is handled in [onCleared]. */
    private suspend fun save() {
        val d = mutableDraft.value
        if (!d.loaded) return
        if (d.id == 0L) {
            if (d.isEmpty) return
            val note = graph.notes.create(d.title, d.body, d.color, d.pinned)
            saved = note
            mutableDraft.value = mutableDraft.value.copy(id = note.id)
            return
        }
        if (d.isEmpty) return
        val base = saved ?: graph.notes.get(d.id) ?: return
        if (base.title == d.title && base.body == d.body && base.color == d.color && base.pinned == d.pinned) return
        saved = graph.notes.update(base.copy(title = d.title, body = d.body, color = d.color, pinned = d.pinned))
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
                if (base.title != d.title || base.body != d.body || base.color != d.color || base.pinned != d.pinned) {
                    graph.notes.update(base.copy(title = d.title, body = d.body, color = d.color, pinned = d.pinned))
                }
            } else if (!d.isEmpty && d.loaded) {
                graph.notes.create(d.title, d.body, d.color, d.pinned)
            }
        }
    }

    private companion object {
        const val SAVE_DELAY_MS = 500L
    }
}

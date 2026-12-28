package io.github.efrul.ozersheli.ui.notes

import io.github.efrul.ozersheli.data.model.ListItem
import io.github.efrul.ozersheli.data.model.Note
import io.github.efrul.ozersheli.data.model.NoteItem
import io.github.efrul.ozersheli.data.model.Reminder
import io.github.efrul.ozersheli.data.model.TaskList
import io.github.efrul.ozersheli.data.model.TaskListWithItems
import io.github.efrul.ozersheli.stt.SpeechError
import io.github.efrul.ozersheli.stt.SpeechEvent
import io.github.efrul.ozersheli.stt.SpeechPort
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** The notes screen's state (the design review, D10 and D30): search, filter chips, sections and voice search. */
class NotesUiStateTest {
    private fun note(id: Long, title: String, color: String? = null, pinned: Boolean = false) =
        Note(id = id, title = title, body = "", color = color, pinned = pinned, createdAt = 0, updatedAt = 0)

    private val notes = listOf(
        note(1, "קוד לשער", color = "yellow", pinned = true),
        note(2, "רעיונות לשבת", color = "teal"),
        note(3, "מתכון עוגה", color = "yellow"),
        note(4, "מספר רכב"),
    )

    private fun build(filter: NotesFilter = NotesFilter.All, query: String = "") =
        NotesUiState.build(notes, query, filter, asList = false)

    @Test
    fun `colors in use are chips, in the editor's order, and pinned notes have a chip`() {
        val state = build()
        assertEquals(listOf("yellow", "teal"), state.colors)
        assertTrue(state.hasPinned)
    }

    @Test
    fun `the archive and the trash are chips of their own, only when something is there`() {
        val away = listOf(note(7, "חשבון החשמל").copy(archivedAt = 1))
        val thrown = listOf(note(8, "חשבון המים").copy(deletedAt = 1))
        fun of(filter: NotesFilter, query: String = "", archived: List<Note> = away, trashed: List<Note> = thrown) =
            NotesUiState.build(notes, query, filter, asList = false, archived = archived, trashed = trashed)

        assertFalse(build().hasArchived || build().hasTrashed)
        assertTrue(of(NotesFilter.All).hasArchived && of(NotesFilter.All).hasTrashed)
        assertEquals("not among the others", notes, of(NotesFilter.All).notes)
        assertEquals(away, of(NotesFilter.Archived).notes)
        assertEquals(thrown, of(NotesFilter.Trash).notes)
        // The last one was taken out of it: all notes are shown again.
        assertEquals(NotesFilter.All, of(NotesFilter.Archived, archived = emptyList()).filter)
        assertEquals(NotesFilter.All, of(NotesFilter.Trash, trashed = emptyList()).filter)

        // A search among all notes looks in the archive too, on its own, and never in the trash.
        val found = of(NotesFilter.All, query = "חשבון")
        assertEquals(emptyList<Note>(), found.notes)
        assertEquals(away, found.foundInArchive)
        assertEquals(emptyList<Note>(), of(NotesFilter.All).foundInArchive)
        assertEquals(thrown, of(NotesFilter.Trash, query = "חשבון").notes)
        assertEquals(emptyList<Note>(), of(NotesFilter.Trash, query = "חשבון").foundInArchive)
    }

    @Test
    fun `a note that is just being put away has one card in a search`() {
        val away = listOf(notes[1].copy(archivedAt = 1))
        val state = NotesUiState.build(notes, "רעיונות", NotesFilter.All, asList = false, archived = away)
        assertEquals(listOf(notes[1]), state.notes)
        assertEquals(emptyList<Note>(), state.foundInArchive)
    }

    @Test
    fun `lists, notes with a reminder and labels are chips, and filter`() {
        val withExtras = listOf(
            notes[0].copy(reminderId = 5),
            notes[1].copy(checklist = true),
            notes[2],
            notes[3],
        )
        val items = mapOf(2L to listOf(NoteItem(id = 1, noteId = 2, text = "חלה")))
        val labels = mapOf(2L to listOf("שבת"), 3L to listOf("מתכונים", "שבת"))
        fun of(filter: NotesFilter, query: String = "") =
            NotesUiState.build(withExtras, query, filter, asList = false, items = items, labels = labels)

        val all = of(NotesFilter.All)
        assertTrue(all.hasLists && all.hasReminders)
        assertFalse("there is no list to tell the notes from", all.hasBoth)
        assertEquals(listOf("מתכונים", "שבת"), all.labels)
        assertEquals(listOf(2L), of(NotesFilter.Lists).notes.map { it.id })
        assertEquals(listOf(1L), of(NotesFilter.WithReminder).notes.map { it.id })
        assertEquals(listOf(2L, 3L), of(NotesFilter.Label("שבת")).notes.map { it.id })
        // A label that no note has any more shows all notes.
        assertEquals(NotesFilter.All, of(NotesFilter.Label("עבודה")).filter)
        // Search finds a row of a checklist, and a label.
        assertEquals(listOf(2L), of(NotesFilter.All, query = "חלה").notes.map { it.id })
        assertEquals(listOf(3L), of(NotesFilter.All, query = "מתכונים").notes.map { it.id })
    }

    private fun list(id: Long, name: String, vararg items: String, at: Long = 0, pinned: Boolean = false) =
        TaskListWithItems(
            TaskList(id = id, name = name, pinned = pinned, createdAt = 0),
            items.mapIndexed { i, text ->
                ListItem(id = id * 10 + i, listId = id, text = text, done = i > 0, createdAt = at)
            },
        )

    @Test
    fun `the notes and the lists are together, the pinned first and then by their last change`() {
        val changed = notes.mapIndexed { i, note -> note.copy(updatedAt = 100L - i) }
        val lists = listOf(
            list(1, "קניות", "חלב", "לחם", at = 99),
            list(2, "משימות לבית", "לתקן את הברז", at = 200),
            list(3, "מתנות", pinned = true),
        )
        fun of(filter: NotesFilter = NotesFilter.All, query: String = "") =
            NotesUiState.build(changed, query, filter, asList = false, lists = lists)

        fun NotesUiState.names() = cards.map {
            when (it) {
                is NotesCard.OfNote -> it.note.title
                is NotesCard.OfList -> it.list.list.name
            }
        }
        val together =
            listOf("קוד לשער", "מתנות", "משימות לבית", "קניות", "רעיונות לשבת", "מתכון עוגה", "מספר רכב")
        assertEquals(together, of().names())
        assertEquals("a card for each", together.size, of().cards.map { it.key }.toSet().size)
        assertTrue(of().hasLists && of().hasBoth)
        assertEquals(listOf("מתנות", "משימות לבית", "קניות"), of(NotesFilter.Lists).names())
        assertEquals(notes.map { it.title }, of(NotesFilter.Notes).names())
        assertEquals(listOf("קוד לשער", "מתנות"), of(NotesFilter.Pinned).names())
        // A list has neither a color nor a label.
        assertEquals(listOf("קוד לשער", "מתכון עוגה"), of(NotesFilter.Color("yellow")).names())

        // The search reads the name of a list and all that is in it, checked or not.
        assertEquals(listOf("קניות"), of(query = "לחם").names())
        assertEquals(listOf("משימות לבית"), of(query = "משימות").names())
        assertEquals(emptyList<String>(), of(NotesFilter.Notes, query = "לחם").names())
    }

    @Test
    fun `the lists are a place of their own also when there is none, and the notes are not`() {
        fun of(filter: NotesFilter, notes: List<Note>) = NotesUiState.build(notes, "", filter, asList = false)
        assertEquals(NotesFilter.Lists, of(NotesFilter.Lists, notes).filter)
        assertEquals(emptyList<NotesCard>(), of(NotesFilter.Lists, notes).cards)
        assertEquals(NotesFilter.All, of(NotesFilter.Notes, emptyList()).filter)
    }

    @Test
    fun `the texts of the search stay from letter to letter, and follow a note that changes`() {
        val texts = NoteTexts()
        val note = notes[3]
        val kept = texts.of(note, emptyList(), listOf("רכב"))
        assertSame(kept, texts.of(note, emptyList(), listOf("רכב")))

        fun found(note: Note, query: String, items: List<NoteItem> = emptyList(), labels: List<String> = emptyList()) =
            NotesUiState.build(
                notes = listOf(note),
                query = query,
                filter = NotesFilter.All,
                asList = false,
                items = mapOf(note.id to items),
                labels = mapOf(note.id to labels),
                texts = texts,
            ).notes.isNotEmpty()
        assertTrue(found(note, "רכב"))
        assertFalse(found(note.copy(title = "מספר בית"), "רכב"))
        assertTrue(found(note.copy(title = "מספר בית"), "רכב", labels = listOf("רכב")))
        assertTrue(found(note, "חלה", items = listOf(NoteItem(id = 1, noteId = 4, text = "חלה"))))
        assertFalse(found(note, "חלה"))

        // The list with the same number is another thing.
        val groceries = list(note.id, "מכולת", "חלה")
        val read = texts.of(groceries)
        assertSame(read, texts.of(groceries))
        assertTrue("חלה" in read && "מכולת" in read)
        assertFalse("חלה" in texts.of(list(note.id, "מכולת", "חלב")))
        assertFalse(found(note, "חלה"))
    }

    @Test
    fun `a filter shows pinned notes, or one color`() {
        assertEquals(listOf(1L), build(NotesFilter.Pinned).notes.map { it.id })
        assertEquals(listOf(1L, 3L), build(NotesFilter.Color("yellow")).notes.map { it.id })
        // A color that no note has any more falls back to all notes.
        val stale = build(NotesFilter.Color("pink"))
        assertEquals(NotesFilter.All, stale.filter)
        assertEquals(4, stale.notes.size)
    }

    @Test
    fun `a card says when its reminder is due, while it is pending`() {
        val due = Reminder(id = 5, text = "קוד לשער", triggerAt = 1_000, createdAt = 0)
        val state = NotesUiState.build(
            listOf(notes[0].copy(reminderId = 5), notes[1].copy(reminderId = 6), notes[2]),
            query = "",
            filter = NotesFilter.All,
            asList = false,
            pending = listOf(due),
        )
        assertEquals(mapOf(1L to 1_000L), state.reminders)
    }

    @Test
    fun `search and filter work together`() {
        assertEquals(listOf(3L), build(NotesFilter.Color("yellow"), query = "עוגה").notes.map { it.id })
        assertEquals(emptyList<Long>(), build(NotesFilter.Pinned, query = "עוגה").notes.map { it.id })
    }

    private class FakeSpeech : SpeechPort {
        var onEvent: (SpeechEvent) -> Unit = {}
        var stopped = 0

        override fun start(biasing: List<String>, onEvent: (SpeechEvent) -> Unit) {
            this.onEvent = onEvent
        }

        override fun stop() {
            stopped++
        }

        override fun cancel() = Unit

        override fun release() = Unit
    }

    @Test
    fun `voice search writes what is heard into the search`() {
        val speech = FakeSpeech()
        val texts = mutableListOf<String>()
        val voice = VoiceSearch(speech) { texts += it }
        voice.toggle()
        assertTrue(voice.listening)
        speech.onEvent(SpeechEvent.Partial("ביטוח"))
        voice.toggle()
        assertEquals(1, speech.stopped)
        speech.onEvent(SpeechEvent.Final(listOf("ביטוח רכב"), emptyList()))
        assertEquals(listOf("ביטוח", "ביטוח רכב"), texts)
        assertFalse(voice.listening)
        // An error is told once.
        voice.toggle()
        speech.onEvent(SpeechEvent.Error(SpeechError.NO_MATCH))
        assertEquals(SpeechError.NO_MATCH.message, voice.error)
        voice.errorShown()
        assertEquals(null, voice.error)
        voice.denied()
        assertEquals(SpeechError.PERMISSION.message, voice.error)
    }
}

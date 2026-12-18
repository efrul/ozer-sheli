package io.github.efrul.ozersheli.ui.notes

import io.github.efrul.ozersheli.data.model.Note
import io.github.efrul.ozersheli.stt.SpeechError
import io.github.efrul.ozersheli.stt.SpeechEvent
import io.github.efrul.ozersheli.stt.SpeechPort
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
        // Both pinned and other notes: "מוצמדים" and "אחרים".
        assertTrue(state.sections)
        assertEquals(listOf(1L), state.pinned.map { it.id })
        assertEquals(listOf(2L, 3L, 4L), state.others.map { it.id })
    }

    @Test
    fun `a filter shows pinned notes, or one color`() {
        assertEquals(listOf(1L), build(NotesFilter.Pinned).notes.map { it.id })
        assertFalse(build(NotesFilter.Pinned).sections)
        assertEquals(listOf(1L, 3L), build(NotesFilter.Color("yellow")).notes.map { it.id })
        // A color that no note has any more falls back to all notes.
        val stale = build(NotesFilter.Color("pink"))
        assertEquals(NotesFilter.All, stale.filter)
        assertEquals(4, stale.notes.size)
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

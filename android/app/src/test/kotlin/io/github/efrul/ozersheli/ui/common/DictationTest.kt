package io.github.efrul.ozersheli.ui.common

import io.github.efrul.ozersheli.stt.SpeechError
import io.github.efrul.ozersheli.stt.SpeechEvent
import io.github.efrul.ozersheli.stt.SpeechPort
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Dictating into a field: how it ends, and that what was heard is kept (docs/design/screens.md §4). */
class DictationTest {
    private class Speech : SpeechPort {
        var event: (SpeechEvent) -> Unit = {}
        val calls = mutableListOf<String>()

        override fun start(biasing: List<String>, onEvent: (SpeechEvent) -> Unit) {
            calls += "start"
            event = onEvent
        }

        override fun stop() {
            calls += "stop"
        }

        override fun cancel() {
            calls += "cancel"
        }

        override fun release() {
            calls += "release"
        }
    }

    private val speech = Speech()
    private val texts = mutableListOf<String>()
    private val dictation = Dictation(speech) { texts += it }

    private fun hear(text: String) = speech.event(SpeechEvent.Partial(text))

    @Test
    fun `the words show as they come, with how loud they are, and the last ones are kept`() {
        dictation.toggle()
        hear("לקנות")
        speech.event(SpeechEvent.Level(0.6f))
        assertEquals("לקנות" to 0.6f, dictation.heard to dictation.level)
        dictation.toggle()
        speech.event(SpeechEvent.Final(listOf("לקנות חלב"), emptyList()))
        assertEquals(listOf("לקנות חלב"), texts)
        assertFalse(dictation.listening)
        assertEquals("" to 0f, dictation.heard to dictation.level)
    }

    @Test
    fun `back ends the dictation with its last words, and a second one does not wait for them`() {
        dictation.listen()
        hear("לקנות")
        dictation.back()
        assertTrue("the last words are on their way", dictation.listening)
        speech.event(SpeechEvent.Final(listOf("לקנות חלב"), emptyList()))
        assertEquals(listOf("start", "stop") to listOf("לקנות חלב"), speech.calls to texts)

        dictation.listen()
        hear("ולחם")
        dictation.back()
        dictation.back()
        assertFalse(dictation.listening)
        assertEquals(listOf("לקנות חלב", "ולחם"), texts)
        // The next one begins anew.
        dictation.listen()
        dictation.back()
        assertTrue(dictation.listening)
    }

    @Test
    fun `leaving the screen keeps what was heard`() {
        dictation.listen()
        hear("לקנות חלב ")
        dictation.release()
        assertEquals(listOf("לקנות חלב"), texts)
        dictation.release()
        dictation.listen()
        dictation.release()
        assertEquals("nothing was heard", 1, texts.size)
        assertEquals(null, dictation.error)
    }

    @Test
    fun `an error is told once`() {
        dictation.listen()
        speech.event(SpeechEvent.Error(SpeechError.NO_MATCH))
        assertEquals(SpeechError.NO_MATCH.message, dictation.error)
        dictation.errorShown()
        assertEquals(null, dictation.error)
    }

    @Test
    fun `a long one writes each part as it is said, until it is stopped`() {
        val said = mutableListOf<Dictated>()
        val long = Dictation(speech, LongDictation { said += it })
        long.listen()
        assertFalse(long.goesOn)
        hear("שלום פסיק")
        assertEquals("שלום,", long.heard)
        speech.event(SpeechEvent.Piece(listOf("שלום פסיק")))
        assertTrue(long.listening && long.goesOn)
        assertEquals("", long.heard)
        speech.event(SpeechEvent.Piece(listOf("מה נשמע")))
        // It is told to stop in a silence, and nothing is wrong with that.
        long.toggle()
        speech.event(SpeechEvent.Error(SpeechError.NO_MATCH))
        assertFalse(long.listening)
        assertEquals(null, long.error)
        assertEquals(listOf(Dictated.Words("שלום,", first = true), Dictated.Words("מה נשמע")), said)
    }

    @Test
    fun `a long one ends by voice, and what was heard when it is left has its marks`() {
        val said = mutableListOf<Dictated>()
        val long = Dictation(speech, LongDictation(rows = { true }) { said += it })
        long.listen()
        speech.event(SpeechEvent.Piece(listOf("חלב זהו")))
        assertFalse(long.listening)
        assertEquals("cancel", speech.calls.last())
        long.listen()
        hear("לחם שורה חדשה ביצים")
        long.keep()
        assertEquals(
            listOf<Dictated>(Dictated.Words("חלב", first = true), Dictated.Words("לחם\nביצים", first = true)),
            said,
        )
    }
}

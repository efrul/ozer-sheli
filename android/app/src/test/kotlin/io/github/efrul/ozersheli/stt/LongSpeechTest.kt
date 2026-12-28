package io.github.efrul.ozersheli.stt

import org.junit.Assert.assertEquals
import org.junit.Test

/** A microphone that stays open over pauses (docs/platform/speech.md §4.2). */
class LongSpeechTest {
    private class Engine : SpeechPort {
        lateinit var onEvent: (SpeechEvent) -> Unit
        var starts = 0
        val calls = mutableListOf<String>()

        override fun start(biasing: List<String>, onEvent: (SpeechEvent) -> Unit) {
            starts++
            this.onEvent = onEvent
        }

        override fun stop() {
            calls += "stop"
        }

        override fun cancel() {
            calls += "cancel"
        }

        override fun release() = Unit
    }

    private val engine = Engine()
    private val speech = LongSpeech(engine)
    private val heard = mutableListOf<SpeechEvent>()

    private fun start() = speech.start(emptyList()) { heard += it }

    private fun final(text: String) = SpeechEvent.Final(listOf(text), emptyList())

    private fun piece(text: String) = SpeechEvent.Piece(listOf(text))

    private val silence = SpeechEvent.Error(SpeechError.NO_MATCH)

    @Test
    fun `a pause ends a piece and not the dictation`() {
        start()
        engine.onEvent(SpeechEvent.Ended)
        engine.onEvent(final("שלום"))
        engine.onEvent(silence)
        engine.onEvent(final("עולם"))
        assertEquals(4, engine.starts)
        assertEquals(listOf(piece("שלום"), piece("עולם")), heard)
        speech.stop()
        engine.onEvent(final("סוף"))
        assertEquals(final("סוף"), heard.last())
        assertEquals("it does not listen again", 4, engine.starts)
    }

    @Test
    fun `a silence of about a minute ends it, and at the start much less`() {
        start()
        repeat(3) { engine.onEvent(silence) }
        assertEquals(listOf<SpeechEvent>(silence) to 3, heard to engine.starts)
        heard.clear()
        start()
        engine.onEvent(final("שלום"))
        repeat(12) { engine.onEvent(silence) }
        assertEquals(listOf<SpeechEvent>(piece("שלום")), heard)
        engine.onEvent(silence)
        assertEquals(silence, heard.last())
    }

    @Test
    fun `what was heard before a failure is kept, and an engine that keeps failing is told of`() {
        val other = SpeechEvent.Error(SpeechError.OTHER)
        start()
        engine.onEvent(SpeechEvent.Partial("חצי משפט"))
        engine.onEvent(other)
        assertEquals(piece("חצי משפט"), heard.last())
        repeat(4) { engine.onEvent(other) }
        assertEquals(other, heard.last())
        val starts = engine.starts
        heard.clear()
        start()
        engine.onEvent(SpeechEvent.Partial("בלי רשת"))
        engine.onEvent(SpeechEvent.Error(SpeechError.NETWORK))
        assertEquals(listOf(piece("בלי רשת"), SpeechEvent.Error(SpeechError.NETWORK)), heard.drop(1))
        assertEquals("no use in trying again", starts + 1, engine.starts)
    }

    @Test
    fun `a connection to the engine that broke is a failure that may pass`() {
        start()
        engine.onEvent(SpeechEvent.Partial("חלב וביצים"))
        engine.onEvent(SpeechEvent.Error(SpeechError.DISCONNECTED))
        engine.onEvent(final("ולחם"))
        assertEquals(listOf(piece("חלב וביצים"), piece("ולחם")), heard.drop(1))
    }

    @Test
    fun `cancelling from within a piece stops it`() {
        speech.start(emptyList()) { speech.cancel() }
        engine.onEvent(final("סוף הכתבה"))
        assertEquals(1, engine.starts)
    }
}

package io.github.efrul.ozersheli.ui.lists

import io.github.efrul.ozersheli.designsystem.component.CommandBarState
import io.github.efrul.ozersheli.stt.SpeechError
import io.github.efrul.ozersheli.stt.SpeechEvent
import io.github.efrul.ozersheli.stt.SpeechPort
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The add pill of a list (the design review, D27): typing, listening and speech errors. */
class ListAddControllerTest {
    private class FakeSpeech : SpeechPort {
        var onEvent: (SpeechEvent) -> Unit = {}
        var started = 0
        var stopped = 0

        override fun start(biasing: List<String>, onEvent: (SpeechEvent) -> Unit) {
            started++
            this.onEvent = onEvent
        }

        override fun stop() {
            stopped++
        }

        override fun cancel() = Unit

        override fun release() = Unit
    }

    private val speech = FakeSpeech()
    private val typed = mutableListOf<String>()
    private val spoken = mutableListOf<String>()

    private fun controller(focus: Boolean = false) =
        ListAddController(speech, onTyped = { typed += it }, onSpoken = { spoken += it }, focus = focus)

    @Test
    fun `typed text is added and the field empties`() {
        val add = controller()
        assertEquals(CommandBarState.IDLE, add.ui.bar)
        add.on(ListAddEvent.Field)
        assertEquals(CommandBarState.TYPING, add.ui.bar)
        add.on(ListAddEvent.TextChange("חלב, ביצים"))
        add.on(ListAddEvent.Submit)
        assertEquals(listOf("חלב, ביצים"), typed)
        assertEquals("", add.ui.text)
        // Nothing to add: nothing happens.
        add.on(ListAddEvent.Submit)
        assertEquals(1, typed.size)
    }

    @Test
    fun `a list opened to add starts with the keyboard`() {
        assertEquals(CommandBarState.TYPING, controller(focus = true).ui.bar)
    }

    @Test
    fun `the microphone shows what is heard and adds what was said`() {
        val add = controller()
        add.on(ListAddEvent.Mic)
        assertEquals(1, speech.started)
        assertEquals(CommandBarState.LISTENING, add.ui.bar)
        speech.onEvent(SpeechEvent.Partial("חלב, ביצים"))
        speech.onEvent(SpeechEvent.Level(0.6f))
        assertEquals("חלב, ביצים", add.ui.text)
        assertEquals(0.6f, add.level)
        // The microphone button stops listening; the engine then gives the final words.
        add.on(ListAddEvent.Mic)
        assertEquals(1, speech.stopped)
        speech.onEvent(SpeechEvent.Final(listOf("חלב, ביצים ולחם", "חלב ביצים ולחם"), emptyList()))
        assertEquals(listOf("חלב, ביצים ולחם"), spoken)
        assertEquals(CommandBarState.IDLE, add.ui.bar)
        assertEquals("", add.ui.text)
        assertTrue(typed.isEmpty())
    }

    @Test
    fun `a speech error is told once`() {
        val add = controller()
        add.on(ListAddEvent.Mic)
        speech.onEvent(SpeechEvent.Error(SpeechError.NETWORK))
        assertEquals(CommandBarState.IDLE, add.ui.bar)
        assertEquals(SpeechError.NETWORK.message, add.ui.error)
        add.on(ListAddEvent.ErrorShown)
        assertNull(add.ui.error)
        // Nothing heard is a "no match", not an empty item.
        add.on(ListAddEvent.Mic)
        speech.onEvent(SpeechEvent.Final(listOf(" "), emptyList()))
        assertEquals(SpeechError.NO_MATCH.message, add.ui.error)
        assertTrue(spoken.isEmpty())
    }

    @Test
    fun `without the microphone permission it says why`() {
        val add = controller()
        add.micDenied()
        assertEquals(SpeechError.PERMISSION.message, add.ui.error)
        assertEquals(0, speech.started)
    }
}

package io.github.efrul.ozersheli.tts

import android.app.Application
import android.os.Looper
import android.speech.tts.TextToSpeech
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowTextToSpeech
import java.util.Locale

/** When an answer was said: the microphone opens after a question by it (docs/platform/speech.md §8). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class AndroidSpeakerTest {
    private val speaker = AndroidSpeaker(ApplicationProvider.getApplicationContext())
    private val done = mutableListOf<String>()

    @After
    fun tearDown() = speaker.release()

    private fun engine(): ShadowTextToSpeech = shadowOf(ShadowTextToSpeech.getLastTextToSpeechInstance())

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun say(text: String) = speaker.speak(text) { done += text }

    @Test
    fun `an answer is done once it was said, and not when it is cut off`() {
        ShadowTextToSpeech.addLanguageAvailability(Locale.forLanguageTag("he-IL"))
        say("לאיזו שעה?")
        assertNull("the engine is still starting", engine().lastSpokenText)
        engine().onInitListener.onInit(TextToSpeech.SUCCESS)
        assertEquals("לאיזו שעה?", engine().lastSpokenText)
        // Robolectric says every text at once, on its main looper.
        idle()
        assertEquals(listOf("לאיזו שעה?"), done)

        say("מתי להזכיר?")
        speaker.stop()
        idle()
        assertEquals("cut off", listOf("לאיזו שעה?"), done)
    }

    @Test
    fun `without a Hebrew voice the answer is done at once, and nothing waits for it`() {
        say("לאיזו שעה?")
        engine().onInitListener.onInit(TextToSpeech.SUCCESS)
        idle()
        assertNull(engine().lastSpokenText)
        assertEquals(listOf("לאיזו שעה?"), done)
        say("מתי להזכיר?")
        idle()
        assertEquals(listOf("לאיזו שעה?", "מתי להזכיר?"), done)
    }

    @Test
    fun `without an engine at all too`() {
        say("לאיזו שעה?")
        engine().onInitListener.onInit(TextToSpeech.ERROR)
        idle()
        assertEquals(listOf("לאיזו שעה?"), done)
    }
}

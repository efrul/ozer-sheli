package io.github.efrul.ozersheli.tts

import android.app.Application
import android.os.Looper
import android.provider.Settings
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
    private val cut = mutableListOf<String>()

    @After
    fun tearDown() = speaker.release()

    private fun engine(): ShadowTextToSpeech = shadowOf(ShadowTextToSpeech.getLastTextToSpeechInstance())

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun say(text: String) = speaker.speak(text) { cutOff -> (if (cutOff) cut else done) += text }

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
        assertEquals("by the assistant itself", emptyList<String>(), cut)
    }

    @Test
    fun `it speaks at the speed that was asked for, from the next answer`() {
        ShadowTextToSpeech.addLanguageAvailability(Locale.forLanguageTag("he-IL"))
        val speed = VoiceSpeed(ApplicationProvider.getApplicationContext())
        assertEquals(1f, speed.rate())
        speed.factor = 0.1f
        assertEquals("no slower than that", VoiceSpeed.SLOWEST, speed.rate())
        Settings.Secure.putInt(
            ApplicationProvider.getApplicationContext<Application>().contentResolver,
            Settings.Secure.TTS_DEFAULT_RATE,
            150,
        )
        speed.factor = 2f
        assertEquals("on top of the phone's own", 3f, speed.rate())
        say("שלום")
        engine().onInitListener.onInit(TextToSpeech.SUCCESS)
        idle()
        assertEquals("שלום", engine().lastSpokenText)
    }

    @Test
    fun `an answer that another app cuts off is over, and says so`() {
        ShadowTextToSpeech.addLanguageAvailability(Locale.forLanguageTag("he-IL"))
        say("לאיזו שעה?")
        engine().onInitListener.onInit(TextToSpeech.SUCCESS)
        idle()
        done.clear()

        // The engine tells of every text that was stopped, whoever stopped it: these are the second one and the third.
        say("מתי להזכיר?")
        say("על מה להזכיר?")
        engine().utteranceProgressListener.onStop("ozer-reply-1", true)
        engine().utteranceProgressListener.onStop("ozer-reply-2", true)
        idle()
        assertEquals("a screen reader speaks instead", listOf("על מה להזכיר?"), cut)
        assertEquals("and it was not said to its end", emptyList<String>(), done)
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

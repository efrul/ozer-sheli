package io.github.efrul.ozersheli.tts

import android.app.Application
import android.os.Looper
import android.speech.tts.TextToSpeech
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowTextToSpeech
import java.io.File
import java.util.Locale

/** What the settings say about the voice of the answers (docs/platform/speech.md §8). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class HebrewVoiceTest {
    private val scope = CoroutineScope(Dispatchers.Main.immediate)

    @After
    fun tearDown() = scope.cancel()

    private fun checked(status: Int): HebrewVoice {
        val answer = scope.async { HebrewVoice.check(ApplicationProvider.getApplicationContext()) }
        shadowOf(ShadowTextToSpeech.getLastTextToSpeechInstance()).onInitListener.onInit(status)
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(
            "the engine is let go",
            shadowOf(ShadowTextToSpeech.getLastTextToSpeechInstance()).isShutdown,
        )
        return answer.getCompleted()
    }

    @Test
    fun `an engine with a Hebrew voice is ready`() {
        ShadowTextToSpeech.addLanguageAvailability(Locale.forLanguageTag("he-IL"))
        assertEquals(HebrewVoice.READY, checked(TextToSpeech.SUCCESS))
    }

    @Test
    fun `an engine without one, and no engine, are told apart`() {
        assertEquals(HebrewVoice.NO_HEBREW, checked(TextToSpeech.SUCCESS))
        assertEquals(HebrewVoice.NO_ENGINE, checked(TextToSpeech.ERROR))
    }

    @Test
    fun `the app may see the phone's engine`() {
        // From Android 11 an engine that is not declared is hidden, and every answer was silent.
        val manifest = File("src/main/AndroidManifest.xml").readText()
        val queries = manifest.substringAfter("<queries>").substringBefore("</queries>")
        assertTrue(TextToSpeech.Engine.INTENT_ACTION_TTS_SERVICE in queries)
    }
}

package io.github.efrul.ozersheli.executors

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.data.prefs.VoiceReplies
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.tts.VoiceSpeed
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.LocalDateTime

/** "תדבר יותר לאט" and "תענה רק בכתב" (`assistant.voice`). */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class AssistantVoiceTest {
    private val speed = VoiceSpeed(ApplicationProvider.getApplicationContext())
    private val set = mutableListOf<VoiceReplies>()
    private val voice = AssistantVoice(speed) { set += it }

    private suspend fun ask(vararg args: Pair<String, Any?>) =
        voice.invoke(mapOf(*args), BuiltinContext(LocalDateTime.parse("2026-12-28T15:00")))

    @Test
    fun `slower and faster go a step at a time, until they cannot, and back to normal`() = runTest {
        assertEquals("האטתי את הדיבור.", ask("speed" to "slower").data["text"])
        assertEquals(0.8f, speed.factor, 0.01f)
        repeat(3) { ask("speed" to "slower") }
        assertEquals("לאט יותר מזה אי אפשר.", ask("speed" to "slower").data["text"])
        assertEquals("חזרתי למהירות הדיבור הרגילה.", ask("speed" to "normal").data["text"])
        assertEquals("הגברתי את מהירות הדיבור.", ask("speed" to "faster").data["text"])
        assertEquals(1.2f, speed.factor, 0.01f)
    }

    @Test
    fun `when it answers aloud is the choice of the settings`() = runTest {
        ask("replies" to "always")
        ask("replies" to "never")
        assertEquals("מעכשיו אענה בקול על בקשה שנאמרה בקול.", ask("replies" to "spoken").data["text"])
        assertEquals(listOf(VoiceReplies.ALWAYS, VoiceReplies.NEVER, VoiceReplies.SPOKEN), set)
        assertFalse("the devices are chosen on the screen", ask("replies" to "devices").ok)
    }
}

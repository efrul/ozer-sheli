package io.github.efrul.ozersheli.executors

import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.platform.ActiveNotification
import io.github.efrul.ozersheli.platform.AndroidNotifications
import io.github.efrul.ozersheli.platform.NotificationSource
import io.github.efrul.ozersheli.platform.NowPlaying
import io.github.efrul.ozersheli.tts.Voice
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class SpeechBuiltinsTest {
    private val spoken = mutableListOf<String>()
    private var said = Voice.Said.SPOKEN
    private val voice = Voice { text -> said.also { spoken += text } }
    private val source = object : NotificationSource {
        var access = true

        override fun allowed() = access

        override fun active() = listOf(ActiveNotification("k", "chat", "צ'אט", "דני", "מתי מגיעים?", 1L, false))

        override fun reply(key: String, text: String) = false

        override fun players(): List<NowPlaying>? = null

        override fun control(packageName: String, command: String) = false
    }
    private val now = BuiltinContext(LocalDateTime.parse("2026-12-18T10:00"))

    @Test
    fun `reads the message the automation ran on, and otherwise the newest`() = runTest {
        val aloud = NotificationsAloud(voice, source)
        val event = now.copy(trigger = mapOf("from" to "אמא", "message" to "אני בדרך"))
        assertEquals("אמא: אני בדרך", aloud.invoke(emptyMap(), event).data["text"])
        aloud.invoke(emptyMap(), now)
        assertEquals(listOf("אמא: אני בדרך", "דני: מתי מגיעים?"), spoken)
        source.access = false
        assertTrue(aloud.invoke(emptyMap(), event).ok)
        assertTrue(AndroidNotifications.ACCESS in aloud.invoke(emptyMap(), now).error.orEmpty())
    }

    @Test
    fun `in silent mode the text is only written, and without a voice it fails`() = runTest {
        said = Voice.Said.SILENT
        val quiet = SpeechSay(voice).invoke(mapOf("text" to "שלום"), now)
        assertTrue(quiet.ok)
        assertEquals(false, quiet.data["spoken"])
        said = Voice.Said.NO_VOICE
        assertFalse(SpeechSay(voice).invoke(mapOf("text" to "שלום"), now).ok)
        assertFalse(SpeechSay(voice).invoke(emptyMap(), now).ok)
    }
}

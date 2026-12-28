package io.github.efrul.ozersheli.builtins

import io.github.efrul.ozersheli.engine.BuiltinContext
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.time.LocalDateTime
import java.time.ZoneId

class TriggerAlarmTest {
    private var next: LocalDateTime? = LocalDateTime.of(2026, 12, 17, 6, 30)

    private suspend fun ask(now: String, vararg args: Pair<String, Any?>) = TriggerAlarm { next }
        .invoke(mapOf(*args), BuiltinContext(LocalDateTime.parse(now), zone = ZoneId.of("Asia/Jerusalem")))

    @Test
    fun `it fires with the next alarm, or before it, and follows it`() = runTest {
        val rings = ask("2026-12-16T22:00").data
        assertEquals("2026-12-17T06:30+02:00", rings["at"])
        assertEquals("כשהשעון המעורר מצלצל", rings["text"])
        assertEquals("alarm", rings["follows"])
        assertEquals(true, rings["repeats"])
        val before = ask("2026-12-16T22:00", "before" to 900).data
        assertEquals("2026-12-17T06:15", before["next"])
        assertEquals("רבע שעה לפני השעון המעורר", before["text"])
    }

    @Test
    fun `without an alarm to come it waits for one to be set`() = runTest {
        // The alarm that rings now is still the next one for a moment: it is not waited for again.
        for (now in listOf("2026-12-17T06:30", "2026-12-17T06:31")) {
            val answer = ask(now).data
            assertNull(answer["at"], now)
            assertEquals("alarm.next", answer["watch"], now)
            assertEquals("alarm", answer["follows"], now)
        }
        assertNull(ask("2026-12-17T06:20", "before" to 900).data["at"])
        next = null
        assertEquals("alarm.next", ask("2026-12-16T22:00").data["watch"])
        assertFalse(ask("2026-12-16T22:00", "before" to -60).ok)
    }
}

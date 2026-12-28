package io.github.efrul.ozersheli.executors

import io.github.efrul.ozersheli.data.model.Reminder
import io.github.efrul.ozersheli.engine.BuiltinContext
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

/** `alarm.next` over a fake of the phone's next alarm clock. */
class AlarmNextTest {
    private val now = LocalDateTime.parse("2026-12-18T23:17:40")
    private val context = BuiltinContext(now)

    private suspend fun next(at: String?, pkg: String? = "com.google.android.deskclock"): Map<String, Any?> {
        val alarm = at?.let { NextAlarm(LocalDateTime.parse(it), pkg) }
        val result = AlarmNext({ alarm }, label = { if (it == "com.google.android.deskclock") "שעון" else null })
            .invoke(emptyMap(), context)
        assertTrue(result.error, result.ok)
        return result.data
    }

    @Test
    fun `tomorrow morning, with how long until it rings`() = runTest {
        val data = next("2026-12-19T06:30")
        assertEquals(true, data["found"])
        assertEquals("06:30", data["time"])
        assertEquals("2026-12-19", data["date"])
        assertEquals("מחר", data["day"])
        assertEquals("7 שעות ו-12 דקות", data["in"])
        assertEquals("השעון המעורר הבא: מחר ב-06:30, בעוד 7 שעות ו-12 דקות.", data["text"])
        assertEquals("com.google.android.deskclock", data["package"])
        assertEquals("שעון", data["app"])
    }

    @Test
    fun `further away it says the day only`() = runTest {
        val data = next("2026-12-22T07:00", pkg = "com.example.sleep")
        assertEquals("השעון המעורר הבא: ביום שלישי ב-07:00.", data["text"])
        assertFalse(data.containsKey("in"))
        assertEquals("com.example.sleep", data["package"])
        assertFalse("an app without a name to show", data.containsKey("app"))
    }

    @Test
    fun `an alarm that the assistant keeps is one too`() = runTest {
        val zone = ZoneId.of("Asia/Jerusalem")
        fun at(time: String) = LocalDateTime.parse(time).atZone(zone).toInstant()
        fun reminder(text: String, time: String) =
            Reminder(text = text, triggerAt = at(time).toEpochMilli(), createdAt = 0)
        val pending = listOf(
            reminder("לקנות חלב", "2026-12-19T05:00"),
            reminder("שעון מעורר", "2026-12-18T23:00"),
            reminder("שעון מעורר תפילה", "2026-12-19T06:30"),
        )
        val own = OwnAlarms.next(pending, at("2026-12-18T23:17"))
        assertEquals(at("2026-12-19T06:30"), own)
        val said = AlarmNext({ null }, own = { own?.let { LocalDateTime.ofInstant(it, zone) } })
            .invoke(emptyMap(), context)
        assertEquals("השעון המעורר הבא: מחר ב-06:30, בעוד 7 שעות ו-12 דקות.", said.data["text"])
    }

    @Test
    fun `in less than a minute, and none at all`() = runTest {
        assertEquals("השעון המעורר הבא: היום ב-23:18, בעוד פחות מדקה.", next("2026-12-18T23:18")["text"])
        val none = next(null)
        assertEquals(false, none["found"])
        assertEquals("אין שעון מעורר מכוון.", none["text"])
    }
}

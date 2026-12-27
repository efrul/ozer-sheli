package io.github.efrul.ozersheli.builtins

import io.github.efrul.ozersheli.engine.BuiltinContext
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** The triggers of the calendar: the next event they wait for, and which changes are theirs. */
class CalendarTriggersTest {
    private val context =
        BuiltinContext(LocalDateTime.parse("2026-12-20T10:00"), dryRun = true, zone = ZoneId.of("Asia/Jerusalem"))

    private fun slot(title: String, start: String, end: String? = null) =
        CalendarSlot(title, LocalDateTime.parse(start), end?.let(LocalDateTime::parse))

    private fun calendar(vararg slots: CalendarSlot, needs: List<String> = emptyList()) = object : CalendarTimes {
        override suspend fun on(day: LocalDate) = slots.filter {
            day in it.start.toLocalDate()..(it.end ?: it.start).toLocalDate()
        }

        override suspend fun permissions() = needs
    }

    private suspend fun next(calendar: CalendarTimes, vararg args: Pair<String, Any?>): Map<String, Any?> {
        val result = TriggerCalendarEvent(calendar).invoke(mapOf(*args), context)
        assertTrue(result.ok, result.error)
        return result.data
    }

    private val day = calendar(
        slot("ישיבת צוות", "2026-12-20T09:00", "2026-12-20T11:00"),
        slot("חוג ציור", "2026-12-20T17:00", "2026-12-20T18:00"),
        slot("רופא", "2026-12-21T08:00"),
    )

    @Test
    fun `the next event that starts, and the next that ends`() = runTest {
        val start = next(day)
        assertEquals("2026-12-20T17:00+02:00", start["at"])
        assertEquals("כשמתחיל אירוע ביומן", start["text"])
        assertEquals("חוג ציור", start["title"])
        assertEquals("17:00", start["start"])
        assertEquals("calendar", start["follows"])
        // One that already began can still end.
        assertEquals("2026-12-20T11:00+02:00", next(day, "edge" to "end")["at"])
        assertEquals("כשנגמר אירוע ביומן", next(day, "edge" to "end")["text"])
    }

    @Test
    fun `a while before it, also when that is on an earlier day`() = runTest {
        val before = next(day, "before" to 600)
        assertEquals("2026-12-20T16:50+02:00", before["at"])
        assertEquals("10 דקות לפני כל אירוע ביומן", before["text"])
        // Eight hours before today's is past, and before tomorrow's is midnight.
        val hours = next(day, "before" to 8 * 3600)
        assertEquals("2026-12-21T00:00+02:00", hours["at"])
        assertEquals("רופא", hours["title"])
        assertEquals("2026-12-20T18:00+02:00", next(day, "before" to 14 * 3600)["at"])
    }

    @Test
    fun `only events whose title has the words`() = runTest {
        val doctor = next(day, "words" to "רופא")
        assertEquals("2026-12-21T08:00+02:00", doctor["at"])
        assertEquals("כשמתחיל אירוע עם המילים \"רופא\" ביומן", doctor["text"])
    }

    @Test
    fun `two events of one moment come together`() = runTest {
        val both = calendar(slot("א", "2026-12-20T12:00"), slot("ב", "2026-12-20T12:00"))
        assertEquals("א וב", next(both)["title"])
    }

    @Test
    fun `with nothing in the calendar it waits for it to change`() = runTest {
        val none = next(CalendarTimes.EMPTY)
        assertNull(none["at"])
        assertEquals("calendar", none["follows"])
        val change = mapOf("watch" to "calendar", "state" to "added", "title" to "רופא")
        assertFalse(DeviceEvents.matches(none, change), "it runs at an event, not at a change")
        assertFalse(DeviceEvents.matches(none, none))
    }

    @Test
    fun `it says what it needs to read the phone's calendar`() = runTest {
        val needs = calendar(needs = listOf("android.permission.READ_CALENDAR"))
        assertEquals(listOf("android.permission.READ_CALENDAR"), next(needs)["permissions"])
        assertNull(next(day)["permissions"])
    }

    @Test
    fun `a change of the calendar`() = runTest {
        suspend fun armed(vararg args: Pair<String, Any?>) = TriggerCalendarChange().invoke(mapOf(*args), context)

        fun change(state: String, title: String) = mapOf("watch" to "calendar", "state" to state, "title" to title)
        val any = armed()
        assertEquals("כשמשתנה משהו ביומן", any.data["text"])
        for (state in listOf("added", "changed", "removed")) {
            assertTrue(DeviceEvents.matches(any.data, change(state, "רופא")), state)
        }
        val added = armed("state" to "added", "words" to "רופא")
        assertEquals("כשנוסף אירוע עם המילים \"רופא\" ליומן", added.data["text"])
        assertTrue(DeviceEvents.matches(added.data, change("added", "רופא שיניים")))
        assertFalse(DeviceEvents.matches(added.data, change("added", "חוג")))
        assertFalse(DeviceEvents.matches(added.data, change("changed", "רופא")))
        assertFalse(armed("state" to "moved").ok)
        assertFalse(armed("state" to "removed", "words" to "רופא").ok)
    }

    @Test
    fun `an event that takes place now`() = runTest {
        suspend fun during(calendar: CalendarTimes, now: String, vararg args: Pair<String, Any?>) =
            ConditionCalendarEvent(calendar).invoke(mapOf(*args), BuiltinContext(LocalDateTime.parse(now)))

        val meeting = during(day, "2026-12-20T10:00").data
        assertEquals(mapOf("value" to true, "title" to "ישיבת צוות", "text" to "בזמן אירוע ביומן"), meeting)
        assertEquals(false, during(day, "2026-12-20T11:00").data["value"])
        assertEquals(true, during(day, "2026-12-20T10:00", "words" to "צוות").data["value"])
        assertEquals(false, during(day, "2026-12-20T10:00", "words" to "חוג").data["value"])
        // Without an end it takes an hour, and one that began yesterday goes on.
        assertEquals(true, during(day, "2026-12-21T08:59").data["value"])
        assertEquals(false, during(day, "2026-12-21T09:00").data["value"])
        val party = calendar(slot("מסיבה", "2026-12-20T21:00", "2026-12-21T01:00"), needs = listOf("cal"))
        assertEquals(true, during(party, "2026-12-21T00:30").data["value"])
        assertEquals("permission cal", during(party, "2026-12-21T12:00").error)
        assertEquals(
            mapOf("text" to "בזמן אירוע ביומן", "permissions" to listOf("cal")),
            ConditionCalendarEvent(party).invoke(emptyMap(), context).data,
        )
    }
}

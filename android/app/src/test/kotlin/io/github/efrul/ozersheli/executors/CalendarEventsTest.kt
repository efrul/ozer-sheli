package io.github.efrul.ozersheli.executors

import android.Manifest
import android.app.Application
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.platform.CalendarEntry
import io.github.efrul.ozersheli.platform.CalendarSource
import io.github.efrul.ozersheli.platform.MissingAccess
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.LocalDateTime

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class CalendarEventsTest {
    // Wednesday 2026-12-16, 14:00.
    private val now = LocalDateTime.parse("2026-12-16T14:00")
    private val context = BuiltinContext(now)

    private class FakeCalendar(private val readable: Boolean, private val byDay: Map<LocalDate, List<CalendarEntry>>) :
        CalendarSource {
        val asked = mutableListOf<LocalDate>()

        override fun canRead() = readable

        override suspend fun events(day: LocalDate): List<CalendarEntry> {
            asked += day
            return byDay[day].orEmpty()
        }
    }

    private val tomorrow = LocalDate.parse("2026-12-17")

    private val events = listOf(
        CalendarEntry("יום הולדת לדנה", tomorrow.atStartOfDay(), allDay = true),
        CalendarEntry(
            "פגישה עם רונית.",
            tomorrow.atTime(10, 0),
            tomorrow.atTime(11, 0),
            location = "קפה ג'ו",
        ),
        CalendarEntry("ארוחת שישי", tomorrow.atTime(19, 30), tomorrow.atTime(22, 0)),
    )

    @Test
    fun `without the permission it fails with a reason the card turns into an access button`() = runTest {
        val calendar = FakeCalendar(readable = false, byDay = emptyMap())
        val result = CalendarEvents(calendar).invoke(mapOf("date" to "2026-12-17"), context)
        assertFalse(result.ok)
        assertEquals(Manifest.permission.READ_CALENDAR, MissingAccess.permission(result.error))
        assertTrue("nothing read without access", calendar.asked.isEmpty())
    }

    @Test
    fun `a day's events give the count, then a line each, all-day first`() = runTest {
        val calendar = FakeCalendar(readable = true, byDay = mapOf(tomorrow to events))
        val result = CalendarEvents(calendar).invoke(mapOf("date" to "2026-12-17"), context)
        assertTrue(result.ok)
        assertEquals(listOf(tomorrow), calendar.asked)
        assertEquals(3, result.data["count"])
        assertEquals("מחר", result.data["day"])
        assertEquals(
            "מחר יש ביומן 3 אירועים.\n" +
                "כל היום: יום הולדת לדנה.\n" +
                "10:00 פגישה עם רונית · קפה ג'ו.\n" +
                "19:30 ארוחת שישי.",
            result.data["text"],
        )
        val first = (result.data["items"] as List<*>)[1] as Map<*, *>
        assertEquals("10:00", first["time"])
        assertEquals("11:00", first["end"])
        assertEquals("קפה ג'ו", first["location"])
    }

    @Test
    fun `no date is today, and an empty day says so`() = runTest {
        val calendar = FakeCalendar(readable = true, byDay = emptyMap())
        val result = CalendarEvents(calendar).invoke(emptyMap(), context)
        assertEquals(listOf(now.toLocalDate()), calendar.asked)
        assertEquals("היום אין אירועים ביומן.", result.data["text"])
        assertEquals(0, result.data["count"])
    }

    @Test
    fun `the day is named as people say it`() {
        val today = now.toLocalDate()
        assertEquals("היום", Agenda.dayLabel(today, today))
        assertEquals("מחרתיים", Agenda.dayLabel(today.plusDays(2), today))
        assertEquals("אתמול", Agenda.dayLabel(today.minusDays(1), today))
        assertEquals("ביום שלישי", Agenda.dayLabel(LocalDate.parse("2026-12-22"), today))
        assertEquals("ב-20 בינואר", Agenda.dayLabel(LocalDate.parse("2027-01-20"), today))
    }

    @Test
    fun `a long day lists eight events and counts the rest, and a night shift shows when it ends`() {
        val day = LocalDate.parse("2026-12-17")
        val many = (0 until 11).map { CalendarEntry("שיעור ${it + 1}", day.atTime(8 + it, 0)) }
        val text = Agenda.text(many, day, now.toLocalDate())
        assertEquals(1 + Agenda.MAX_LISTED + 1, text.lines().size)
        assertEquals("ועוד 3 אירועים.", text.lines().last())

        val shift = CalendarEntry("משמרת", day.minusDays(1).atTime(22, 0), day.atTime(6, 0))
        assertEquals("עד 06:00 משמרת.", Agenda.line(shift, day))
        assertEquals("08:00 אירוע בלי כותרת.", Agenda.line(CalendarEntry("  ", day.atTime(8, 0)), day))
    }

    @Test
    fun `a date that cannot be read fails`() = runTest {
        val result = CalendarEvents(FakeCalendar(readable = true, byDay = emptyMap()))
            .invoke(mapOf("date" to "פעם"), context)
        assertFalse(result.ok)
    }

    @Test
    fun `the coming events of today and tomorrow, with a time, the soonest first, once each`() = runTest {
        val today = now.toLocalDate()
        val shift = CalendarEntry("משמרת", today.atTime(23, 0), tomorrow.atTime(7, 0), eventId = 7)
        val calendar = FakeCalendar(
            readable = true,
            byDay = mapOf(
                today to listOf(
                    CalendarEntry("ישיבה", today.atTime(9, 0), eventId = 1),
                    CalendarEntry("רופא", today.atTime(16, 15), eventId = 2),
                    shift,
                ),
                // The shift goes over midnight, so tomorrow has it too.
                tomorrow to events + shift,
            ),
        )
        val upcoming = calendar.upcoming(now, limit = 3)
        assertEquals(listOf("רופא", "משמרת", "פגישה עם רונית."), upcoming.map { it.title })
        assertEquals(listOf(now.toLocalDate(), tomorrow), calendar.asked)
        assertEquals(emptyList<CalendarEntry>(), FakeCalendar(readable = false, byDay = mapOf()).upcoming(now, 3))
    }
}

package io.github.efrul.ozersheli.executors

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.builtins.HebrewDates
import io.github.efrul.ozersheli.data.db.OzerDatabase
import io.github.efrul.ozersheli.data.model.ReminderRepeat
import io.github.efrul.ozersheli.data.prefs.CalendarDates
import io.github.efrul.ozersheli.data.repo.RemindersRepository
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.events.DayPlan
import io.github.efrul.ozersheli.events.DayPlans
import io.github.efrul.ozersheli.platform.CalendarEntry
import io.github.efrul.ozersheli.platform.CalendarSource
import io.github.efrul.ozersheli.ui.calendar.DayEntry
import io.github.efrul.ozersheli.ui.calendar.EntrySource
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.Clock
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class CalendarEventsTest {
    // Wednesday 2026-12-16, 14:00.
    private val now = LocalDateTime.parse("2026-12-16T14:00")
    private val context = BuiltinContext(now)
    private val zone = ZoneId.of("Asia/Jerusalem")
    private val today = now.toLocalDate()
    private val tomorrow = LocalDate.parse("2026-12-17")

    private val db = OzerDatabase.inMemory(ApplicationProvider.getApplicationContext())
    private val reminders = RemindersRepository(db.reminders(), Clock.fixed(now.atZone(zone).toInstant(), zone))

    @After
    fun close() = db.close()

    private class FakeCalendar(private val readable: Boolean, private val byDay: Map<LocalDate, List<CalendarEntry>>) :
        CalendarSource {
        val asked = mutableListOf<LocalDate>()

        override fun canRead() = readable

        override suspend fun events(day: LocalDate): List<CalendarEntry> {
            asked += day
            return byDay[day].orEmpty()
        }

        override suspend fun daysWithEvents(from: LocalDate, until: LocalDate): Set<LocalDate> =
            byDay.filter { (day, events) -> day >= from && day < until && events.isNotEmpty() }.keys
    }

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

    private fun tool(calendar: CalendarSource, connect: Boolean = false, shown: CalendarDates = CalendarDates.BOTH) =
        CalendarEvents(DayPlans(calendar, reminders) { zone }, { DayNames(HebrewDates(), shown) }, { connect })

    private suspend fun remind(text: String, at: String, repeat: ReminderRepeat = ReminderRepeat.NONE) =
        reminders.create(text, LocalDateTime.parse(at).atZone(zone).toInstant(), repeat)

    private fun Map<String, Any?>.items() = (this["items"] as List<*>).map { it as Map<*, *> }

    private fun Map<String, Any?>.days() = (this["days"] as List<*>).map { it as Map<*, *> }

    @Test
    fun `when a day is free, between its events`() = runTest {
        val calendar = FakeCalendar(true, mapOf(tomorrow to events))
        suspend fun free(date: LocalDate, time: String = "") = tool(
            calendar,
        ).invoke(mapOf("range" to "free", "date" to date.toString(), "time" to time), context).data["text"]
        assertEquals("מחר פנוי עד 10:00 ומ-11:00 עד 19:30.\nכל היום: יום הולדת לדנה.", free(tomorrow))
        assertEquals("היום אין אירועים ביומן.", free(today))
        assertEquals(
            "מחר ב-10:30 יש ביומן: פגישה עם רונית, עד 11:00.",
            free(tomorrow, "10:30").toString().lines().first(),
        )
        assertEquals(
            "מחר ב-17:00 אין כלום ביומן. ב-19:30 יש: ארוחת שישי.",
            free(tomorrow, "17:00").toString().lines().first(),
        )
    }

    @Test
    fun `today is free from now, and an event with no end takes an hour`() = runTest {
        val day = mapOf(today to listOf(CalendarEntry("רופא", today.atTime(16, 0))))
        val text = tool(FakeCalendar(true, day)).invoke(mapOf("range" to "free"), context).data["text"]
        assertEquals("היום פנוי עד 16:00 ומ-17:00.", text)
    }

    @Test
    fun `next week is from its Sunday, and next month from its first day`() = runTest {
        // Today is a Wednesday, the 16th of December.
        val days = "2026-12-19 2026-12-20 2026-12-26 2026-12-27 2027-01-01 2027-01-31 2027-02-01"
            .split(' ').map(LocalDate::parse)
        val calendar = FakeCalendar(true, days.associateWith { listOf(CalendarEntry("ישיבה", it.atTime(9, 0))) })
        suspend fun asked(range: String) = tool(calendar).invoke(mapOf("range" to range), context).data
        val week = asked("next_week")
        assertEquals(listOf("2026-12-20", "2026-12-26"), week.days().map { it["date"] })
        assertEquals("בשבוע הבא", week["day"])
        assertEquals(listOf("2027-01-01", "2027-01-31"), asked("next_month").days().map { it["date"] })
    }

    @Test
    fun `when the coming week is free, the days with nothing first`() = runTest {
        suspend fun free(byDay: Map<LocalDate, List<CalendarEntry>>) =
            tool(FakeCalendar(true, byDay)).invoke(mapOf("range" to "free_week"), context).data
        remind("רופא שיניים", "2026-12-17T08:30")
        assertEquals("בשבוע הקרוב אין אירועים ביומן.", free(emptyMap())["text"])

        val after = tomorrow.plusDays(1)
        val vacation = listOf(CalendarEntry("חופשה", after.atStartOfDay(), allDay = true))
        val week = free(mapOf(tomorrow to events, after to vacation))
        val lines = week["text"].toString().lines()
        assertTrue(lines[0], lines[0].startsWith("אין אירועים היום, ב"))
        assertEquals(
            listOf("מחר פנוי עד 10:00 ומ-11:00 עד 19:30 (כל היום: יום הולדת לדנה).", "מחרתיים כל היום: חופשה."),
            lines.drop(1),
        )
        assertEquals(listOf(tomorrow, after).map { it.toString() }, week.days().map { it["date"] })
    }

    @Test
    fun `an event is found by its name, the next one or else the last one`() = runTest {
        val wedding = LocalDate.parse("2027-01-19")
        val flight = LocalDate.parse("2026-12-01")
        val calendar = FakeCalendar(
            readable = true,
            byDay = mapOf(
                flight to listOf(CalendarEntry("טיסה לרומא", flight.atTime(6, 0))),
                tomorrow to events,
                wedding to listOf(CalendarEntry("חתונה של דנה ומיכאל", wedding.atTime(19, 0))),
                wedding.plusDays(1) to listOf(CalendarEntry("שבע ברכות לדנה", wedding.plusDays(1).atTime(19, 0))),
            ),
        )
        remind("רופא שיניים", "2026-12-20T08:30")

        suspend fun text(said: String) = tool(calendar).invoke(mapOf("text" to said), context).data["text"]
        assertEquals("חתונה של דנה ומיכאל: ב-19 בינואר ב-19:00, בעוד 34 ימים.", text("חתונה של דנה"))
        assertEquals("יום הולדת לדנה: מחר.", text("יום ההולדת של דנה"))
        assertEquals("תזכורת: רופא שיניים: ביום ראשון ב-08:30, בעוד 4 ימים.", text("תור לרופא שיניים"))
        assertEquals("טיסה לרומא: ב-1 בדצמבר ב-06:00, לפני 15 ימים.", text("הטיסה"))
        assertEquals("לא מצאתי ביומן \"חתונה של רונית\".", text("חתונה של רונית"))
    }

    @Test
    fun `the next birthdays are told by their day, each once`() = runTest {
        val spring = LocalDate.parse("2027-04-08")
        fun allDay(title: String, day: LocalDate) = CalendarEntry(title, day.atStartOfDay(), allDay = true)
        val calendar = FakeCalendar(
            readable = true,
            byDay = mapOf(
                tomorrow to events,
                spring to listOf(allDay("Yael's birthday", spring), allDay("יום הזיכרון", spring)),
                tomorrow.plusYears(1) to listOf(allDay("יום הולדת לדנה", tomorrow.plusYears(1))),
            ),
        )
        suspend fun ask(source: CalendarSource) = tool(source).invoke(mapOf("range" to "birthdays"), context).data
        assertEquals(
            "ימי ההולדת הקרובים:\nיום הולדת לדנה: מחר.\nYael's birthday: ב-8 באפריל, בעוד 113 ימים.",
            ask(calendar)["text"],
        )
        assertEquals(2, ask(calendar).items().size)
        assertEquals("אין ימי הולדת ביומן בשנה הקרובה.", ask(FakeCalendar(true, emptyMap()))["text"])
    }

    @Test
    fun `a day has its events and its reminders by the hour, all-day first`() = runTest {
        remind("לקחת תרופה", "2026-12-17T12:00")
        remind("לקנות חלב", "2026-12-18T09:00")
        val result = tool(FakeCalendar(readable = true, byDay = mapOf(tomorrow to events)))
            .invoke(mapOf("date" to "2026-12-17"), context)
        assertTrue(result.ok)
        assertEquals(3, result.data["count"])
        assertEquals(1, result.data["reminders"])
        assertEquals("מחר", result.data["day"])
        assertEquals(
            "מחר יש 3 אירועים ותזכורת אחת.\n" +
                "כל היום: יום הולדת לדנה.\n" +
                "10:00 פגישה עם רונית · קפה ג'ו.\n" +
                "12:00 תזכורת: לקחת תרופה.\n" +
                "19:30 ארוחת שישי.",
            result.data["text"],
        )
        val meeting = result.data.items()[1]
        assertEquals("10:00", meeting["time"])
        assertEquals("11:00", meeting["end"])
        assertEquals("קפה ג'ו", meeting["location"])
        assertEquals("phone", meeting["kind"])
        assertEquals("reminder", result.data.items()[2]["kind"])
        val head = result.data.days().single()
        assertEquals("מחר", head["label"])
        assertEquals("יום חמישי", head["weekday"])
        assertEquals("ז׳ בטבת", head["hebrew"])
        assertEquals("17 בדצמבר", head["civil"])
        assertEquals("ז׳", head["number"])
        assertEquals("טבת", head["month"])
    }

    @Test
    fun `events alone are said to be in the calendar`() = runTest {
        val result = tool(FakeCalendar(readable = true, byDay = mapOf(tomorrow to events.take(1))))
            .invoke(mapOf("date" to "2026-12-17"), context)
        assertEquals("מחר יש ביומן אירוע אחד.\nכל היום: יום הולדת לדנה.", result.data["text"])
    }

    @Test
    fun `no date is today, and an empty day says so`() = runTest {
        val calendar = FakeCalendar(readable = true, byDay = emptyMap())
        val result = tool(calendar, connect = true).invoke(emptyMap(), context)
        assertEquals(listOf(today), calendar.asked)
        assertEquals("היום אין אירועים ואין תזכורות.", result.data["text"])
        assertEquals(0, result.data["count"])
        assertEquals("a free day has its name still", "היום", result.data.days().single()["label"])
        assertEquals(true, result.data["connect"])
        remind("לקנות חלב", "2026-12-16T18:00")
        assertEquals("היום יש תזכורת אחת.\n18:00 תזכורת: לקנות חלב.", tool(calendar).text())
    }

    private suspend fun CalendarEvents.text(vararg args: Pair<String, String>) =
        invoke(mapOf(*args), context).data["text"]

    @Test
    fun `of today only what is left is told, and each knows where it stands`() = runTest {
        val calendar = FakeCalendar(
            readable = true,
            byDay = mapOf(
                today to listOf(
                    CalendarEntry("ישיבת צוות", today.atTime(9, 0), today.atTime(10, 0)),
                    CalendarEntry("סדנה", today.atTime(13, 0), today.atTime(15, 0)),
                    CalendarEntry("רופא", today.atTime(14, 40)),
                    CalendarEntry("משמרת", today.atTime(22, 0), tomorrow.atTime(6, 0)),
                ),
            ),
        )
        remind("להתקשר לבנק", "2026-12-16T08:30")
        val data = tool(calendar).invoke(emptyMap(), context).data
        assertEquals(
            "היום יש עוד 3 אירועים ותזכורת אחת.\n" +
                "08:30 תזכורת: להתקשר לבנק.\n" +
                "13:00 סדנה.\n" +
                "14:40 רופא.\n" +
                "22:00 משמרת.",
            data["text"],
        )
        assertEquals(
            // A reminder waits until it is done.
            listOf("late", "over", "now", "next", null),
            data.items().map { it["state"] },
        )
        assertEquals("בעוד 40 דקות", data.items()[3]["away"])

        val evening = BuiltinContext(LocalDateTime.parse("2026-12-16T23:00"))
        reminders.pendingNow().forEach { reminders.complete(it.id) }
        val morning = FakeCalendar(readable = true, byDay = mapOf(today to calendar.events(today).take(1)))
        assertEquals("להיום לא נשאר כלום.", tool(morning).invoke(emptyMap(), evening).data["text"])
    }

    @Test
    fun `a reminder of every day is on each day that is asked about, and once in a week`() = runTest {
        remind("לקחת תרופה", "2026-12-16T20:00", ReminderRepeat.DAILY)
        val calendar = FakeCalendar(readable = true, byDay = mapOf(tomorrow to events.drop(1)))
        assertEquals(
            "ביום ראשון יש תזכורת אחת.\n20:00 תזכורת: לקחת תרופה.",
            tool(calendar).text("date" to "2026-12-20"),
        )
        val week = tool(calendar).invoke(mapOf("range" to "week"), context).data
        assertEquals(
            "בשבוע הקרוב יש 2 אירועים ותזכורת אחת.\n" +
                "היום 20:00 תזכורת: לקחת תרופה, כל יום.\n" +
                "מחר 10:00 פגישה עם רונית · קפה ג'ו.\n" +
                "מחר 19:30 ארוחת שישי.",
            week["text"],
        )
        assertEquals(listOf("היום", "מחר"), week.days().map { it["label"] })
    }

    @Test
    fun `the coming month is asked about like the week`() = runTest {
        val far = today.plusDays(20)
        val meeting = CalendarEntry("אסיפת הורים", far.atTime(19, 0), far.atTime(20, 0))
        val calendar = FakeCalendar(
            readable = true,
            byDay = mapOf(tomorrow to events.drop(1), far to listOf(meeting), today.plusMonths(1) to listOf(meeting)),
        )
        val month = tool(calendar).invoke(mapOf("range" to "month"), context).data
        assertEquals(3, month["count"])
        assertEquals("בחודש הקרוב יש ביומן 3 אירועים.", (month["text"] as String).lines().first())
    }

    @Test
    fun `today and tomorrow are asked about together`() = runTest {
        remind("לקחת תרופה", "2026-12-16T20:00")
        val calendar = FakeCalendar(readable = true, byDay = mapOf(tomorrow to events.drop(1)))
        val both = tool(calendar).invoke(mapOf("range" to "two_days"), context).data
        assertEquals(
            "היום ומחר יש 2 אירועים ותזכורת אחת.\n" +
                "היום 20:00 תזכורת: לקחת תרופה.\n" +
                "מחר 10:00 פגישה עם רונית · קפה ג'ו.\n" +
                "מחר 19:30 ארוחת שישי.",
            both["text"],
        )
        assertEquals(listOf("היום", "מחר"), both.days().map { it["label"] })
        val none = tool(FakeCalendar(readable = true, byDay = emptyMap())).text(
            "range" to "two_days",
            "date" to "2026-12-20",
        )
        assertEquals("ביום ראשון וביום שני אין אירועים ואין תזכורות.", none)
    }

    @Test
    fun `the next event is after now, a meeting before a birthday of the same day`() = runTest {
        val calendar = FakeCalendar(
            readable = true,
            byDay = mapOf(
                today to listOf(CalendarEntry("ישיבת צוות", today.atTime(9, 0), today.atTime(10, 0))),
                tomorrow to events,
            ),
        )
        val next = tool(calendar).invoke(mapOf("range" to "next"), context).data
        assertEquals("האירוע הבא: מחר ב-10:00, פגישה עם רונית · קפה ג'ו.", next["text"])
        assertEquals(1, next.items().size)
        val none = tool(FakeCalendar(readable = true, byDay = emptyMap()))
        assertEquals("אין אירועים ביומן בחודשיים הקרובים.", none.text("range" to "next"))
    }

    @Test
    fun `a day that is past has only what was in the calendar`() = runTest {
        val yesterday = today.minusDays(1)
        remind("לקנות חלב", "2026-12-15T18:00")
        val calendar = FakeCalendar(
            readable = true,
            byDay = mapOf(yesterday to listOf(CalendarEntry("רופא", yesterday.atTime(11, 0)))),
        )
        assertEquals("אתמול היה ביומן אירוע אחד.\n11:00 רופא.", tool(calendar).text("date" to "2026-12-15"))
        assertEquals("ביום שני לא היו אירועים ביומן.", tool(calendar).text("date" to "2026-12-14"))
    }

    @Test
    fun `the leaf follows the dates of the settings`() = runTest {
        val calendar = FakeCalendar(readable = true, byDay = emptyMap())
        val day = tool(calendar, shown = CalendarDates.GREGORIAN).invoke(emptyMap(), context).data.days().single()
        assertEquals("16", day["number"])
        assertEquals("דצמבר", day["month"])
        assertEquals(null, day["hebrew"])
    }

    @Test
    fun `the day is named as people say it`() {
        assertEquals("היום", Agenda.dayLabel(today, today))
        assertEquals("מחרתיים", Agenda.dayLabel(today.plusDays(2), today))
        assertEquals("אתמול", Agenda.dayLabel(today.minusDays(1), today))
        assertEquals("ביום שלישי", Agenda.dayLabel(LocalDate.parse("2026-12-22"), today))
        assertEquals("ב-20 בינואר", Agenda.dayLabel(LocalDate.parse("2027-01-20"), today))
    }

    @Test
    fun `a long day lists eight and counts the rest, and a night shift shows when it ends`() {
        fun event(title: String, at: LocalTime?) = DayEntry(title, EntrySource.OURS, at)
        val many = (0 until 11).map { event("שיעור ${it + 1}", LocalTime.of(8 + it, 0)) }
        val text = Agenda.day(DayPlan(tomorrow, many), now)
        assertEquals(1 + Agenda.MAX_LISTED + 1, text.lines().size)
        assertEquals("ועוד 3.", text.lines().last())
        assertEquals("ועוד אחד.", Agenda.day(DayPlan(tomorrow, many.take(9)), now).lines().last())

        val shift = DayEntry("משמרת", EntrySource.OURS, until = LocalTime.of(6, 0), goesOn = true)
        assertEquals("עד 06:00 משמרת.", Agenda.line(shift))
        assertEquals("08:00 אירוע בלי כותרת.", Agenda.line(event("  ", LocalTime.of(8, 0))))
    }

    @Test
    fun `a date that cannot be read fails`() = runTest {
        val result = tool(FakeCalendar(readable = true, byDay = emptyMap())).invoke(mapOf("date" to "פעם"), context)
        assertFalse(result.ok)
    }

    @Test
    fun `the coming events of today and tomorrow, with a time, the soonest first, once each`() = runTest {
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
        assertEquals(listOf(today, tomorrow), calendar.asked)
        assertEquals(emptyList<CalendarEntry>(), FakeCalendar(readable = false, byDay = mapOf()).upcoming(now, 3))
    }
}

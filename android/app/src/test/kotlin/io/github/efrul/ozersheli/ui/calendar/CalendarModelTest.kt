package io.github.efrul.ozersheli.ui.calendar

import io.github.efrul.ozersheli.builtins.HebrewDateParts
import io.github.efrul.ozersheli.builtins.HebrewDates
import io.github.efrul.ozersheli.builtins.HebrewYearly
import io.github.efrul.ozersheli.data.model.CalendarEvent
import io.github.efrul.ozersheli.data.model.EventRepeat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** The month view and the events of the calendar (U21, U22). */
class CalendarModelTest {
    private val dates = HebrewDates()
    private val zone = ZoneId.of("Asia/Jerusalem")
    private val day = LocalDate.of(2026, 12, 20)

    @Test
    fun `a Gregorian month has whole weeks from Sunday, and both titles`() {
        val month = CalendarModel.month(MonthBasis.GREGORIAN, day, dates)
        assertEquals("דצמבר 2026", month.title)
        assertEquals("כסלו–טבת תשפ״ז", month.subtitle)
        assertEquals(DayOfWeek.SUNDAY, month.first.dayOfWeek)
        assertEquals(DayOfWeek.SATURDAY, month.last.dayOfWeek)
        assertEquals(31, month.weeks.flatten().count { it.inMonth })
        val twentieth = month.weeks.flatten().single { it.date == day }
        assertEquals("20", twentieth.gregorian)
        assertEquals("י׳", twentieth.hebrew)
    }

    @Test
    fun `a Hebrew month starts on its 1st, and moves by Hebrew months`() {
        val month = CalendarModel.month(MonthBasis.HEBREW, day, dates)
        assertEquals("טבת תשפ״ז", month.title)
        assertEquals("דצמבר 2026–ינואר 2027", month.subtitle)
        val days = month.weeks.flatten().filter { it.inMonth }
        assertEquals("א׳", days.first().hebrew)
        assertEquals(29, days.size)
        val next = CalendarModel.move(MonthBasis.HEBREW, day, 1)
        assertEquals("שבט תשפ״ז", CalendarModel.month(MonthBasis.HEBREW, next, dates).title)
        val back = CalendarModel.move(MonthBasis.HEBREW, day, -2)
        assertEquals("חשון תשפ״ז", CalendarModel.month(MonthBasis.HEBREW, back, dates).title)
    }

    /** The marks are read after the month is shown, and a day that is another object is composed again. */
    @Test
    fun `a day that got no mark stays the same object`() {
        val month = CalendarModel.month(MonthBasis.GREGORIAN, day, dates)
        val marked = CalendarModel.marked(month) { if (it == day) listOf(DayMark.REMINDER) else emptyList() }
        for ((before, after) in month.weeks.flatten() zip marked.weeks.flatten()) {
            if (before.date == day) assertEquals(listOf(DayMark.REMINDER), after.marks) else assertSame(before, after)
        }
    }

    @Test
    fun `an event by a Hebrew date is stored with it, and falls on it each year`() {
        val draft = EventDraft(
            title = " חתונה של רוני ",
            hebrew = true,
            date = LocalDate.of(2027, 1, 5),
            start = LocalTime.of(19, 0),
            end = LocalTime.of(1, 0),
            repeat = "HEBREW_YEARLY",
        )
        val event = eventOf(draft, null, zone).copy(id = 7)
        assertEquals("חתונה של רוני", event.title)
        assertEquals(EventRepeat.HEBREW_YEARLY, event.repeat)
        assertEquals(CalendarEvent.BASIS_HEBREW, event.dateBasis)
        assertEquals(26, event.hebrewDay)
        assertEquals(5787, event.hebrewYear)
        assertTrue("an end before the start is the next day", event.endAt!! > event.startAt)

        val back = draftOf(event, zone)
        assertEquals(draft.copy(id = 7, title = "חתונה של רוני", savedDate = draft.date), back)

        val later = CalendarModel.occurrences(listOf(event), LocalDate.of(2028, 1, 1), LocalDate.of(2028, 2, 1), zone)
        assertEquals(1, later.size)
        val entry = CalendarModel.entry(event, zone)
        assertEquals(LocalTime.of(19, 0), entry.time)
        assertEquals("HEBREW_YEARLY", entry.repeat)
    }

    @Test
    fun `a yearly Hebrew date not in every year asks once, and only then`() {
        val adar = EventDraft(date = LocalDate.of(2028, 3, 12), repeat = "HEBREW_YEARLY") // י״ד באדר תשפ״ח
        assertEquals(RuleQuestion.ADAR, questionFor(adar))
        assertNull(questionFor(adar.copy(repeat = "NONE")))
        val adarI = EventDraft(date = LocalDate.of(2027, 2, 21), repeat = "HEBREW_YEARLY") // י״ד באדר א׳ תשפ״ז
        assertNull(questionFor(adarI))
        assertEquals(HebrewYearly.ADAR_I, ruleFor(adarI))
        val year = (5787..5795).first { HebrewDateParts.daysIn(it, CHESHVAN) == 30 }
        val cheshvan30 = EventDraft(date = HebrewDateParts(30, CHESHVAN, year).date, repeat = "HEBREW_YEARLY")
        assertEquals(RuleQuestion.SHORT_MONTH, questionFor(cheshvan30))
        // Once answered, a saved event keeps its answer until its date changes.
        val saved = adar.copy(rule = HebrewYearly.BOTH_ADARS, savedDate = adar.date)
        assertNull(questionFor(saved))
        assertTrue(keepsRule(saved))
        assertEquals(RuleQuestion.ADAR, questionFor(saved.copy(date = adar.date.plusDays(1))))
    }

    @Test
    fun `an event that starts at another hour stays as long as it was`() {
        val draft =
            EventDraft(date = LocalDate.of(2026, 12, 22), start = LocalTime.of(19, 0), end = LocalTime.of(20, 30))
        assertEquals(LocalTime.of(9, 30), startingAt(draft, LocalTime.of(8, 0)).end)
        assertEquals(null, startingAt(draft.copy(end = null), LocalTime.of(8, 0)).end)
    }

    @Test
    fun `the day list puts all-day lines first, then by time`() {
        val sorted = CalendarModel.sorted(
            listOf(
                DayEntry("ב", EntrySource.OURS, time = LocalTime.of(18, 0)),
                DayEntry("א", EntrySource.DEVICE, time = LocalTime.of(9, 0)),
                DayEntry("טיול", EntrySource.OURS),
            ),
        )
        assertEquals(listOf("טיול", "א", "ב"), sorted.map { it.title })
    }

    @Test
    fun `the months to choose from are those of the year, by the calendar shown`() {
        val gregorian = CalendarModel.months(MonthBasis.GREGORIAN, 2026, dates)
        assertEquals(12, gregorian.size)
        assertEquals("ינואר", gregorian.first().name)
        assertEquals(LocalDate.of(2026, 1, 1), gregorian.first().first)

        // תשפ״ז is a leap year: 13 months, from Tishrei to Elul, with two Adars.
        val year = CalendarModel.year(MonthBasis.HEBREW, day)
        assertEquals(5787, year)
        val hebrew = CalendarModel.months(MonthBasis.HEBREW, year, dates)
        assertEquals(13, hebrew.size)
        assertEquals("תשרי", hebrew.first().name)
        assertEquals("אלול", hebrew.last().name)
        assertEquals(2, hebrew.count { it.name.startsWith("אדר") })
        assertEquals(12, CalendarModel.months(MonthBasis.HEBREW, year + 1, dates).size)
        // Each is a day in its month, and they come in order.
        assertEquals(hebrew.map { it.first }.sorted(), hebrew.map { it.first })
    }

    private companion object {
        const val CHESHVAN = 8
    }
}

class PlaceTimeTest {
    @Test
    fun `a time at a place in Israel shows at the phone's own hour abroad`() {
        val friday = LocalDate.of(2026, 12, 18)
        val israel = ZoneId.of("Asia/Jerusalem")
        assertEquals(LocalTime.of(16, 0), CalendarModel.localTime(friday, LocalTime.of(16, 0), israel, israel))
        assertEquals(
            LocalTime.of(9, 0),
            CalendarModel.localTime(friday, LocalTime.of(16, 0), israel, ZoneId.of("America/New_York")),
        )
    }

    /** The months are pages beside each other: each has its place, through two cycles of 19 Hebrew years. */
    @Test
    fun `every month has a page, and the next one is the next page`() {
        MonthBasis.entries.forEach { basis ->
            var month = CalendarModel.range(basis, LocalDate.of(1998, 1, 1)).start
            var page = CalendarModel.page(basis, month)
            repeat(38 * 12) {
                assertEquals(month, CalendarModel.at(basis, page))
                assertEquals(page, CalendarModel.page(basis, CalendarModel.range(basis, month).endInclusive))
                month = CalendarModel.move(basis, month, 1)
                page++
            }
        }
    }

    @Test
    fun `a week and a day have pages too`() {
        val sunday = LocalDate.of(2026, 12, 20)
        val page = weekPage(sunday)
        (0L..6L).forEach { assertEquals(page, weekPage(sunday.plusDays(it))) }
        assertEquals(page - 1, weekPage(sunday.minusDays(1)))
        listOf(page, weekPage(LocalDate.of(1948, 5, 14))).forEach {
            assertEquals(DayOfWeek.SUNDAY, weekAt(it).dayOfWeek)
            assertEquals(it, weekPage(weekAt(it)))
        }
        assertEquals(sunday, dayAt(dayPage(sunday)))
    }
}

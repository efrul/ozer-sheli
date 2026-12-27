package io.github.efrul.ozersheli.builtins

import com.kosherjava.zmanim.hebrewcalendar.JewishCalendar
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.DayOfWeek
import java.time.LocalDate

/** The days an event of the calendar falls on, in a month view and over a whole cycle of 19 years (ADR-0020). */
class EventDatesTest {
    private val first = LocalDate.of(2027, 1, 5) // כ״ו בטבת תשפ״ז
    private val cycleEnd = LocalDate.of(2046, 1, 1)

    @Test
    fun `a Hebrew yearly event falls on its Hebrew date in each of 19 years, and nowhere else`() {
        val days = EventDates.between(first, EventDates.HEBREW_YEARLY, first, cycleEnd)
        assertEquals(19, days.size)
        days.forEach { assertEquals(26 to JewishCalendar.TEVES, HebrewYearly.of(it), "$it") }
        assertEquals(19, days.map { JewishCalendar(it).jewishYear }.toSet().size)
        // A month view holds the day of its year only.
        val january2028 = EventDates.between(
            first,
            EventDates.HEBREW_YEARLY,
            LocalDate.of(2028, 1, 1),
            LocalDate.of(2028, 2, 1),
        )
        assertEquals(listOf(HebrewYearly.next(26, JewishCalendar.TEVES, null, LocalDate.of(2027, 2, 1))), january2028)
    }

    @Test
    fun `the last day of every month, by either calendar, and the first of a Hebrew one`() {
        val until = LocalDate.of(2028, 1, 1)
        val from = LocalDate.of(2027, 1, 1)
        val ends = EventDates.between(from.minusDays(1), MonthDays.MONTH_END, from, until)
        assertEquals((1..12).map { LocalDate.of(2027, it, 1).let { m -> m.withDayOfMonth(m.lengthOfMonth()) } }, ends)

        val hebrewEnds = EventDates.between(first, MonthDays.HEBREW_MONTH_END, from, cycleEnd)
        assertEquals(LocalDate.of(2027, 1, 8), hebrewEnds.first())
        val starts = EventDates.between(first, MonthDays.HEBREW_MONTHLY, from, cycleEnd, hebrewDay = 1)
        assertEquals(hebrewEnds.map { it.plusDays(1) }.filter { it.isBefore(cycleEnd) }, starts)
        starts.forEach { assertEquals(1, JewishCalendar(it).jewishDayOfMonth, "$it") }

        // The 30th of every month is the last day of one that has 29.
        val thirtieths = EventDates.between(first, MonthDays.HEBREW_MONTHLY, first, cycleEnd, hebrewDay = 30)
        assertEquals(hebrewEnds, thirtieths)
    }

    @Test
    fun `what comes back every month is said by its day`() {
        assertEquals("ביום האחרון של כל חודש", MonthDays.text(MonthDays.MONTH_END))
        assertEquals("בכל ראש חודש", MonthDays.text(MonthDays.HEBREW_MONTHLY, 1))
        assertEquals("בט״ו בכל חודש עברי", MonthDays.text(MonthDays.HEBREW_MONTHLY, 15))
        assertEquals(null, MonthDays.text(EventDates.MONTHLY))
    }

    @Test
    fun `Adar falls in Adar II of a leap year, or in both with its rule, across the cycle`() {
        val purim = LocalDate.of(2027, 3, 23) // י״ד באדר ב׳ תשפ״ז, a leap year
        val days = EventDates.between(purim, EventDates.HEBREW_YEARLY, purim, cycleEnd, 14, HebrewYearly.ADAR)
        assertEquals(19, days.size)
        for (day in days) {
            val c = JewishCalendar(day)
            assertEquals(14, c.jewishDayOfMonth)
            assertEquals(if (c.isJewishLeapYear) JewishCalendar.ADAR_II else JewishCalendar.ADAR, c.jewishMonth, "$day")
        }

        val both = EventDates.between(
            purim.minusMonths(2),
            EventDates.HEBREW_YEARLY,
            purim.minusMonths(2),
            cycleEnd,
            14,
            HebrewYearly.ADAR,
            HebrewYearly.BOTH_ADARS,
        )
        val leapYears = both.map { JewishCalendar(it) }.filter { it.isJewishLeapYear }.map { it.jewishYear }.toSet()
        assertEquals(19 + leapYears.size, both.size, "two days in each leap year")
    }

    @Test
    fun `the 30th of a short Cheshvan falls on the 29th, or on the 1st of Kislev by its rule`() {
        val start = LocalDate.of(2026, 9, 1)
        val end = LocalDate.of(2045, 9, 1) // 19 Cheshvans: 5787 to 5805
        val day29 = EventDates.between(start, EventDates.HEBREW_YEARLY, start, end, 30, JewishCalendar.CHESHVAN)
        val nextDay = EventDates.between(
            start,
            EventDates.HEBREW_YEARLY,
            start,
            end,
            30,
            JewishCalendar.CHESHVAN,
            HebrewYearly.NEXT_DAY,
        )
        assertEquals(19, day29.size)
        assertEquals(19, nextDay.size)
        var short = 0
        day29.zip(nextDay).forEach { (a, b) ->
            val c = JewishCalendar(a)
            assertEquals(JewishCalendar.CHESHVAN, c.jewishMonth)
            if (c.jewishDayOfMonth == 29) {
                short++
                assertEquals(1 to JewishCalendar.KISLEV, HebrewYearly.of(b))
            } else {
                assertEquals(a, b)
            }
        }
        assertTrue(short in 1..18, "some years have a short Cheshvan, some a long one ($short)")
    }

    @Test
    fun `weekly, monthly and yearly events fall on their days`() {
        val tuesday = LocalDate.of(2027, 1, 5)
        val weekly = EventDates.between(tuesday, EventDates.WEEKLY, LocalDate.of(2027, 2, 1), LocalDate.of(2027, 3, 1))
        assertEquals(4, weekly.size)
        weekly.forEach { assertEquals(DayOfWeek.TUESDAY, it.dayOfWeek) }

        val the31st = LocalDate.of(2027, 1, 31)
        val monthly = EventDates.between(the31st, EventDates.MONTHLY, the31st, LocalDate.of(2027, 6, 1))
        assertEquals(listOf(1, 3, 5), monthly.map { it.monthValue }, "a month without the 31st is skipped")

        val leapDay = LocalDate.of(2028, 2, 29)
        val yearly = EventDates.between(leapDay, EventDates.YEARLY, leapDay, LocalDate.of(2033, 1, 1))
        assertEquals(
            listOf(
                leapDay,
                LocalDate.of(2029, 2, 28),
                LocalDate.of(2030, 2, 28),
                LocalDate.of(2031, 2, 28),
                LocalDate.of(2032, 2, 29),
            ),
            yearly,
        )

        val daily = EventDates.between(tuesday, EventDates.DAILY, LocalDate.of(2027, 1, 1), LocalDate.of(2027, 1, 8))
        assertEquals((5..7).toList(), daily.map { it.dayOfMonth })
    }

    @Test
    fun `an event that does not repeat falls on its day only, and none falls before it`() {
        assertEquals(
            listOf(first),
            EventDates.between(first, EventDates.NONE, LocalDate.of(2027, 1, 1), LocalDate.of(2027, 2, 1)),
        )
        assertEquals(
            emptyList<LocalDate>(),
            EventDates.between(first, EventDates.NONE, LocalDate.of(2027, 2, 1), LocalDate.of(2027, 3, 1)),
        )
        assertEquals(
            emptyList<LocalDate>(),
            EventDates.between(first, EventDates.WEEKLY, LocalDate.of(2026, 12, 1), first),
        )
    }

    @Test
    fun `Hebrew months cover the cycle day by day, with 13 months in a leap year`() {
        var day = HebrewMonths.of(LocalDate.of(2026, 9, 12)).start // א׳ בתשרי תשפ״ז
        val months = mutableMapOf<Int, Int>()
        while (day.isBefore(cycleEnd)) {
            val month = HebrewMonths.of(day)
            assertEquals(1, JewishCalendar(month.start).jewishDayOfMonth)
            assertEquals(HebrewMonths.next(day), month.endInclusive.plusDays(1))
            assertEquals(month.start, HebrewMonths.previous(HebrewMonths.next(day)))
            val year = JewishCalendar(month.start).jewishYear
            months[year] = (months[year] ?: 0) + 1
            day = HebrewMonths.next(day)
        }
        months.filterKeys { it in 5787..5805 }.forEach { (year, count) ->
            assertEquals(if (JewishCalendar.isJewishLeapYear(year)) 13 else 12, count, "$year")
        }
    }
}

class HebrewDatePartsTest {
    @Test
    fun `parts go to a date and back, and a leap year has both Adars`() {
        val date = LocalDate.of(2027, 1, 5)
        val parts = HebrewDateParts.of(date)
        assertEquals(HebrewDateParts(26, JewishCalendar.TEVES, 5787), parts)
        assertEquals(date, parts.date)
        assertEquals("טבת", HebrewDateParts.monthName(5787, JewishCalendar.TEVES))
        assertEquals(13, HebrewDateParts.months(5787).size)
        assertEquals("אדר א׳", HebrewDateParts.monthName(5787, JewishCalendar.ADAR))
        assertEquals(12, HebrewDateParts.months(5788).size)
        assertEquals(JewishCalendar.TISHREI, HebrewDateParts.months(5788).first())
        // A day the month lacks falls on its last.
        val short = HebrewDateParts(30, JewishCalendar.CHESHVAN, 5787)
        assertEquals(HebrewDateParts.daysIn(5787, JewishCalendar.CHESHVAN), HebrewDateParts.of(short.date).day)
    }

    @Test
    fun `havdalah is on the day that ends Shabbat, and sunset turns the date`() {
        val friday = LocalDate.of(2026, 12, 18)
        assertEquals(null, DayZmanim.havdalahOn(friday))
        val havdalah = DayZmanim.havdalahOn(friday.plusDays(1))
        assertEquals("צאת השבת", havdalah?.name)
        assertTrue(havdalah!!.at.toLocalTime().isAfter(DayZmanim.sunset(friday.plusDays(1))))
    }
}

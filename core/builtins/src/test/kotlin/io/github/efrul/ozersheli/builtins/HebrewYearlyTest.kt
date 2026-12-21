package io.github.efrul.ozersheli.builtins

import com.kosherjava.zmanim.hebrewcalendar.JewishCalendar
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDate

/** A date that comes back every year by the Hebrew calendar, over a whole cycle of 19 years (ADR-0020). */
class HebrewYearlyTest {
    private val start = LocalDate.of(2026, 12, 21) // in Tevet 5787

    /** Each next date, from [start] on, for 19 years. */
    private fun years(day: Int, month: Int, rule: String? = null): List<LocalDate> {
        val dates = mutableListOf<LocalDate>()
        var from = start
        repeat(19) {
            val next = HebrewYearly.next(day, month, rule, from)
            dates += next
            from = next.plusDays(1)
        }
        return dates
    }

    @Test
    fun `an ordinary date falls on it every year, once a year`() {
        val dates = years(26, JewishCalendar.TEVES)
        dates.forEach { assertEquals(26 to JewishCalendar.TEVES, HebrewYearly.of(it)) }
        assertEquals(LocalDate.of(2027, 1, 5), dates.first())
        assertEquals(19, dates.map { JewishCalendar(it).jewishYear }.toSet().size)
    }

    @Test
    fun `Adar of a common year falls in Adar II, Adar I or both in a leap year, by its rule`() {
        val leapYears = (5787..5805).filter { JewishCalendar.isJewishLeapYear(it) }
        assertEquals(7, leapYears.size, "seven leap years in a cycle")

        val adar2 = years(14, HebrewYearly.ADAR)
        for (date in adar2) {
            val c = JewishCalendar(date)
            assertEquals(14, c.jewishDayOfMonth)
            val expected = if (c.isJewishLeapYear) JewishCalendar.ADAR_II else JewishCalendar.ADAR
            assertEquals(expected, c.jewishMonth, "the Adar of Purim, $date")
        }
        years(14, HebrewYearly.ADAR, HebrewYearly.ADAR_I).forEach {
            assertEquals(JewishCalendar.ADAR, JewishCalendar(it).jewishMonth)
        }

        val both = HebrewYearly.dates(14, HebrewYearly.ADAR, HebrewYearly.BOTH_ADARS, leapYears.first())
        assertEquals(listOf(JewishCalendar.ADAR, JewishCalendar.ADAR_II), both.map { JewishCalendar(it).jewishMonth })
        // Both, from the start: the two of each leap year and the one of each common year.
        assertEquals(
            19 + 7,
            (5787..5805).sumOf {
                HebrewYearly.dates(14, HebrewYearly.ADAR, HebrewYearly.BOTH_ADARS, it).size
            },
        )

        // A date set in Adar II falls in Adar in a common year.
        val fromAdar2 = HebrewYearly.dates(7, HebrewYearly.ADAR_2, null, 5788).single()
        assertFalse(JewishCalendar.isJewishLeapYear(5788))
        assertEquals(7 to JewishCalendar.ADAR, HebrewYearly.of(fromAdar2))
    }

    @Test
    fun `the 30th of a month that is short this year is the 29th, or the 1st of the next month`() {
        val day29 = years(30, JewishCalendar.KISLEV, HebrewYearly.DAY_29)
        val next = years(30, JewishCalendar.KISLEV, HebrewYearly.NEXT_DAY)
        var short = 0
        day29.zip(next).forEach { (a, b) ->
            val c = JewishCalendar(a)
            if (c.jewishDayOfMonth == 30) {
                assertEquals(a, b, "a long Kislev has its 30th")
            } else {
                short++
                assertEquals(29 to JewishCalendar.KISLEV, HebrewYearly.of(a))
                assertEquals(1 to JewishCalendar.TEVES, HebrewYearly.of(b))
            }
        }
        assertTrue(short > 0, "some years in a cycle have a short Kislev")
    }

    @Test
    fun `the questions are asked only for Adar and for the 30th of a month that can be short`() {
        // 5787 is a leap year: its Adars need no question, and one in Adar I keeps it. 5788 is common.
        val adar1 = HebrewYearly.dates(14, HebrewYearly.ADAR, HebrewYearly.ADAR_I, 5787).single()
        val adar2 = HebrewYearly.dates(14, HebrewYearly.ADAR_2, null, 5787).single()
        val commonAdar = HebrewYearly.dates(14, HebrewYearly.ADAR, null, 5788).single()
        assertFalse(HebrewYearly.asksAdar(adar1))
        assertFalse(HebrewYearly.asksAdar(adar2))
        assertTrue(HebrewYearly.asksAdar(commonAdar))
        assertEquals(HebrewYearly.ADAR_I, HebrewYearly.ruleOf(adar1))
        assertEquals(null, HebrewYearly.ruleOf(adar2))
        assertFalse(HebrewYearly.asksAdar(LocalDate.of(2027, 1, 5)))
        val kislev30 = HebrewYearly.dates(30, JewishCalendar.KISLEV, null, 5787).single()
        assertTrue(HebrewYearly.asksShortMonth(kislev30) || HebrewYearly.of(kislev30).first == 29)
        assertFalse(HebrewYearly.asksShortMonth(LocalDate.of(2027, 1, 5)))
    }

    @Test
    fun `the saved day and month are written without a year`() {
        assertEquals("י״ד באדר", HebrewYearly.dayMonth(14, JewishCalendar.ADAR))
        assertEquals("ה׳ באדר ב׳", HebrewYearly.dayMonth(5, JewishCalendar.ADAR_II))
        assertEquals("ל׳ בכסלו", HebrewYearly.dayMonth(30, JewishCalendar.KISLEV))
        assertEquals("כ״ו בטבת", HebrewYearly.dayMonth(26, JewishCalendar.TEVES))
        assertTrue(HebrewYearly.asksAdar(JewishCalendar.ADAR))
        assertFalse(HebrewYearly.asksAdar(JewishCalendar.ADAR_II))
        assertTrue(HebrewYearly.asksShortMonth(30, JewishCalendar.CHESHVAN))
        assertFalse(HebrewYearly.asksShortMonth(29, JewishCalendar.KISLEV))
    }
}

package io.github.efrul.ozersheli.builtins

import com.kosherjava.zmanim.hebrewcalendar.HebrewDateFormatter
import com.kosherjava.zmanim.hebrewcalendar.JewishCalendar
import java.time.LocalDate

/**
 * A date that comes back every year by the Hebrew calendar (ADR-0020): a yearly Hebrew reminder, and the events of the
 * calendar. Months are numbered as in KosherJava's `JewishCalendar`: Nisan 1 … Adar 12, Adar II 13. A date in the
 * Adar of a common year is 12, and in a leap year 12 (Adar I) or 13 (Adar II).
 *
 * Some dates are not in every year, and then a rule, asked once when it is saved, says what happens:
 * - **Adar** ([ADAR_I], [ADAR_II], [BOTH_ADARS]): which Adar of a leap year a date from a common year falls in, or both.
 *   Without a rule: Adar II, the Adar of Purim. A date set in Adar I or Adar II falls in Adar in a common year, and
 *   needs no question: one set in Adar I keeps [ADAR_I] ([ruleOf]).
 * - **The 30th of Cheshvan or Kislev** in a year where the month has 29 days ([DAY_29], [NEXT_DAY]): the 29th, or the
 *   1st of the next month. Without a rule: the 29th. The 30th of Adar I falls on the 29th of Adar in a common year.
 *
 * The rule names are those of `HebrewDateRule` in android/data.
 */
object HebrewYearly {
    const val ADAR_I = "ADAR_I"
    const val ADAR_II = "ADAR_II"
    const val BOTH_ADARS = "BOTH_ADARS"
    const val DAY_29 = "DAY_29"
    const val NEXT_DAY = "NEXT_DAY"

    const val ADAR = JewishCalendar.ADAR
    const val ADAR_2 = JewishCalendar.ADAR_II

    /** The Hebrew day and month of [date] (the month as in `JewishCalendar`). */
    fun of(date: LocalDate): Pair<Int, Int> {
        val calendar = JewishCalendar(date)
        return calendar.jewishDayOfMonth to calendar.jewishMonth
    }

    /** Whether [date] needs the Adar question: it is in the Adar of a common year. */
    fun asksAdar(date: LocalDate): Boolean {
        val calendar = JewishCalendar(date)
        return calendar.jewishMonth == ADAR && !calendar.isJewishLeapYear
    }

    /** Whether [date] needs the question about a short month: it is the 30th of Cheshvan or Kislev. */
    fun asksShortMonth(date: LocalDate): Boolean {
        val (day, month) = of(date)
        return day == 30 && month in SHORT_MONTHS
    }

    /** The rule a date needs without a question: [ADAR_I] for one in Adar I of a leap year, otherwise null. */
    fun ruleOf(date: LocalDate): String? {
        val calendar = JewishCalendar(date)
        return if (calendar.jewishMonth == ADAR && calendar.isJewishLeapYear) ADAR_I else null
    }

    /**
     * The day and month a reminder was set on, as saved, without a year: "י״ד באדר", "ל׳ בכסלו", "ה׳ באדר ב׳". [ADAR] is
     * written as the Adar of a common year, since in a leap year the rule says which Adar it is.
     */
    fun dayMonth(day: Int, month: Int): String {
        val leap = month == ADAR_2
        val from = JewishCalendar(LocalDate.of(2026, 1, 1)).jewishYear
        val year = (from until from + 19).first { year ->
            JewishCalendar.isJewishLeapYear(year) == leap && day <= JewishCalendar(year, month, 1).daysInJewishMonth
        }
        val calendar = JewishCalendar(year, month, day)
        return "${formatter.formatHebrewNumber(day)} ב${formatter.formatMonth(calendar)}"
    }

    /** Whether a date saved as [month] asks which Adar of a leap year it falls in: it is in [ADAR]. */
    fun asksAdar(month: Int): Boolean = month == ADAR

    /** Whether a date saved as [day] of [month] asks about a short month: the 30th of Cheshvan or Kislev. */
    fun asksShortMonth(day: Int, month: Int): Boolean = day == 30 && month in SHORT_MONTHS

    /** The first date on or after [from] that is [day] of [month] by [rule]. */
    fun next(day: Int, month: Int, rule: String?, from: LocalDate): LocalDate {
        val startYear = JewishCalendar(from).jewishYear
        for (year in startYear..startYear + 2) {
            dates(day, month, rule, year).filter { !it.isBefore(from) }.minOrNull()?.let { return it }
        }
        error("no date for $day/$month within three years of $from")
    }

    /** The dates of [day] of [month] by [rule] in the Hebrew [year]: one, or two with [BOTH_ADARS] in a leap year. */
    fun dates(day: Int, month: Int, rule: String?, year: Int): List<LocalDate> {
        val leap = JewishCalendar.isJewishLeapYear(year)
        val months = when {
            month == ADAR && leap -> when (rule) {
                ADAR_I -> listOf(ADAR)
                BOTH_ADARS -> listOf(ADAR, ADAR_2)
                else -> listOf(ADAR_2)
            }

            month == ADAR_2 && !leap -> listOf(ADAR)

            else -> listOf(month)
        }
        return months.map { m -> date(day, m, rule, year) }
    }

    /** [date] a Hebrew year earlier: י׳ בניסן of the year before. */
    fun yearBefore(date: LocalDate): LocalDate {
        val calendar = JewishCalendar(date)
        val year = calendar.jewishYear - 1
        val leap = JewishCalendar.isJewishLeapYear(year)
        val month = when {
            calendar.jewishMonth == ADAR_2 && !leap -> ADAR
            calendar.jewishMonth == ADAR && !calendar.isJewishLeapYear && leap -> ADAR_2
            else -> calendar.jewishMonth
        }
        return date(calendar.jewishDayOfMonth, month, rule = null, year)
    }

    private fun date(day: Int, month: Int, rule: String?, year: Int): LocalDate {
        val calendar = JewishCalendar(year, month, 1)
        val length = calendar.daysInJewishMonth
        if (day <= length) return JewishCalendar(year, month, day).localDate
        // A day the month lacks this year: the 29th (or the month's last), or the 1st of the next month.
        val last = JewishCalendar(year, month, length).localDate
        return if (rule == NEXT_DAY) last.plusDays(1) else last
    }

    private val SHORT_MONTHS = setOf(JewishCalendar.CHESHVAN, JewishCalendar.KISLEV)

    private val formatter = HebrewDateFormatter().apply {
        isHebrewFormat = true
        isUseGershGershayim = true
    }
}

package io.github.efrul.ozersheli.builtins

import com.kosherjava.zmanim.hebrewcalendar.JewishCalendar
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * The days an event of the assistant's calendar falls on (ADR-0020, docs/design/screens.md §14). The repeat names are
 * those of `EventRepeat` in android/data.
 *
 * - [MONTHLY]: the same day of the month. A month without that day (the 31st in April) is skipped.
 * - [YEARLY]: the same day and month. The 29th of February falls on the 28th in a common year.
 * - [HEBREW_YEARLY]: the same Hebrew day and month, by its rule ([HebrewYearly]). In a leap year an Adar date with
 *   [HebrewYearly.BOTH_ADARS] falls twice.
 */
object EventDates {
    const val NONE = "NONE"
    const val DAILY = "DAILY"
    const val WEEKLY = "WEEKLY"
    const val MONTHLY = "MONTHLY"
    const val YEARLY = "YEARLY"
    const val HEBREW_YEARLY = "HEBREW_YEARLY"

    /**
     * The days from [from] until [until] (not included) that an event first on [first] falls on, by [repeat]. A Hebrew
     * yearly event without [hebrewDay] and [hebrewMonth] takes them from [first]. None is before [first].
     */
    fun between(
        first: LocalDate,
        repeat: String,
        from: LocalDate,
        until: LocalDate,
        hebrewDay: Int? = null,
        hebrewMonth: Int? = null,
        rule: String? = null,
    ): List<LocalDate> {
        val start = maxOf(first, from)
        if (!start.isBefore(until)) return emptyList()
        return when (repeat) {
            DAILY -> generateSequence(start) { it.plusDays(1) }.takeWhile { it.isBefore(until) }.toList()

            WEEKLY -> {
                val skip = (ChronoUnit.DAYS.between(first, start) + 6) / 7
                generateSequence(first.plusWeeks(skip)) { it.plusWeeks(1) }.takeWhile { it.isBefore(until) }.toList()
            }

            MONTHLY -> monthly(first, start, until)

            YEARLY -> yearly(first, start, until)

            HEBREW_YEARLY -> {
                val (day, month) = if (hebrewDay != null && hebrewMonth != null) {
                    hebrewDay to hebrewMonth
                } else {
                    HebrewYearly.of(first)
                }
                hebrewYearly(day, month, rule, start, until)
            }

            else -> listOf(first).filter { !it.isBefore(from) && it.isBefore(until) }
        }
    }

    private fun monthly(first: LocalDate, start: LocalDate, until: LocalDate): List<LocalDate> {
        val days = mutableListOf<LocalDate>()
        var month = start.withDayOfMonth(1)
        while (month.isBefore(until)) {
            if (first.dayOfMonth <= month.lengthOfMonth()) {
                val day = month.withDayOfMonth(first.dayOfMonth)
                if (!day.isBefore(start) && day.isBefore(until)) days += day
            }
            month = month.plusMonths(1)
        }
        return days
    }

    private fun yearly(first: LocalDate, start: LocalDate, until: LocalDate): List<LocalDate> =
        (start.year..until.year).mapNotNull { year ->
            // LocalDate.withYear moves the 29th of February to the 28th in a common year.
            first.withYear(year).takeIf { !it.isBefore(start) && it.isBefore(until) }
        }

    private fun hebrewYearly(day: Int, month: Int, rule: String?, start: LocalDate, until: LocalDate): List<LocalDate> {
        val firstYear = JewishCalendar(start).jewishYear
        val lastYear = JewishCalendar(until).jewishYear
        return (firstYear..lastYear)
            .flatMap { HebrewYearly.dates(day, month, rule, it) }
            .filter { !it.isBefore(start) && it.isBefore(until) }
            .distinct()
            .sorted()
    }
}

/** The Hebrew months of the calendar's month view (docs/design/screens.md §14). */
object HebrewMonths {
    /** The first and the last day of the Hebrew month [date] is in. */
    fun of(date: LocalDate): ClosedRange<LocalDate> {
        val calendar = JewishCalendar(date)
        val first = date.minusDays(calendar.jewishDayOfMonth - 1L)
        return first..first.plusDays(calendar.daysInJewishMonth - 1L)
    }

    /** The first day of the Hebrew month after the one [date] is in. */
    fun next(date: LocalDate): LocalDate = of(date).endInclusive.plusDays(1)

    /** The first day of the Hebrew month before the one [date] is in. */
    fun previous(date: LocalDate): LocalDate = of(of(date).start.minusDays(1)).start
}

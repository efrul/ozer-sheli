package io.github.efrul.ozersheli.builtins

import com.kosherjava.zmanim.hebrewcalendar.HebrewDateFormatter
import java.time.LocalDate

/**
 * A day that comes back every month and is not a number of the Gregorian month: the last day of it ([MONTH_END]), a day
 * of the Hebrew month ([HEBREW_MONTHLY]) and the last day of that ([HEBREW_MONTH_END]). The names are those of
 * `ReminderRepeat` and `EventRepeat` in android/data.
 */
object MonthDays {
    const val MONTH_END = "MONTH_END"
    const val HEBREW_MONTHLY = "HEBREW_MONTHLY"
    const val HEBREW_MONTH_END = "HEBREW_MONTH_END"

    /** The longest Hebrew month: its day stands for the last one of any. */
    const val LAST_HEBREW_DAY = 30

    private val formatter = HebrewDateFormatter().apply {
        isHebrewFormat = true
        isUseGershGershayim = true
    }

    /**
     * The first day on or after [from] that [repeat] falls on, or null for a repeat of another kind. [hebrewDay] is the
     * day of [HEBREW_MONTHLY], the 1st ("ראש חודש") by itself. A month of 29 days has its 30th on its last day.
     */
    fun next(repeat: String, from: LocalDate, hebrewDay: Int = 1): LocalDate? = when (repeat) {
        MONTH_END -> from.withDayOfMonth(from.lengthOfMonth())
        HEBREW_MONTH_END -> inHebrewMonth(LAST_HEBREW_DAY, from)
        HEBREW_MONTHLY -> inHebrewMonth(hebrewDay, from)
        else -> null
    }

    /** The first [day] of a Hebrew month on or after [from]; the last day of a month that is too short for it. */
    fun inHebrewMonth(day: Int, from: LocalDate): LocalDate {
        val month = HebrewMonths.of(from)
        return listOf(month, HebrewMonths.of(month.endInclusive.plusDays(1)))
            .map { minOf(it.start.plusDays(day - 1L), it.endInclusive) }
            .first { !it.isBefore(from) }
    }

    /** "ביום האחרון של כל חודש", "בכל ראש חודש", "בט״ו בכל חודש עברי"; null for a repeat of another kind. */
    fun text(repeat: String, hebrewDay: Int? = null): String? = when (repeat) {
        MONTH_END -> "ביום האחרון של כל חודש"

        HEBREW_MONTH_END -> "ביום האחרון של כל חודש עברי"

        HEBREW_MONTHLY -> when (hebrewDay) {
            null -> "כל חודש עברי"
            1 -> "בכל ראש חודש"
            else -> "ב${formatter.formatHebrewNumber(hebrewDay)} בכל חודש עברי"
        }

        else -> null
    }
}

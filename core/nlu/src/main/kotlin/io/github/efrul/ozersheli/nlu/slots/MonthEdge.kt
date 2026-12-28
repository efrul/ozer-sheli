package io.github.efrul.ozersheli.nlu.slots

import com.kosherjava.zmanim.hebrewcalendar.JewishDate
import io.github.efrul.ozersheli.nlu.SaidCalendar
import java.time.LocalDate

/**
 * The first and the last day of a month, which people name and do not count: "ראש חודש שבט", "ביום האחרון של החודש",
 * "באמצע החודש" (the 15th), "בתחילת החודש" (the next 1st),
 * and every month, "בסוף כל חודש עברי", "כל ראש חודש" (docs/nlu/stage1-rules.md §4). The last day is of the Gregorian
 * month unless "עברי" or a Hebrew month is said.
 */
internal object MonthEdge {
    /** What comes back every month: how, and its [first] day in words that [HebrewDates] reads. */
    data class Every(val repeat: SaidWhen.Repeat, val first: String)

    private val monthEnd = Every(SaidWhen.Repeat.MONTH_END, "סוף החודש")
    private val hebrewEnd = Every(SaidWhen.Repeat.HEBREW_MONTH_END, "סוף החודש העברי")
    private val start = Every(SaidWhen.Repeat.HEBREW_MONTHLY, "ראש חודש")

    private val everyEnd = phrases(
        "ביום האחרון של כל חודש", "ביום האחרון בכל חודש", "ביום האחרון לכל חודש", "ביום אחרון של כל חודש",
        "היום האחרון של כל חודש", "בכל יום אחרון של החודש", "כל יום אחרון של החודש", "בסוף כל חודש", "סוף כל חודש",
        "בכל סוף חודש", "כל סוף חודש", "כל חודש ביום האחרון של החודש", "כל חודש ביום האחרון", "בכל חודש ביום האחרון",
        "כל חודש בסוף החודש", "בכל חודש בסוף החודש",
    )
    private val everyStart = phrases("כל ראש חודש", "בכל ראש חודש", "מדי ראש חודש", "כל ר״ח", "בכל ר״ח")

    private val lastDay = phrases(
        "היום האחרון של",
        "ביום האחרון של",
        "היום האחרון ב",
        "ביום האחרון ב",
        "יום אחרון של",
        "היום האחרון",
        "ביום האחרון",
    )
    private val middle = phrases("אמצע החודש", "באמצע החודש", "לאמצע החודש")
    private val beginning = phrases(
        "תחילת החודש הבא",
        "בתחילת החודש הבא",
        "לתחילת החודש הבא",
        "תחילת החודש",
        "בתחילת החודש",
        "לתחילת החודש",
    )
    private val endOfMonth = phrases("סוף החודש", "בסוף החודש", "לסוף החודש")
    private val month = SlotWords.keys("החודש", "חודש", "בחודש")
    private val startOfMonth = phrases("ראש חודש", "בראש חודש", "לראש חודש", "ר״ח", "בר״ח")
    private val hebrew = SlotWords.keys("עברי", "העברי")
    private val gregorian = SlotWords.keys("לועזי", "הלועזי")

    private fun phrases(vararg said: String): List<List<String>> =
        said.map { phrase -> phrase.split(' ').map { SlotWords.key(it) } }.sortedByDescending { it.size }

    private fun List<List<String>>.at(keys: List<String>, p: Int): Int? =
        firstOrNull { p + it.size <= keys.size && keys.subList(p, p + it.size) == it }?.size

    /** What repeats every month at the word [p] of [keys], with how many words say it. */
    fun at(keys: List<String>, p: Int): Pair<Int, Every>? {
        everyStart.at(keys, p)?.let { return it to start }
        val words = everyEnd.at(keys, p) ?: return null
        return when (keys.getOrNull(p + words)) {
            in hebrew -> words + 1 to hebrewEnd
            in gregorian -> words + 1 to monthEnd
            else -> words to monthEnd
        }
    }

    /** The first or last day of a month that the words from [p] to the end say, the next one on or after [today]. */
    fun parse(words: List<String>, p: Int, today: LocalDate): DateMatch? {
        val keys = words.map(SlotWords::key)
        startOfMonth.at(keys, p)?.let { size ->
            val from = p + size
            if (from == words.size) return DateMatch(firstOfMonth(today), said = SaidCalendar.HEBREW)
            // "ראש חודש שבט", with its year or without: the 1st of Shevat.
            return HebrewCalendarDates.parse(listOf("1") + words.subList(from, words.size), 0, today)
        }
        middle.at(keys, p)?.let { size ->
            return if (p + size == words.size) DateMatch(middleOfMonth(today), said = SaidCalendar.GREGORIAN) else null
        }
        beginning.at(keys, p)?.let { size ->
            return if (p + size == words.size) DateMatch(nextFirst(today), said = SaidCalendar.GREGORIAN) else null
        }
        val named = endOfMonth.at(keys, p)?.let { p + it }
            ?: lastDay.at(keys, p)?.let { p + it }?.takeIf { keys.getOrNull(it) in month }?.let { it + 1 }
        if (named != null) {
            return when {
                named == words.size -> DateMatch(monthEnd(today), said = SaidCalendar.GREGORIAN)
                named + 1 < words.size -> null
                keys[named] in gregorian -> DateMatch(monthEnd(today), said = SaidCalendar.GREGORIAN)
                keys[named] in hebrew -> DateMatch(hebrewMonthEnd(today), said = SaidCalendar.HEBREW)
                else -> null
            }
        }
        // "היום האחרון של טבת": a month of 29 days has no 30th.
        val from = lastDay.at(keys, p)?.let { p + it }?.takeIf { it < words.size } ?: return null
        val rest = words.subList(from, words.size)
        val first = HebrewCalendarDates.parse(listOf("1") + rest, 0, today.minusDays(LONGEST_MONTH)) ?: return null
        return DateMatch(hebrewMonthEnd(first.date), said = SaidCalendar.HEBREW)
    }

    /** The 15th: of this month, or of the next one when it is past. */
    private fun middleOfMonth(today: LocalDate): LocalDate =
        today.withDayOfMonth(MIDDLE).let { if (it.isBefore(today)) it.plusMonths(1) else it }

    private fun nextFirst(today: LocalDate): LocalDate =
        if (today.dayOfMonth == 1) today else today.withDayOfMonth(1).plusMonths(1)

    private fun monthEnd(today: LocalDate): LocalDate = today.withDayOfMonth(today.lengthOfMonth())

    private fun firstOfMonth(today: LocalDate): LocalDate =
        if (JewishDate(today).jewishDayOfMonth == 1) today else hebrewMonthEnd(today).plusDays(1)

    private fun hebrewMonthEnd(day: LocalDate): LocalDate {
        val date = JewishDate(day)
        return day.plusDays((date.daysInJewishMonth - date.jewishDayOfMonth).toLong())
    }

    /** Days since the 1st of a month whose last day may still come. */
    private const val LONGEST_MONTH = 29L
    private const val MIDDLE = 15
}

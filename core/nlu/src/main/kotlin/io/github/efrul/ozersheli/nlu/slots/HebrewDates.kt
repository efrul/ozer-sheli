package io.github.efrul.ozersheli.nlu.slots

import io.github.efrul.ozersheli.nlu.SaidCalendar
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.MonthDay

/** A parsed date, with how it was said (needed when a time is added to it). */
internal data class DateMatch(
    val date: LocalDate,
    /** A weekday said without "הבא" that falls on today: a time already past today moves it a week ahead. */
    val weekdayToday: Boolean = false,
    /** The calendar of a day of a month ("כ״ו בטבת", "5 בינואר", "15/1", "ב-20 לחודש"); null for any other day. */
    val said: SaidCalendar? = null,
) {
    /** A day of a month, not a weekday or a relative day. */
    val calendar: Boolean get() = said != null
}

/**
 * Hebrew dates relative to today (docs/nlu/stage1-rules.md §4). The week starts on Sunday.
 *
 * Examples: "היום", "מחר", "מחרתיים", "ביום שלישי", "שלישי הבא", "בשבת הקרובה", "יום ג׳", "בעוד שלושה ימים", "בעוד שבוע",
 * "15 בינואר", "ה-15 בינואר", "בחמישה עשר בינואר", "15/1", "15.1.2027", "ב-20 לחודש", "בעשירי לחודש", "הראשון בינואר",
 * "בסופ״ש", "בשבוע הבא", "בערב שבת" (Friday), "ראש חודש שבט", "ביום האחרון של החודש" ([MonthEdge]).
 *
 * Policy: a bare weekday or "הקרוב" is the nearest one (today counts); "הבא" skips today and tomorrow; "בשבוע הבא" is
 * that day in the next Sunday-based week. A day and month without a year is the next time that date comes, and a day of
 * the month ("ב-20 לחודש") the next time that day comes. One with a year is of that year, also a past one ("5 באוקטובר
 * 1990", "5.10.90"). An ordinal followed by "לחודש" or a month is a day of the month,
 * even when it names a weekday too: "בראשון לחודש" is the 1st, "בראשון" alone is Sunday.
 */
object HebrewDates {
    private val relativeDays: Map<String, Long> = mapOf(
        "היום" to 0L,
        "מחר" to 1L,
        "מחרתיים" to 2L,
        "מחרתים" to 2L,
        "אתמול" to -1L,
        "שלשום" to -2L,
    ).mapKeys { SlotWords.key(it.key) }

    private val weekdays: Map<String, DayOfWeek> = mapOf(
        "ראשון" to DayOfWeek.SUNDAY,
        "שני" to DayOfWeek.MONDAY,
        "שלישי" to DayOfWeek.TUESDAY,
        "רביעי" to DayOfWeek.WEDNESDAY,
        "חמישי" to DayOfWeek.THURSDAY,
        "שישי" to DayOfWeek.FRIDAY,
        "ששי" to DayOfWeek.FRIDAY,
        "שבת" to DayOfWeek.SATURDAY,
    ).mapKeys { SlotWords.key(it.key) }

    /** Weekday letters, valid only after "יום": "יום ג׳". */
    private val weekdayLetters: Map<String, DayOfWeek> = mapOf(
        "א" to DayOfWeek.SUNDAY,
        "ב" to DayOfWeek.MONDAY,
        "ג" to DayOfWeek.TUESDAY,
        "ד" to DayOfWeek.WEDNESDAY,
        "ה" to DayOfWeek.THURSDAY,
        "ו" to DayOfWeek.FRIDAY,
    )

    private val months: Map<String, Int> = mapOf(
        "ינואר" to 1, "פברואר" to 2, "מרץ" to 3, "מרס" to 3, "אפריל" to 4, "מאי" to 5, "יוני" to 6,
        "יולי" to 7, "אוגוסט" to 8, "ספטמבר" to 9, "אוקטובר" to 10, "נובמבר" to 11, "דצמבר" to 12,
    ).mapKeys { SlotWords.key(it.key) }

    private enum class Modifier { NEAREST, NEXT, NEXT_WEEK }

    private val nextWords = SlotWords.keys("הבא", "הבאה", "שאחרי", "שלאחר")
    private val nearestWords = SlotWords.keys("הקרוב", "הקרובה", "הזה", "הזאת", "הזו", "הקרב")
    private val dayWord = SlotWords.keys("יום", "ביום", "ליום", "מיום")
    private val weekWord = SlotWords.keys("שבוע", "בשבוע", "השבוע", "לשבוע")
    private val inWords = SlotWords.keys("בעוד", "עוד", "תוך", "בתוך", "אחרי", "לעוד")

    /** "לפני שלושה ימים". What comes before a day or a holiday ("לפני שבת") is not a date. */
    private val agoWord = SlotWords.key("לפני")
    private val yearWord = SlotWords.keys("שנת", "בשנת")
    private val fromTodayWords = SlotWords.keys("מהיום", "מעכשיו")
    private val ofMonth = SlotWords.keys("לחודש", "בחודש", "החודש")
    private val leading = SlotWords.keys("ב", "ל", "עד", "מ", "של", "ה", "על", "בתאריך", "תאריך")
    private val weekendPhrases: List<List<String>> = listOf(
        listOf("סופ״ש"),
        listOf("בסופ״ש"),
        listOf("לסופ״ש"),
        listOf("סוף", "השבוע"),
        listOf("בסוף", "השבוע"),
        listOf("סוף", "שבוע"),
        listOf("בסוף", "שבוע"),
        listOf("לסוף", "השבוע"),
    ).map { ws -> ws.map { SlotWords.key(it) } }
    private val dmyRe = Regex("^(\\d{1,2})[/.](\\d{1,2})([/.](\\d{2,4}))?$")

    /** Keys of every date word (for the lattice's "known stem" check). */
    val vocabulary: Set<String> = relativeDays.keys + weekdays.keys + months.keys + nextWords + nearestWords + dayWord +
        weekWord + inWords + ofMonth + weekendPhrases.flatten() + HebrewCalendarDates.vocabulary

    /** Parses [text] as a date relative to [today]; null unless all of [text] is a date. */
    fun parse(text: String, today: LocalDate): LocalDate? = parseWords(SlotWords.words(text), today)?.date

    internal fun parseWords(words: List<String>, today: LocalDate): DateMatch? {
        if (words.isEmpty()) return null
        weekdayThenDate(words, today)?.let { return it }
        var p = 0
        while (true) {
            // A Hebrew date first: its day can look like a leading word ("ה׳ בטבת") or a number ("20 בכסלו").
            HebrewCalendarDates.parse(words, p, today)?.let { return it }
            MonthEdge.parse(words, p, today)?.let { return it }
            if (p < words.size - 1 && SlotWords.key(words[p]) in leading) p++ else break
        }
        return parseFrom(words, p, today)
    }

    private fun parseFrom(words: List<String>, p: Int, today: LocalDate): DateMatch? {
        val n = words.size
        val k = SlotWords.key(words[p])
        // היום, מחר, מחרתיים (also "למחר", "עד מחר").
        relativeOf(words[p])?.let { days -> return if (p + 1 == n) DateMatch(today.plusDays(days)) else null }
        // Weekend.
        for (phrase in weekendPhrases) {
            if (p + phrase.size == n && phrase.indices.all { SlotWords.key(words[p + it]) == phrase[it] }) {
                val delta = (DayOfWeek.FRIDAY.sunday0() - today.dayOfWeek.sunday0() + 7) % 7
                val fridayOrToday = if (today.dayOfWeek == DayOfWeek.SATURDAY) today else today.plusDays(delta.toLong())
                return DateMatch(fridayOrToday)
            }
        }
        // "בשבוע הבא", "שבוע הבא".
        if (k in weekWord && p + 1 < n && SlotWords.key(words[p + 1]) in nextWords) {
            if (p + 2 == n) return DateMatch(today.plusWeeks(1))
            // "בשבוע הבא ביום שלישי", as "ביום שלישי בשבוע הבא". Only a bare weekday: "הבא" after it is the week twice.
            if (n - p - 2 > 2) return null
            return weekday(words, p + 2, today)?.let { inWeeks(it.date.dayOfWeek, 1, today) }
        }
        // "בעוד שלושה ימים", "בעוד שבוע"; "בעוד שבועיים ביום חמישי".
        if (k in inWords) return relative(words, p + 1, today) ?: weeksThenWeekday(words, p + 1, today)
        fromToday(words, p, today)?.let { return it }
        if (k == agoWord) return relative(words, p + 1, today, ago = true)
        // A day of the month said as an ordinal: "בראשון לחודש", "העשירי בינואר". Before the weekday, which shares the
        // words ראשון…שישי: followed by "לחודש" or a month, "ראשון" is the 1st and not Sunday.
        HebrewNumbers.ordinal(words[p])?.let { day -> dayOf(day, words, p + 1, today)?.let { return it } }
        // Weekday.
        weekday(words, p, today)?.let { return it }
        // Numeric "15/1", "15.1.2027".
        if (p + 1 == n) {
            dmyRe.matchEntire(words[p])?.let { m ->
                val year = m.groupValues[4].takeIf { it.isNotEmpty() }?.toInt()?.let { fullYear(it, today) }
                return dayMonth(m.groupValues[1].toInt(), m.groupValues[2].toInt(), year, today)
            }
        }
        // "15 בינואר [2027]", "ב-20 לחודש".
        val num = HebrewNumbers.parsePrefix(words, p, allowProclitic = true) ?: return null
        if (num.isFraction || num.value != Math.floor(num.value) || num.value !in 1.0..31.0) return null
        return dayOf(num.value.toInt(), words, num.end, today)
    }

    /** The date of [day] from the words after it, at [start]: "לחודש", or a month and an optional year. */
    private fun dayOf(day: Int, words: List<String>, start: Int, today: LocalDate): DateMatch? {
        val n = words.size
        var q = start
        if (q >= n) return null
        if (SlotWords.key(words[q]) in ofMonth && q + 1 == n) {
            var d = today.withDayOfMonth(1).plusDays((day - 1).toLong())
            if (d.monthValue != today.monthValue) return null
            if (d.isBefore(today)) {
                d =
                    today.plusMonths(1).withDayOfMonth(minOf(day, today.plusMonths(1).lengthOfMonth()))
            }
            return DateMatch(d, said = SaidCalendar.GREGORIAN)
        }
        // "ב-30 בחודש הבא" is of the next month, also when this one's 30th is still to come.
        if (SlotWords.key(words[q]) in ofMonth && q + 2 == n && SlotWords.key(words[q + 1]) in nextWords) {
            val next = today.plusMonths(1)
            if (day !in 1..next.lengthOfMonth()) return null
            return DateMatch(next.withDayOfMonth(day), said = SaidCalendar.GREGORIAN)
        }
        var mk = SlotWords.key(words[q])
        if ((mk == "ב" || mk == "ל") && q + 1 < n) {
            q++
            mk = SlotWords.key(words[q])
        }
        val month =
            months[mk] ?: (if (mk.length > 1 && (mk[0] == 'ב' || mk[0] == 'ל')) months[mk.substring(1)] else null)
                ?: return null
        q++
        var year: Int? = null
        if (q < n) {
            var yk = words[q]
            if (SlotWords.key(yk) in leading && q + 1 < n) yk = words[++q]
            if (SlotWords.key(yk) in yearWord && q + 1 < n) yk = words[++q]
            year = yk.toIntOrNull()?.takeIf { it in FIRST_YEAR..LAST_YEAR } ?: return null
            q++
        }
        if (q != n) return null
        return dayMonth(day, month, year, today)
    }

    /** "90" of "5.10.90" is 1990, and "35" is 2035: two digits are of the hundred years around [today]. */
    private fun fullYear(said: Int, today: LocalDate): Int {
        if (said >= CENTURY) return said
        val year = today.year / CENTURY * CENTURY + said
        return if (year > today.year + YEARS_AHEAD) year - CENTURY else year
    }

    private fun relativeOf(word: String): Long? {
        val k = SlotWords.key(word)
        relativeDays[k]?.let { return it }
        for (stem in SlotWords.strippedReadings(word, "לבעו", 1)) relativeDays[stem]?.let { return it }
        return null
    }

    private fun dayMonth(day: Int, month: Int, year: Int?, today: LocalDate): DateMatch? {
        if (month !in 1..12 || day !in 1..31) return null
        if (year != null) {
            val date = runCatching { LocalDate.of(year, month, day) }.getOrNull() ?: return null
            return DateMatch(date, said = SaidCalendar.GREGORIAN)
        }
        val md = runCatching { MonthDay.of(month, day) }.getOrNull() ?: return null
        // The 29th of February is of a leap year: "ב-29 בפברואר" is no 28th.
        val year = generateSequence(today.year) {
            it + 1
        }.first { md.isValidYear(it) && !md.atYear(it).isBefore(today) }
        return DateMatch(md.atYear(year), said = SaidCalendar.GREGORIAN)
    }

    private fun weekday(words: List<String>, start: Int, today: LocalDate): DateMatch? {
        val n = words.size
        var p = start
        var dayFound: DayOfWeek? = null
        val first = SlotWords.key(words[p])
        if (HolyDayEve.isOfShabbat(words, p)) {
            dayFound = DayOfWeek.FRIDAY
            p += 2
        } else if (first in dayWord && p + 1 < n) {
            val k = SlotWords.key(words[p + 1])
            dayFound = weekdays[k] ?: weekdayLetters[k]
            if (dayFound != null) p += 2
        }
        if (dayFound == null) {
            dayFound = weekdays[first]
                ?: SlotWords.strippedReadings(words[p], "בלו", 1).firstNotNullOfOrNull { weekdays[it] }
                ?: return null
            p++
        }
        var modifier = Modifier.NEAREST
        if (p < n) {
            val k = SlotWords.key(words[p])
            when {
                k in nextWords -> {
                    modifier = Modifier.NEXT
                    p++
                }

                k in nearestWords -> p++

                k in weekWord && p + 1 < n && SlotWords.key(words[p + 1]) in nextWords -> {
                    modifier = Modifier.NEXT_WEEK
                    p += 2
                }

                (k == "של" || k == "ב") && p + 2 < n && SlotWords.key(words[p + 1]) in weekWord &&
                    SlotWords.key(words[p + 2]) in nextWords -> {
                    modifier = Modifier.NEXT_WEEK
                    p += 3
                }

                // "יום חמישי עוד שבועיים", "חמישי בעוד שלושה שבועות".
                k in inWords -> {
                    val weeks = weeksAt(words, p + 1) ?: return null
                    if (weeks.second != n) return null
                    return inWeeks(dayFound, weeks.first, today)
                }
            }
        }
        if (p != n) return null
        val target = dayFound.sunday0()
        val todayIdx = today.dayOfWeek.sunday0()
        val delta = (target - todayIdx + 7) % 7
        return when (modifier) {
            Modifier.NEAREST -> DateMatch(today.plusDays(delta.toLong()), weekdayToday = delta == 0)

            // Tomorrow is said by its name: on Thursday, "ביום שישי הבא" is the one after it.
            Modifier.NEXT -> DateMatch(today.plusDays(if (delta <= 1) delta + 7L else delta.toLong()))

            Modifier.NEXT_WEEK -> DateMatch(today.plusDays((7 - todayIdx + target).toLong()))
        }
    }

    /**
     * A weekday said before a day of a month ("ביום שבת העשרים וחמש במרץ", "יום שלישי, כ״ו בטבת"): the date. The weekday
     * only repeats it.
     */
    private fun weekdayThenDate(words: List<String>, today: LocalDate): DateMatch? {
        for (len in 1..3) {
            if (len >= words.size) break
            if (weekday(words.subList(0, len), 0, today) == null) continue
            val rest = parseWords(words.subList(len, words.size), today) ?: continue
            if (rest.calendar) return rest
        }
        return null
    }

    /** "שבועיים ביום חמישי" after "בעוד": that weekday in the week that many weeks after this one. */
    private fun weeksThenWeekday(words: List<String>, p: Int, today: LocalDate): DateMatch? {
        val (weeks, end) = weeksAt(words, p) ?: return null
        if (end >= words.size) return null
        val day = weekday(words, end, today) ?: return null
        // Only a bare weekday: "בעוד שבוע ביום שלישי הבא" says the week twice.
        if (words.size - end > 2) return null
        return inWeeks(day.date.dayOfWeek, weeks, today)
    }

    /** A number of whole weeks at [p] ("שבועיים", "שלושה שבועות"), with the index after it. */
    private fun weeksAt(words: List<String>, p: Int): Pair<Int, Int>? {
        if (p >= words.size) return null
        val d = HebrewDurations.parsePrefix(words, p) ?: return null
        if (d.largestUnit != HebrewDurations.WEEK || d.seconds % HebrewDurations.WEEK != 0L) return null
        return (d.seconds / HebrewDurations.WEEK).toInt() to d.end
    }

    /** [day] in the Sunday-based week [weeks] weeks after this one: "חמישי בעוד שבוע" is "חמישי בשבוע הבא". */
    private fun inWeeks(day: DayOfWeek, weeks: Int, today: LocalDate): DateMatch =
        DateMatch(today.plusDays((7L * weeks - today.dayOfWeek.sunday0() + day.sunday0())))

    /** "שלושה ימים מהיום", "שנה מעכשיו". */
    private fun fromToday(words: List<String>, p: Int, today: LocalDate): DateMatch? = if (words.size > p + 1 &&
        SlotWords.key(words.last()) in fromTodayWords
    ) {
        relative(words.dropLast(1), p, today)
    } else {
        null
    }

    /** "שלושה ימים", "שבוע", "יומיים", "חודש", "שנתיים" after "בעוד", or, with [ago], after "לפני". */
    private fun relative(words: List<String>, p: Int, today: LocalDate, ago: Boolean = false): DateMatch? {
        if (p >= words.size) return null
        val d = HebrewDurations.parsePrefix(words, p) ?: return null
        if (d.end != words.size || d.largestUnit < HebrewDurations.DAY) return null
        val s = if (ago) -d.seconds else d.seconds
        return DateMatch(
            when {
                d.largestUnit == HebrewDurations.YEAR && s % HebrewDurations.YEAR == 0L ->
                    today.plusYears(s / HebrewDurations.YEAR)

                d.largestUnit == HebrewDurations.MONTH && s % HebrewDurations.MONTH == 0L ->
                    today.plusMonths(s / HebrewDurations.MONTH)

                else -> today.plusDays(s / HebrewDurations.DAY)
            },
        )
    }

    private const val FIRST_YEAR = 1800
    private const val LAST_YEAR = 2200
    private const val CENTURY = 100
    private const val YEARS_AHEAD = 30

    /** Day index with Sunday = 0 … Saturday = 6. */
    private fun DayOfWeek.sunday0(): Int = value % 7
}

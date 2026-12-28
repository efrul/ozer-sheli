package io.github.efrul.ozersheli.nlu.slots

import io.github.efrul.ozersheli.nlu.TimePreference
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * Words that say when something is done: "בשמונה בבוקר", "מחר", "עד תשע", "ביום שישי". They are no part of a name before
 * them ("ירושלים בשמונה בבוקר", "אמא היום").
 *
 * A number, a weekday or a part of the day with nothing before it may as well be the end of a name ("באר שבע", "שדה
 * בוקר", "כיכר השבת"), and so may a date with no "ב" ("רחוב כ״ט בנובמבר").
 */
internal object WhenWords {
    /** The most words that say when: "ביום שישי הבא בשמונה וחצי בבוקר", with a word to spare. */
    const val MAX_WORDS = 8

    private val between = SlotWords.key("בין")
    private val around = SlotWords.keys("לפני", "אחרי", "לאחר", "לקראת", "בין")
    private val untilHour = around + SlotWords.keys("עד", "סביבות", "בסביבות", "בערך", "בשעה", "לשעה")

    /** Words that say when on their own, or with the time after them. */
    private val first = SlotWords.keys(
        "היום", "מחר", "מחרתיים", "מחרתים", "אתמול", "שלשום", "הבוקר", "הערב", "הלילה", "אחה״צ", "אחר", "אחרי", "לפנות",
        "יום", "ביום", "ליום", "בעוד", "עוד", "לעוד", "תוך", "בתוך", "עד", "סביבות", "בסביבות", "בערך", "בשעה", "השעה",
        "לשעה", "בסוף", "לסוף", "בסופ״ש", "לסופ״ש", "בשבוע", "ב", "ל",
    )

    /** Words that say when and are no value: no date, time or number is made of them. */
    private val now = SlotWords.keys("עכשיו", "כרגע", "כעת", "השבוע", "החודש", "השנה")

    /** "הלילה" of "מועדון הלילה" and "היום" of "ישראל היום": after one of these, such a word is the name's. */
    private val named = SlotWords.keys(
        "ארוחת", "סעודת", "תפילת", "משמרת", "מועדון", "חיי", "תוכנית", "תכנית", "חדשות", "עיתון", "ישראל", "של",
    )
    private val daysAndParts = SlotWords.keys("היום", "הבוקר", "הערב", "הלילה")

    private val less = SlotWords.key("פחות")

    /** A clock time in digits. "15/1" is as often an address, and "15.1" a version. */
    private val clock = Regex("^\\d{1,2}:\\d{2}$")

    /**
     * Whether all of [words] say when, once or one after the other ("היום | אחרי שמונה"). [before] is the word before
     * them, if a name may go on after it: "הלילה" of "מועדון הלילה" does not.
     */
    fun say(words: List<String>, before: String? = null): Boolean = sayOnce(words, before) ||
        (1 until words.size).any {
            sayOnce(words.subList(0, it), before) && say(words.subList(it, words.size), words[it - 1])
        }

    private fun sayOnce(words: List<String>, before: String?): Boolean {
        val key = SlotWords.key(words.firstOrNull() ?: return false)
        if (words.size == 1 && key in now) return true
        if (key in daysAndParts && before != null && SlotWords.matches(before, named)) return false
        if (!mayEnd(SlotWords.key(words.last()))) return false
        if (key in around && words.size > 1 && isDateTime(words.drop(1))) return true
        if (key == between && isRange(words.drop(1))) return true
        val said = key in first || clock.matches(words[0]) || isValueWithProclitic(key) || isWholeClock(words)
        return said && (isDateTime(words) || isRange(words))
    }

    /**
     * Whether all of [words] say when, to the hour or to the part of the day: "יום שישי בחמש", "מחר בבוקר", "שתיים
     * בצהריים מחר". A list may be named for a day ("קניות לשבת"), and none is for an hour.
     */
    fun sayHour(words: List<String>, before: String? = null): Boolean {
        val dayAndHour = words.size > 1 && isDateTime(words)
        return (dayAndHour || say(words, before)) && words.indices.any { i ->
            hasHour(words.subList(i, words.size)) || hasHour(words.subList(0, i + 1)) ||
                (SlotWords.key(words[i]) !in daysAndParts && isPartOfDay(words.subList(i, words.size)))
        }
    }

    private fun hasHour(words: List<String>): Boolean = HebrewTimes.parseClock(words, 0, words.size) != null

    /** Whether all of [words] are a part of the day: "ערב", "בבוקר", "אחר הצהריים". */
    fun isPartOfDay(words: List<String>): Boolean = HebrewTimes.periodAt(words, 0)?.second == words.size

    /** Whether [word] alone says in which part of the day: "בלילה", "הערב", and not the "לילה" of "לילה טוב". */
    fun isPartOfThisDay(word: String): Boolean =
        SlotWords.key(word).let { it.length > 2 && it[0] in "בה" } && isPartOfDay(listOf(word))

    /** Whether [word] starts words that say when: "בערב", "ביום", "בשבת". The "ה" of "מה" is no day here. */
    fun isFirst(word: String): Boolean =
        SlotWords.key(word).let { it in first || (it.length > 2 && isValueWithProclitic(it)) }

    /** Whether an hour comes after [word]: "עד", "לפני", "סביבות". */
    fun leadsToHour(word: String): Boolean = SlotWords.key(word) in untilHour

    /** "שתיים בצהריים לארבע אחר הצהריים", "משמונה עד תשע": two times, one after the other. */
    private fun isRange(words: List<String>): Boolean = (1 until words.size).any {
        isDateTime(words.subList(0, it)) && isDateTime(words.subList(it, words.size))
    }

    /** "בשמונה", "לשמונה", "משמונה", "בשבת", "בבוקר", "למחר": the letter before the value says when. */
    private fun isValueWithProclitic(key: String): Boolean {
        if (key.length < 2 || key[0] !in "בלמ") return false
        val rest = key.substring(1)
        return HebrewTimes.periodAt(listOf(rest), 0) != null || isNumber(rest) || isDay(rest)
    }

    /**
     * "שמונה בבוקר", "שמונה וחצי", "רבע לשמונה", "שמונה פחות רבע": an hour with its part of the day or its minutes is no
     * bare number. "8 20" may be two of them.
     */
    fun isWholeClock(words: List<String>): Boolean {
        val time = HebrewTimes.parseClock(words, 0, words.size) ?: return false
        return time.period != null ||
            (time.minute > 0 && words.drop(1).any { SlotWords.key(it).let { key -> key[0] in "ול" || key == less } })
    }

    /**
     * Whether the number that starts [words] stands alone, and may be of a house: not an hour with its part of the day or
     * its minutes ("8 בערב"), a day ("3 בינואר") or a length of time ("10 דקות").
     */
    fun startsWithLoneNumber(words: List<String>): Boolean = isBareNumber(words[0]) && !isDay(words[0]) &&
        (2..minOf(words.size, MAX_WORDS)).none { n ->
            val said = words.subList(0, n)
            HebrewNumbers.parseWords(said)?.takeIf { it % 1.0 == 0.0 } == null &&
                (
                    isWholeClock(said) || HebrewDates.parseWords(said, ANY_DAY) != null ||
                        HebrewDurations.parseWords(said) != null
                    )
        }

    /** A quick look: whether a time or a date may end with [key]. */
    private fun mayEnd(key: String): Boolean = key in HebrewTimes.vocabulary || key in HebrewDates.vocabulary ||
        key in HebrewDurations.vocabulary || key.any { it.isDigit() } || isNumber(key) || isDay(key) ||
        isValueWithProclitic(key)

    fun isNumber(word: String): Boolean = HebrewNumbers.parseWords(listOf(word)) != null

    /** Whether [word] is a number with no letter before it: "שמונה", and not "בשמונה". */
    fun isBareNumber(word: String): Boolean = isNumber(word) && !isValueWithProclitic(SlotWords.key(word))

    /** Whether [word] names a day: "שישי", "ובשבת", "מחר". A number is none ("ווליום 5"). */
    fun isDay(word: String): Boolean = HebrewWeekdays.parseWords(listOf(word), oneDay = true) != null ||
        (!isNumber(word) && HebrewDates.parseWords(listOf(word), ANY_DAY) != null)

    private fun isDateTime(words: List<String>): Boolean =
        HebrewDateTimes.parseWords(words, ANY_TIME, TimePreference.FUTURE) != null

    /** Any day and time: only whether words say one matters, not which. */
    private val ANY_DAY: LocalDate = LocalDate.of(2026, 1, 1)
    private val ANY_TIME: LocalDateTime = ANY_DAY.atTime(12, 0)
}

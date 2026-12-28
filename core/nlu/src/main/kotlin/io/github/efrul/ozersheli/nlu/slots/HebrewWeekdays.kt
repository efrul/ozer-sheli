package io.github.efrul.ozersheli.nlu.slots

import io.github.efrul.ozersheli.nlu.text.HebrewLetters
import java.time.DayOfWeek

/**
 * Sets of weekdays on which something repeats (docs/nlu/stage1-rules.md §4): "כל יום", "בימי חול" (Sunday–Thursday),
 * "בסופי שבוע" and "כל סופ״ש" (Friday–Saturday), "כל יום ראשון ושלישי", "ראשון עד חמישי", "בימים ב׳ וד׳", "בשבתות",
 * "בכל ערב שבת" and "בערבי שבת" (Friday). "מוצאי שבת" is not a day here: its hours are the night, and "בשמונה" after it
 * would read as the morning; it is a zman (havdalah).
 * One day said without "כל" or a plural ("ביום חמישי", "בסופ״ש", "באמצע השבוע") is a date, not a set: it does not
 * parse, so "תזכורת ביום חמישי" stays a one-time reminder. "כל" alone is every day: before a part of day it leaves
 * the part of day to the time ("כל ערב בתשע" → every day, 21:00).
 */
object HebrewWeekdays {
    private val names: Map<String, DayOfWeek> = mapOf(
        "ראשון" to DayOfWeek.SUNDAY, "שני" to DayOfWeek.MONDAY, "שלישי" to DayOfWeek.TUESDAY,
        "רביעי" to DayOfWeek.WEDNESDAY, "חמישי" to DayOfWeek.THURSDAY, "שישי" to DayOfWeek.FRIDAY,
        "ששי" to DayOfWeek.FRIDAY, "שבת" to DayOfWeek.SATURDAY, "שבתות" to DayOfWeek.SATURDAY,
    ).mapKeys { SlotWords.key(it.key) }

    /** Day letters, recognized only with a geresh ("ב׳", "וד׳") because the bare letters are proclitics. */
    private val letters: Map<Char, DayOfWeek> = mapOf(
        'א' to DayOfWeek.SUNDAY,
        'ב' to DayOfWeek.MONDAY,
        'ג' to DayOfWeek.TUESDAY,
        'ד' to DayOfWeek.WEDNESDAY,
        'ה' to DayOfWeek.THURSDAY,
        'ו' to DayOfWeek.FRIDAY,
    )

    private val allDays: Set<DayOfWeek> = DayOfWeek.entries.toSet()
    private val workDays: Set<DayOfWeek> =
        setOf(DayOfWeek.SUNDAY, DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY)
    private val weekend: Set<DayOfWeek> = setOf(DayOfWeek.FRIDAY, DayOfWeek.SATURDAY)

    private val phrases: List<Pair<List<String>, Set<DayOfWeek>>> = listOf(
        listOf("כל") to allDays,
        listOf("בכל") to allDays,
        listOf("כל", "יום") to allDays,
        listOf("בכל", "יום") to allDays,
        listOf("כל", "הימים") to allDays,
        listOf("כל", "יום", "ויום") to allDays,
        listOf("יומיום") to allDays,
        listOf("יומי") to allDays,
        listOf("כל", "ימות", "השבוע") to allDays,
        listOf("לכל", "ימות", "השבוע") to allDays,
        listOf("בכל", "ימות", "השבוע") to allDays,
        listOf("בימות", "החול") to workDays,
        listOf("ימי", "חול") to workDays,
        listOf("בימי", "חול") to workDays,
        listOf("ימי", "החול") to workDays,
        listOf("בימי", "החול") to workDays,
        listOf("כל", "ימי", "חול") to workDays,
        listOf("כל", "ימי", "החול") to workDays,
        listOf("בכל", "ימי", "חול") to workDays,
        listOf("בכל", "ימי", "החול") to workDays,
        listOf("כל", "יום", "חול") to workDays,
        listOf("בכל", "יום", "חול") to workDays,
        listOf("סופי", "שבוע") to weekend,
        listOf("בסופי", "שבוע") to weekend,
        listOf("כל", "סופ״ש") to weekend,
        listOf("בכל", "סופ״ש") to weekend,
        listOf("כל", "סוף", "שבוע") to weekend,
        listOf("בכל", "סוף", "שבוע") to weekend,
    ).map { (ws, d) -> ws.map { SlotWords.key(it) } to d }

    /** Words that make one day a repeating one: "כל יום ראשון", "בימי שלישי", "בשבתות", "בערבי שבת". */
    private val repeating = SlotWords.keys(
        "כל", "בכל", "ימי", "בימי", "ימים", "בימים", "שבתות", "בשבתות", "ושבתות", "ערבי", "בערבי",
    )

    private val leading =
        SlotWords.keys("כל", "בכל", "ימי", "בימי", "יום", "ביום", "ימים", "בימים", "של", "ב", "שבוע", "בשבוע")
    private val until = SlotWords.keys("עד", "ועד")
    private val except = SlotWords.key("חוץ")
    private val fromDay = SlotWords.key("מיום")

    /** "תמיד" after a day makes it repeat, as "כל" before it does: "ביום שני תמיד" is every Monday. */
    private val always = SlotWords.key("תמיד")

    /** Keys of every weekday word (for the lattice's "known stem" check). */
    val vocabulary: Set<String> =
        names.keys + phrases.flatMap { it.first } + leading + until + repeating + HolyDayEve.WORDS

    /**
     * Parses [text] as a set of weekdays, or null. With [oneDay], one day is a set too: [text] answers "באילו ימים?",
     * which already says the request repeats, so "ביום שלישי" is every Tuesday.
     */
    fun parse(text: String, oneDay: Boolean = false): Set<DayOfWeek>? = parseWords(SlotWords.words(text), oneDay)

    /** Whether [words], which name days, say that they repeat: "כל יום שלישי", "בימי שני ורביעי", and not "בחמישי ושישי". */
    internal fun saysRepeat(words: List<String>): Boolean {
        val keys = words.map { SlotWords.key(it) }
        return keys.any { it in repeating || it == always } || phrases.any { it.first == keys }
    }

    internal fun parseWords(words: List<String>, oneDay: Boolean = false): Set<DayOfWeek>? {
        if (words.isEmpty()) return null
        val keys = words.map { SlotWords.key(it) }
        for ((ws, days) in phrases) if (ws == keys) return days
        // "כל יום חוץ משבת", "כל יום חוץ מיום שישי ושבת".
        val except = keys.indexOf(except)
        if (except > 0) {
            val all = parseWords(words.subList(0, except), oneDay) ?: return null
            val out = words.drop(except + 1).map { if (SlotWords.key(it) == fromDay) "יום" else it }
            val less = parseWords(out, oneDay = true) ?: return null
            return (all - less).takeIf { it.isNotEmpty() }
        }
        val result = LinkedHashSet<DayOfWeek>()
        var i = 0
        var rangeFrom: DayOfWeek? = null
        while (i < keys.size) {
            val k = keys[i]
            val letterDay = letterDay(words[i])
            when {
                letterDay == null && (k in leading || k == "ו" || k == always) -> Unit

                k in until -> rangeFrom = result.lastOrNull() ?: return null

                else -> {
                    val day = when {
                        letterDay != null -> letterDay

                        // The day whose evening Shabbat comes in.
                        HolyDayEve.isOfShabbat(words, i) -> DayOfWeek.FRIDAY.also { i++ }

                        else -> dayOf(k) ?: return null
                    }
                    val from = rangeFrom
                    if (from != null) {
                        var d: DayOfWeek = from
                        while (d != day) {
                            d = d.plus(1)
                            result += d
                        }
                        rangeFrom = null
                    } else {
                        result += day
                    }
                }
            }
            i++
        }
        val repeats = oneDay || result.size > 1 || keys.any { it in repeating || it == always }
        return result.takeIf { it.isNotEmpty() && repeats }
    }

    private fun letterDay(word: String): DayOfWeek? {
        if (!word.endsWith(HebrewLetters.GERESH)) return null
        val body = word.dropLast(1)
        return when {
            body.length == 1 -> letters[body[0]]
            body.length == 2 && body[0] == 'ו' -> letters[body[1]]
            else -> null
        }
    }

    private fun dayOf(k: String): DayOfWeek? {
        names[k]?.let { return it }
        if (k.length > 2 && (k[0] == 'ו' || k[0] == 'ב' || k[0] == 'מ')) names[k.substring(1)]?.let { return it }
        return null
    }
}

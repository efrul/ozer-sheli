package io.github.efrul.ozersheli.nlu.slots

import io.github.efrul.ozersheli.nlu.text.HebrewLetters
import java.time.DayOfWeek

/**
 * Sets of weekdays (basic support, docs/nlu/stage1-rules.md §4): "כל יום", "בימי חול" (Sunday–Thursday),
 * "בסופ״ש" (Friday–Saturday), "כל יום ראשון ושלישי", "ראשון עד חמישי", "בימים ב׳ וד׳".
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
        listOf("כל", "יום") to allDays,
        listOf("בכל", "יום") to allDays,
        listOf("כל", "הימים") to allDays,
        listOf("כל", "יום", "ויום") to allDays,
        listOf("יומיום") to allDays,
        listOf("יומי") to allDays,
        listOf("ימי", "חול") to workDays,
        listOf("בימי", "חול") to workDays,
        listOf("באמצע", "השבוע") to workDays,
        listOf("סופ״ש") to weekend,
        listOf("בסופ״ש") to weekend,
        listOf("סוף", "שבוע") to weekend,
        listOf("סופי", "שבוע") to weekend,
        listOf("בסופי", "שבוע") to weekend,
        listOf("בסוף", "השבוע") to weekend,
    ).map { (ws, d) -> ws.map { SlotWords.key(it) } to d }

    private val leading = SlotWords.keys("כל", "בכל", "ימי", "בימי", "יום", "ביום", "ימים", "בימים", "של", "ב")
    private val until = SlotWords.keys("עד", "ועד")

    /** Keys of every weekday word (for the lattice's "known stem" check). */
    val vocabulary: Set<String> = names.keys + phrases.flatMap { it.first } + leading + until

    /** Parses [text] as a set of weekdays, or null. */
    fun parse(text: String): Set<DayOfWeek>? = parseWords(SlotWords.words(text))

    internal fun parseWords(words: List<String>): Set<DayOfWeek>? {
        if (words.isEmpty()) return null
        val keys = words.map { SlotWords.key(it) }
        for ((ws, days) in phrases) if (ws == keys) return days
        val result = LinkedHashSet<DayOfWeek>()
        var i = 0
        var rangeFrom: DayOfWeek? = null
        while (i < keys.size) {
            val k = keys[i]
            val letterDay = letterDay(words[i])
            when {
                letterDay == null && (k in leading || k == "ו") -> Unit

                k in until -> rangeFrom = result.lastOrNull() ?: return null

                else -> {
                    val day = letterDay ?: dayOf(k) ?: return null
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
        return result.ifEmpty { null }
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

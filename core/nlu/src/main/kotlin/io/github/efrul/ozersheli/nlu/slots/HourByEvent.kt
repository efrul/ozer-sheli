package io.github.efrul.ozersheli.nlu.slots

import io.github.efrul.ozersheli.nlu.Interpretation
import io.github.efrul.ozersheli.nlu.SlotSpec
import io.github.efrul.ozersheli.nlu.SlotType
import io.github.efrul.ozersheli.nlu.SlotValue
import io.github.efrul.ozersheli.nlu.Zmanim
import java.time.LocalDateTime

/**
 * An hour that is told by what happens then: "מחר עשרים דקות לפני השקיעה", "ביום שישי אחרי צאת הכוכבים"
 * (docs/nlu/stage1-rules.md §4, "שעה לפי אירוע"). A day without an hour has a usual one, 09:00, and these words are read
 * as text: a reminder would be set for nine, though another hour was asked for. Which hour it is, is not known here, so
 * the words leave the text for [Interpretation.unparsed], and the assistant asks whether to do it without them.
 *
 * Only words right after the day are taken: there they surely say when, while "מחר לקחת כדור חצי שעה לפני האוכל" is what
 * to do.
 */
internal object HourByEvent {
    private val beside = SlotWords.keys("לפני", "אחרי", "לאחר")
    private val during = SlotWords.keys("עם", "בזמן", "בשעת")

    /** The times of the day by the sun and of holy days, as lists of keys, the longer ones first. */
    private val zmanim: List<List<String>> = listOf(
        "הדלקת נרות", "הדלקת הנרות", "כניסת שבת", "כניסת השבת", "כניסת החג", "כניסת הצום", "צאת שבת", "צאת השבת",
        "צאת החג", "צאת הצום", "צאת הכוכבים", "צאת כוכבים", "יציאת שבת", "יציאת השבת", "מוצאי שבת", "הבדלה", "זריחה",
        "זריחת החמה", "שקיעה", "שקיעת החמה", "נץ", "נץ החמה", "עלות השחר", "פלג המנחה", "מנחה גדולה", "מנחה קטנה",
        "סוף זמן קריאת שמע", "סוף זמן תפילה", "סוף הצום", "תחילת הצום",
    ).map { name -> SlotWords.words(name).map(SlotWords::key) }.sortedByDescending { it.size }

    private val word = Regex("\\S+")
    private val edges = charArrayOf(' ', ',', '.', ';')

    /** [reading], of a tool with [slots], as [request] says it at [now]; the same one when it says no such hour. */
    fun leaveOut(
        reading: Interpretation,
        slots: Map<String, SlotSpec>,
        request: String,
        now: LocalDateTime,
        zmanim: Zmanim? = null,
    ): Interpretation {
        if (slots.values.any { it.type == SlotType.WEEKDAYS }) return ofRepeat(reading, now, zmanim)
        val slot = slots.entries.singleOrNull { it.value.type == SlotType.DATETIME && it.value.required }?.key
        val day = (reading.params[slot] as? SlotValue.DateTime)?.raw ?: return reading
        if (HebrewDateTimes.parseSaid(day, now)?.dayOnly != true) return reading
        val (field, value) = reading.params.entries.singleOrNull { it.value is SlotValue.Text } ?: return reading
        val after = request.substringAfter(day, "")
        val spans = word.findAll(after).map { it.range }
            .filter { after.substring(it).trim(*edges).isNotEmpty() }
            .toList()
        val length = lengthAtStart(spans.map { after.substring(it).trim(*edges) })
        if (length == 0) return reading
        val said = after.substring(spans.first().first, spans[length - 1].last + 1).trim(*edges)
        // It is when the text is done only if it was taken for a part of the text.
        val at = value.raw.indexOf(said)
        if (at < 0) return reading
        val parts = listOf(value.raw.substring(0, at), value.raw.substring(at + said.length))
        val text = parts.map { it.trim(*edges) }.filter { it.isNotEmpty() }.joinToString(" ")
        val lacks = if (text.isEmpty() && slots[field]?.required == true) listOf(field) else emptyList()
        return reading.copy(
            params = if (text.isEmpty()) reading.params - field else reading.params + (field to SlotValue.Text(text)),
            missing = reading.missing + lacks,
            unparsed = reading.unparsed + said,
        )
    }

    /**
     * [reading] of what repeats at an hour, whose text says another by a zman: "בכל בוקר בזריחה להתפלל" is not every day at
     * eight. An hour that moves with the sun is an automation's, and this tool does not know it.
     */
    private fun ofRepeat(reading: Interpretation, now: LocalDateTime, zmanim: Zmanim?): Interpretation {
        val (field, value) = reading.params.entries.singleOrNull { it.value is SlotValue.Text } ?: return reading
        if (zmanim == null || !ZmanTimes.areIn(value.raw)) return reading
        val line = SaidWhen.of(value.raw, now, command = false, zmanim = zmanim)
        val said = line.words.joinToString(" ") { value.raw.substring(it) }
        val named = ZmanTimes.named(said, around = value.raw)
        if (line.title == value.raw.trim() || ZmanTimes.parse(named, now, zmanim) == null) return reading
        // The hour of "כל ערב" itself is what is meant only when no other is said, and here it says which days.
        val part = reading.params.entries.firstOrNull { (_, it) -> it is SlotValue.Time && isPartOfDay(it.raw) }
        val params = reading.params.mapValues { (_, it) ->
            if (part != null && it is SlotValue.Weekdays) it.copy(raw = "${it.raw} ${part.value.raw}") else it
        }
        return reading.copy(
            params = params - listOfNotNull(part?.key).toSet() + (field to SlotValue.Text(line.title)),
            missing = reading.missing + listOfNotNull(part?.key),
            unparsed = reading.unparsed + said,
        )
    }

    private fun isPartOfDay(said: String): Boolean =
        SlotWords.words(said).let { HebrewTimes.periodAt(it, 0)?.second == it.size }

    /** How many of [words], from the first one on, say an hour by an event: 4 of "עשרים דקות לפני השקיעה להתפלל". */
    private fun lengthAtStart(words: List<String>): Int {
        val distance = HebrewDurations.parsePrefix(words, 0)?.end ?: 0
        val next = words.getOrNull(distance)?.let(SlotWords::key) ?: return 0
        val zman = zmanAt(words, distance + 1)
        return when {
            next in beside && zman > 0 -> distance + 1 + zman

            // Before or after anything else it is an hour with its distance only: "אחרי העבודה" may be what to do.
            next in beside -> if (distance > 0) distance + 1 + nameAt(words, distance + 1) else 0

            distance > 0 -> 0

            next in during -> if (zman > 0) 1 + zman else 0

            words[0].startsWith("ב") -> zmanAt(words, 0)

            else -> 0
        }
    }

    /** How many words of [words] from [from] on are a time of the day; 0 when they are none. */
    private fun zmanAt(words: List<String>, from: Int): Int = zmanim.firstOrNull { name ->
        from + name.size <= words.size &&
            name.indices.all { i ->
                val said = words[from + i]
                if (i == 0) SlotWords.matches(said, setOf(name[0]), "בה") else SlotWords.key(said) == name[i]
            }
    }?.size ?: 0

    /** How many words name the event at [from]: up to what is to be done ("הפגישה עם דני | להדפיס"), or else one. */
    private fun nameAt(words: List<String>, from: Int): Int {
        if (from >= words.size) return 0
        val end = (from + 1 until words.size).firstOrNull { words[it].length > 2 && words[it].first() in "לש" }
        return (end ?: (from + 1)) - from
    }
}

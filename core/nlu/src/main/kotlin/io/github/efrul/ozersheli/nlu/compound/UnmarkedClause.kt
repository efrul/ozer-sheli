package io.github.efrul.ozersheli.nlu.compound

import io.github.efrul.ozersheli.nlu.Interpretation
import io.github.efrul.ozersheli.nlu.SlotValue
import io.github.efrul.ozersheli.nlu.slots.HebrewNumbers
import io.github.efrul.ozersheli.nlu.slots.HebrewTimes
import io.github.efrul.ozersheli.nlu.slots.SlotWords
import io.github.efrul.ozersheli.nlu.slots.WhenWords

/**
 * Whether the words of a trigger clause without a marker say when to act (docs/nlu/stage1-rules.md §5).
 *
 * "כש" says that the words after it are when to act. Without it only the words themselves can say so, and most of the
 * hours and numbers of a request do not: "כביש 6" is a road, "עד שבע" is when to stop, "לשבע" is what an alarm is set
 * for, and the "בבוקר" of "לשבע בבוקר" is the end of an hour that starts before it.
 */
internal object UnmarkedClause {
    /**
     * Whether [words], the clause that a trigger tool read as [reading], say when to act. [before] are the words right
     * before the clause, none at the start of the request or after punctuation.
     */
    fun saysWhen(words: List<String>, before: List<String>, reading: Interpretation): Boolean {
        val first = words.firstOrNull() ?: return false
        if (isOnlyNumber(words, reading) || saysUntilOrFor(first) || saysByWhen(first, reading)) return false
        return before.isEmpty() || !isCutShort(before, words)
    }

    /** Whether a clause that starts with [first] says by when, and no hour to act at: "לפני שבע", "אחרי שמונה בערב". */
    private fun saysByWhen(first: String, reading: Interpretation): Boolean =
        SlotWords.key(first).let { it in HebrewTimes.BEFORE || it in HebrewTimes.AFTER } &&
            reading.params.values.any { it is SlotValue.Time }

    /**
     * Whether all that [reading] has is a time said as a number with nothing that makes it an hour: "6" of "כביש 6",
     * "שתים עשרה" of "ערוץ שתים עשרה". "בשש", "שש בערב", "7:30", "שמונה וחצי" and "השעה שש" say an hour.
     */
    private fun isOnlyNumber(words: List<String>, reading: Interpretation): Boolean {
        val time = reading.params.values.singleOrNull() as? SlotValue.Time ?: return false
        if (words.any { SlotWords.key(it) in HOUR }) return false
        val said = SlotWords.words(time.raw)
        val first = said.firstOrNull() ?: return false
        // "האחד" and "ושבע עשרה" say no more than the number: neither letter is an "at".
        return setOf(first, SlotWords.key(first).removePrefix("ו").removePrefix("ה")).any { word ->
            val number = HebrewNumbers.parsePrefix(listOf(word) + said.drop(1), 0, allowProclitic = false)
            number != null && number.end == said.size && number.value % 1.0 == 0.0
        }
    }

    /** Whether a clause that starts with [first] says until when, or what something is for: "עד שבע", "לשבע", "למחר". */
    private fun saysUntilOrFor(first: String): Boolean {
        val key = SlotWords.key(first)
        if (key in UNTIL_OR_FOR) return true
        // "לילה", "לפנות (בוקר)" and "לאחר (צאת השבת)" only start with the letter.
        if (key.length < 3 || key[0] != 'ל' || key == AFTER || key in HebrewTimes.vocabulary) return false
        val rest = key.substring(1)
        return rest in HebrewTimes.vocabulary || rest == DAY || WhenWords.isNumber(rest) || WhenWords.isDay(rest)
    }

    /**
     * Whether the cut between [before] and [words] is in the middle of what they say together: after a word that leads
     * on ("עד | שבע בערב", "לפני | שבע"), between a day and its hour ("מחר | בשמונה"), or between an hour and its part
     * of the day ("לשבע | בבוקר").
     */
    private fun isCutShort(before: List<String>, words: List<String>): Boolean {
        val last = before.last()
        if (SlotWords.key(last) in LEADS_ON || WhenWords.isDay(last)) return true
        if (HebrewTimes.periodAt(listOf(last), 0) != null && !isName(before)) return true
        val hour = HebrewTimes.parseClock(last)
        return hour != null && hour.hour <= LAST_HOUR_OF_HALF_A_DAY && HebrewTimes.periodAt(words, 0) != null
    }

    /**
     * Whether the part of the day at the end of [before] is in the name of something: "מצב לילה", "אור לילה", "ארוחת
     * ערב". When it says when, a letter or a word does ("בלילה", "כל לילה"), or a day or an hour before it ("מחר בוקר").
     */
    private fun isName(before: List<String>): Boolean {
        if (SlotWords.key(before.last()) !in BARE_PARTS) return false
        val owner = before.getOrNull(before.size - 2) ?: return false
        return SlotWords.key(owner) !in LEADS_ON && !WhenWords.isDay(owner) && HebrewTimes.parseClock(owner) == null
    }

    private val BARE_PARTS = SlotWords.keys("לילה", "בוקר", "ערב", "צהריים")
    private val HOUR = SlotWords.keys("שעה", "השעה", "בשעה")
    private val UNTIL_OR_FOR = SlotWords.keys("עד", "ל", "על")
    private val AFTER = SlotWords.key("לאחר")
    private val DAY = SlotWords.key("יום")

    /** Words that do not end a phrase: what comes after one belongs to it. */
    private val LEADS_ON = SlotWords.keys(
        "עד", "לפני", "אחרי", "אחר", "לאחר", "לקראת", "בין", "לפנות", "סביבות", "בסביבות", "בערך", "שעה", "השעה",
        "בשעה", "לשעה", "משעה", "יום", "ביום", "ליום", "מיום", "כל", "בכל", "עוד", "בעוד", "לעוד", "תוך", "של", "את",
        "על", "עם", "או", "ב", "ל", "מ", "כ",
    )

    /** An hour up to this one can go on with a part of the day: "עשר בלילה". */
    private const val LAST_HOUR_OF_HALF_A_DAY = 12
}

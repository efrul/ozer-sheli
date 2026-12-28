package io.github.efrul.ozersheli.nlu.slots

import io.github.efrul.ozersheli.nlu.Interpretation
import io.github.efrul.ozersheli.nlu.SlotSpec
import io.github.efrul.ozersheli.nlu.SlotValue
import java.time.LocalDateTime

/**
 * Another time beside the one that a tool takes: "מחר בשמונה ובעשר לקחת כדור", "כל יום ב-8:00 ו-20:00"
 * (docs/nlu/stage1-rules.md §4, "שתי שעות"). A tool of one time reads the other as words of the text, and it would be
 * dropped with nothing said of it. Its words leave the text for [Interpretation.unparsed], and the assistant asks
 * whether to do it without them.
 *
 * Only times that are said one after the other, the last with "ו", and only when one of them is what the tool took: in
 * "מחר להתכונן למבחנים ביום ראשון וביום שני" both days are of what to do.
 */
internal object AnotherTime {
    private const val AND = 'ו'
    private const val AT = 'ב'
    private const val MOST_WORDS = 6
    private val also = SlotWords.key("וגם")
    private val days = SlotWords.keys("היום", "מחר", "מחרתיים", "הבוקר", "הערב", "הלילה")

    private val word = Regex("[^\\s,;]+")

    /** [reading], of a tool with [slots], as [request] says it at [now]; the same one when it took every time said. */
    fun leaveOut(
        reading: Interpretation,
        slots: Map<String, SlotSpec>,
        request: String,
        now: LocalDateTime,
    ): Interpretation {
        val taken = reading.params.values.mapNotNull { value ->
            value.raw.takeIf { value is SlotValue.Time || value is SlotValue.DateTime }?.let(::keysOf)
        }.filter { it.isNotEmpty() }
        if (taken.isEmpty()) return reading
        val (field, value) = reading.params.entries.singleOrNull { it.value is SlotValue.Text } ?: return reading
        val words = word.findAll(request).map { it.value }.toList()
        val times = timesInARow(words, now)
        // Each time that was taken is one of them: "בשמונה, בשתיים ובשמונה" says eight twice.
        val open = taken.toMutableList()
        val left = times.filter { time ->
            val keys = keysOf(time.joinToString(" "))
            val own = open.firstOrNull { keys in it.windowed(keys.size) || it in keys.windowed(it.size) }
            own == null || !open.remove(own)
        }
        if (left.isEmpty() || left.size == times.size) return reading
        val text = word.findAll(value.raw).toList()
        val run = longestRun(text.map { it.value }, times.flatten()) ?: return reading
        val kept = listOf(
            value.raw.substring(0, text[run.first].range.first),
            value.raw.substring(text[run.last].range.last + 1),
        ).map { it.trim(' ', ',', ';') }.filter { it.isNotEmpty() }.joinToString(" ")
        val lacks = if (kept.isEmpty() && slots[field]?.required == true) listOf(field) else emptyList()
        return reading.copy(
            params = if (kept.isEmpty()) reading.params - field else reading.params + (field to SlotValue.Text(kept)),
            missing = reading.missing + lacks,
            unparsed = reading.unparsed + left.map { it.joinToString(" ").withoutAnd() },
        )
    }

    /**
     * [reading] of [request] without what [leaveOut] says of it: a second hour is no reason to read the request as a
     * trigger and what to do then, which would set at the first hour a reminder of the second.
     */
    fun disregarded(reading: Interpretation, request: String, now: LocalDateTime): Interpretation {
        if (reading.unparsed.isEmpty()) return reading
        val times = timesInARow(word.findAll(request).map { it.value }.toList(), now)
            .map { it.joinToString(" ").withoutAnd() }
        return reading.copy(unparsed = reading.unparsed - times.toSet())
    }

    /** The times of [words] that follow one another up to one with "ו", each in its words; empty when there are none. */
    private fun timesInARow(words: List<String>, now: LocalDateTime): List<List<String>> {
        for (i in 1 until words.size) {
            if (!saysAnd(words[i])) continue
            var end = timeFrom(words, i, now) ?: continue
            val times = ArrayDeque(listOf(words.subList(i, end)))
            while (end < words.size && saysAnd(words[end])) {
                val next = timeFrom(words, end, now) ?: break
                times.addLast(words.subList(end, next))
                end = next
            }
            var start = i
            while (start > 0) {
                val before = (maxOf(0, start - MOST_WORDS) until start)
                    .firstOrNull { timeFrom(words, it, now, most = start) == start } ?: break
                times.addFirst(words.subList(before, start))
                start = before
            }
            if (times.size > 1) return times
        }
        return emptyList()
    }

    private fun saysAnd(word: String): Boolean = word.length > 1 && word[0] == AND

    /** Where the longest time from [from] on ends, up to [most]; null when none starts there. */
    private fun timeFrom(words: List<String>, from: Int, now: LocalDateTime, most: Int = words.size): Int? =
        (minOf(most, from + MOST_WORDS) downTo from + 1).firstOrNull { isTime(words.subList(from, it), now) }

    /** Whether [words] say an hour or a day the way one is told when, so that "ועשרים" of an hour is none. */
    private fun isTime(words: List<String>, now: LocalDateTime): Boolean {
        val said = words.joinToString(" ").withoutAnd()
        val first = said.substringBefore(' ')
        if (first.firstOrNull() != AT && ':' !in first && SlotWords.key(first) !in days) return false
        // "בשמונה, בשתיים" is two.
        if (words.zipWithNext().any { (a, b) -> isHour(a) && isHour(b) }) return false
        return HebrewDateTimes.parseSaid(said, now) != null
    }

    /** Whether [word] is an hour by its number: "בשמונה", "ב-14". */
    private fun isHour(word: String): Boolean = word.length > 1 && word[0] == AT &&
        HebrewNumbers.parseWords(listOf(SlotWords.key(word.drop(1).removePrefix("-")))) != null

    private fun String.withoutAnd(): String {
        val rest = if (SlotWords.key(substringBefore(' ')) == also) substringAfter(' ') else removePrefix("$AND")
        return rest.removePrefix("-")
    }

    /** The keys of [said] in order, none with "ו": the hour of "בבוקר ובשמונה בערב" is "בשמונה בערב". */
    private fun keysOf(said: String): List<String> =
        SlotWords.words(said.withoutAnd()).map { SlotWords.key(if (saysAnd(it)) it.drop(1) else it) }

    /** Where the longest part of [times] stands in [text]; null when none of its words is there in a row. */
    private fun longestRun(text: List<String>, times: List<String>): IntRange? {
        for (length in minOf(text.size, times.size) downTo 1) {
            val runs = times.windowed(length)
            val at = (0..text.size - length).firstOrNull { text.subList(it, it + length) in runs } ?: continue
            return at until at + length
        }
        return null
    }
}

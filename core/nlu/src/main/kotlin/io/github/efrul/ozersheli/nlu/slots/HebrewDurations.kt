package io.github.efrul.ozersheli.nlu.slots

import kotlin.math.floor
import kotlin.math.roundToLong

/** A duration found at the start of a word range. */
internal data class DurationMatch(
    val seconds: Long,
    /** Index after the last word used. */
    val end: Int,
    /** Largest unit used, in seconds (86400 for days): tells "בעוד יומיים" (a date) from "בעוד שעתיים" (a time). */
    val largestUnit: Long,
)

/**
 * Hebrew durations in seconds (docs/nlu/stage1-rules.md §4).
 *
 * Examples: "רבע שעה" → 900, "חצי שעה" → 1800, "שעתיים" → 7200, "שעה וחצי" → 5400, "שעה ועשר דקות" → 4200,
 * "שלוש וחצי דקות" → 210, "דקה" → 60, "30 שניות" → 30, "שעה ועשרים" → 4800, "יומיים" → 172800. Two units said by their
 * words alone are one length only with "ו": "יום ושעה", and not "כל יום שעה לפני הנץ". "שעה שעתיים" is an hour or two, read
 * as an hour.
 */
object HebrewDurations {
    const val MINUTE: Long = 60
    const val HOUR: Long = 3600
    const val DAY: Long = 86400
    const val WEEK: Long = 7 * DAY
    const val MONTH: Long = 30 * DAY
    const val YEAR: Long = 365 * DAY

    /** The most minutes that a number alone says: "טיימר 2026" is no length of time. */
    private const val MOST_MINUTES = 180

    private class Unit(val seconds: Long, val singular: Boolean)

    private val units: Map<String, Unit> = buildMap {
        fun put(seconds: Long, singular: Boolean, vararg words: String) {
            for (w in words) this[SlotWords.key(w)] = Unit(seconds, singular)
        }
        put(1, true, "שנייה", "שניה")
        put(1, false, "שניות", "שנ׳", "שנ")
        put(MINUTE, true, "דקה")
        put(MINUTE, false, "דקות", "דק׳", "דק")
        put(HOUR, true, "שעה")
        put(HOUR, false, "שעות", "שע׳")
        put(DAY, true, "יום")
        put(DAY, false, "ימים")
        put(WEEK, true, "שבוע")
        put(WEEK, false, "שבועות")
        put(MONTH, true, "חודש")
        put(MONTH, false, "חודשים")
        put(YEAR, true, "שנה")
        put(YEAR, false, "שנים")
    }

    /** Dual forms: the word itself is two units ("שעתיים" = 2 hours). Value = base unit in seconds. */
    private val duals: Map<String, Long> = buildMap {
        fun put(seconds: Long, vararg words: String) {
            for (w in words) this[SlotWords.key(w)] = seconds
        }
        put(MINUTE, "דקותיים")
        put(HOUR, "שעתיים", "שעתים")
        put(DAY, "יומיים", "יומים")
        put(WEEK, "שבועיים", "שבועים")
        put(MONTH, "חודשיים")
        put(YEAR, "שנתיים", "שנתים")
    }

    private val HEARD_TEN = SlotWords.keys("ישר", "אשר", "העשר")

    private val half = SlotWords.key("וחצי")
    private val quarter = SlotWords.key("ורבע")

    /** Keys of every duration word (for the lattice's "known stem" check). */
    val vocabulary: Set<String> = units.keys + duals.keys + setOf(half, quarter)

    /** Parses [text] when all of it is one duration; returns seconds or null. */
    fun parse(text: String): Long? = parseWords(SlotWords.words(text))

    internal fun parseWords(words: List<String>): Long? {
        val m = parsePrefix(words, 0) ?: return null
        return if (m.end == words.size) m.seconds else null
    }

    /**
     * A length of time said by its number alone is that many minutes ("טיימר 15", "לעשרים"), up to [MOST_MINUTES].
     * Null when [words] are not one whole number.
     */
    internal fun minutesAlone(words: List<String>): Long? {
        val n = HebrewNumbers.parsePrefix(words, 0, allowProclitic = true) ?: return null
        if (n.end != words.size || n.isFraction || n.value != floor(n.value)) return null
        return n.value.takeIf { it >= 1 && it <= MOST_MINUTES }?.let { it.toLong() * MINUTE }
    }

    /** True when [word] is a duration unit or dual ("דקות", "שעתיים"). */
    internal fun isUnitWord(word: String): Boolean = SlotWords.key(word).let { it in units || it in duals }

    /** The longest duration starting at [start]; the first word may carry a proclitic ("לעשר דקות", "לשעתיים"). */
    internal fun parsePrefix(words: List<String>, start: Int): DurationMatch? {
        var p = start
        var total = 0.0
        var largest = 0L
        var last: Component? = null
        while (p < words.size) {
            val c = component(words, p, last) ?: break
            total += c.seconds
            p = c.end
            last = c
            if (c.unit > largest) largest = c.unit
        }
        if (last == null) return null
        return DurationMatch(total.roundToLong(), p, largest)
    }

    /** One part of a length; [alone] when it is said by its unit alone: "יום", "שעה". */
    private class Component(val seconds: Double, val end: Int, val unit: Long, val alone: Boolean = false)

    private fun component(words: List<String>, at: Int, previous: Component?): Component? {
        var p = at
        val first = previous == null
        val and = !first
        // A standalone "ו" between parts ("שעה ו 10 דקות").
        if (and && SlotWords.key(words[p]) == AND && p + 1 < words.size) p++
        val word = words[p]
        val joined = first || p > at || SlotWords.key(word).startsWith(AND)
        // Every day, and not a day and an hour: "כל יום | שעה לפני הנץ".
        if (!joined && previous.alone && previous.unit >= DAY) return null
        val candidates = buildList {
            add(SlotWords.key(word))
            if (and && word.length > 1 && SlotWords.key(word).startsWith(AND)) add(SlotWords.key(word).substring(1))
            if (first) addAll(SlotWords.strippedReadings(word))
        }
        // Dual: "שעתיים" [וחצי].
        for (k in candidates) {
            val base = duals[k] ?: continue
            // "שעה שעתיים" is an hour or two: the first of them.
            if (!joined) return Component(0.0, p + 1, base).takeIf { previous.alone && previous.unit == base }
            return withFraction(words, p + 1, 2.0 * base, base)
        }
        // Number + unit: "עשר דקות", "חצי שעה", "שלוש וחצי שעות", "שלושת רבעי שעה".
        val n = HebrewNumbers.parsePrefix(words, p, allowProclitic = first, andFirst = and)
        if (n != null) {
            val unit = unitAt(words, n.end)
            if (unit != null) return withFraction(words, n.end + 1, n.value * unit.seconds, unit.seconds)
            // A bare number after a unit: "שעה ועשרים" = 1:20, "דקה ושלושים" = 1:30.
            val implied = when (previous?.unit) {
                HOUR -> MINUTE
                MINUTE -> 1L
                else -> 0L
            }
            if (implied > 0 && and && !n.isFraction) return Component(n.value * implied, n.end, implied)
        }
        // "ישר דקות" is how speech recognition hears "עשר דקות".
        if (candidates.any { it in HEARD_TEN }) {
            unitAt(words, p + 1)?.takeIf { !it.singular && it.seconds < HOUR }
                ?.let { return withFraction(words, p + 2, 10.0 * it.seconds, it.seconds) }
        }
        // A singular unit alone: "שעה", "דקה" [וחצי|ורבע].
        for (k in candidates) {
            val unit = units[k] ?: continue
            if (!unit.singular || !joined) continue
            return withFraction(words, p + 1, unit.seconds.toDouble(), unit.seconds, alone = true)
        }
        return null
    }

    private fun unitAt(words: List<String>, i: Int): Unit? = if (i <
        words.size
    ) {
        units[SlotWords.key(words[i])]
    } else {
        null
    }

    private fun withFraction(
        words: List<String>,
        next: Int,
        seconds: Double,
        unit: Long,
        alone: Boolean = false,
    ): Component {
        if (next < words.size) {
            when (SlotWords.key(words[next])) {
                half -> return Component(seconds + unit / 2.0, next + 1, unit)
                quarter -> return Component(seconds + unit / 4.0, next + 1, unit)
            }
        }
        return Component(seconds, next, unit, alone)
    }

    private const val AND = "ו"
}

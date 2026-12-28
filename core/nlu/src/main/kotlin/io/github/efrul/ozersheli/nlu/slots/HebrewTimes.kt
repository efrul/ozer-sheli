package io.github.efrul.ozersheli.nlu.slots

import io.github.efrul.ozersheli.nlu.TimePreference
import java.time.Duration
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.ChronoUnit

/** A part of the day said with a time ("בערב") or instead of one ("מחר בבוקר"). [defaultHour] is used when no hour is said. */
enum class PartOfDay(val defaultHour: Int) {
    EARLY_MORNING(5),
    MORNING(8),
    NOON(12),
    AFTERNOON(16),
    EVENING(19),
    NIGHT(22),
    MIDNIGHT(0),
}

/**
 * A clock time as said, before AM/PM is decided.
 *
 * @property hour 0–23 as said ("שמונה" → 8, "20:00" → 20).
 * @property fixed true when the hour cannot be AM/PM-ambiguous (13–23, 0, "08:00", or a [period] was said).
 */
data class ClockTime(val hour: Int, val minute: Int, val period: PartOfDay? = null, val fixed: Boolean = false) {
    /** Hour 1–12 with no part of day: AM or PM is up to the [TimePreference]. */
    val ambiguous: Boolean get() = !fixed && period == null && hour in 1..12
}

/**
 * Hebrew clock times (docs/nlu/stage1-rules.md §4).
 *
 * Examples: "שמונה וחצי", "רבע לשמונה" (7:45), "עשרים לתשע" (8:40), "תשע ועשרה", "תשע עשרים וחמש", "שמונה פחות רבע",
 * "7:30", "בשבע בערב" (19:00), "שלוש אחה״צ" (15:00), "בצהריים" (12:00), "בחצות" (0:00), "שמונה עשרה" (18:00), a
 * distance from an hour: "עשרים דקות לפני חצות" (23:40), "רבע שעה אחרי שמונה", and a time from now: "בעוד עשרים דקות",
 * "עוד שעה", "לעוד רבע שעה" (an alarm in twenty minutes).
 */
object HebrewTimes {
    private val periods: List<Pair<List<String>, PartOfDay>> = listOf(
        listOf("לפנות", "בוקר") to PartOfDay.EARLY_MORNING,
        listOf("לפנות", "הבוקר") to PartOfDay.EARLY_MORNING,
        listOf("אחר", "הצהריים") to PartOfDay.AFTERNOON,
        listOf("אחרי", "הצהריים") to PartOfDay.AFTERNOON,
        listOf("אחר", "צהריים") to PartOfDay.AFTERNOON,
        listOf("אחרי", "צהריים") to PartOfDay.AFTERNOON,
        listOf("אחר", "הצהרים") to PartOfDay.AFTERNOON,
        listOf("אחרי", "הצהרים") to PartOfDay.AFTERNOON,
        listOf("בחצות", "הלילה") to PartOfDay.MIDNIGHT,
        listOf("חצות", "הלילה") to PartOfDay.MIDNIGHT,
        listOf("הערב", "בחצות") to PartOfDay.MIDNIGHT,
        // Not "היום" with a word left over, which is an hour from now.
        listOf("בסוף", "היום") to PartOfDay.EVENING,
        listOf("אחה״צ") to PartOfDay.AFTERNOON,
        listOf("בבוקר") to PartOfDay.MORNING,
        listOf("בוקר") to PartOfDay.MORNING,
        listOf("הבוקר") to PartOfDay.MORNING,
        listOf("בצהריים") to PartOfDay.NOON,
        listOf("צהריים") to PartOfDay.NOON,
        listOf("בצהרים") to PartOfDay.NOON,
        listOf("צהרים") to PartOfDay.NOON,
        listOf("הצהריים") to PartOfDay.NOON,
        listOf("בערב") to PartOfDay.EVENING,
        listOf("ערב") to PartOfDay.EVENING,
        listOf("הערב") to PartOfDay.EVENING,
        listOf("בלילה") to PartOfDay.NIGHT,
        listOf("לילה") to PartOfDay.NIGHT,
        listOf("הלילה") to PartOfDay.NIGHT,
        listOf("בחצות") to PartOfDay.MIDNIGHT,
        listOf("חצות") to PartOfDay.MIDNIGHT,
    ).map { (ws, p) -> ws.map { SlotWords.key(it) } to p }

    private val leading = SlotWords.keys("בשעה", "שעה", "השעה", "ב", "ל", "עד", "בסביבות", "סביבות", "בערך", "על")
    private val FROM = SlotWords.key("מ")
    private val exactly = SlotWords.key("בדיוק")
    private val minus = SlotWords.key("פחות")
    private val minuteWords = SlotWords.keys("דקות", "דקה")
    private val zero = SlotWords.key("אפס")
    private const val DECIMAL = '.'
    private val clockRe = Regex("^(\\d{1,2})[:.](\\d{2})$")

    /** Between a distance and the hour that it is from; also what no text ends with before one ("לצאת עשר דקות לפני"). */
    internal val BEFORE: Set<String> = SlotWords.keys("לפני")
    internal val AFTER: Set<String> = SlotWords.keys("אחרי", "לאחר", "אחר")
    private val aBit = SlotWords.keys("קצת", "מעט")

    /** Words before a time from now: "בעוד עשר דקות", "עוד שעה", "לעוד רבע שעה", "תוך חצי שעה". */
    private val inWords = SlotWords.keys("בעוד", "עוד", "לעוד", "ובעוד", "תוך", "בתוך")

    /**
     * How close an evening reading must be for an alarm to take it (minutes): "לתשע" at 20:30 is 21:00, "בשתיים" at
     * 13:10 is 14:00, "בעשר" at 18:00 is still 10:00.
     */
    const val SOON_MINUTES: Long = 180

    /** Fewer minutes than this after an hour are always called minutes: "שבע ושלוש דקות", and not "שבע ושלוש". */
    private const val FEWEST_MINUTES = 5

    /** Hours people wake up at: an alarm for one of them is in the morning however soon the evening is ("ל-6:10"). */
    private val wakeUpHours = 4..7

    /** Keys of every time word (for the lattice's "known stem" check). */
    val vocabulary: Set<String> =
        periods.flatMap { it.first }.toSet() + leading + minuteWords + inWords + setOf(exactly, minus, zero)

    /**
     * Parses [text] as a time of day and places it by [prefer] relative to [now] (see [resolve]).
     * Returns null unless all of [text] is a time.
     */
    fun parse(text: String, now: LocalDateTime, prefer: TimePreference = TimePreference.FUTURE): LocalTime? =
        parseWords(SlotWords.words(text), now, prefer)

    /**
     * Parses all of [words] as a time of day placed by [prefer]. With [TimePreference.DAYTIME] a part of day said
     * alone reads as its usual hour ("בערב" → 19:00, as a `datetime` does); with the others it is not a time, so an
     * alarm for "בבוקר" asks for the hour.
     */
    fun parseWords(words: List<String>, now: LocalDateTime, prefer: TimePreference): LocalTime? {
        fromNow(words, now)?.let { return it }
        parseClock(words, 0, words.size)?.let { return resolve(it, prefer, now) }
        if (prefer != TimePreference.DAYTIME) return null
        val (period, next) = periodAt(words, 0) ?: return null
        return if (next == words.size) LocalTime.of(period.defaultHour, 0) else null
    }

    /**
     * A time said as a duration from [now] ("בעוד עשרים דקות" → now + 20 minutes), rounded up to the minute. Only
     * durations shorter than a day: "בעוד יומיים" is a date.
     */
    private fun fromNow(words: List<String>, now: LocalDateTime): LocalTime? {
        if (words.size < 2 || SlotWords.key(words[0]) !in inWords) return null
        val d = HebrewDurations.parsePrefix(words, 1) ?: return null
        if (d.end != words.size || d.largestUnit >= HebrewDurations.DAY || d.seconds <= 0) return null
        // From now itself, seconds included, and up to the next whole minute: at 10:15:50, "בעוד עשרים דקות" is 10:36,
        // never 10:35, which comes before twenty minutes have passed (U49).
        val at = now.plusSeconds(d.seconds)
        val minute = at.truncatedTo(ChronoUnit.MINUTES)
        return (if (minute == at) minute else minute.plusMinutes(1)).toLocalTime()
    }

    /** Parses [text] as a clock time without deciding AM/PM. */
    fun parseClock(text: String): ClockTime? {
        val words = SlotWords.words(text)
        return parseClock(words, 0, words.size)
    }

    /**
     * Places a clock time in the day:
     * - fixed hours (13–23, 0, a part of day) are used as they are;
     * - [TimePreference.FUTURE]: the next occurrence after [now] ("בשמונה" at 14:00 → 20:00);
     * - [TimePreference.MORNING]: 1–11 is in the morning and 12 is noon (alarms), unless the other reading comes
     *   within [SOON_MINUTES] of [now]: "לתשע" at 20:30 is 21:00, "באחת וחצי" at 12:15 is 13:30, "בשתים עשרה" at
     *   22:00 is midnight. Hours people wake up at (4–7) stay in the morning: "שש וחצי" at 18:00 is 06:30;
     * - [TimePreference.DAYTIME]: the reading between 07:00 and 20:59 (1–6 → afternoon).
     */
    fun resolve(clock: ClockTime, prefer: TimePreference, now: LocalDateTime): LocalTime {
        if (!clock.ambiguous) return LocalTime.of(to24(clock), clock.minute)
        return when (prefer) {
            TimePreference.MORNING -> {
                // candidates: 8 → 08:00 and 20:00; 12 → 00:00 and 12:00.
                val (am, pm) = candidates(clock)
                val usual = if (clock.hour == 12) pm else am
                val other = if (clock.hour == 12) am else pm
                val soon = clock.hour !in wakeUpHours && untilNext(now.toLocalTime(), other) <= SOON_MINUTES
                if (soon) other else usual
            }

            TimePreference.DAYTIME -> LocalTime.of(daytimeHour(clock.hour), clock.minute)

            // CALENDAR is for dates; a time under it is placed as FUTURE.
            TimePreference.FUTURE, TimePreference.CALENDAR -> {
                val nowTime = now.toLocalTime()
                candidates(clock).minByOrNull { untilNext(nowTime, it) }!!
            }
        }
    }

    /** Both readings of an ambiguous clock time: 8 → 08:00 and 20:00; 12 → 12:00 and 00:00. */
    internal fun candidates(clock: ClockTime): List<LocalTime> {
        val am = if (clock.hour == 12) 0 else clock.hour
        return listOf(LocalTime.of(am, clock.minute), LocalTime.of(am + 12, clock.minute))
    }

    /** 7–11 → morning, 12 → noon, 1–6 → afternoon. */
    internal fun daytimeHour(hour: Int): Int = when (hour) {
        in 1..6 -> hour + 12
        else -> hour
    }

    private fun untilNext(now: LocalTime, t: LocalTime): Long {
        val d = Duration.between(now, t).toMinutes()
        return if (d <= 0) d + 24 * 60 else d
    }

    /** The 24-hour value of a fixed clock time. */
    internal fun to24(clock: ClockTime): Int {
        val h = clock.hour
        if (h >= 13 || clock.period == null) return h % 24
        return when (clock.period) {
            PartOfDay.EARLY_MORNING -> h % 12

            PartOfDay.MORNING -> h

            PartOfDay.NOON -> if (h in 1..5) h + 12 else h

            PartOfDay.AFTERNOON -> if (h in 1..11) h + 12 else h

            PartOfDay.EVENING -> if (h in 1..11) {
                h + 12
            } else if (h == 12) {
                0
            } else {
                h
            }

            PartOfDay.NIGHT -> if (h in 6..11) {
                h + 12
            } else if (h == 12) {
                0
            } else {
                h
            }

            PartOfDay.MIDNIGHT -> if (h == 12) 0 else h
        }
    }

    /** A part of day at [i] ("בערב", "אחר הצהריים"): the period and the index after it. */
    internal fun periodAt(words: List<String>, i: Int): Pair<PartOfDay, Int>? {
        val first = SlotWords.key(words.getOrNull(i) ?: return null)
        for ((ws, p) in periods) {
            if (ws[0] != first || i + ws.size > words.size) continue
            var ok = true
            for (k in 1 until ws.size) {
                if (SlotWords.key(words[i + k]) != ws[k]) {
                    ok = false
                    break
                }
            }
            if (ok) return p to i + ws.size
        }
        return null
    }

    /**
     * A distance from an hour: "עשרים דקות לפני חצות" (23:40), "רבע שעה אחרי שמונה בערב" (20:15), "קצת לפני שמונה". As by a
     * zman ([ZmanTimes]), "לפני שמונה" alone is [ZmanTimes.LEAD] before it, and "אחרי שמונה" is when it comes.
     */
    private fun besideHour(words: List<String>, from: Int, to: Int): ClockTime? {
        val side = (from until to - 1).firstOrNull { SlotWords.key(words[it]).let { k -> k in BEFORE || k in AFTER } }
        // "שלוש אחרי הצהריים" is an hour of the afternoon.
        if (side == null || periodAt(words, side) != null) return null
        val isBefore = SlotWords.key(words[side]) in BEFORE
        val said = words.subList(from, side)
        val seconds = when {
            said.isEmpty() -> if (isBefore) ZmanTimes.LEAD.seconds else 0
            said.size == 1 && SlotWords.key(said[0]) in aBit -> ZmanTimes.A_BIT.seconds
            else -> HebrewDurations.parseWords(said) ?: return null
        }
        if (seconds % 60 != 0L || seconds >= HALF_DAY_SECONDS) return null
        val minutes = (seconds / 60).toInt()
        return parseClock(words, side + 1, to)?.moved(if (isBefore) -minutes else minutes)
    }

    /** This hour and [minutes] more: "עשר דקות לפני שמונה" is ten to eight, of the morning or of the evening as eight is. */
    private fun ClockTime.moved(minutes: Int): ClockTime {
        if (ambiguous) {
            val of = Math.floorMod(hour % 12 * 60 + minute + minutes, 12 * 60)
            return ClockTime(if (of < 60) 12 else of / 60, of % 60)
        }
        val of = Math.floorMod(to24(this) * 60 + minute + minutes, 24 * 60)
        return ClockTime(of / 60, of % 60, fixed = true)
    }

    private const val HALF_DAY_SECONDS = 12 * 60 * 60L

    /** Parses words[from, to) as a clock time; all of it must be used. */
    internal fun parseClock(words: List<String>, from: Int, to: Int): ClockTime? {
        if (from >= to) return null
        besideHour(words, from, to)?.let { return it }
        var p = from
        var period: PartOfDay? = null
        periodAt(words, p)?.takeIf { it.second <= to }?.let { (pd, next) ->
            period = pd
            p = next
        }
        // "כל לילה בחצות", "הלילה בחצות".
        if (period == PartOfDay.NIGHT) {
            periodAt(words, p)?.takeIf { it.second <= to && it.first == PartOfDay.MIDNIGHT }?.let { (pd, next) ->
                period = pd
                p = next
            }
        }
        // "כל לילה מ-23:00 עד 7:00" says a part of the day before the hour it starts at.
        if (period != null && p + 1 < to && SlotWords.key(words[p]) == FROM) p++
        while (p < to && SlotWords.key(words[p]) in leading && p + 1 < to) p++
        if (p >= to) {
            return when (period) {
                PartOfDay.NOON -> ClockTime(12, 0, PartOfDay.NOON, fixed = true)
                PartOfDay.MIDNIGHT -> ClockTime(0, 0, PartOfDay.MIDNIGHT, fixed = true)
                else -> null
            }
        }
        val core = clockCore(words, p, to) ?: return null
        var (hour, minute, fixed) = core.clock
        p = core.end
        // "שמונה ועשרים דקות", but not "עשר דקות" (a duration, as in "כל עשר דקות").
        if (p < to && SlotWords.key(words[p]) in minuteWords && minute > 0) p++
        if (p < to) {
            val trailing = periodAt(words, p) ?: return null
            if (trailing.second > to) return null
            period = trailing.first
            p = trailing.second
        }
        if (p != to) return null
        if (period == PartOfDay.MIDNIGHT && hour != 12 && hour != 0) return null
        if (hour >= 13 || hour == 0) fixed = true
        return ClockTime(hour, minute, period, fixed)
    }

    private data class Core(val clock: Triple<Int, Int, Boolean>, val end: Int)

    private fun clockCore(words: List<String>, p: Int, to: Int): Core? {
        // "7:30", "19:30", "8.30".
        clockRe.matchEntire(words[p])?.let { m ->
            val h = m.groupValues[1].toInt()
            val min = m.groupValues[2].toInt()
            if (h > 24 || min > 59) return null
            val fixed = h >= 13 || h == 0 || (m.groupValues[1].length == 2 && m.groupValues[1][0] == '0')
            return Core(Triple(h % 24, min, fixed), p + 1)
        }
        minutesBefore(words, p, to)?.let { return it }
        // "<hour> [ו<minutes> | <minutes> | וחצי | ורבע | פחות <minutes> | בדיוק]".
        val hourMatch = HebrewNumbers.parsePrefix(words.subList(0, to), p, allowProclitic = true) ?: return null
        if (hourMatch.isFraction) return null
        // "ב-3.1" is a day of a month, and no six minutes past three.
        if (words.subList(p, hourMatch.end).any { DECIMAL in it }) return null
        val whole = hourMatch.value.toInt()
        if (whole !in 0..24) return null
        var minute = ((hourMatch.value - whole) * 60).toInt()
        var hour = whole
        var q = hourMatch.end
        if (minute == 0 && q < to) {
            val k = SlotWords.key(words[q])
            when {
                k == exactly -> q++

                k == minus && q + 1 < to -> {
                    val m =
                        HebrewNumbers.parsePrefix(words.subList(0, to), q + 1, allowProclitic = false) ?: return null
                    val before = if (m.isFraction) (m.value * 60).toInt() else m.value.toInt()
                    if (before !in 1..30) return null
                    hour = if (hour <= 1) 12 + hour - 1 else hour - 1
                    minute = 60 - before
                    q = m.end
                }

                k == zero && q + 1 < to -> {
                    val m =
                        HebrewNumbers.parsePrefix(words.subList(0, to), q + 1, allowProclitic = false) ?: return null
                    if (m.value !in 0.0..9.0 || m.isFraction) return null
                    minute = m.value.toInt()
                    q = m.end
                }

                else -> {
                    val anded = k.startsWith("ו")
                    val m = HebrewNumbers.parsePrefix(words.subList(0, to), q, allowProclitic = false, andFirst = anded)
                    if (m != null && !m.isFraction && m.value in 1.0..59.0 && m.value == Math.floor(m.value)) {
                        // "שבע ושתיים" is two numbers. An hour has so few minutes only when they are called minutes.
                        val called = m.end < to && SlotWords.key(words[m.end]) in minuteWords
                        if (m.value < FEWEST_MINUTES && !called) return null
                        minute = m.value.toInt()
                        q = m.end
                    }
                }
            }
        }
        return Core(Triple(hour, minute, false), q)
    }

    /** "רבע לשמונה" (7:45), "עשרים לתשע" (8:40), "חמש ל-8" (7:55). */
    private fun minutesBefore(words: List<String>, p: Int, to: Int): Core? {
        val m = HebrewNumbers.parsePrefix(words.subList(0, to), p, allowProclitic = true) ?: return null
        val before = when {
            m.isFraction && m.value == 0.25 -> 15
            m.isFraction -> return null
            m.value in 1.0..30.0 && m.value == Math.floor(m.value) -> m.value.toInt()
            else -> return null
        }
        var q = m.end
        if (q >= to) return null
        val k = SlotWords.key(words[q])
        val hour = when {
            k == "ל" -> {
                val h = HebrewNumbers.parsePrefix(words.subList(0, to), q + 1, allowProclitic = false) ?: return null
                q = h.end
                h.value
            }

            k.length > 1 && k[0] == 'ל' -> {
                val h = HebrewNumbers.parsePrefix(words.subList(0, to), q, allowProclitic = true) ?: return null
                q = h.end
                h.value
            }

            else -> return null
        }
        if (hour != Math.floor(hour) || hour !in 1.0..24.0) return null
        val h = hour.toInt()
        val prev = if (h == 1) 12 else h - 1
        return Core(Triple(prev, 60 - before, prev >= 13), q)
    }
}

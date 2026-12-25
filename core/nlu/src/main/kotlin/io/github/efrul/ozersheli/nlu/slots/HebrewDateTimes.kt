package io.github.efrul.ozersheli.nlu.slots

import io.github.efrul.ozersheli.nlu.SaidCalendar
import io.github.efrul.ozersheli.nlu.SlotValue
import io.github.efrul.ozersheli.nlu.TimePreference
import io.github.efrul.ozersheli.nlu.Zmanim
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.ChronoUnit

/**
 * A date and time, with how it was said: [dayOnly] when no time was ("מחר", "בעוד שבוע"), so that the hour of [at] is
 * the parser's own, and the [calendar] of a day of a month.
 */
data class SaidDateTime(val at: LocalDateTime, val dayOnly: Boolean = false, val calendar: SaidCalendar? = null) {
    /** The slot's value for the words [raw], with how it was said when [asSaid] (`SlotSpec.asSaid`). */
    fun value(raw: String, asSaid: Boolean): SlotValue.DateTime =
        if (asSaid) SlotValue.DateTime(at, raw, dayOnly, calendar) else SlotValue.DateTime(at, raw)
}

/**
 * Hebrew date-and-time expressions relative to now (docs/nlu/stage1-rules.md §4).
 *
 * Examples: "מחר בשמונה", "בעוד שעתיים", "עוד רבע שעה", "הערב", "מחר בבוקר", "ביום שישי בצהריים",
 * "בשמונה בערב ביום שלישי", "15 בינואר בעשר", "בעוד יומיים בשבע".
 *
 * Decisions the spec leaves open:
 * - A date without a time gets [DEFAULT_TIME] (09:00); today's date after that hour gets the next full hour.
 * - A part of day without a time gets [PartOfDay.defaultHour] (בוקר 08:00, צהריים 12:00, אחה״צ 16:00, ערב 19:00, לילה 22:00).
 * - An ambiguous hour on a later day is read as daytime (7–11 morning, 1–6 afternoon): "מחר בשמונה" → 08:00;
 *   with [TimePreference.MORNING] it is always morning; on today with [TimePreference.FUTURE] it is the next occurrence.
 */
object HebrewDateTimes {
    /** Time of day used when only a date is said ("מחר"). */
    val DEFAULT_TIME: LocalTime = LocalTime.of(9, 0)

    private val now = SlotWords.key("עכשיו")
    private val inWords = SlotWords.keys("בעוד", "עוד", "תוך", "בתוך", "אחרי", "ובעוד")

    /** Keys of every date-time word (for the lattice's "known stem" check). */
    val vocabulary: Set<String> = setOf(now) + inWords

    /** Parses [text] as a date and/or time relative to [now]; null unless all of [text] is one. */
    fun parse(text: String, now: LocalDateTime, prefer: TimePreference = TimePreference.FUTURE): LocalDateTime? =
        parseWords(SlotWords.words(text), now, prefer)

    /**
     * [parse], with how it was said; by a zman too ("לפני השקיעה", [ZmanTimes]) when [zmanim] tells when it is. An hour of
     * the clock is the surer reading, unless a [prayer] says that "חצות הלילה" is not one.
     */
    fun parseSaid(
        text: String,
        now: LocalDateTime,
        prefer: TimePreference = TimePreference.FUTURE,
        zmanim: Zmanim? = null,
        prayer: Boolean = false,
    ): SaidDateTime? {
        val words = SlotWords.words(text)
        fun byZman() = zmanim?.let { ZmanTimes.parseWords(words, now, it) }?.let { SaidDateTime(it) }
        return (if (prayer) byZman() else null) ?: saidWords(words, now, prefer) ?: byZman()
    }

    internal fun parseWords(words: List<String>, now: LocalDateTime, prefer: TimePreference): LocalDateTime? =
        saidWords(words, now, prefer)?.at

    internal fun saidWords(words: List<String>, now: LocalDateTime, prefer: TimePreference): SaidDateTime? {
        val n = words.size
        if (n == 0) return null
        val base = now.truncatedTo(ChronoUnit.MINUTES)
        if (n == 1 && SlotWords.key(words[0]) == this.now) return SaidDateTime(base)
        // A time from now counts from now itself, with its seconds (U49): at 10:15:50, "בעוד עשרים שניות" is 10:16:10.
        relative(words, upToSecond(now), prefer)?.let { return it }
        val today = base.toLocalDate()
        // Date only, time only, date + time, time + date.
        for (k in 0..n) {
            val date = if (k == 0) null else HebrewDates.parseWords(words.subList(0, k), today) ?: continue
            val time = if (k == n) null else (timeOf(words, k, n) ?: continue)
            if (date == null && time == null) continue
            return said(date, time, base, prefer)
        }
        for (k in 1 until n) {
            // "בשמונה בערב | שבת": after an hour, "בערב" is the hour's, and starts no "ערב שבת".
            if (SlotWords.key(words[k]) in HolyDayEve.WORDS) continue
            val time = timeOf(words, 0, k) ?: continue
            val date = HebrewDates.parseWords(words.subList(k, n), today) ?: continue
            return said(date, time, base, prefer)
        }
        return null
    }

    private fun said(date: DateMatch?, time: TimePart?, now: LocalDateTime, prefer: TimePreference) =
        SaidDateTime(combine(date, time, now, prefer), dayOnly = time == null, calendar = date?.said)

    /** A clock time or a bare part of day in words[from, to). */
    private sealed interface TimePart {
        data class Clock(val clock: ClockTime) : TimePart

        data class Period(val period: PartOfDay) : TimePart
    }

    private fun timeOf(words: List<String>, from: Int, to: Int): TimePart? {
        HebrewTimes.parseClock(words, from, to)?.let { return TimePart.Clock(it) }
        var p = from
        if (p + 1 < to && SlotWords.key(words[p]) == "ב") p++
        val (period, end) = HebrewTimes.periodAt(words, p) ?: return null
        return if (end == to) TimePart.Period(period) else null
    }

    /** "בעוד שעתיים", "עוד רבע שעה", "בעוד יומיים", "בעוד יומיים בשמונה". */
    private fun relative(words: List<String>, now: LocalDateTime, prefer: TimePreference): SaidDateTime? {
        if (SlotWords.key(words[0]) !in inWords || words.size < 2) return null
        val d = HebrewDurations.parsePrefix(words, 1) ?: return null
        // Days and longer keep the minute ("בעוד יומיים" at 10:15:50 is 10:15); less than a day keeps the second.
        val now = if (d.largestUnit >= HebrewDurations.DAY) now.truncatedTo(ChronoUnit.MINUTES) else now
        val shifted = when {
            d.largestUnit == HebrewDurations.YEAR && d.seconds % HebrewDurations.YEAR == 0L ->
                now.plusYears(d.seconds / HebrewDurations.YEAR)

            d.largestUnit == HebrewDurations.MONTH && d.seconds % HebrewDurations.MONTH == 0L ->
                now.plusMonths(d.seconds / HebrewDurations.MONTH)

            else -> now.plusSeconds(d.seconds)
        }
        if (d.end == words.size) return SaidDateTime(shifted, dayOnly = d.largestUnit >= HebrewDurations.DAY)
        if (d.largestUnit < HebrewDurations.DAY) return null
        val time = timeOf(words, d.end, words.size) ?: return null
        return said(DateMatch(shifted.toLocalDate()), time, now, prefer)
    }

    private fun combine(date: DateMatch?, time: TimePart?, now: LocalDateTime, prefer: TimePreference): LocalDateTime {
        val today = now.toLocalDate()
        val result = when (time) {
            is TimePart.Clock -> {
                val clock = time.clock
                if (date == null) {
                    nextOccurrence(clock, now, prefer)
                } else {
                    val t = when {
                        !clock.ambiguous -> LocalTime.of(HebrewTimes.to24(clock), clock.minute)

                        date.date == today && prefer == TimePreference.FUTURE ->
                            HebrewTimes.candidates(clock).firstOrNull { date.date.atTime(it).isAfter(now) }
                                ?: HebrewTimes.candidates(clock).last()

                        // An evening that is soon counts only today: "מחר בתשע" is 09:00 at any hour.
                        prefer == TimePreference.MORNING -> {
                            val from = if (date.date == today) now else date.date.atStartOfDay()
                            HebrewTimes.resolve(clock, prefer, from)
                        }

                        else -> usualToday(clock, now).takeIf { date.date == today }
                            ?: LocalTime.of(HebrewTimes.daytimeHour(clock.hour), clock.minute)
                    }
                    date.date.atTime(t)
                }
            }

            is TimePart.Period -> {
                val at = (date?.date ?: today).atTime(time.period.defaultHour, 0)
                if (date == null && !at.isAfter(now)) laterToday(time.period, now) ?: at.plusDays(1) else at
            }

            null -> {
                val d = date!!.date
                val at = d.atTime(DEFAULT_TIME)
                if (d == today && !at.isAfter(now) && !date.weekdayToday) nextFullHour(now) else at
            }
        }
        return if (date != null && date.weekdayToday && !result.isAfter(now)) result.plusWeeks(1) else result
    }

    /**
     * "היום בעשר", for what is usually in the day: an hour of the day that has passed is the one of the evening, when that
     * is still to come. Said at seven in the evening it is 22:00, and in the morning 10:00.
     */
    private fun usualToday(clock: ClockTime, now: LocalDateTime): LocalTime? {
        val usual = LocalTime.of(HebrewTimes.daytimeHour(clock.hour), clock.minute)
        if (usual.isAfter(now.toLocalTime())) return usual
        return HebrewTimes.candidates(clock).firstOrNull { it.isAfter(now.toLocalTime()) }
    }

    private fun nextOccurrence(clock: ClockTime, now: LocalDateTime, prefer: TimePreference): LocalDateTime {
        val today = now.toLocalDate()
        val times: List<LocalTime> = when {
            !clock.ambiguous -> listOf(LocalTime.of(HebrewTimes.to24(clock), clock.minute))
            prefer == TimePreference.FUTURE -> HebrewTimes.candidates(clock)
            else -> listOf(HebrewTimes.resolve(clock, prefer, now))
        }
        return listOf(today, today.plusDays(1))
            .flatMap { d -> times.map { d.atTime(it) } }
            .filter { it.isAfter(now) }
            .minOrNull() ?: today.plusDays(1).atTime(times.first())
    }

    /** "הערב" said at 20:30: the next full hour if it is still evening, else null. */
    private fun laterToday(period: PartOfDay, now: LocalDateTime): LocalDateTime? {
        val next = nextFullHour(now)
        if (next.toLocalDate() != now.toLocalDate()) return null
        val window = when (period) {
            PartOfDay.EARLY_MORNING -> 3..6
            PartOfDay.MORNING -> 5..11
            PartOfDay.NOON -> 11..14
            PartOfDay.AFTERNOON -> 12..17
            PartOfDay.EVENING -> 17..22
            PartOfDay.NIGHT -> 20..23
            PartOfDay.MIDNIGHT -> return null
        }
        return if (next.hour in window) next else null
    }

    /** [now] to the whole second, rounded up. */
    private fun upToSecond(now: LocalDateTime): LocalDateTime {
        val second = now.truncatedTo(ChronoUnit.SECONDS)
        return if (second == now) second else second.plusSeconds(1)
    }

    private fun nextFullHour(now: LocalDateTime): LocalDateTime = now.truncatedTo(ChronoUnit.HOURS).plusHours(1)
}

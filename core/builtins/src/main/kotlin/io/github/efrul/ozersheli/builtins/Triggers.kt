package io.github.efrul.ozersheli.builtins

import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import io.github.efrul.ozersheli.engine.HebrewText
import io.github.efrul.ozersheli.engine.Values
import io.github.efrul.ozersheli.skills.ParamValues
import kotlinx.serialization.json.JsonPrimitive
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZonedDateTime
import kotlin.math.abs

/*
 * Time triggers (docs/platform/automation.md §3). Called like a query, a time trigger answers when it fires next: the
 * app arms an exact alarm at `at`, and asks again after the alarm fires, after boot and after a change of clock or time
 * zone. Each answer is worked out for its own date, so a weekly candle lighting follows the season and daylight saving
 * time, which moves the clock between two Fridays in New York and on the Friday itself in Israel.
 */

/**
 * When the time triggers fire next. Every answer is the first time strictly after `after`, so asking again with the time
 * a trigger fired gives the following one, and a time the clock repeats when daylight saving time ends fires once.
 */
object TriggerTimes {
    /** How far ahead a zman is looked for: a fast on a given weekday can be more than a year away. */
    const val MAX_DAYS: Long = 800

    /**
     * The first time after [after] that it is [time] on a day of [days] (numbers 1–7, Sunday = 1; empty is every day),
     * or on [date] only; null when that has passed. A time that daylight saving time skips comes when the clock jumps
     * forward by the gap (02:30 on the night the clock goes from 02:00 to 03:00 is 03:30); a time it repeats is the
     * first of the two.
     */
    fun at(
        time: LocalTime,
        days: Set<Int> = emptySet(),
        date: LocalDate? = null,
        after: ZonedDateTime,
    ): ZonedDateTime? {
        val dates = if (date != null) {
            sequenceOf(date)
        } else {
            generateSequence(after.toLocalDate()) { it.plusDays(1) }.take(WEEK + 1)
        }
        return dates
            .filter { days.isEmpty() || ParamValues.weekdayNumber(it.dayOfWeek) in days }
            .map { ZonedDateTime.of(it, time, after.zone) }
            .firstOrNull { it.isAfter(after) }
    }

    /**
     * The first time after [after] that [event] (a `zmanim.get` id, `which`) comes at [place], moved by [offsetSeconds]
     * (negative is before), on a date whose weekday is in [days] (empty is any day). In [after]'s zone; null for an
     * unknown event or when it does not come within [MAX_DAYS] days. See [TriggerZmanim] for the days each event has.
     */
    fun zman(
        event: String,
        place: ZmanimPlace = ZmanimPlaces.JERUSALEM,
        offsetSeconds: Long = 0,
        days: Set<Int> = emptySet(),
        opinion: String? = null,
        after: ZonedDateTime,
    ): ZonedDateTime? {
        val zman = Zman.entries.firstOrNull { it.id == event } ?: return null
        return zman(zman, place, offsetSeconds, days, opinion, after)?.at
    }

    /**
     * One coming of a zman: [at] is when the trigger fires (the zman moved by the offset), [time] when the zman is, and
     * [date] the date whose zman it is, as `zmanim.get` gives it.
     */
    internal class Coming(val at: ZonedDateTime, val date: LocalDate, val time: LocalTime)

    internal fun zman(
        zman: Zman,
        place: ZmanimPlace,
        offsetSeconds: Long,
        days: Set<Int>,
        opinion: String?,
        after: ZonedDateTime,
        only: LocalDate? = null,
    ): Coming? {
        val dates = HebrewDates(place.inIsrael)
        // An offset can move a zman into the day before or after it, and the midnight of a summer night is on the next
        // date, so the search starts early enough to catch one that comes after [after] although its date is earlier.
        val start = after.minusSeconds(abs(offsetSeconds)).withZoneSameInstant(place.zone).toLocalDate().minusDays(1)
        // A fast that starts on the evening of [only] is of the day after it.
        val from = if (only != null) sequenceOf(only, only.plusDays(1)) else generateSequence(start) { it.plusDays(1) }
        return from
            .take(MAX_DAYS.toInt())
            .mapNotNull { date -> occurrence(zman, place, date, dates, opinion) }
            .filter { only == null || it.date == only }
            .filter { days.isEmpty() || ParamValues.weekdayNumber(it.date.dayOfWeek) in days }
            .map {
                Coming(ZonedDateTime.of(it.at, place.zone).plusSeconds(offsetSeconds), it.date, it.at.toLocalTime())
            }
            .firstOrNull { it.at.isAfter(after) }
            ?.let { Coming(it.at.withZoneSameInstant(after.zone), it.date, it.time) }
    }

    /** When [zman] of [date] is at [place], in its clock: as [occurrence]. */
    internal fun zmanOf(
        zman: Zman,
        place: ZmanimPlace,
        date: LocalDate,
        dates: HebrewDates,
        opinion: String?,
    ): LocalDateTime? = occurrence(zman, place, date, dates, opinion)?.at

    /** A zman of [date], which is [at]: on the evening before for the start of some fasts, after it for a midnight. */
    private class Occurrence(val date: LocalDate, val at: LocalDateTime)

    /**
     * [zman] of [date] at [place], when that date has it: candle lighting on the eve of a Shabbat or holiday (as
     * `zmanim.get` gives it, after nightfall on a holy day that is not a Friday), havdalah on the last of the holy days
     * in a row, the start and end of a fast on fast days (Tisha B'Av and Yom Kippur start the evening before, which is
     * the date of that start), and the rest every day. A zman with two opinions is [opinion]'s (`mga`, `gra`), the
     * Magen Avraham's by default.
     */
    private fun occurrence(
        zman: Zman,
        place: ZmanimPlace,
        date: LocalDate,
        dates: HebrewDates,
        opinion: String?,
    ): Occurrence? {
        val calendar = dates.calendar(date)
        val has = when (zman) {
            Zman.CANDLE_LIGHTING -> calendar.hasCandleLighting()
            Zman.HAVDALAH -> calendar.isAssurBemelacha && !dates.calendar(date.plusDays(1)).isAssurBemelacha
            Zman.FAST_START, Zman.FAST_END -> calendar.isTaanis
            else -> true
        }
        if (!has) return null
        if (zman == Zman.FAST_START || zman == Zman.FAST_END) {
            return ZmanimTimes.fast(zman, place, date, dates)?.let { (day, time) -> Occurrence(day, day.atTime(time)) }
        }
        val opinions = ZmanimTimes.opinions(zman, place, date, dates)
        val wanted = opinion ?: if (zman.twoOpinions) MGA else null
        val chosen = opinions.firstOrNull { it.key != null && it.key == wanted } ?: opinions.minByOrNull { it.time }
        val time = chosen?.time ?: return null
        // The midnight of the night after [date] is past 00:00 when the clock is on summer time: on the next date, but
        // still [date]'s, so `days` keeps Friday night's midnight on a Friday all year.
        val day = if (zman == Zman.CHATZOT_LAYLA && time.isBefore(LocalTime.NOON)) date.plusDays(1) else date
        return Occurrence(date, day.atTime(time))
    }

    private const val WEEK = 7
    internal const val MGA = "mga"
    internal const val GRA = "gra"
}

/** Reading the arguments the triggers and conditions share. */
internal object TriggerArgs {
    /** `days`: weekday numbers 1–7 (Sunday = 1), as a list or `"6,7"`; empty when missing. */
    fun days(args: Map<String, Any?>, name: String = "days"): Set<Int> = Args.list(args, name).map { item ->
        item.toDoubleOrNull()?.toInt()?.takeIf { it in 1..7 }
            ?: throw ArgumentException("'$name' takes weekday numbers 1-7 (Sunday = 1), not '$item'")
    }.toSet()

    fun time(args: Map<String, Any?>, name: String): LocalTime {
        val text = Args.requireText(args, name)
        return Values.parseTime(text) ?: throw ArgumentException("'$name' is not a time: '$text'")
    }

    /** `offset` in seconds: a number, or ISO-8601 (`PT20M`, `-PT5M`); 0 when missing. */
    fun seconds(args: Map<String, Any?>, name: String): Long {
        val value = args[name] ?: return 0
        val element = if (value is Number) JsonPrimitive(value) else JsonPrimitive(Values.text(value).trim())
        if (element.content.isEmpty()) return 0
        return ParamValues.parseDurationSeconds(element)
            ?: throw ArgumentException("'$name' is not a duration: '${element.content}'")
    }

    /** The answer of a time trigger that fires at [at]: `at`, `next`, `text`, `nextText` and [extra] fields. */
    fun answer(at: ZonedDateTime, now: LocalDateTime, text: String, extra: Map<String, Any?> = emptyMap()) =
        BuiltinResult(
            data = buildMap {
                put("at", at.toOffsetDateTime().toString())
                put("next", ParamValues.formatDateTime(at.toLocalDateTime()))
                put("text", text)
                put("nextText", HebrewText.dateTime(at.toLocalDateTime(), now))
                putAll(extra)
            },
        )

    /** The `end` of a time trigger that lasts until [at]: what the app puts back "בסיום" by, at its own alarm. */
    fun end(at: ZonedDateTime, text: String): Pair<String, Map<String, Any?>> =
        "end" to mapOf("at" to at.toOffsetDateTime().toString(), "text" to text)
}

/**
 * `trigger.time.at { time, days, date, until }`: every day at `time`, on the weekdays of `days` (Sunday = 1), or once on
 * `date`. Answers when it fires next: `at` (ISO-8601 with the offset, for the alarm), `next` (local), `text` ("בימי
 * חול ב-07:00"; without days just "ב-07:00", which the automation's `repeat` makes once or every day) and `nextText`
 * ("מחר ב-07:00"). Fails when it does not fire again, as with a date that has passed. Daylight saving time as in
 * [TriggerTimes.at]. With `until`, an hour, it lasts until the first time it is that hour after that ("מ-23:00 עד
 * 07:00"), and answers it as `end` (`at`, `text`). With `night`, the hour of going to bed, seven to twelve are of the
 * evening: "בעשר" is 22:00.
 */
class TriggerTimeAt : Builtin {
    override val id: String = "trigger.time.at"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult = guarded {
        val time = TriggerArgs.time(args, "time").let {
            // Nobody goes to bed at ten in the morning.
            if (args["night"]?.toString() == "true" && it.hour in EVENING_HOURS) it.plusHours(HALF_A_DAY) else it
        }
        val days = TriggerArgs.days(args)
        val date = Args.date(args, "date", context.now)
        val at = TriggerTimes.at(time, days, date, context.zoned)
            ?: throw ArgumentException("it does not fire after ${ParamValues.formatDateTime(context.now)}")
        val until = Args.text(args, "until")?.let { TriggerArgs.time(args, "until") }
        if (until == time) throw ArgumentException("'until' is the time it starts at")
        val end = until?.let { TriggerTimes.at(it, after = at) }
        val clock = if (until == null) "ב-${Values.hm(time)}" else "מ-${Values.hm(time)} עד ${Values.hm(until)}"
        val text = when {
            date != null -> "ב-${HebrewText.date(date, context.now.toLocalDate())} $clock"
            days.isEmpty() -> clock
            else -> "${HebrewText.everyDays(days)} $clock"
        }
        val ends = end?.let { mapOf(TriggerArgs.end(it, "ב-${Values.hm(until)}")) }.orEmpty()
        TriggerArgs.answer(at, context.now, text, ends)
    }

    private companion object {
        /** Hours that a clock of twelve hours says of the evening: seven to midnight. */
        val EVENING_HOURS = 7..12
        const val HALF_A_DAY = 12L
    }
}

/**
 * `trigger.zmanim { event, offset, before, after, days, date, city, opinion, until }`: at a zman of each day it comes, moved by
 * `offset` (seconds, or ISO-8601 such as `-PT5M`; negative is before), or by `before` or `after` (a duration, as a
 * pack's `duration` param gives it: "חצי שעה לפני הדלקת נרות"). `event` is a `zmanim.get` id: `candle_lighting` comes
 * on the eve of every Shabbat and holiday, `havdalah` at the end of the last holy day, `fast_start` and `fast_end` on
 * fast days, and the rest every day. `days` keeps the zman's dates on those weekdays only (`[6]`: Shabbat, not a holiday on a
 * weekday), and `date` the one of that date ("מחר בשקיעה"). Times are those `zmanim.get` gives, with the same rounding, at `city` or at [place]; a zman with two
 * opinions is `opinion`'s (`mga`, `gra`), the Magen Avraham's by default. With `until`, another zman, it lasts until that
 * one comes next ("מהדלקת נרות עד צאת השבת"; a holiday next to Shabbat is one with it), and answers it as `end`.
 *
 * Answers as [TriggerTimeAt] does, and also `time` and `date` (the zman's own), `name` ("הדלקת נרות"), `event` and
 * `city`, which the app passes on as `{trigger.…}` when the automation runs.
 */
class TriggerZmanim(private val place: suspend () -> ZmanimPlace = { ZmanimPlaces.JERUSALEM }) : Builtin {
    override val id: String = "trigger.zmanim"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult = guarded {
        val zman = zman(Args.requireText(args, "event"))
        val where = ZmanimPlaces.named(Args.text(args, "city"), place)
        val offset = TriggerArgs.seconds(args, "offset") + TriggerArgs.seconds(args, "after") -
            TriggerArgs.seconds(args, "before")
        // "כל שבת בהדלקת נרות": the candles of Shabbat are lit on its eve, and those of a Shabbat evening are a holiday's.
        val days = TriggerArgs.days(args).let {
            if (zman == Zman.CANDLE_LIGHTING && it == SHABBAT) SHABBAT_EVE else it
        }
        val date = Args.date(args, "date", context.now)
        val opinion = Args.text(args, "opinion")?.lowercase()?.also {
            if (it != TriggerTimes.MGA && it != TriggerTimes.GRA) throw ArgumentException("opinion is mga or gra")
        }
        val until = Args.text(args, "until")?.let(::zman)
        if (until == zman) throw ArgumentException("'until' is the zman it starts at")
        val coming = TriggerTimes.zman(zman, where, offset, days, opinion, context.zoned, only = date)
            ?: throw ArgumentException(
                if (date != null) {
                    "${zman.id} does not come on $date any more"
                } else {
                    "${zman.id} does not come in the next ${TriggerTimes.MAX_DAYS} days"
                },
            )
        val day = coming.date
        val dates = HebrewDates(where.inIsrael)
        val name = when (zman) {
            Zman.HAVDALAH -> ZmanimTimes.havdalahName(day, dates)

            // Tisha B'Av and Yom Kippur start the evening before the fast day.
            Zman.FAST_START, Zman.FAST_END -> {
                val fastDay = if (dates.calendar(day).isTaanis) day else day.plusDays(1)
                ZmanimTimes.fastName(zman, fastDay, dates)
            }

            else -> zman.label
        }
        val end = until?.let { TriggerTimes.zman(it, where, 0, emptySet(), opinion, coming.at) }
        val onDate = date?.let { HebrewText.date(it, context.now.toLocalDate()) }
        TriggerArgs.answer(
            coming.at,
            context.now,
            describe(zman, offset, days, opinion, onDate, until),
            mapOf(
                "time" to Values.hm(coming.time),
                "date" to day.toString(),
                "name" to name,
                "event" to zman.id,
                "city" to where.name,
            ) + end?.let { mapOf(TriggerArgs.end(it.at, ZmanWords.at(until, 0))) }.orEmpty(),
        )
    }

    private fun zman(id: String): Zman = Zman.entries.firstOrNull { it.id == id.lowercase() }
        ?: throw ArgumentException("unknown zman '$id' (${Zman.entries.joinToString(", ") { it.id }})")

    /**
     * "בהדלקת הנרות", "5 דקות לפני הדלקת הנרות", "מהדלקת הנרות עד צאת השבת", "כל יום שישי, שעה
     * לפני הדלקת הנרות", "ב-24 בדצמבר, בשקיעה".
     */
    private fun describe(
        zman: Zman,
        offset: Long,
        days: Set<Int>,
        opinion: String?,
        date: String?,
        until: Zman?,
    ): String {
        val by = when {
            !zman.twoOpinions -> ""
            opinion == TriggerTimes.GRA -> " לפי הגר״א"
            else -> " לפי המג״א"
        }
        val whenText = when {
            until == null -> ZmanWords.at(zman, offset) + by
            offset == 0L -> "מ${zman.definite()}$by עד ${until.definite()}"
            else -> "${ZmanWords.at(zman, offset)}$by, עד ${until.definite()}"
        }
        return when {
            date != null -> "ב-$date, $whenText"
            days.isEmpty() || days.size == 7 -> whenText
            else -> "${HebrewText.everyDays(days)}, $whenText"
        }
    }

    private companion object {
        val SHABBAT = setOf(7)
        val SHABBAT_EVE = setOf(6)
    }
}

/** How a time by a zman is said. */
internal object ZmanWords {
    /** "בשקיעה", "20 דקות לפני השקיעה", "שעה אחרי צאת השבת": [offset] seconds from [zman], negative before it. */
    fun at(zman: Zman, offset: Long): String {
        val name = zman.definite()
        return when {
            offset == 0L -> AT[zman] ?: "ב$name"
            else -> HebrewText.duration(abs(offset)) + (if (offset < 0) " לפני " else " אחרי ") + name
        }
    }

    /** "בזריחה", "בשקיעה": ב takes the place of the article. */
    private val AT = mapOf(Zman.SUNRISE to "בזריחה", Zman.SUNSET to "בשקיעה")
}

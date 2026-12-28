package io.github.efrul.ozersheli.builtins

import io.github.efrul.ozersheli.engine.AutomationRunner
import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import io.github.efrul.ozersheli.engine.HebrewText
import io.github.efrul.ozersheli.engine.Values
import io.github.efrul.ozersheli.skills.ParamValues
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

/**
 * `trigger.every { every, from, to, round, days, time, start }`: again and again, `every` so long: `30m`, `2h`, `2d`, `2w`,
 * `3mo`.
 *
 * Minutes and hours are counted from `from` (08:00) up to `to` (22:00), which may be past midnight, on the weekdays of
 * `days` (Sunday = 1): "כל שעתיים" is 08:00, 10:00 and so on to 22:00. Nobody wants to be told to drink at three in the
 * morning, so the night is out unless hours are said, or `round`: `day`, all day and night. Less than [LEAST] is refused: Android
 * wakes a sleeping phone about once in nine minutes.
 *
 * Days, weeks and months come at `time` (08:00), counted from the date `start`. Without it that is the first such time from now, and the answer has it in `keep`, which the engine saves in the
 * automation ([AutomationRunner.keep]): each later answer counts from the same day.
 *
 * Answers as [TriggerTimeAt] does, and `repeats`, for "פעם בשעתיים" is no single time: "כל שעתיים, מ-08:00 עד 22:00", "כל שבועיים ביום ראשון, ב-07:00".
 */
class TriggerEvery : Builtin {
    override val id: String = "trigger.every"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult = guarded {
        val said = Args.requireText(args, "every").lowercase()
        val (count, unit) = EVERY.matchEntire(said)?.destructured
            ?: throw ArgumentException("'every' is a number and m, h, d, w or mo, not '$said'")
        val number =
            count.toLong().takeIf { it in 1..MOST } ?: throw ArgumentException("'every' is 1 to $MOST, not $count")
        when (unit) {
            "m" -> byMinutes(number, args, context)
            "h" -> byMinutes(number * MINUTES, args, context)
            "d" -> byDays(number, ChronoUnit.DAYS, HebrewText.duration(number * DAY), args, context)
            "w" -> byDays(number, ChronoUnit.WEEKS, counted(number, "שבוע", "שבועיים", "שבועות"), args, context)
            else -> byDays(number, ChronoUnit.MONTHS, months(number), args, context)
        }
    }

    private fun byMinutes(minutes: Long, args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        if (minutes < LEAST) throw ArgumentException("not more often than every $LEAST minutes")
        if (minutes > DAY / MINUTES) throw ArgumentException("more than a day is said in days")
        val round = Args.text(args, "round") != null
        val from = if (Args.text(args, "from") !=
            null
        ) {
            TriggerArgs.time(args, "from")
        } else if (round) {
            LocalTime.MIDNIGHT
        } else {
            FROM
        }
        val to = if (Args.text(args, "to") != null) {
            TriggerArgs.time(args, "to")
        } else if (round) {
            from
        } else {
            TO
        }
        val days = TriggerArgs.days(args)
        val at = next(minutes, from, to, days, context.zoned)
        val hours = if (from == to) "גם בלילה" else "מ-${Values.hm(from)} עד ${Values.hm(to)}"
        val which = if (days.isEmpty() || days.size == 7) "" else " " + HebrewText.everyDays(days)
        return TriggerArgs.answer(
            at,
            context.now,
            "כל ${HebrewText.duration(minutes * MINUTES)}$which, $hours",
            REPEATS,
        )
    }

    /** The first time after [after]: the times of each day are counted from its [from], so they are the same every day. */
    private fun next(
        minutes: Long,
        from: LocalTime,
        to: LocalTime,
        days: Set<Int>,
        after: ZonedDateTime,
    ): ZonedDateTime {
        // The hours of yesterday can go on past midnight.
        val first = after.toLocalDate().minusDays(1)
        return generateSequence(first) { it.plusDays(1) }
            .filter { days.isEmpty() || ParamValues.weekdayNumber(it.dayOfWeek) in days }
            .flatMap { date ->
                val start = date.atTime(from)
                // All day ends before the same hour of the next day, which is that day's.
                val end = if (from ==
                    to
                ) {
                    start.plusDays(1).minusMinutes(1)
                } else {
                    date.plusDays(if (to < from) 1 else 0).atTime(to)
                }
                generateSequence(start) { it.plusMinutes(minutes) }.takeWhile { !it.isAfter(end) }
            }
            .map { it.atZone(after.zone) }
            .first { it.isAfter(after) }
    }

    private fun byDays(
        number: Long,
        unit: ChronoUnit,
        said: String,
        args: Map<String, Any?>,
        context: BuiltinContext,
    ): BuiltinResult {
        val time = if (Args.text(args, "time") != null) TriggerArgs.time(args, "time") else FROM
        val given = Args.date(args, "start", context.now)
        val start = given ?: TriggerTimes.at(time, after = context.zoned)!!.toLocalDate()
        // Counted from the start and not from the last time, so that the 31st comes back after a month of 30 days.
        val at = generateSequence(0L) { it + number }
            .map { start.plus(it, unit).atTime(time).atZone(context.zoned.zone) }
            .first { it.isAfter(context.zoned) }
        // Weeks keep the day of the week.
        val day = when {
            unit != ChronoUnit.WEEKS -> ""
            start.dayOfWeek == DayOfWeek.SATURDAY -> " בשבת"
            else -> " ביום ${HebrewText.weekday(start)}"
        }
        return TriggerArgs.answer(
            at,
            context.now,
            "כל $said$day, ב-${Values.hm(time)}",
            if (given == null) REPEATS + (AutomationRunner.KEEP to mapOf("start" to start.toString())) else REPEATS,
        )
    }

    private fun months(number: Long): String =
        if (number == 24L) "שנתיים" else counted(number, "חודש", "חודשיים", "חודשים")

    private fun counted(number: Long, one: String, two: String, many: String): String = when (number) {
        1L -> one
        2L -> two
        else -> "$number $many"
    }

    private companion object {
        val REPEATS = mapOf("repeats" to true)
        val EVERY = Regex("(\\d{1,3})(m|h|d|w|mo)")
        val FROM: LocalTime = LocalTime.of(8, 0)
        val TO: LocalTime = LocalTime.of(22, 0)
        const val LEAST = 10L
        const val MOST = 400L
        const val MINUTES = 60L
        const val DAY = 86_400L
    }
}

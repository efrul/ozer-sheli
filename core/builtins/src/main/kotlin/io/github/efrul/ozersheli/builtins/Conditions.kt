package io.github.efrul.ozersheli.builtins

import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import io.github.efrul.ozersheli.engine.HebrewText
import io.github.efrul.ozersheli.engine.Values
import io.github.efrul.ozersheli.skills.ParamValues
import java.time.LocalTime

/*
 * The pure conditions of automations (docs/platform/automation.md §4), checked when the trigger fires, before the
 * steps. Each answers `value` (the plan runner reads it) and `text`, how the automation card says it. Conditions that
 * read the device (battery, charging, Wi-Fi) are platform builtins in the app.
 */

/**
 * `condition.time.between { from, to, period }`: whether it is now from `from` until `to` (`to` itself is out). A range
 * that crosses midnight (22:00 to 06:00) holds at night; `from` equal to `to` holds all day. `period` names a part of
 * the day instead ([PERIODS]: `morning` 06:00–12:00, `noon` 12:00–17:00, `evening` 17:00–22:00, `night` 22:00–06:00);
 * `from` or `to` given with it replace that end.
 */
class ConditionTimeBetween : Builtin {
    override val id: String = "condition.time.between"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult = guarded {
        val period = Args.text(args, "period")?.lowercase()?.let {
            PERIODS[it] ?: throw ArgumentException("unknown period '$it' (${PERIODS.keys.joinToString(", ")})")
        }
        val from = if (period != null &&
            Args.text(args, "from") == null
        ) {
            period.from
        } else {
            TriggerArgs.time(args, "from")
        }
        val to = if (period != null && Args.text(args, "to") == null) period.to else TriggerArgs.time(args, "to")
        val now = context.now.toLocalTime()
        val value = when {
            from == to -> true
            from.isBefore(to) -> !now.isBefore(from) && now.isBefore(to)
            else -> !now.isBefore(from) || now.isBefore(to)
        }
        val text =
            period?.takeIf { it.from == from && it.to == to }?.text ?: "בין ${Values.hm(from)} ל-${Values.hm(to)}"
        BuiltinResult(data = mapOf("value" to value, "text" to text))
    }

    /** A part of the day: from [from] until [to], said as [text]. */
    class Period(val from: LocalTime, val to: LocalTime, val text: String)

    companion object {
        /** The parts of the day `period` names. */
        val PERIODS: Map<String, Period> = mapOf(
            "morning" to Period(LocalTime.of(6, 0), LocalTime.NOON, "בבוקר"),
            "noon" to Period(LocalTime.NOON, LocalTime.of(17, 0), "בצהריים"),
            "evening" to Period(LocalTime.of(17, 0), LocalTime.of(22, 0), "בערב"),
            "night" to Period(LocalTime.of(22, 0), LocalTime.of(6, 0), "בלילה"),
        )
    }
}

/**
 * `condition.weekday { days, day }`: whether today is one of `days` (Sunday = 1), by the calendar date. `day` adds days
 * by name, as a pack's list gives them ("אם היום שישי", "אם זה סוף שבוע"), since one day said alone is a date to the
 * `weekdays` param type: a number 1–7, a day of [NAMED_DAYS] (`friday`), `weekdays` (Sunday to Thursday) or `weekend`.
 */
class ConditionWeekday : Builtin {
    override val id: String = "condition.weekday"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult = guarded {
        val named = Args.list(args, "day").flatMap { name ->
            NAMED_DAYS[name.lowercase()] ?: TriggerArgs.days(mapOf("day" to name), "day")
        }
        val days = (TriggerArgs.days(args) + named).ifEmpty { throw ArgumentException("'days' is missing") }
        val value = ParamValues.weekdayNumber(context.now.dayOfWeek) in days
        val text = when {
            days == setOf(SHABBAT) -> "בשבת"
            days.size == 1 -> "ביום ${HebrewText.WEEKDAYS[days.single() - 1]}"
            else -> HebrewText.everyDays(days)
        }
        BuiltinResult(data = mapOf("value" to value, "text" to text))
    }

    companion object {
        private const val SHABBAT = 7

        /** The names `day` takes, and their days (Sunday = 1). */
        val NAMED_DAYS: Map<String, Set<Int>> = mapOf(
            "sunday" to setOf(1),
            "monday" to setOf(2),
            "tuesday" to setOf(3),
            "wednesday" to setOf(4),
            "thursday" to setOf(5),
            "friday" to setOf(6),
            "saturday" to setOf(SHABBAT),
            "weekdays" to setOf(1, 2, 3, 4, 5),
            "weekend" to setOf(6, SHABBAT),
        )
    }
}

/**
 * `condition.monthday { day, to, period }`: whether today is day `day` of the month (1–31), or one of the days from
 * `day` until `to`, both in: 25 to 5 holds over the end of the month. `period` names a part of the month instead
 * ([PERIODS]: `start` 1–10, `middle` 11–20, `end` 21 and on, `last` the last day). A day that a short month does not
 * have does not come in it.
 */
class ConditionMonthDay : Builtin {
    override val id: String = "condition.monthday"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult = guarded {
        val today = context.now.toLocalDate()
        Args.text(args, "period")?.lowercase()?.let { name ->
            val (days, text) = PERIODS[name]
                ?: throw ArgumentException("unknown period '$name' (${PERIODS.keys.joinToString(", ")})")
            val value = if (days == null) today.dayOfMonth == today.lengthOfMonth() else today.dayOfMonth in days
            return@guarded BuiltinResult(data = mapOf("value" to value, "text" to text))
        }
        val from = day(args, "day") ?: throw ArgumentException("'day' is missing")
        val to = day(args, "to") ?: from
        val value = if (from <= to) today.dayOfMonth in from..to else today.dayOfMonth >= from || today.dayOfMonth <= to
        val text = if (from == to) "ב-$from לחודש" else "בין ה-$from ל-$to לחודש"
        BuiltinResult(data = mapOf("value" to value, "text" to text))
    }

    private fun day(args: Map<String, Any?>, name: String): Int? = Args.text(args, name)?.let { said ->
        said.toDoubleOrNull()?.takeIf { it % 1 == 0.0 }?.toInt()?.takeIf { it in 1..LONGEST_MONTH }
            ?: throw ArgumentException("'$name' is not a day of a month: $said")
    }

    companion object {
        private const val LONGEST_MONTH = 31

        /** The parts of the month `period` names, and how the card says each; the last day has no days of its own. */
        val PERIODS: Map<String, Pair<IntRange?, String>> = mapOf(
            "start" to (1..10 to "בתחילת החודש"),
            "middle" to (11..20 to "באמצע החודש"),
            "end" to (21..LONGEST_MONTH to "בסוף החודש"),
            "last" to (null to "ביום האחרון של החודש"),
        )
    }
}

/**
 * `condition.is_shabbat { city }`: whether it is Shabbat or a holiday on which work is forbidden, from candle lighting
 * on its eve until havdalah at its end ([DayZmanim.havdalah]), at `city` or at [place]. While it holds, `until` is
 * when it ends and `name` is "צאת השבת" or "צאת החג".
 */
class ConditionIsShabbat(private val place: suspend () -> ZmanimPlace = { ZmanimPlaces.JERUSALEM }) : Builtin {
    override val id: String = "condition.is_shabbat"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult = guarded {
        val where = ZmanimPlaces.named(Args.text(args, "city"), place)
        val there = context.zoned.withZoneSameInstant(where.zone).toLocalDateTime()
        val end = DayZmanim.havdalah(there, where)
        BuiltinResult(
            data = buildMap {
                put("value", end != null)
                put("text", "בשבת או בחג")
                if (end != null) {
                    val local = end.at.atZone(where.zone).withZoneSameInstant(context.zone).toLocalDateTime()
                    put("until", ParamValues.formatDateTime(local))
                    put("name", end.name)
                }
            },
        )
    }
}

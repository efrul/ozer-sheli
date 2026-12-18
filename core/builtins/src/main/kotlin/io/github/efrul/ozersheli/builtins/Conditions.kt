package io.github.efrul.ozersheli.builtins

import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import io.github.efrul.ozersheli.engine.HebrewText
import io.github.efrul.ozersheli.engine.Values
import io.github.efrul.ozersheli.skills.ParamValues

/*
 * The pure conditions of automations (docs/platform/automation.md §4), checked when the trigger fires, before the
 * steps. Each answers `value` (the plan runner reads it) and `text`, how the automation card says it. Conditions that
 * read the device (battery, charging, Wi-Fi) are platform builtins in the app.
 */

/**
 * `condition.time.between { from, to }`: whether it is now from `from` until `to` (`to` itself is out). A range that
 * crosses midnight (22:00 to 06:00) holds at night; `from` equal to `to` holds all day.
 */
class ConditionTimeBetween : Builtin {
    override val id: String = "condition.time.between"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult = guarded {
        val from = TriggerArgs.time(args, "from")
        val to = TriggerArgs.time(args, "to")
        val now = context.now.toLocalTime()
        val value = when {
            from == to -> true
            from.isBefore(to) -> !now.isBefore(from) && now.isBefore(to)
            else -> !now.isBefore(from) || now.isBefore(to)
        }
        BuiltinResult(data = mapOf("value" to value, "text" to "בין ${Values.hm(from)} ל-${Values.hm(to)}"))
    }
}

/** `condition.weekday { days }`: whether today is one of `days` (Sunday = 1), by the calendar date. */
class ConditionWeekday : Builtin {
    override val id: String = "condition.weekday"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult = guarded {
        val days = TriggerArgs.days(args).ifEmpty { throw ArgumentException("'days' is missing") }
        val value = ParamValues.weekdayNumber(context.now.dayOfWeek) in days
        BuiltinResult(data = mapOf("value" to value, "text" to HebrewText.everyDays(days)))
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
        val where =
            Args.text(args, "city")?.let { ZmanimPlaces.find(it) ?: throw ArgumentException("unknown city '$it'") }
                ?: place()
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

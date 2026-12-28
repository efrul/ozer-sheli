package io.github.efrul.ozersheli.nlu.slots

import io.github.efrul.ozersheli.nlu.Interpretation
import io.github.efrul.ozersheli.nlu.SlotSpec
import io.github.efrul.ozersheli.nlu.SlotType
import io.github.efrul.ozersheli.nlu.SlotValue
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/**
 * The hours of a range and the day that they are on, or the two days of one, of a tool that has each apart
 * ([SlotSpec.dayAlone]): "מחר בערב משמונה עד עשר", "מיום ראשון עד יום חמישי" (docs/nlu/stage1-rules.md §4).
 */
internal object RangeOnDay {
    private const val HALF_DAY = 12
    private const val MINUTES_IN_DAY = 24 * 60L

    /** [reading], of a tool with [slots], as the request says it at [now]; the same one for any other tool. */
    fun place(reading: Interpretation, slots: Map<String, SlotSpec>, now: LocalDateTime): Interpretation {
        val (name, spec) = slots.entries.singleOrNull { it.value.dayAlone } ?: return reading
        val times = slots.keys.mapNotNull { key -> (reading.params[key] as? SlotValue.Time)?.let { key to it } }
        val day = reading.params[name] as? SlotValue.DateTime
        if (times.size == 2 && (day != null || spec.required)) return onDay(reading, name, day, times, now)
        if (day == null) return reading
        // "בשני וברביעי בשבע", said on a Monday after seven.
        val hour = times.firstOrNull()?.second?.time
        val passed = hour != null && hour <= now.toLocalTime() && isWeekdayToday(day, now)
        val placed = if (passed) day.copy(dateTime = day.dateTime.plusWeeks(1)) else day
        return endAfterStart(reading.copy(params = reading.params + (name to placed)), placed.dateTime.toLocalDate())
    }

    /** Whether [day] is today by the name of its weekday, which may as well be the one of next week. */
    private fun isWeekdayToday(day: SlotValue.DateTime, now: LocalDateTime): Boolean =
        HebrewDates.parseWords(SlotWords.words(day.raw), now.toLocalDate())?.weekdayToday == true

    /**
     * The two [times] on [day], the value of [name], which becomes a day alone. Without one it is the next day that it
     * is the first hour, as for one hour alone: "פגישה מעשר עד אחת עשרה".
     */
    private fun onDay(
        reading: Interpretation,
        name: String,
        day: SlotValue.DateTime?,
        times: List<Pair<String, SlotValue.Time>>,
        now: LocalDateTime,
    ): Interpretation {
        val (firstName, first) = times[0]
        val (secondName, second) = times[1]
        val part = day?.takeIf { !it.dayOnly }?.dateTime?.toLocalTime() ?: hourOfMeal(reading)
        val today = now.toLocalDate()
        val weekday = day != null && isWeekdayToday(day, now)
        val isToday = day?.dateTime?.toLocalDate() == today && !weekday
        val (start, end) = hours(first, second, part, now.toLocalTime().takeIf { isToday })
        val date = when {
            day == null -> if (start > now.toLocalTime()) today else today.plusDays(1)

            // "הלילה מאחת עד שלוש" is of the day after the evening.
            part != null && part.hour - start.hour > HALF_DAY -> day.dateTime.toLocalDate().plusDays(1)

            weekday && start <= now.toLocalTime() -> today.plusWeeks(1)

            else -> day.dateTime.toLocalDate()
        }
        val placed = day?.copy(dateTime = date.atStartOfDay(), dayOnly = true)
            ?: SlotValue.DateTime(date.atStartOfDay(), first.raw, dayOnly = true)
        val hours = mapOf(firstName to first.copy(time = start), secondName to second.copy(time = end))
        return reading.copy(params = reading.params + (name to placed) + hours, missing = reading.missing - name)
    }

    /**
     * When the hours are, if either half of the day would do for both: the [part] of the day is theirs ("מחר בערב
     * משמונה עד עשר" is 20:00 to 22:00), and of today, when it is [now], they are the ones still to come, as one hour
     * is ("היום משמונה עד תשע" at 15:00 is 20:00).
     */
    private fun hours(
        first: SlotValue.Time,
        second: SlotValue.Time,
        part: LocalTime?,
        now: LocalTime?,
    ): Pair<LocalTime, LocalTime> {
        val from = HebrewTimes.parseClock(first.raw)?.takeIf { it.ambiguous }
        val to = HebrewTimes.parseClock(second.raw)?.takeIf { it.ambiguous }
        if (from == null || to == null) return first.time to second.time
        val start = when {
            part != null -> HebrewTimes.candidates(from).minBy { apart(part, it) }
            now != null && first.time <= now -> HebrewTimes.candidates(from).firstOrNull { it > now } ?: first.time
            else -> first.time
        }
        val soonest = HebrewTimes.candidates(to).filter { it > start }.minOrNull() ?: HebrewTimes.candidates(to).min()
        return start to soonest
    }

    /** 19:00 of "ארוחת ערב". */
    private fun hourOfMeal(reading: Interpretation): LocalTime? {
        val title = reading.params.values.filterIsInstance<SlotValue.Text>().singleOrNull()?.value ?: return null
        val part = SaidWhen.partOfMeal(title)?.let { HebrewTimes.periodAt(listOf(it), 0) } ?: return null
        return LocalTime.of(part.first.defaultHour, 0)
    }

    /** How far two hours are, over midnight too: 23:00 and 01:00 are two hours apart. */
    private fun apart(a: LocalTime, b: LocalTime): Long =
        Duration.between(a, b).abs().toMinutes().let { minOf(it, MINUTES_IN_DAY - it) }

    /**
     * The weekday that a range of days goes on to is the first such day after its [start]: "מיום ראשון עד יום חמישי",
     * said on Monday, is until the Thursday after that Sunday, and not until this one.
     */
    private fun endAfterStart(reading: Interpretation, start: LocalDate): Interpretation {
        val (name, end) = reading.params.entries.singleOrNull { it.value is SlotValue.Date } ?: return reading
        if (end !is SlotValue.Date || end.date > start) return reading
        val next = HebrewDates.parse(end.raw, start.plusDays(1)) ?: return reading
        return reading.copy(params = reading.params + (name to end.copy(date = next)))
    }
}

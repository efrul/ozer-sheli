package io.github.efrul.ozersheli.nlu.compound

import io.github.efrul.ozersheli.nlu.Interpretation
import io.github.efrul.ozersheli.nlu.SlotValue
import io.github.efrul.ozersheli.nlu.slots.ClockTime
import io.github.efrul.ozersheli.nlu.slots.HebrewDateTimes
import io.github.efrul.ozersheli.nlu.slots.HebrewDates
import io.github.efrul.ozersheli.nlu.slots.HebrewTimes
import io.github.efrul.ozersheli.nlu.slots.SlotWords
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import kotlin.math.abs

/**
 * The day that is said once in a request of several things: "תקבעו פגישה עם דני מחר בעשר ותזכירו לי בתשע לצאת" is a
 * reminder of tomorrow at nine, and not of tonight (docs/nlu/stage1-rules.md §5). An hour alone, after a step that said
 * a day, is of that day, and of its two times the one that is nearer the hour of that step.
 */
internal class SameDay(private val now: LocalDateTime) {
    private var day: LocalDate? = null
    private var hour: LocalTime? = null

    /** [step], whose words are [said], on the day of the steps before it when it says only an hour. */
    fun of(step: Interpretation, said: String): Interpretation {
        val values = step.params.values
        val alone = step.params.entries.singleOrNull { it.value is SlotValue.DateTime }
            ?.takeIf { values.none { value -> value is SlotValue.Date || value is SlotValue.Weekdays } }
        val clock = alone?.let { HebrewTimes.parseClock(it.value.raw) }
        val on = day
        if (alone != null && clock != null) {
            if (on == null) return step
            val at = place(clock, on)
            hour = at.toLocalTime()
            val placed = (alone.value as SlotValue.DateTime).copy(dateTime = at)
            return step.copy(params = step.params + (alone.key to placed))
        }
        // A step that says nothing of when changes nothing: "… מחר בעשר, תדליקו את הפנס ותזכירו לי בתשע".
        val ofADay = values.any { it is SlotValue.DateTime || it is SlotValue.Date || it is SlotValue.Weekdays }
        if (ofADay) remember(values)
        val time = values.firstNotNullOfOrNull { it as? SlotValue.Time }
        if (time != null && !ofADay) {
            // An alarm takes no day, and leaves it out: "תשימו שעון למחר בשבע".
            val texts = values.filterIsInstance<SlotValue.Text>().flatMap { SlotWords.words(it.raw) }
            dayIn(SlotWords.words(said) - texts.toSet())?.takeIf { it.isAfter(now.toLocalDate()) }?.let {
                day = it
                hour = time.time
            }
        }
        return step
    }

    private fun remember(values: Collection<SlotValue>) {
        val at = values.firstNotNullOfOrNull { it as? SlotValue.DateTime }
            ?.takeIf { dayIn(SlotWords.words(it.raw)) != null }
        val date = values.firstNotNullOfOrNull { it as? SlotValue.Date }
        day = (at?.dateTime?.toLocalDate() ?: date?.date)?.takeIf { it.isAfter(now.toLocalDate()) }
        // "מחר" is nine in the morning only for want of an hour, and no hour is near that one.
        hour = at?.takeIf { HebrewDateTimes.parseSaid(it.raw, now)?.dayOnly == false }?.dateTime?.toLocalTime()
            ?: values.firstNotNullOfOrNull { it as? SlotValue.Time }?.time
    }

    private fun place(clock: ClockTime, on: LocalDate): LocalDateTime {
        val near = hour
        if (!clock.ambiguous) {
            val at = LocalTime.of(HebrewTimes.to24(clock), clock.minute)
            // "מחר בעשר בלילה … ובאחת בלילה": the night goes on after midnight.
            val after = near != null && at < near && at.hour < END_OF_NIGHT
            return on.plusDays(if (after) 1 else 0).atTime(at)
        }
        val at = near?.let {
            HebrewTimes.candidates(clock).minByOrNull { time -> abs(time.toSecondOfDay() - it.toSecondOfDay()) }
        }
        return on.atTime(at ?: LocalTime.of(HebrewTimes.daytimeHour(clock.hour), clock.minute))
    }

    /** The day that some of [words] say, the most words first. */
    private fun dayIn(words: List<String>): LocalDate? {
        for (length in minOf(words.size, MAX_DAY_WORDS) downTo 1) {
            for (from in 0..words.size - length) {
                HebrewDates.parseWords(words.subList(from, from + length), now.toLocalDate())?.let { return it.date }
            }
        }
        return null
    }

    private companion object {
        /** "ביום שלישי בשבוע הבא", "העשרים ואחד בחודש". */
        const val MAX_DAY_WORDS = 5
        const val END_OF_NIGHT = 5
    }
}

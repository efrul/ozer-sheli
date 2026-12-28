package io.github.efrul.ozersheli.nlu.slots

import io.github.efrul.ozersheli.nlu.Interpretation
import io.github.efrul.ozersheli.nlu.SlotSpec
import io.github.efrul.ozersheli.nlu.SlotType
import io.github.efrul.ozersheli.nlu.SlotValue
import io.github.efrul.ozersheli.nlu.Zmanim
import java.time.Duration
import java.time.LocalDateTime

/**
 * When, said in the middle of the text of a request: "תקבעו פגישה מחר בשש עם דני", "תזכירי לי לקנות מחר חלב"
 * (docs/nlu/stage1-rules.md §4, "מתי, באמצע הטקסט"). A sentence of a tool has its time before the text or after it, so
 * words that stand inside are read as text, and the assistant would ask for what was said. Here they leave the text for
 * the slot, or complete it: "להתקשר מחר לדני בשמונה" is tomorrow at eight, not today.
 *
 * Only a day, an hour or both of them move. A range of hours, and what repeats, stay in the text, and so does all that a
 * reminder is about: "שיש לי מחר מבחן", "על הפגישה בשמונה".
 */
internal object WhenInText {
    /** "על" before a text, and the ש glued to it: what follows is a matter of its own, with its own time. */
    private val about = SlotWords.keys("על", "לגבי", "בנוגע", "בקשר")
    private const val CLAUSE = 'ש'

    private val every = SlotWords.keys("כל", "בכל", "מדי", "מידי")
    private val units = SlotWords.keys("יום", "שבוע", "חודש", "שנה", "שעה", "שעתיים", "יומיים", "שבועיים", "פעם")
    private val always = SlotWords.key("תמיד")
    private val HALF_DAY = Duration.ofHours(12)

    /**
     * [reading], of a tool with [slots], as [request] says it at [now]; the same reading when no time is inside. With
     * [zmanim] the hour may be said by one: "מחר להתפלל עשרים דקות לפני השקיעה".
     */
    fun move(
        reading: Interpretation,
        slots: Map<String, SlotSpec>,
        request: String,
        now: LocalDateTime,
        zmanim: Zmanim? = null,
    ): Interpretation {
        val (slot, spec) = slots.entries.singleOrNull { it.value.type == SlotType.DATETIME && it.value.required }
            ?: return onDays(reading, slots, now, zmanim)
        return ofMeal(moved(reading, slot, spec, request, now, zmanim), slot, spec, request, now)
    }

    /**
     * [reading] of "ארוחת ערב מחר בשבע", whose [slot] is seven in the morning, in the evening: the meal says which. Not
     * of a reminder about one ("ביום שישי בעשר על ארוחת ערב").
     */
    private fun ofMeal(
        reading: Interpretation,
        slot: String,
        spec: SlotSpec,
        request: String,
        now: LocalDateTime,
    ): Interpretation {
        val at = reading.params[slot] as? SlotValue.DateTime ?: return reading
        val title = reading.params.values.filterIsInstance<SlotValue.Text>().singleOrNull()?.value ?: return reading
        if (isMatter(title, request)) return reading
        val whole = "${at.raw} ${SaidWhen.partOfMeal(title) ?: return reading}"
        val placed = HebrewDateTimes.parseSaid(whole, now, spec.prefer) ?: return reading
        // A day without an hour stays one, and so does an hour that is of its part of the day as it is.
        if (Duration.between(at.dateTime, placed.at).abs() != HALF_DAY) return reading
        return reading.copy(params = reading.params + (slot to placed.value(whole, spec.asSaid)))
    }

    /**
     * [reading] of what comes on days of the week, whose text is only the hour: of "כל יום חצי שעה לפני חצות" what to do is
     * asked, and nothing is called "חצי שעה לפני חצות". An hour by the sun is no hour of the clock for all the days, so it
     * is told as left out ([Interpretation.unparsed]).
     */
    private fun onDays(
        reading: Interpretation,
        slots: Map<String, SlotSpec>,
        now: LocalDateTime,
        zmanim: Zmanim?,
    ): Interpretation {
        if (reading.params.values.none { it is SlotValue.Weekdays }) return reading
        val (slot, spec) = slots.entries.singleOrNull { it.value.type == SlotType.TIME && it.value.required }
            ?: return reading
        val (field, said) = reading.params.entries.singleOrNull { it.value is SlotValue.Text } ?: return reading
        if (reading.params[slot] != null) return reading
        val asked = reading.copy(params = reading.params - field, missing = listOf(field) + reading.missing)
        HebrewTimes.parse(said.raw, now, spec.prefer)?.let {
            return asked.copy(
                params = asked.params + (slot to SlotValue.Time(it, said.raw)),
                missing = asked.missing - slot,
            )
        }
        val byZman = zmanim != null && ZmanTimes.parse(said.raw, now, zmanim) != null
        return if (byZman) asked.copy(unparsed = reading.unparsed + said.raw) else reading
    }

    private fun moved(
        reading: Interpretation,
        slot: String,
        spec: SlotSpec,
        request: String,
        now: LocalDateTime,
        zmanim: Zmanim?,
    ): Interpretation {
        val (field, value) = reading.params.entries.singleOrNull { it.value is SlotValue.Text } ?: return reading
        val text = value.raw
        if (isMatter(text, request) || repeats(text)) return reading
        val given = reading.params[slot]?.raw
        // "תזכירו לי [ביום שישי] שעה לפני השקיעה", "תזכירו לי מחר בשמונה": all of it says when, and what to do is asked.
        if (HebrewDateTimes.parseSaid(text, now, spec.prefer, zmanim) != null) {
            val whole = if (given == null) listOf(text) else listOf("$given $text", "$text $given")
            for (all in whole) {
                val at = HebrewDateTimes.parseSaid(all, now, spec.prefer, zmanim) ?: continue
                return reading.copy(
                    params = reading.params - field + (slot to at.value(all, spec.asSaid)),
                    missing = listOf(field) + reading.missing - slot,
                )
            }
        }
        val said = SaidWhen.of(text, now, spec.prefer, command = false, zmanim = zmanim)
        if (said.repeat != null || said.words.isEmpty() || said.title == text.trim()) return reading
        val words = ZmanTimes.named(said.words.joinToString(" ") { text.substring(it) }, around = text)
        val whole = when {
            // "עד מחר בשמונה בסופר": the hour of a day that stays in the text is not the next such hour.
            // Nor is the hour of "ערב פסח בעשר" the next ten o'clock: which day that is, is asked.
            given == null -> words.takeIf {
                said.date != null || !(saysDay(said.title, now) || HolyDayEve.isIn(SlotWords.words(said.title)))
            }

            // "להתקשר מחר לדני" and "בשמונה", or "מחר" and "להתקשר לדני בשמונה".
            said.date != null && said.time == null && !saysDay(given, now) -> "$words $given"

            said.date == null && isDay(given, now) -> "$given $words"

            else -> null
        } ?: return reading
        val prayer = ZmanTimes.midnight(SlotWords.words(text)) != null
        val at = HebrewDateTimes.parseSaid(whole, now, spec.prefer, zmanim, prayer) ?: return reading
        return reading.copy(
            params = reading.params + (field to SlotValue.Text(said.title)) + (slot to at.value(whole, spec.asSaid)),
            missing = reading.missing - slot,
        )
    }

    /** Whether [text] is what [request] is about, and not what to do: after "על", or a sentence after "ש". */
    private fun isMatter(text: String, request: String): Boolean {
        val before = request.substringBefore(text, "")
        return before.endsWith(CLAUSE) || SlotWords.words(before).lastOrNull()?.let { SlotWords.key(it) } in about
    }

    /** Whether [text] says how often: "כל ערב", "בכל יום ראשון", "בימי חול", "תמיד". The hour beside it is not one time. */
    private fun repeats(text: String): Boolean {
        val words = SlotWords.words(text)
        val keys = words.map(SlotWords::key)
        return always in keys || (0 until words.size - 1).any { i ->
            val often = keys[i] in every && (keys[i + 1] in units || HebrewTimes.periodAt(words, i + 1) != null)
            often || HebrewWeekdays.parseWords(words.subList(i, i + 2)) != null
        }
    }

    /** Whether [text] is a day without an hour. */
    private fun isDay(text: String, now: LocalDateTime): Boolean = HebrewDateTimes.parseSaid(text, now)?.dayOnly == true

    private fun saysDay(text: String, now: LocalDateTime): Boolean =
        SlotWords.words(text).any { HebrewDates.parse(it, now.toLocalDate()) != null }
}

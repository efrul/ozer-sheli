package io.github.efrul.ozersheli.nlu.slots

import io.github.efrul.ozersheli.nlu.Fixtures
import io.github.efrul.ozersheli.nlu.IntentSpec
import io.github.efrul.ozersheli.nlu.RecognitionContext
import io.github.efrul.ozersheli.nlu.RuleRecognizer
import io.github.efrul.ozersheli.nlu.SlotSpec
import io.github.efrul.ozersheli.nlu.SlotType
import io.github.efrul.ozersheli.nlu.SlotValue
import io.github.efrul.ozersheli.nlu.TimePreference
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.time.LocalDateTime

/** A time in the middle of the text of a request (docs/nlu/stage1-rules.md §4). */
class WhenInTextTest {
    private val now = LocalDateTime.of(2026, 12, 16, 14, 0) // Wednesday
    private val recognizer = RuleRecognizer(
        listOf(
            IntentSpec(
                "calendar.add",
                sentences = listOf(
                    "(תקבע|תקבעי|תקבעו) [לי|לנו] {title} {when}",
                    "(תקבע|תקבעי|תקבעו) [לי|לנו] {when} {title}",
                    "(תקבע|תקבעי|תקבעו) [לי|לנו] {title}",
                ),
                slots = mapOf(
                    "title" to SlotSpec(SlotType.TEXT, required = true),
                    "when" to
                        SlotSpec(SlotType.DATETIME, required = true, prefer = TimePreference.DAYTIME, asSaid = true),
                ),
            ),
            IntentSpec(
                "reminders.create",
                sentences = listOf(
                    "~remind [לי|לנו] {when} [ש]{text}",
                    "~remind [לי|לנו] {when} על {text}",
                    "~remind [לי|לנו] [ש]{text} {when}",
                    "~remind [לי|לנו] [ש]{text}",
                ),
                slots = mapOf(
                    "text" to SlotSpec(SlotType.TEXT, required = true),
                    "when" to SlotSpec(SlotType.DATETIME, required = true),
                ),
            ),
        ),
        Fixtures.global,
    )

    /** "text | when | what is missing" of [request]. */
    private fun read(request: String): String {
        val reading = recognizer.recognize(request, RecognitionContext(now = now)).first()
        val at = reading.params["when"] as? SlotValue.DateTime
        val day = if (at?.dayOnly == true) at.dateTime.toLocalDate().toString() else at?.dateTime?.toString()
        val text = (reading.params["title"] ?: reading.params["text"]) as? SlotValue.Text
        return "${text?.value} | $day | ${reading.missing.joinToString()}"
    }

    @Test
    fun `a time inside the text is when, and leaves the text`() {
        assertEquals("פגישה עם דני | 2026-12-17T18:00 | ", read("תקבעו פגישה מחר בשש עם דני"))
        assertEquals("ארוחה אצל סבתא | 2026-12-18T19:00 | ", read("תקבעי לנו ארוחה ביום שישי בשבע בערב אצל סבתא"))
        assertEquals("ישיבה בבית הספר | 2026-12-17 | ", read("תקבע ישיבה מחר בבית הספר"))
        assertEquals("לקנות חלב | 2026-12-17T09:00 | ", read("תזכירי לי לקנות מחר חלב"))
        assertEquals("להתקשר לדני | 2026-12-16T15:00 | ", read("תזכיר לי להתקשר בעוד שעה לדני"))
        assertEquals("לכבות את כל האורות | 2026-12-17T18:00 | ", read("תזכיר לי לכבות מחר בשש בערב את כל האורות"))
    }

    @Test
    fun `a day inside the text goes with the hour after it, and an hour with the day before it`() {
        assertEquals("להתקשר לדני | 2026-12-17T08:00 | ", read("תזכיר לי להתקשר מחר לדני בשמונה"))
        assertEquals("להתקשר לדני | 2026-12-17T08:00 | ", read("תזכיר לי מחר להתקשר לדני בשמונה"))
        assertEquals("פגישה עם רונית | 2026-12-17T10:00 | ", read("תקבע פגישה מחר עם רונית בעשר"))
    }

    @Test
    fun `what a reminder is about keeps its time`() {
        assertEquals("מחר יש מבחן | 2026-12-16T20:00 | ", read("תזכיר לי בשמונה שמחר יש מבחן"))
        assertEquals("יש לי מחר מבחן | null | when", read("תזכיר לי שיש לי מחר מבחן"))
        assertEquals("הפגישה בשמונה | 2026-12-17T09:00 | ", read("תזכירי לי מחר על הפגישה בשמונה"))
    }

    @Test
    fun `what is no one time stays in the text`() {
        // The parts of a time that is whole without them, a range, and an hour whose day is of something else.
        assertEquals("לקחת את הילדים בארבע | 2026-12-17T08:00 | ", read("תזכיר לי מחר בבוקר לקחת את הילדים בארבע"))
        assertEquals("פגישה מחר מחמש עד שבע עם דני | null | when", read("תקבע פגישה מחר מחמש עד שבע עם דני"))
        assertEquals(
            "לסיים עד מחר בשמונה בבוקר את העבודה | null | when",
            read("תזכיר לי לסיים עד מחר בשמונה בבוקר את העבודה"),
        )
        assertEquals("לקנות 3 ספרים בחנות | null | when", read("תזכיר לי לקנות 3 ספרים בחנות"))
        assertEquals("לנעול את הדלת כל ערב בתשע במחסן | null | when", read("תזכיר לי לנעול את הדלת כל ערב בתשע במחסן"))
    }
}

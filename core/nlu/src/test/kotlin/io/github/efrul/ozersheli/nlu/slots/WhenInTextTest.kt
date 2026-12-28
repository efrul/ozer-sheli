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
import java.time.LocalTime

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
            IntentSpec(
                "reminders.repeat",
                sentences = listOf(
                    "~remind [לי|לנו] {days} {at} [ש]{text}",
                    "~remind [לי|לנו] {days} [ש]{text} {at}",
                    "~remind [לי|לנו] {days} [ש]{text}",
                ),
                slots = mapOf(
                    "text" to SlotSpec(SlotType.TEXT, required = true),
                    "days" to SlotSpec(SlotType.WEEKDAYS, required = true),
                    "at" to SlotSpec(SlotType.TIME, required = true, prefer = TimePreference.DAYTIME),
                ),
            ),
        ),
        Fixtures.global,
    )

    private fun reading(request: String) = recognizer.recognize(request, RecognitionContext(now = now)).first()

    /** "text | when | what is missing" of [request]. */
    private fun read(request: String): String {
        val reading = reading(request)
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
    fun `when all that is said is when, what to do is asked`() {
        assertEquals("null | 2026-12-17T08:00 | text", read("תזכיר לי מחר בשמונה"))
        assertEquals("null | 2026-12-17T08:00 | text", read("תזכיר לי בשמונה מחר"))
        assertEquals("null | 2026-12-17T08:00 | title", read("תקבע לי מחר בשמונה"))
        // On days of the week, with how long before an hour it is.
        val daily = reading("תזכיר לי כל יום חצי שעה לפני חצות")
        assertEquals("reminders.repeat", daily.toolId)
        assertEquals(listOf("text"), daily.missing)
        assertEquals(LocalTime.of(23, 30), (daily.params["at"] as SlotValue.Time).time)
        val whole = reading("תזכיר לי כל יום רבע שעה לפני שמונה לצאת")
        assertEquals("לצאת", (whole.params["text"] as SlotValue.Text).value)
        assertEquals(LocalTime.of(7, 45), (whole.params["at"] as SlotValue.Time).time)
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

    @Test
    fun `a meal keeps its name, and says which hour it is at`() {
        assertEquals("ארוחת ערב | 2026-12-16T19:00 | ", read("תקבע ארוחת ערב"))
        assertEquals("ארוחת ערב | 2026-12-17T19:00 | ", read("תקבע מחר ארוחת ערב"))
        assertEquals("להכין ארוחת ערב | 2026-12-16T19:00 | ", read("תזכיר לי להכין ארוחת ערב"))
        assertEquals("ארוחת צהריים | 2026-12-17T12:00 | ", read("תקבע מחר ארוחת צהריים"))
        assertEquals("להכין ארוחת בוקר | 2026-12-17T08:00 | ", read("תזכיר לי להכין ארוחת בוקר מחר"))
        assertEquals("ארוחת ערב | 2026-12-17T19:00 | ", read("תקבע ארוחת ערב מחר בשבע"))
        assertEquals("ארוחת ערב עם דני | 2026-12-17T20:30 | ", read("תקבע מחר בשמונה וחצי ארוחת ערב עם דני"))
        assertEquals("ארוחת בוקר | 2026-12-17T07:00 | ", read("תקבע ארוחת בוקר מחר בשבע"))
        assertEquals("ארוחת ערב | 2026-12-17T18:15 | ", read("תקבע ארוחת ערב מחר ב-18:15"))
        // Seven in the morning is a good hour to be reminded of the dinner that has to be made, or of the dinner.
        assertEquals("להכין ארוחת ערב | 2026-12-17T07:00 | ", read("תזכיר לי מחר בשבע להכין ארוחת ערב"))
        assertEquals("ארוחת ערב | 2026-12-17T07:00 | ", read("תזכיר לי מחר בשבע על ארוחת ערב"))
    }

    /** The day alone would be at nine, and nobody asked for nine ([HourByEvent]). */
    @Test
    fun `an hour by an event, right after the day, is told as not understood`() {
        val requests = mapOf(
            "תזכיר לי מחר עשרים דקות לפני השקיעה להתפלל" to listOf("להתפלל", "עשרים דקות לפני השקיעה"),
            "תזכירי לי להתפלל מחר עשרים דקות לפני השקיעה" to listOf("להתפלל", "עשרים דקות לפני השקיעה"),
            "תזכיר לי מחר בשקיעה להתפלל" to listOf("להתפלל", "בשקיעה"),
            "תזכיר לי מחר לפני השקיעה להתפלל מנחה" to listOf("להתפלל מנחה", "לפני השקיעה"),
            "תזכיר לי ביום שישי שעה לפני הדלקת נרות לשים את הפלטה" to listOf("לשים את הפלטה", "שעה לפני הדלקת נרות"),
            "תזכיר לי מחר, עם צאת הכוכבים, להדליק נרות" to listOf("להדליק נרות", "עם צאת הכוכבים"),
            "תזכיר לי מחר חצי שעה לפני הפגישה עם דני להדפיס את המסמך" to
                listOf("להדפיס את המסמך", "חצי שעה לפני הפגישה עם דני"),
            "תקבע מחר שעה אחרי השקיעה פגישה עם דני" to listOf("פגישה עם דני", "שעה אחרי השקיעה"),
        )
        for ((request, expected) in requests) {
            val reading = reading(request)
            val text = (reading.params["text"] ?: reading.params["title"]) as SlotValue.Text
            assertEquals(expected, listOf(text.value) + reading.unparsed, request)
        }
        // With nothing else to be reminded of, that is asked too.
        val alone = reading("תזכיר לי מחר עשרים דקות לפני השקיעה")
        assertEquals(listOf("text"), alone.missing)
        assertEquals(listOf("עשרים דקות לפני השקיעה"), alone.unparsed)
    }

    @Test
    fun `an event that says no hour stays in the text`() {
        val requests = listOf(
            // What to do, and not when to remind; and a reminder about the event.
            "תזכיר לי מחר לקחת כדור חצי שעה לפני האוכל" to "לקחת כדור חצי שעה לפני האוכל | 2026-12-17T09:00 | ",
            "תזכיר לי מחר אחרי העבודה לקנות חלב" to "אחרי העבודה לקנות חלב | 2026-12-17T09:00 | ",
            "תזכיר לי ביום שישי הדלקת נרות" to "הדלקת נרות | 2026-12-18T09:00 | ",
            "תזכיר לי מחר על השקיעה בים" to "השקיעה בים | 2026-12-17T09:00 | ",
            // An hour was said.
            "תזכיר לי מחר בארבע לפני השקיעה להתפלל" to "לפני השקיעה להתפלל | 2026-12-17T16:00 | ",
        )
        for ((request, expected) in requests) {
            assertEquals(expected, read(request), request)
            assertEquals(emptyList<String>(), reading(request).unparsed, request)
        }
    }

    /** Only one of the times can be set, and the other was dropped without a word ([AnotherTime]). */
    @Test
    fun `a time beside the one that was taken is told as not understood`() {
        val requests = mapOf(
            "תזכיר לי מחר בשמונה ובעשר לקחת כדור" to listOf("לקחת כדור", "בעשר"),
            "תזכיר לי מחר בשמונה וביום ראשון בתשע לקחת כדור" to listOf("לקחת כדור", "ביום ראשון בתשע"),
            "תזכיר לי לקחת כדור מחר בשמונה בבוקר ובשמונה בערב" to listOf("לקחת כדור", "מחר בשמונה בבוקר"),
            "תזכיר לי כל יום ב-8:00 ו-20:00 לקחת כדור" to listOf("לקחת כדור", "20:00"),
            "תזכיר לי כל יום בשמונה, בשתיים ובעשר לקחת כדור" to listOf("לקחת כדור", "בשתיים", "בעשר"),
        )
        for ((request, expected) in requests) {
            val reading = reading(request)
            assertEquals(expected, listOf((reading.params["text"] as SlotValue.Text).value) + reading.unparsed, request)
        }
        // The minutes of an hour, times that are what to do, and words that only start with "ו".
        for (request in listOf(
            "תזכיר לי כל יום בשמונה ועשרים לקחת כדור",
            "תזכיר לי מחר להתכונן למבחנים ביום ראשון וביום שני",
            "תזכיר לי מחר בשמונה להביא לחם ובשר",
        )) {
            assertEquals(emptyList<String>(), reading(request).unparsed, request)
        }
    }
}

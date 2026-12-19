package io.github.efrul.ozersheli.nlu

import io.github.efrul.ozersheli.nlu.RuleRecognizerTest.Companion.render
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.DayOfWeek

/**
 * Slots whose reading depends on the rest of the request: a time in a request that says "מחר", a capture after
 * "כל יום", an entity before the end of a sentence (`MatchContext` in match/Matcher.kt).
 */
class RequestContextTest {
    private fun spec(type: SlotType) = SlotSpec(type, true, null, TimePreference.FUTURE)

    @Test
    fun `an alarm said with tomorrow is in the morning even when the evening is soon`() {
        val evening = Fixtures.context.copy(now = Fixtures.NOW.withHour(20))
        val tomorrow = Fixtures.recognizer.recognize("תעיר אותי מחר בתשע", evening).first()
        assertEquals("alarm.set", tomorrow.toolId)
        assertEquals("09:00", render(tomorrow.params.getValue("time")))
        val tonight = Fixtures.recognizer.recognize("תעיר אותי בתשע", evening).first()
        assertEquals("21:00", render(tonight.params.getValue("time")))
        val soon = Fixtures.recognizer.recognize("תעיר אותי בעוד עשרים דקות", evening).first()
        assertEquals("alarm.set", soon.toolId)
        assertEquals("20:20", render(soon.params.getValue("time")))
    }

    @Test
    fun `an entity does not run on past the end of a sentence`() {
        val readings = Fixtures.recognizer.recognize("תתקשר לסבתא. מה?", Fixtures.context)
        assertEquals("phone.call", readings.first().toolId)
        for (reading in readings) {
            val contact = reading.params["contact"] ?: continue
            assertEquals("סבתא", render(contact), "${reading.toolId} ${reading.params}")
        }
    }

    @Test
    fun `a weekday after every day is the day that repeats`() {
        val repeat = IntentSpec(
            "reminders.repeat",
            sentences = listOf("~remind [<me>] {days} [ש]{text}"),
            slots = mapOf("days" to spec(SlotType.WEEKDAYS), "text" to spec(SlotType.TEXT)),
        )
        val recognizer = RuleRecognizer(Fixtures.intents + repeat, Fixtures.global)
        val top = recognizer.recognize("תזכיר לי כל יום חמישי לקנות חלב", Fixtures.context).first()
        assertEquals("reminders.repeat", top.toolId)
        assertEquals(setOf(DayOfWeek.THURSDAY), (top.params.getValue("days") as SlotValue.Weekdays).days)
        assertEquals("לקנות חלב", render(top.params.getValue("text")))
    }

    @Test
    fun `always after a weekday repeats, and every alone is a set only before a part of the day`() {
        val repeat = IntentSpec(
            "reminders.repeat",
            sentences = listOf("~remind [<me>] {days} [ש]{text}", "{days} {text}"),
            slots = mapOf("days" to spec(SlotType.WEEKDAYS), "text" to spec(SlotType.TEXT)),
        )
        val recognizer = RuleRecognizer(Fixtures.intents + repeat, Fixtures.global)
        val always = recognizer.recognize("תזכיר לי ביום שני תמיד להוציא כביסה", Fixtures.context)
        assertEquals("reminders.repeat", always.first().toolId)
        assertEquals(setOf(DayOfWeek.MONDAY), (always.first().params.getValue("days") as SlotValue.Weekdays).days)
        for (reading in always) {
            val text = reading.params["text"]?.let(::render) ?: continue
            assertFalse(text.startsWith("תמיד"), "${reading.toolId} ${reading.params}")
        }
        assertTrue(recognizer.recognize("כל הכבוד", Fixtures.context).none { it.toolId == "reminders.repeat" })
        val evening = recognizer.recognize("כל ערב לנעול את הדלת", Fixtures.context).first()
        assertEquals("reminders.repeat", evening.toolId)
    }

    @Test
    fun `a number does not start in the middle of the number before it`() {
        val number = spec(SlotType.INTEGER)
        val line = IntentSpec("bus.line", sentences = listOf("קו {line}"), slots = mapOf("line" to number))
        val stop = IntentSpec(
            "bus.stop_line",
            sentences = listOf("קו {line} {code}"),
            slots = mapOf("line" to number, "code" to number),
        )
        val recognizer = RuleRecognizer(Fixtures.intents + line + stop, Fixtures.global)
        for (text in listOf("קו שבעים ואחת", "קו 70 ואחת")) {
            val readings = recognizer.recognize(text, Fixtures.context)
            assertEquals("bus.line", readings.first().toolId, text)
            assertTrue(readings.none { it.toolId == "bus.stop_line" && "code" in it.params }, "$text: $readings")
        }
        val both = recognizer.recognize("קו 30 6120", Fixtures.context).first()
        assertEquals("bus.stop_line", both.toolId)
        assertEquals("30", render(both.params.getValue("line")))
        assertEquals("6120", render(both.params.getValue("code")))
    }
}

package io.github.efrul.ozersheli.engine

import io.github.efrul.ozersheli.engine.EngineFixtures.NOW
import io.github.efrul.ozersheli.engine.EngineFixtures.interpretation
import io.github.efrul.ozersheli.nlu.Interpretation
import io.github.efrul.ozersheli.nlu.SlotValue
import io.github.efrul.ozersheli.nlu.Zmanim
import io.github.efrul.ozersheli.skills.Sentences
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/** Corrections and continuations of the last action (docs/nlu/README.md, "הקשר ודיאלוג"). */
class DialogTest {
    private val zone = ZoneId.of("Asia/Jerusalem")
    private val clock = Clock.fixed(NOW.atZone(zone).toInstant(), zone)
    private var undone = 0
    private val reminders = FakeBuiltin("reminders.create") { BuiltinResult(undo = { undone++ }) }
    private val notes = FakeBuiltin("notes.create")
    private val launcher = RecordingLauncher()

    private val milk = SlotValue.Text("לקנות חלב")
    private val tomorrowAtEight = SlotValue.DateTime(LocalDateTime.of(2026, 12, 17, 8, 0), "מחר בשמונה")

    private val recognizer = TableRecognizer(
        mapOf(
            "תזכיר לי מחר בשמונה לקנות חלב" to listOf(
                interpretation("reminders.create", "text" to milk, "when" to tomorrowAtEight),
            ),
            "תזכיר לי לקנות לחם" to listOf(
                Interpretation(
                    "reminders.create",
                    mapOf("text" to SlotValue.Text("לקנות לחם")),
                    0.92,
                    missing = listOf("when"),
                ),
            ),
            "תכוון שעון מעורר לשש" to listOf(
                interpretation("alarm.set", "time" to SlotValue.Time(LocalTime.of(6, 0), "לשש")),
            ),
            "תרשום פתק לקנות חלב" to listOf(interpretation("notes.create", "text" to milk)),
        ),
    )

    private fun engine(zmanim: suspend () -> Zmanim? = { null }) = DefaultAssistantEngine(
        recognizer,
        EngineFixtures.registry(),
        listOf(reminders, notes, contactsFinder()),
        launcher,
        clock = clock,
        options = EngineOptions(zmanim = zmanim),
    )

    private fun request(text: String, now: LocalDateTime = NOW) = Request(text, now = now)

    @Test
    fun `a corrected time undoes the reminder and sets it again on the same day`() = runTest {
        val engine = engine()
        engine.handle(request("תזכיר לי מחר בשמונה לקנות חלב"))

        val fixed = assertInstanceOf(Response.Done::class.java, engine.handle(request("לא, בתשע")))
        assertTrue(fixed.say.startsWith("תיקנתי."), fixed.say)
        assertEquals(1, undone)
        assertEquals(2, reminders.calls.size)
        assertEquals("2026-12-17T09:00", reminders.calls.last()["when"].toString())
        assertEquals("לקנות חלב", reminders.calls.last()["text"])

        // A day alone keeps the time; the corrected action can be corrected again.
        engine.handle(request("בעצם מחרתיים"))
        assertEquals("2026-12-18T09:00", reminders.calls.last()["when"].toString())
        assertEquals(2, undone)
    }

    @Test
    fun `a time by a zman answers when, and corrects it`() = runTest {
        var asked = 0
        val engine = engine {
            asked++
            Zmanim { id, date, _ -> if (id == "sunset") date.atTime(16, 38) else null }
        }
        engine.handle(request("תזכיר לי לקנות לחם"))
        assertEquals(0, asked, "where the user is, is not looked for when no zman was named")
        engine.handle(request("עשרים דקות לפני השקיעה"))
        assertEquals("2026-12-16T16:18", reminders.calls.last()["when"].toString())
        assertEquals("לקנות לחם", reminders.calls.last()["text"])

        // The correction is of tomorrow's reminder, so the sunset is tomorrow's.
        engine.handle(request("תזכיר לי מחר בשמונה לקנות חלב"))
        engine.handle(request("לא, אחרי השקיעה"))
        assertEquals("2026-12-17T16:38", reminders.calls.last()["when"].toString())
    }

    @Test
    fun `the engine tells how the last request was understood, for history`() = runTest {
        val engine = engine()
        engine.handle(request("תזכיר לי מחר בשמונה לקנות חלב"))
        val understood = engine.lastUnderstood()!!
        assertEquals("reminders.create", understood.toolId)
        assertTrue("לקנות חלב" in understood.summary, understood.summary)
        assertTrue(understood.score > 0.9)

        // Not understood: nothing to tell, and the earlier one is not kept.
        engine.handle(request("משהו שאין לו כלי"))
        assertNull(engine.lastUnderstood())
    }

    @Test
    fun `an action that cannot be undone is not run twice`() = runTest {
        val engine = engine()
        engine.handle(request("תכוון שעון מעורר לשש"))
        val refused = assertInstanceOf(Response.Failed::class.java, engine.handle(request("לא, בשבע")))
        assertEquals("את הפעולה הזו אי אפשר לתקן. אפשר לבקש מחדש.", refused.say)
        assertEquals(1, launcher.launched.size)
    }

    @Test
    fun `a continuation repeats the action with the values it does not say`() = runTest {
        val engine = engine()
        engine.handle(request("תזכיר לי מחר בשמונה לקנות חלב"))

        // "ותזכיר לי גם…" is read without ו and גם, and the time comes from the last reminder.
        val same = assertInstanceOf(Response.Done::class.java, engine.handle(request("ותזכיר לי גם לקנות לחם")))
        assertEquals("לקנות לחם", reminders.calls.last()["text"])
        assertEquals("2026-12-17T08:00", reminders.calls.last()["when"].toString())
        assertTrue(same.say.contains("לקנות לחם"), same.say)

        // With no verb, the words are the new value of the tool's only free param.
        engine.handle(request("וגם ביצים"))
        assertEquals("ביצים", reminders.calls.last()["text"])
        assertEquals("2026-12-17T08:00", reminders.calls.last()["when"].toString())
        assertEquals(0, undone)
    }

    @Test
    fun `free words correct the free param, no ends the context, and so does a minute`() = runTest {
        val engine = engine()
        engine.handle(request("תזכיר לי מחר בשמונה לקנות חלב"))
        // Words that are no typed value correct the tool's only free param, here what to remind.
        engine.handle(request("לא, לקנות לחם"))
        assertEquals("לקנות לחם", reminders.calls.last()["text"])
        assertEquals("2026-12-17T08:00", reminders.calls.last()["when"].toString())
        assertEquals(1, undone)
        engine.handle(request("תזכיר לי מחר בשמונה לקנות חלב"))
        // "לא" alone answers nothing: it declines ("בסדר."), and it ends the context.
        assertEquals(Response.Done("בסדר."), engine.handle(request("לא")))
        assertInstanceOf(Response.NotUnderstood::class.java, engine.handle(request("לא, בתשע")))

        engine.handle(request("תזכיר לי מחר בשמונה לקנות חלב"))
        val late = engine.handle(request("לא, בתשע", now = NOW.plusMinutes(2)))
        assertInstanceOf(Response.NotUnderstood::class.java, late)
        assertEquals(4, reminders.calls.size)
        assertEquals(1, undone)
    }

    @Test
    fun `dialog words`() {
        assertEquals("בתשע", DialogWords.correction("לא, בתשע"))
        assertEquals("מחר", DialogWords.correction("בעצם מחר"))
        assertEquals("לשבע", DialogWords.correction("לא התכוונתי לשבע"))
        assertNull(DialogWords.correction("לא"))
        assertNull(DialogWords.correction("תזכיר לי מחר"))

        assertEquals("תוסיף לחם", DialogWords.continuation("ותוסיף גם לחם"))
        assertEquals("ביצים", DialogWords.continuation("וגם ביצים"))
        assertNull(DialogWords.continuation("ווליום על חמישים"))
        assertNull(DialogWords.continuation("תוסיף לחם"))

        assertTrue(DialogWords.mentionsDate("מחר בערב"))
        assertEquals(false, DialogWords.mentionsDate("בתשע"))
        assertEquals('מ', DialogWords.leadingPrefix("מ-300"))
        val templates = Sentences(listOf("~go ל{to}", "~go ל{to!}", "~go (ל|אל ){to!}", "~go {to!}"))
        val tool = EngineFixtures.pack.tools.first().copy(sentences = templates)
        assertEquals(3, DialogWords.gluedCount(tool, "to", 'ל'), "also before a slot that must be said")
        assertEquals(LocalTime.of(9, 0), DialogWords.nearest(LocalTime.of(21, 0), LocalTime.of(8, 0), "בתשע"))
        assertEquals(LocalTime.of(21, 0), DialogWords.nearest(LocalTime.of(21, 0), LocalTime.of(8, 0), "בתשע בערב"))
        assertEquals(LocalTime.of(21, 0), DialogWords.nearest(LocalTime.of(9, 0), LocalTime.of(20, 0), "בתשע"))
    }
}

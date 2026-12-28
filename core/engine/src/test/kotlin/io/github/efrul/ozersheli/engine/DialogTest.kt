package io.github.efrul.ozersheli.engine

import io.github.efrul.ozersheli.engine.EngineFixtures.NOW
import io.github.efrul.ozersheli.engine.EngineFixtures.interpretation
import io.github.efrul.ozersheli.nlu.Interpretation
import io.github.efrul.ozersheli.nlu.Lexicon
import io.github.efrul.ozersheli.nlu.SlotType
import io.github.efrul.ozersheli.nlu.SlotValue
import io.github.efrul.ozersheli.nlu.Specificity
import io.github.efrul.ozersheli.nlu.VerbForms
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

        // What was not meant is no part of the new value, and the text stays.
        engine.handle(request("התכוונתי למחר ולא למחרתיים"))
        assertEquals("2026-12-17T09:00", reminders.calls.last()["when"].toString())
        engine.handle(request("לא מחר אלא מחרתיים"))
        assertEquals("2026-12-18T09:00", reminders.calls.last()["when"].toString())
        assertEquals("לקנות חלב", reminders.calls.last()["text"])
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

    /** From the trial of 2026-12-25: "להתקשר לרופא" after "על מה להזכיר?" would have called the doctor. */
    @Test
    fun `something to do answers what to remind of, and an order is a request`() = runTest {
        val doctor = SlotValue.Entity(SlotType.CONTACT, "רופא")
        val calls = TableRecognizer(
            mapOf(
                "תזכיר לי" to
                    listOf(Interpretation("reminders.create", emptyMap(), 1.0, missing = listOf("text", "when"))),
                "להתקשר לרופא" to listOf(interpretation("phone.call", "contact" to doctor)),
                "תתקשר לרופא" to listOf(interpretation("phone.call", "contact" to doctor)),
            ),
        )
        val dial = FakeBuiltin("phone.dial")
        val lexicon = Lexicon(verbs = mapOf("call" to VerbForms(fut = listOf("תתקשר"), inf = listOf("להתקשר"))))
        suspend fun answer(reply: String): Response {
            val registry = EngineFixtures.registry(lexicon)
            val engine =
                DefaultAssistantEngine(
                    calls,
                    registry,
                    listOf(reminders, contactsFinder(), dial),
                    launcher,
                    clock = clock,
                )
            assertInstanceOf(Response.NeedsInput::class.java, engine.handle(request("תזכיר לי")))
            return engine.handle(request(reply))
        }
        assertEquals("מתי להזכיר?", assertInstanceOf(Response.NeedsInput::class.java, answer("להתקשר לרופא")).question)
        assertInstanceOf(Response.Failed::class.java, answer("תתקשר לרופא"))
    }

    /** From the owner's use (2026-12-22): three names in a row, and each was a new request that was not understood. */
    @Test
    fun `a question whose answer did not work takes another one`() = runTest {
        val calls = TableRecognizer(
            mapOf(
                "תתקשר" to listOf(Interpretation("phone.call", emptyMap(), 0.95, missing = listOf("contact"))),
                "תרשום פתק לקנות חלב" to listOf(interpretation("notes.create", "text" to milk, score = 0.7)),
            ),
        )
        val dial = FakeBuiltin("phone.dial")
        val builtins = listOf(notes, contactsFinder(), dial)
        val engine = DefaultAssistantEngine(calls, EngineFixtures.registry(), builtins, launcher, clock = clock)
        assertInstanceOf(Response.NeedsInput::class.java, engine.handle(request("תתקשר")))
        assertInstanceOf(Response.Failed::class.java, engine.handle(request("לנועה")))
        assertInstanceOf(Response.Failed::class.java, engine.handle(request("נועה לוי")))
        assertInstanceOf(Response.Done::class.java, engine.handle(request("אמא")))
        assertEquals(1, dial.calls.size)
        // Answered, it is closed. And another request, even one that is not sure, takes the place of one that failed.
        engine.handle(request("תתקשר"))
        assertInstanceOf(Response.Failed::class.java, engine.handle(request("נועה")))
        val fresh = engine.handle(request("תרשום פתק לקנות חלב"))
        assertInstanceOf(Response.NeedsConfirmation::class.java, fresh)
    }

    /** Minutes after "מתי להזכיר?" its answer is no request of its own: it is the answer. */
    @Test
    fun `an answer after the question closed is still an answer, until something else is asked for`() = runTest {
        suspend fun answered(minutes: Long, between: String? = null): Int {
            val before = reminders.calls.size
            val engine = engine()
            assertInstanceOf(Response.NeedsInput::class.java, engine.handle(request("תזכיר לי לקנות לחם")))
            if (between != null) engine.handle(request(between, NOW.plusMinutes(2)))
            engine.handle(request("20:00", NOW.plusMinutes(minutes)))
            return reminders.calls.size - before
        }
        assertEquals(1, answered(4))
        assertEquals("לקנות לחם", reminders.calls.last()["text"])
        assertEquals(0, answered(20))
        assertEquals(0, answered(4, between = "תכוון שעון מעורר לשש"))
    }

    /** "תפתחו" asks what to open, and "את הפתקים" is the notes screen then, and no app of that name. */
    @Test
    fun `an answer to a verb alone may be another request together with it`() = runTest {
        val alone = Interpretation("phone.call", emptyMap(), 0.95, missing = listOf("contact"))
        val six = SlotValue.Time(LocalTime.of(6, 0), "לשש")
        val sure = Specificity(typedSlots = 1, literalWords = 1)
        val table = TableRecognizer(
            mapOf(
                "תתקשר" to listOf(alone),
                "תתקשר אליי בשש" to listOf(interpretation("alarm.set", "time" to six).copy(specificity = sure)),
                "תתקשר שיר בשש" to listOf(
                    interpretation("notes.create", "text" to milk).copy(specificity = sure.copy(freeWords = 2)),
                ),
            ),
        )
        val dial = FakeBuiltin("phone.dial")
        val builtins = listOf(notes, contactsFinder(), dial)
        val engine = DefaultAssistantEngine(table, EngineFixtures.registry(), builtins, launcher, clock = clock)
        engine.handle(request("תתקשר"))
        assertInstanceOf(Response.Done::class.java, engine.handle(request("אליי בשש")))
        assertEquals("alarm.set", engine.lastUnderstood()?.toolId)

        // Words that any text would take are no other request.
        engine.handle(request("תתקשר"))
        engine.handle(request("שיר בשש"))
        assertEquals("phone.call", engine.lastUnderstood()?.toolId)
        assertTrue(notes.calls.isEmpty())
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
        assertEquals("למחר", DialogWords.correction("התכוונתי למחר ולא להיום"))
        assertEquals("מחר", DialogWords.correction("לא היום אלא מחר"))
        assertEquals("לקנות לחם ולא לשכוח", DialogWords.correction("לא, לקנות לחם ולא לשכוח"))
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

package io.github.efrul.ozersheli.engine

import io.github.efrul.ozersheli.engine.EngineFixtures.NOW
import io.github.efrul.ozersheli.engine.EngineFixtures.interpretation
import io.github.efrul.ozersheli.nlu.CompoundInterpretation
import io.github.efrul.ozersheli.nlu.CompoundKind
import io.github.efrul.ozersheli.nlu.Interpretation
import io.github.efrul.ozersheli.nlu.SlotType
import io.github.efrul.ozersheli.nlu.SlotValue
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * What waits for a locked phone to be unlocked (the use review, U6), and how the conversation goes on once it is: the app
 * then sends the last request again, word for word (docs/platform/assistant.md §3.1).
 */
class PrivacyGateTest {
    private val zone = ZoneId.of("Asia/Jerusalem")
    private var undone = 0
    private val notes = FakeBuiltin("notes.create")
    private val reminders = FakeBuiltin("reminders.create") { BuiltinResult(undo = { undone++ }) }
    private val torch = FakeBuiltin("torch.set")
    private val sms = FakeBuiltin("sms.send")
    private val battery = FakeBuiltin("battery.status") { BuiltinResult(data = mapOf("percent" to 80)) }
    private val saved = mutableListOf<Plan>()

    private val on = SlotValue.Enum("on", "תדליק")
    private val milk = SlotValue.Text("לקנות חלב")
    private val tomorrowAtEight = SlotValue.DateTime(LocalDateTime.of(2026, 12, 17, 8, 0), "מחר בשמונה")

    private val recognizer = TableRecognizer(
        mapOf(
            "תדליק את הפנס" to listOf(interpretation("torch.set", "state" to on)),
            "פנס" to listOf(interpretation("torch.set", score = 0.7)),
            "תדליק" to listOf(
                interpretation("torch.set", "state" to on, score = 0.75),
                interpretation("notes.create", "text" to SlotValue.Text("תדליק"), score = 0.7),
            ),
            "תרשום פתק לקנות חלב" to listOf(interpretation("notes.create", "text" to milk)),
            "תזכיר לי לקנות חלב" to listOf(
                Interpretation("reminders.create", mapOf("text" to milk), 0.92, missing = listOf("when")),
            ),
            "תזכיר לי לקנות חלב מחר בשמונה" to listOf(
                interpretation("reminders.create", "text" to milk, "when" to tomorrowAtEight),
            ),
            "תשלח לאבא שלום" to listOf(
                interpretation("sms.send", "number" to SlotValue.Text("0521234567"), "text" to SlotValue.Text("שלום")),
            ),
            "תנווט לדיזנגוף" to listOf(
                interpretation("navigate.to", "destination" to SlotValue.Entity(SlotType.PLACE, "דיזנגוף")),
            ),
            "בוקר טוב" to listOf(interpretation("assistant.morning")),
            "מה אמרת" to listOf(interpretation("assistant.repeat")),
        ),
        mapOf(
            "תדליק את הפנס ואז תרשום פתק לקנות חלב" to CompoundInterpretation(
                kind = CompoundKind.IMMEDIATE,
                steps = listOf(
                    interpretation("torch.set", "state" to on),
                    interpretation("notes.create", "text" to milk),
                ),
                score = 0.9,
            ),
            "כשאגיע הביתה תרשום פתק לקנות חלב" to CompoundInterpretation(
                kind = CompoundKind.AUTOMATION,
                trigger = interpretation(
                    "trigger.location.arrive",
                    "place" to SlotValue.Entity(SlotType.PLACE, "הבית"),
                ),
                steps = listOf(interpretation("notes.create", "text" to milk)),
                score = 0.9,
            ),
        ),
    )

    /** A locked phone, on which [private] tools and builtins wait for it to be unlocked. */
    private class Phone(private vararg val private: String) : PrivacyGate {
        var locked = true

        override fun isPrivate(id: String): Boolean = id in private

        override suspend fun isClosed(): Boolean = locked
    }

    private fun engine(phone: Phone) = DefaultAssistantEngine(
        recognizer,
        EngineFixtures.registry(),
        listOf(notes, reminders, torch, sms, battery, contactsFinder(), FakeBuiltin("trigger.location.arrive")),
        RecordingLauncher(),
        clock = Clock.fixed(NOW.atZone(zone).toInstant(), zone),
        options = EngineOptions(privacy = phone, automations = { plan -> saved.add(plan) }),
    )

    private suspend fun AssistantEngine.ask(text: String, now: LocalDateTime = NOW) = handle(Request(text, now = now))

    private suspend fun AssistantEngine.askLocked(text: String, now: LocalDateTime = NOW) {
        val held = assertInstanceOf(Response.Failed::class.java, ask(text, now), text)
        assertEquals(PrivacyGate.LOCKED, held.reason, text)
    }

    @Test
    fun `on a locked phone a private request waits for it to be unlocked, and others run`() = runTest {
        val phone = Phone("reminders.create")
        val engine = engine(phone)
        assertInstanceOf(Response.Done::class.java, engine.ask("תדליק את הפנס"))

        val held = assertInstanceOf(Response.Failed::class.java, engine.ask("תזכיר לי לקנות חלב מחר בשמונה"))
        assertEquals(PrivacyGate.LOCKED, held.reason)
        assertEquals("הטלפון נעול. לבקשה הזו צריך קודם לפתוח את הנעילה.", held.say)
        assertTrue(reminders.calls.isEmpty())

        phone.locked = false
        assertInstanceOf(Response.Done::class.java, engine.ask("תזכיר לי לקנות חלב מחר בשמונה"))
        assertEquals(1, reminders.calls.size)
    }

    @Test
    fun `a private request is held back inside other tools too`() = runTest {
        val engine = engine(Phone("battery.status", "navigate.geo"))
        // Its steps read the battery, and its fallbacks open a map.
        for (text in listOf("בוקר טוב", "תנווט לדיזנגוף")) engine.askLocked(text)
        assertTrue(battery.calls.isEmpty())
        // One private step holds the whole request back.
        engine(Phone("notes.create")).askLocked("תדליק את הפנס ואז תרשום פתק לקנות חלב")
        assertTrue(torch.calls.isEmpty())
    }

    @Test
    fun `a private answer is not said again on a locked phone`() = runTest {
        val phone = Phone("notes.create").apply { locked = false }
        val engine = engine(phone)
        val done = assertInstanceOf(Response.Done::class.java, engine.ask("תרשום פתק לקנות חלב"))
        assertEquals(done.say, assertInstanceOf(Response.Done::class.java, engine.ask("מה אמרת")).say)

        phone.locked = true
        engine.askLocked("מה אמרת")
        // Unlocked, it is still that answer, and not "the phone is locked".
        phone.locked = false
        assertEquals(done.say, assertInstanceOf(Response.Done::class.java, engine.ask("מה אמרת")).say)

        // An answer that anyone may hear is said again on a locked phone too.
        assertInstanceOf(Response.Done::class.java, engine.ask("תדליק את הפנס"))
        phone.locked = true
        assertInstanceOf(Response.Done::class.java, engine.ask("מה אמרת"))
    }

    @Test
    fun `neither is a private question, which waits for its answer until the phone is unlocked`() = runTest {
        val phone = Phone("sms.send")
        val engine = engine(phone)
        // Not asked "לבצע?" over the lock screen: it says to whom the message goes, and what it says.
        engine.askLocked("תשלח לאבא שלום")
        phone.locked = false
        val asked = assertInstanceOf(Response.NeedsConfirmation::class.java, engine.ask("תשלח לאבא שלום"))

        phone.locked = true
        engine.askLocked("מה אמרת")
        engine.askLocked("כן")
        assertTrue(sms.calls.isEmpty())

        phone.locked = false
        assertEquals(asked, engine.ask("מה אמרת"))
        assertInstanceOf(Response.Done::class.java, engine.ask("כן"))
        assertEquals(1, sms.calls.size)

        // A question that nobody answered in time is as private as it was.
        engine.ask("תשלח לאבא שלום")
        phone.locked = true
        engine.askLocked("מה אמרת", NOW.plusMinutes(10))
    }

    @Test
    fun `a private request asks for what it lacks only once the phone is unlocked`() = runTest {
        val phone = Phone("reminders.create")
        val engine = engine(phone)
        engine.askLocked("תזכיר לי לקנות חלב")
        phone.locked = false
        assertInstanceOf(Response.NeedsInput::class.java, engine.ask("תזכיר לי לקנות חלב"))

        // Locked between the question and its answer, which is still the answer to it afterwards.
        phone.locked = true
        engine.askLocked("מחר בשמונה")
        assertTrue(reminders.calls.isEmpty())
        phone.locked = false
        assertInstanceOf(Response.Done::class.java, engine.ask("מחר בשמונה"))
        assertEquals(mapOf("text" to "לקנות חלב", "when" to "2026-12-17T08:00"), reminders.calls.single())
    }

    @Test
    fun `unsure what was meant, it asks over the lock screen only when some of it may be done there`() = runTest {
        val phone = Phone("torch.set")
        val engine = engine(phone)
        // "התכוונתם לזה: פנס?" would lead only to unlocking the phone.
        engine.askLocked("פנס")
        // Of the torch and a note, the note may be written down there.
        assertInstanceOf(Response.DidYouMean::class.java, engine.ask("תדליק"))
        engine.askLocked("הראשון")
        assertTrue(torch.calls.isEmpty())
        // Held back, the choice is still open: also for the other option.
        phone.locked = false
        assertInstanceOf(Response.Done::class.java, engine.ask("הראשון"))
        assertEquals(1, torch.calls.size)
        assertInstanceOf(Response.NeedsConfirmation::class.java, engine.ask("פנס"))
    }

    @Test
    fun `an automation that does something private is saved only on an unlocked phone`() = runTest {
        // Saved, it runs on a locked phone as well: whoever holds the phone could have it send, or read aloud, later.
        val phone = Phone("notes.create")
        val engine = engine(phone)
        engine.askLocked("כשאגיע הביתה תרשום פתק לקנות חלב")
        phone.locked = false
        assertInstanceOf(Response.NeedsConfirmation::class.java, engine.ask("כשאגיע הביתה תרשום פתק לקנות חלב"))
        phone.locked = true
        engine.askLocked("כן")
        assertTrue(saved.isEmpty())
        phone.locked = false
        assertEquals(Response.Done("שמרתי את האוטומציה."), engine.ask("כן"))
        assertEquals(1, saved.size)
    }

    @Test
    fun `a correction on a locked phone does not undo what it corrects`() = runTest {
        val phone = Phone("reminders.create").apply { locked = false }
        val engine = engine(phone)
        engine.ask("תזכיר לי לקנות חלב מחר בשמונה")
        phone.locked = true
        engine.askLocked("לא, בתשע")
        assertEquals(0, undone, "the reminder was gone, and no other in its place")
        phone.locked = false
        val fixed = assertInstanceOf(Response.Done::class.java, engine.ask("לא, בתשע"))
        assertTrue(fixed.say.startsWith("תיקנתי."), fixed.say)
        assertEquals(1, undone)
        assertEquals(listOf("2026-12-17T08:00", "2026-12-17T09:00"), reminders.calls.map { it["when"].toString() })
    }
}

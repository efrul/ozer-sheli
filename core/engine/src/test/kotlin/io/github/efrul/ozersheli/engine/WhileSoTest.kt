package io.github.efrul.ozersheli.engine

import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** An automation that lasts: "כשאני בעבודה", "בזמן פגישות", "ותחזיר כשאני יוצא", "עד שש בבוקר". */
class WhileSoTest {
    private val packs = PacksFixture(
        "core.automation",
        "core.automation.device",
        "core.assistant",
        "core.device",
        "core.messages",
        "core.reminders",
        restorable = listOf("ringer.set", "volume.adjust", "volume.set", "torch.set", "brightness.set"),
        builtins = listOf(Place, Event, Hour),
    )

    /** Arriving is over when one leaves, and leaving is never over. */
    private object Place : Builtin {
        override val id = "trigger.place"

        override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
            val arrives = args["state"] == "arrive"
            val end = mapOf("state" to "leave", "text" to "כשיוצאים מהעבודה").takeIf { arrives }
            val text = if (arrives) "כשמגיעים לעבודה" else "כשיוצאים מהעבודה"
            return BuiltinResult(data = mapOf("watch" to "place", "text" to text, "end" to end))
        }
    }

    private object Hour : Builtin {
        override val id = "trigger.time.at"

        override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext) = BuiltinResult(
            data = mapOf("at" to "2026-12-16T23:30:00+02:00", "text" to "ב-${args["time"]}", "nextText" to "היום"),
        )
    }

    private object Event : Builtin {
        override val id = "trigger.calendar.event"

        override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext) = BuiltinResult(
            data = mapOf(
                "watch" to "calendar.event",
                "text" to "כשמתחיל אירוע ביומן",
                "end" to "18:00",
                "ends" to mapOf("text" to "כשהאירוע נגמר"),
            ),
        )
    }

    private suspend fun draft(text: String): AutomationDraftParts =
        requireNotNull(packs.engine.draft(text)) { "not an automation: $text" }

    @Test
    fun `all of Shabbat is for what goes back after it, and a reminder then wants an hour`() = runTest {
        for (text in listOf("כל שבת תשתיק את הטלפון", "בשבתות תשתיק את הטלפון", "תשתיק את הטלפון בשבת")) {
            // Its trigger says until when, and the app puts back then what was changed.
            assertDraft(text, "trigger.shabbat.during", putBack = false, "ringer.set")
        }
        assertNull(packs.engine.draft("כל שבת תזכיר לי לקרוא תהילים"))
    }

    @Test
    fun `a while after something is a wait before the rest, and a zman counts it by itself`() = runTest {
        for (text in listOf(
            "חמש דקות אחרי שאני יוצא מהבית תשתיק את הטלפון",
            "תשתיק את הטלפון חמש דקות אחרי שאני יוצא מהבית",
        )) {
            assertDraft(text, "trigger.place.leave", putBack = false, "steps.wait", "ringer.set")
        }
        assertDraft("שעה אחרי שיוצאת שבת תשתיק את הטלפון", "trigger.zmanim", putBack = false, "ringer.set")
        assertEquals(
            setOf("event", "after"),
            draft("שעה אחרי שיוצאת שבת תשתיק את הטלפון").trigger!!.args.keys,
        )
    }

    @Test
    fun `every hour between hours, wherever they are said, is no one reminder`() = runTest {
        for (text in listOf(
            "כל שעה תזכיר לי לשתות מים מתשע עד חמש",
            "תזכיר לי לשתות מים כל שעה מתשע עד חמש",
            "תזכיר לי כל שעה לשתות מים מתשע עד חמש",
        )) {
            assertDraft(text, "trigger.every", putBack = false, "reminders.create")
            val draft = draft(text)
            assertEquals(""""09:00"""", draft.trigger!!.args["from"].toString(), text)
            assertEquals(""""לשתות מים"""", draft.steps.single().step.args["text"].toString(), text)
        }
    }

    @Test
    fun `dark is at nightfall, every day`() = runTest {
        for (text in listOf("תדליק את הפנס כשחשוך", "כשחשוך בחוץ תדליק את הפנס")) {
            assertDraft(text, "trigger.zmanim", putBack = false, "torch.set")
            assertEquals(""""tzeit"""", draft(text).trigger!!.args.getValue("event").toString())
            assertEquals("Always", draft(text).repeat.toString())
        }
    }

    @Test
    fun `a trigger that lacks an hour asks it, and the answer goes on with the automation`() = runTest {
        for (text in listOf("כשאני הולך לישון תשתיק את הטלפון", "תשתיק את הטלפון כשאני הולך לישון")) {
            assertEquals("at", (ask(text) as? Response.NeedsInput)?.param, text)
            val asked = ask("באחת עשרה וחצי בלילה")
            assertTrue(asked is Response.NeedsConfirmation && "ב-23:30" in asked.summary, "$text: $asked")
        }
        assertEquals("by", (ask("לפני שבת תשתיק את הטלפון") as? Response.NeedsInput)?.param)
    }

    private suspend fun ask(text: String): Response = packs.engine.handle(Request(text))

    @Test
    fun `days of a trigger are not a part of its place and of the reminder`() = runTest {
        for (text in listOf(
            "כשאני יוצא מהבית בימי שני תזכיר לי לקנות לחם",
            "כל פעם שאני יוצא מהבית בימי שני תזכיר לי לקנות לחם",
        )) {
            assertDraft(text, "trigger.place.leave", putBack = false, "reminders.create")
            val draft = draft(text)
            assertEquals(listOf("condition.weekday"), draft.conditions.map { it.call }, text)
            assertEquals(""""לקנות לחם"""", draft.steps.single().step.args.getValue("text").toString(), text)
        }
    }

    private suspend fun assertDraft(text: String, trigger: String, putBack: Boolean, vararg steps: String) {
        val draft = draft(text)
        assertEquals(trigger, draft.trigger?.call, text)
        assertEquals(putBack, draft.putBack, text)
        assertEquals(steps.toList(), draft.steps.map { it.step.call }, text)
    }

    @Test
    fun `a reminder at a place is of the next time, and what is said to be every time is of each`() = runTest {
        suspend fun asked(text: String) =
            assertInstanceOf(Response.NeedsConfirmation::class.java, ask(text), text).summary
        for (text in listOf(
            "תזכירו לי כשאגיע לעבודה להתקשר לאמא",
            "כשאני מגיע לעבודה תזכיר לי להתקשר לאמא",
        )) {
            assertEquals("לשמור אוטומציה? בפעם הבאה שמגיעים לעבודה: תזכורת חדשה: להתקשר לאמא", asked(text))
            assertEquals(RepeatOption.Times(1), draft(text).repeat, "the editor keeps it: $text")
        }
        assertTrue("בפעם הבאה שיוצאים מהעבודה" in asked("תזכירי לי כשאצא מהעבודה להתקשר לאמא"))
        // Said to be each time, or something that is done there and not a reminder.
        for (text in listOf("תזכיר לי בכל פעם שאני מגיע לעבודה להתקשר לאמא", "כשאגיע לעבודה תשתיק את הטלפון")) {
            assertTrue("בכל פעם ש" in asked(text), "$text: ${asked(text)}")
        }
        // On several days, or of anything else that happens.
        for (text in listOf(
            "כשאני מגיע לעבודה בימי חול תזכיר לי להתקשר לאמא",
            "כשאני מחבר אוזניות תזכיר לי להתקשר לאמא",
        )) {
            assertEquals(RepeatOption.Once, draft(text).repeat, "left to be a rule: $text")
        }
    }

    @Test
    fun `what is so for a while starts with its trigger, and is put back after it`() = runTest {
        for (text in listOf("כשאני בעבודה תשתיק את הטלפון", "תשתיק את הטלפון כל עוד אני בעבודה")) {
            assertDraft(text, "trigger.place.arrive", putBack = true, "ringer.set")
            assertEquals(""""work"""", draft(text).trigger!!.args.getValue("place").toString())
        }
        for (text in listOf(
            "בזמן פגישות תשתיק את הטלפון",
            "תשתיק את הטלפון בזמן פגישות",
            "כשאני בפגישה תשתיק את הטלפון",
        )) {
            assertDraft(text, "trigger.event.start", putBack = true, "ringer.set")
        }
        assertDraft("כשאני עם אוזניות תגביר את הווליום", "trigger.headphones", putBack = true, "volume.adjust")
        val withCondition = draft("כשאני בעבודה תעביר לרטט אם זה יום חול")
        assertEquals("trigger.place.arrive", withCondition.trigger?.call)
        assertEquals(listOf("condition.weekday"), withCondition.conditions.map { it.call })
    }

    @Test
    fun `what is not so starts when it stops being so`() = runTest {
        val left = draft("כשאני לא בבית תשתיק את הטלפון")
        assertEquals("trigger.place.leave", left.trigger?.call)
        assertTrue(left.conditions.isEmpty())
        assertFalse(left.putBack, "leaving has no end")
        assertDraft("כשאין אינטרנט תשתיק את הטלפון", "trigger.internet", putBack = true, "ringer.set")
        assertEquals(""""disconnected"""", draft("כשאין וויפי תרטיט").trigger!!.args.getValue("state").toString())
        assertNull(packs.engine.draft("כשאני לא מגיע הביתה תרטיט"), "no opposite of something that happens")
    }

    @Test
    fun `for a while, an automation waits and puts back by itself`() = runTest {
        val hour = arrayOf("volume.adjust", "steps.wait", "steps.restore")
        assertDraft("כשאני מגיע לעבודה תגביר את הווליום לשעה", "trigger.place.arrive", putBack = false, *hour)
        val asked = ask("כשאני מגיע לעבודה תגביר את הווליום לשעה") as Response.NeedsConfirmation
        assertTrue(asked.summary.endsWith("תגביר, ואחרי שעה להחזיר למה שהיה"), asked.summary)
        // A quiet has a tool of its own for a while.
        assertDraft("כשאני מגיע לעבודה תשתיק את הטלפון לשעה", "trigger.place.arrive", putBack = false, "quiet.hold")
        val quiet = draft("כשאני מגיע לעבודה תשתיק את הטלפון עד ארבע").steps.single().step
        assertEquals("""{"said":"ארבע"}""", quiet.args.getValue("until").toString(), "each day anew")
    }

    @Test
    fun `a while that ends by itself needs no words to put it back`() = runTest {
        val quiet = "כשאני מגיע לעבודה תשתיק את הטלפון לשעה ותחזיר"
        assertDraft(quiet, "trigger.place.arrive", putBack = false, "quiet.hold")
        val vibrate = "כשאני מגיע לעבודה תעביר לרטט ובעוד שעה תחזיר"
        assertDraft(vibrate, "trigger.place.arrive", putBack = false, "quiet.hold")
        val steps = arrayOf("ringer.set", "steps.wait", "steps.restore")
        assertDraft("כשאני מגיע לעבודה תעביר לרטט ואחרי שעה תבטל", "trigger.place.arrive", putBack = false, *steps)
    }

    @Test
    fun `the minutes of two things are of both, and no level of the last one`() = runTest {
        for ((text, last) in listOf(
            "תדליק את הפנס ותגביר את הווליום לעשרים דקות" to "volume.adjust",
            "תדליק את הפנס ותנמיך את הבהירות לעשרים דקות" to "brightness.set",
        )) {
            val steps = arrayOf("torch.set", last, "steps.wait", "steps.restore")
            assertDraft("כשאני מגיע לעבודה $text", "trigger.place.arrive", putBack = false, *steps)
        }
    }

    @Test
    fun `what cannot be put back only starts then`() = runTest {
        assertDraft("כשאני בבית תזכיר לי להוציא את הזבל", "trigger.place.arrive", putBack = false, "reminders.create")
    }

    @Test
    fun `putting it back is said at the end, and is no step`() = runTest {
        for (text in listOf(
            "כשאני מגיע לעבודה תשתיק את הטלפון ותחזיר כשאני יוצא",
            "כשאני מגיע לעבודה תשתיק את הטלפון וכשאני יוצא תחזיר",
            "תשתיק את הטלפון כשאני מגיע לעבודה ותחזיר את הצליל כשאצא",
        )) {
            assertDraft(text, "trigger.place.arrive", putBack = true, "ringer.set")
        }
        assertDraft("כשאני מגיע לעבודה תשתיק את הטלפון", "trigger.place.arrive", putBack = false, "ringer.set")
        // To the ringer, whatever it was before.
        assertDraft(
            "כשאני יוצא מהעבודה תגביר את הווליום ותחזיר לצלצול",
            "trigger.place.leave",
            putBack = false,
            "volume.adjust",
            "ringer.set",
        )
    }

    @Test
    fun `what is so is put back when it is over, said or not`() = runTest {
        val work = "כשאני בעבודה תשתיק את הטלפון ותחזיר כשאני יוצא"
        assertDraft(work, "trigger.place.arrive", putBack = true, "ringer.set")
        for (text in listOf(
            "כשאני בפגישה תשתיק את הטלפון ותחזיר כשהיא נגמרת",
            "בזמן פגישות תשתיק את הטלפון ותחזיר אחר כך",
        )) {
            assertDraft(text, "trigger.event.start", putBack = true, "ringer.set")
        }
    }

    @Test
    fun `a part of the day in which something is so is told, and days are a condition`() = runTest {
        for (text in listOf("כשאני בבית רק בלילה תשתיק את הטלפון", "כשאני בבית בלילה תשתיק את הטלפון")) {
            val asked = ask(text) as Response.NeedsConfirmation
            assertTrue(asked.summary.endsWith("אבל לא את \"בלילה\". לשמור בלי זה?"), asked.summary)
        }
        val friday = draft("כשאני בעבודה ביום שישי תשתיק את הטלפון")
        assertEquals("trigger.place.arrive", friday.trigger?.call)
        assertEquals(listOf("condition.weekday"), friday.conditions.map { it.call })
    }

    @Test
    fun `what to remember may be to return something`() = runTest {
        val text = "כשאני מגיע לעבודה תזכיר לי לקחת את הספר ולהחזיר אותו"
        assertDraft(text, "trigger.place.arrive", putBack = false, "reminders.create")
        val reminder = draft(text).steps.single().step
        assertEquals(""""לקחת את הספר ולהחזיר אותו"""", reminder.args.getValue("text").toString())
    }

    @Test
    fun `the question says when it is put back, and there is none without an end`() = runTest {
        val asked = ask("כשאני מגיע לעבודה תשתיק את הטלפון ותחזיר כשאני יוצא")
        assertTrue(asked is Response.NeedsConfirmation, asked.toString())
        assertTrue(
            (asked as Response.NeedsConfirmation).summary.endsWith(": שקט, וכשיוצאים מהעבודה להחזיר למה שהיה"),
            asked.summary,
        )
        assertTrue(ask("כשאני יוצא מהעבודה תשתיק את הטלפון ותחזיר בסוף") is Response.Failed)
        val message = ask("כשמתחילה פגישה תשלח הודעה לאמא שאני עסוק ותחזיר בסוף")
        assertTrue(message is Response.Failed, message.toString())
    }

    @Test
    fun `one may be said to ask first, and the question before it is saved says so`() = runTest {
        for (text in listOf(
            "כשאני מגיע לעבודה תשאל אותי אם להשתיק את הטלפון",
            "כשאני מגיע לעבודה תציע לי להשתיק את הטלפון",
            "כשאני מגיע לעבודה תשתיק את הטלפון אבל תשאל אותי קודם",
        )) {
            assertTrue(draft(text).askFirst, text)
            assertDraft(text, "trigger.place.arrive", putBack = false, "ringer.set")
        }
        val both = draft("כשאני מגיע לעבודה תשתיק את הטלפון ותחזיר כשאני יוצא ותשאל אותי קודם")
        assertTrue(both.askFirst && both.putBack)
        assertFalse(draft("כשאני מגיע לעבודה תשתיק את הטלפון").askFirst)

        val asked = ask("כשאני מגיע לעבודה תשאל אותי אם להשתיק את הטלפון")
        assertTrue(asked is Response.NeedsConfirmation, asked.toString())
        assertTrue((asked as Response.NeedsConfirmation).summary.endsWith(": שקט, רק אחרי אישור"), asked.summary)
    }

    @Test
    fun `until when can be said at the end`() = runTest {
        val night = draft("כל לילה באחת עשרה תשתיק את הטלפון עד שש בבוקר")
        assertEquals("trigger.time.at", night.trigger?.call)
        assertEquals(""""06:00"""", night.trigger!!.args.getValue("until").toString())
        val shabbat = draft("בכניסת שבת תשתיק את הטלפון עד צאת השבת")
        assertEquals("trigger.zmanim", shabbat.trigger?.call)
        assertEquals(""""havdalah"""", shabbat.trigger!!.args.getValue("until").toString())
        for (text in listOf("בלילה תשתיק את הטלפון עד שש", "תשתיק את הטלפון בלילה עד שש")) {
            assertDraft(text, "trigger.time.at", putBack = false, "ringer.set", "steps.wait", "steps.restore")
            assertEquals(""""22:00"""", draft(text).trigger!!.args.getValue("time").toString(), text)
            val wait = draft(text).steps[1].step
            assertEquals("""{"said":"שש"}""", wait.args.getValue("until").toString(), "from then on")
        }
        // A part of what to remember.
        val said = packs.engine.meaning("תזכיר לי מחר בשמונה לעבוד עד שש").readings.first()
        assertEquals("reminders.create", said.toolId)
        assertFalse(
            packs.engine.draft("כל יום בשמונה תזכיר לי לעבוד עד שש")?.trigger?.args.orEmpty().containsKey("until"),
        )
    }
}

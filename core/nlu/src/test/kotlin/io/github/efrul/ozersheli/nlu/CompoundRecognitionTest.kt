package io.github.efrul.ozersheli.nlu

import io.github.efrul.ozersheli.nlu.Fixtures.asking
import io.github.efrul.ozersheli.nlu.Fixtures.context
import io.github.efrul.ozersheli.nlu.Fixtures.recognizer
import io.github.efrul.ozersheli.nlu.RuleRecognizerTest.Companion.render
import io.github.efrul.ozersheli.nlu.lexicon.LexiconYaml
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.DayOfWeek

/** Multi-part requests: sequences, immediate conditions and triggers (docs/nlu/stage1-rules.md §5). */
class CompoundRecognitionTest {
    private fun compound(text: String, recognizer: RuleRecognizer = Fixtures.recognizer): CompoundInterpretation {
        val c = recognizer.recognizeCompound(text, context)
        assertNotNull(c, "no compound reading for \"$text\"")
        return c!!
    }

    @Test
    fun `sequence with a connector`() {
        val c = compound("תכוון טיימר לעשר דקות ואז תדליק את הפנס")
        assertEquals(CompoundKind.IMMEDIATE, c.kind)
        assertEquals(listOf("timer.set", "torch.set"), c.steps.map { it.toolId })
        assertEquals("600", render(c.steps[0].params.getValue("duration")))
        assertEquals("true", render(c.steps[1].params.getValue("state")))
        assertNull(c.trigger)
        assertTrue(c.conditions.isEmpty())
        assertEquals(Repeat.ONCE, c.repeat)
        assertTrue(c.score >= NluConfig().executeThreshold - NluConfig().splitPenalty, "score ${c.score}")
    }

    @Test
    fun `the words of each step are kept`() {
        for ((text, said) in listOf(
            "תכוון טיימר לעשר דקות ואז תדליק את הפנס" to listOf("תכוון טיימר לעשר דקות", "תדליק את הפנס"),
            "כל יום בשבע תדליק את הפנס" to listOf("תדליק את הפנס"),
            "תדליק את הפנס כל יום בשבע" to listOf("תדליק את הפנס"),
        )) {
            assertEquals(said, compound(text).said, text)
        }
    }

    @Test
    fun `a later part refers back to what the previous one acted on`() {
        val texts = listOf(
            "תדליק את הפנס ואז תכבי אותו",
            "תדליקי פנס ואז תכבי אותו",
            "תדליק את הפנס, ואחר כך תכבה אותו",
        )
        for (text in texts) {
            val c = compound(text)
            assertEquals(CompoundKind.IMMEDIATE, c.kind, text)
            assertEquals(listOf("torch.set", "torch.set"), c.steps.map { it.toolId }, text)
            assertEquals(listOf("true", "false"), c.steps.map { render(it.params.getValue("state")) }, text)
        }
    }

    @Test
    fun `a part read as the same tool with its pronoun keeps its own words`() {
        val c = compound("תדליק את הפנס ותזכיר לי בעוד עשר דקות לכבות אותו")
        assertEquals(listOf("torch.set", "reminders.create"), c.steps.map { it.toolId })
        assertEquals("לכבות אותו", render(c.steps[1].params.getValue("text")))
    }

    @Test
    fun `a pronoun that nothing clear reads stays unread`() {
        // No tool closes an app: "תסגור את וייז" is not a step, and neither is "תסגור אותו".
        assertNull(recognizer.recognizeCompound("תפתח את וייז ואז תסגור אותו", context))
    }

    @Test
    fun `trigger without an end marker`() {
        val c = compound("כשאני מגיע הביתה תזכיר לי לקחת כביסה")
        assertEquals(CompoundKind.AUTOMATION, c.kind)
        assertEquals("trigger.location.arrive", c.trigger?.toolId)
        assertEquals("home", render(c.trigger!!.params.getValue("place")))
        assertEquals(listOf("reminders.create"), c.steps.map { it.toolId })
        assertEquals("לקחת כביסה", render(c.steps[0].params.getValue("text")))
        assertEquals(Repeat.ONCE, c.repeat)
    }

    @Test
    fun `immediate condition`() {
        val c = compound("אם הסוללה מתחת ל-20 אחוז תדליק חיסכון")
        assertEquals(CompoundKind.IMMEDIATE, c.kind)
        assertNull(c.trigger)
        assertEquals(listOf("condition.battery.below"), c.conditions.map { it.toolId })
        assertEquals("20", render(c.conditions[0].params.getValue("level")))
        assertEquals(listOf("settings.open"), c.steps.map { it.toolId })
        assertEquals("battery_saver", render(c.steps[0].params.getValue("setting")))
    }

    @Test
    fun `a condition goes on with another one after and`() {
        for (text in listOf(
            "אם זה שבת והסוללה מתחת ל-20 אחוז תדליק חיסכון",
            "אם זה שבת וגם הסוללה מתחת ל-20 אחוז תדליק חיסכון",
        )) {
            val c = compound(text)
            assertEquals(
                listOf("condition.is_shabbat", "condition.battery.below"),
                c.conditions.map {
                    it.toolId
                },
                text,
            )
            assertEquals(listOf("settings.open"), c.steps.map { it.toolId }, text)
        }
        // After a command an "and" is one more command.
        assertEquals(2, compound("אם זה שבת תדליק את הפנס ותפתח את וייז").steps.size)
    }

    @Test
    fun `a condition said in the negative`() {
        for (text in listOf("אם זה לא שבת תדליק את הפנס", "אם אין חג תדליק את הפנס", "תדליק את הפנס אלא אם זה שבת")) {
            val c = compound(text)
            assertEquals(CompoundKind.IMMEDIATE, c.kind, text)
            assertEquals(listOf("condition.is_shabbat"), c.conditions.map { it.toolId }, text)
            assertTrue(c.conditions.single().negated, text)
            assertEquals(listOf("torch.set"), c.steps.map { it.toolId }, text)
            assertEquals("true", render(c.steps[0].params.getValue("state")), text)
        }
        // One negation word for each thing the clause names.
        assertTrue(compound("אם זה לא שבת ולא חג תדליק את הפנס").conditions.single().negated)
        val automation = compound("כל יום בשבע בבוקר תדליק את הפנס אם זה לא שבת")
        assertEquals(CompoundKind.AUTOMATION, automation.kind)
        assertEquals("trigger.time.at", automation.trigger?.toolId)
        assertTrue(automation.conditions.single().negated)
        assertEquals(Repeat.ALWAYS, automation.repeat)
        // Said in the positive, it is not negated.
        assertTrue(compound("אם זה שבת תדליק את הפנס").conditions.none { it.negated })
    }

    @Test
    fun `a negation is never dropped`() {
        // Without the word these would be read as their own opposite, so they are not read at all.
        for (text in listOf(
            "אם זה שבת אל תדליק את הפנס",
            "תדליק את הפנס אלא אם זה לא שבת",
            "אם זה שבת ולא חג תדליק את הפנס",
            "כשאני לא מגיע הביתה תזכיר לי לקחת כביסה",
        )) {
            val c = recognizer.recognizeCompound(text, context)
            assertTrue(c == null || c.conditions.none { it.toolId == "condition.is_shabbat" }, "$text: $c")
            assertTrue(c?.trigger == null, "$text: $c")
        }
        // A negation before a command forbids it: the request is not read as that command, not even as a suggestion.
        val suggest = NluConfig().suggestThreshold
        for (text in listOf("אם זה שבת אל תדליק את הפנס", "אל תדליק את הפנס", "תדליק את הפנס ולא תכבה")) {
            assertNull(recognizer.recognizeCompound(text, context), text)
            val torch = recognizer.recognize(text, context).filter { it.toolId == "torch.set" && it.score >= suggest }
            assertTrue(torch.isEmpty(), "$text: $torch")
        }
    }

    @Test
    fun `a negation not before a command is no prohibition`() {
        // "לא" before an infinitive, and "אל תשכח" inside a reminder's text.
        val note = recognizer.recognize("תרשום פתק לא לשכוח את המטריה", context).first()
        assertEquals("notes.create", note.toolId)
        val reminder = recognizer.recognize("תזכיר לי מחר בשמונה אל תשכח לקנות חלב", context).first()
        assertEquals("reminders.create", reminder.toolId)
        assertEquals("אל תשכח לקנות חלב", render(reminder.params.getValue("text")))
    }

    @Test
    fun `a condition without any of its params is no condition`() {
        // "היום" alone matches the start of "[היום] {days}" and leaves the days out: that names no condition.
        for (text in listOf("אם היום תדליק את הפנס", "אם זה תדליק את הפנס")) {
            val c = recognizer.recognizeCompound(text, context)
            assertTrue(c == null || c.conditions.none { it.toolId == "condition.weekday" }, "$text: $c")
        }
        val c = compound("אם זה בימי חול תדליק את הפנס")
        assertEquals(listOf("condition.weekday"), c.conditions.map { it.toolId })
        assertEquals(listOf("torch.set"), c.steps.map { it.toolId })
    }

    @Test
    fun `a condition template without a slot needs no params`() {
        // "<battery_word> (חלשה|נמוכה)" has no slot to skip: the battery is low by the builtin's own level.
        val c = compound("אם הסוללה חלשה תדליק את הפנס")
        assertEquals(listOf("condition.battery.below"), c.conditions.map { it.toolId })
        assertTrue(c.conditions[0].params.isEmpty())
        assertEquals(listOf("torch.set"), c.steps.map { it.toolId })
    }

    @Test
    fun `the marker chooses between a trigger and a condition that read a clause alike`() {
        // "כש" says something happens: the moment the phone starts charging.
        val trigger = compound("כשהטלפון בטעינה תדליק את הפנס")
        assertEquals(CompoundKind.AUTOMATION, trigger.kind)
        assertEquals("trigger.charging", trigger.trigger?.toolId)
        assertTrue(trigger.conditions.isEmpty())

        // "אם" says something is so: checked now.
        val condition = compound("אם הטלפון בטעינה תדליק את הפנס")
        assertEquals(CompoundKind.IMMEDIATE, condition.kind)
        assertNull(condition.trigger)
        assertEquals(listOf("condition.charging"), condition.conditions.map { it.toolId })

        // A change after "אם" is read by the trigger alone, and stays the trigger.
        val change = compound("אם אני מחבר את הטלפון לטעינה תדליק את הפנס")
        assertEquals(CompoundKind.AUTOMATION, change.kind)
        assertEquals("trigger.charging", change.trigger?.toolId)

        // Each clause as its own marker says.
        val both = compound("כשאני מחבר אוזניות, אם הטלפון בטעינה תדליק את הפנס")
        assertEquals("trigger.headphones", both.trigger?.toolId)
        assertEquals(listOf("condition.charging"), both.conditions.map { it.toolId })
        assertEquals(listOf("torch.set"), both.steps.map { it.toolId })
    }

    @Test
    fun `a clause runs past a word that only might start a new part`() {
        // "וויפי" could be "ו" + "ויפי", a word a template starts with: that cut is a guess, not the clause's end.
        for (text in listOf("אם יש וויפי תדליק את הפנס", "אם אין וויפי תדליק את הפנס")) {
            val c = compound(text)
            assertEquals(listOf("condition.wifi"), c.conditions.map { it.toolId }, text)
            assertEquals(listOf("torch.set"), c.steps.map { it.toolId }, text)
        }
    }

    @Test
    fun `condition with then`() {
        val c = compound("אם הסוללה פחות מ-15 אחוז אז תכבה את הוויפי")
        assertEquals(listOf("condition.battery.below"), c.conditions.map { it.toolId })
        assertEquals(listOf("settings.open"), c.steps.map { it.toolId })
        assertEquals("15", render(c.conditions[0].params.getValue("level")))
    }

    @Test
    fun `sequence cut at vav plus a command verb and at a comma`() {
        val c = compound("תכבה את הפנס, תכוון שעון מעורר לשש ותתקשר לאמא")
        assertEquals(listOf("torch.set", "alarm.set", "phone.call"), c.steps.map { it.toolId })
        assertEquals("06:00", render(c.steps[1].params.getValue("time")))
        assertEquals("אמא", render(c.steps[2].params.getValue("contact")))
    }

    @Test
    fun `repeating trigger becomes an automation that always runs`() {
        val c = compound("בכל פעם שאני מגיע הביתה תדליק את הוויפי")
        assertEquals(CompoundKind.AUTOMATION, c.kind)
        assertEquals(Repeat.ALWAYS, c.repeat)
        assertEquals("trigger.location.arrive", c.trigger?.toolId)
        assertEquals(listOf("settings.open"), c.steps.map { it.toolId })
    }

    @Test
    fun `time trigger`() {
        val c = compound("כשתהיה השעה שמונה בערב תכבה את הפנס")
        assertEquals("trigger.time.at", c.trigger?.toolId)
        assertEquals("20:00", render(c.trigger!!.params.getValue("time")))
        assertEquals(listOf("torch.set"), c.steps.map { it.toolId })
    }

    @Test
    fun `a trigger clause without a marker at the start`() {
        val c = compound("כל יום בשבע בבוקר תדליק את הפנס")
        assertEquals(CompoundKind.AUTOMATION, c.kind)
        assertEquals("trigger.time.at", c.trigger?.toolId)
        assertEquals("07:00", render(c.trigger!!.params.getValue("time")))
        assertEquals(DayOfWeek.entries.toSet(), (c.trigger!!.params.getValue("days") as SlotValue.Weekdays).days)
        assertEquals(listOf("torch.set"), c.steps.map { it.toolId })
        // "כל" says it comes every day.
        assertEquals(Repeat.ALWAYS, c.repeat)
    }

    @Test
    fun `a trigger clause without a marker at the end`() {
        val c = compound("תכבה את הפנס כל ערב בעשר")
        assertEquals(CompoundKind.AUTOMATION, c.kind)
        assertEquals("trigger.time.at", c.trigger?.toolId)
        assertEquals("22:00", render(c.trigger!!.params.getValue("time")))
        assertEquals(listOf("torch.set"), c.steps.map { it.toolId })
        assertEquals("false", render(c.steps[0].params.getValue("state")))
        assertEquals(Repeat.ALWAYS, c.repeat)
    }

    @Test
    fun `a leading clause has its part of the day and its day, though a request may start with them`() {
        val evening = compound("כל יומיים בשמונה בערב תזכיר לי להשקות", Fixtures.counting)
        assertEquals("trigger.every.days", evening.trigger?.toolId)
        assertEquals("20:00", render(evening.trigger!!.params.getValue("time")))
        assertEquals(mapOf("text" to "להשקות"), evening.steps.single().params.mapValues { render(it.value) })

        val sunday = compound("כל שבועיים ביום ראשון תזכיר לי להשקות", Fixtures.counting)
        assertEquals("trigger.every.days", sunday.trigger?.toolId)
        assertEquals(setOf("start"), sunday.trigger!!.params.keys)
        assertEquals(mapOf("text" to "להשקות"), sunday.steps.single().params.mapValues { render(it.value) })

        val both = compound("כל שבועיים ביום ראשון בשבע בערב תזכיר לי להשקות", Fixtures.counting)
        assertEquals("19:00", render(both.trigger!!.params.getValue("time")))
        assertEquals(setOf("text"), both.steps.single().params.keys)
    }

    @Test
    fun `one day after every few hours is the day of each of them`() {
        for (every in listOf("כל שעה", "כל חצי שעה", "כל שעתיים")) {
            val c = compound("$every בשבת תזכיר לי לנוח", Fixtures.counting)
            assertEquals("trigger.every", c.trigger?.toolId, every)
            val days = c.trigger!!.params.getValue("days") as SlotValue.Weekdays
            assertEquals(setOf(DayOfWeek.SATURDAY), days.days, every)
            assertEquals(mapOf("text" to "לנוח"), c.steps.single().params.mapValues { render(it.value) }, every)
        }
        // Nothing repeats: the day is of the reminder.
        val once = Fixtures.counting.recognize("תזכיר לי בשבת לנוח", context).first()
        assertEquals("reminders.create", once.toolId)
    }

    @Test
    fun `a zman trigger without a marker runs once unless it says every time`() {
        val once = compound("חצי שעה לפני כניסת שבת תכבה את הפנס")
        assertEquals("trigger.zmanim", once.trigger?.toolId)
        assertEquals("candle_lighting", render(once.trigger!!.params.getValue("event")))
        assertEquals("1800", render(once.trigger!!.params.getValue("before")))
        assertEquals(listOf("torch.set"), once.steps.map { it.toolId })
        assertEquals(Repeat.ONCE, once.repeat)

        val always = compound("בכל צאת שבת תדליק את הפנס")
        assertEquals("trigger.zmanim", always.trigger?.toolId)
        assertEquals("havdalah", render(always.trigger!!.params.getValue("event")))
        assertEquals(Repeat.ALWAYS, always.repeat)
    }

    @Test
    fun `a leading clause runs past a comma inside it`() {
        val c = compound("בכל ערב שבת, שעה לפני הדלקת נרות, תזכיר לי לכבות את הדוד")
        assertEquals(CompoundKind.AUTOMATION, c.kind)
        assertEquals("trigger.zmanim", c.trigger?.toolId)
        assertEquals("3600", render(c.trigger!!.params.getValue("before")))
        assertEquals(setOf(DayOfWeek.FRIDAY), (c.trigger!!.params.getValue("days") as SlotValue.Weekdays).days)
        assertEquals(listOf("reminders.create"), c.steps.map { it.toolId })
        assertEquals("לכבות את הדוד", render(c.steps[0].params.getValue("text")))
        assertEquals(Repeat.ALWAYS, c.repeat)
    }

    @Test
    fun `a leading clause is not the start of free text`() {
        // "{item} ל <list_word> {list}" could take all that comes before "לרשימת" as the item.
        val text = "כל יום שישי בצהריים תוסיף חלות לרשימת הקניות"
        for (reading in recognizer.recognize(text, context)) {
            val item = reading.params["item"]?.let(::render) ?: continue
            assertTrue(!item.startsWith("כל"), "${reading.toolId} ${reading.params}")
        }
        val c = compound(text)
        assertEquals(CompoundKind.AUTOMATION, c.kind)
        assertEquals("trigger.time.at", c.trigger?.toolId)
        assertEquals(setOf(DayOfWeek.FRIDAY), (c.trigger!!.params.getValue("days") as SlotValue.Weekdays).days)
        assertEquals(listOf("lists.add"), c.steps.map { it.toolId })
        assertEquals("חלות", render(c.steps[0].params.getValue("item")))
        assertEquals(Repeat.ALWAYS, c.repeat)
        // After the start of the request, a repeat can be the text's own.
        val note = recognizer.recognize("תרשום פתק כל ערב לנעול את הדלת", context).first()
        assertEquals("notes.create", note.toolId)
        assertEquals("כל ערב לנעול את הדלת", render(note.params.getValue("text")))
    }

    @Test
    fun `a trigger marker clause still works and repeats only when it says so`() {
        val c = compound("כשנכנסת שבת תכבה את הפנס")
        assertEquals("trigger.zmanim", c.trigger?.toolId)
        assertEquals("candle_lighting", render(c.trigger!!.params.getValue("event")))
        assertEquals(Repeat.ONCE, c.repeat)
    }

    @Test
    fun `a command verb does not start a trigger clause without a marker`() {
        // "תחבר" is one letter away from the trigger's "מחבר": read as a trigger, two commands became an automation.
        val lead = recognizer.recognizeCompound("תחבר את האוזניות ותדליק את הפנס", context)
        assertTrue(lead?.trigger == null, "$lead")
        val tail = recognizer.recognizeCompound("תדליק את הפנס ותנתק את האוזניות", context)
        assertTrue(tail?.trigger == null, "$tail")
        // With a marker it is the trigger.
        val marked = compound("כשאני מחבר את האוזניות תדליק את הפנס")
        assertEquals("trigger.headphones", marked.trigger?.toolId)
        assertEquals("connected", render(marked.trigger!!.params.getValue("state")))
        assertEquals(listOf("torch.set"), marked.steps.map { it.toolId })
    }

    @Test
    fun `a number alone is no time to run at`() {
        // The number of a road, a channel or a song: without a word that says an hour, it starts nothing.
        val numbers = listOf(
            "מה המצב בכביש 6",
            "מה המצב בכביש 6 עכשיו",
            "איך התנועה בכביש ארבע",
            "תדליק את הפנס 6",
            "תדליק את הפנס שתים עשרה",
            "שבע תדליק את הפנס",
        )
        for (text in numbers) assertNull(asking.recognizeCompound(text, context), text)
        val hours = mapOf(
            "תדליק את הפנס בשש" to "18:00",
            "תדליק את הפנס ב-6" to "18:00",
            "תדליק את הפנס שש בערב" to "18:00",
            "תדליק את הפנס 7:30" to "07:30",
            "תדליק את הפנס שמונה וחצי" to "08:30",
            "תדליק את הפנס השעה שש" to "18:00",
            "שבע בבוקר תדליק את הפנס" to "07:00",
        )
        for ((text, time) in hours) {
            val c = compound(text)
            assertEquals("trigger.time.at", c.trigger?.toolId, text)
            assertEquals(time, render(c.trigger!!.params.getValue("time")), text)
        }
        // With its day, a number is an hour.
        assertEquals("07:00", render(compound("כל יום שבע תדליק את הפנס").trigger!!.params.getValue("time")))
    }

    @Test
    fun `a time that says until when or for when is no time to run at`() {
        val texts = listOf(
            "תדליק את הפנס עד שבע",
            "תדליק את הפנס עד שבע בערב",
            "עד שבע בערב תדליק את הפנס",
            "תדליק את הפנס לפני שבע בערב",
            "תדליק את הפנס אחרי שבע בערב",
            "תדליק את הפנס בין שש לשבע בערב",
            "תדליק את הפנס לשבע בבוקר",
            "תדליק את הפנס ל-7:30",
        )
        for (text in texts) assertNull(recognizer.recognizeCompound(text, context), text)
        // "לילה" and "לפנות בוקר" start with the same letter, and say when.
        assertEquals("trigger.time.at", compound("תדליק את הפנס לפנות בוקר").trigger?.toolId)
        assertEquals("22:00", render(compound("כל לילה בעשר תדליק את הפנס").trigger!!.params.getValue("time")))
    }

    @Test
    fun `the hour of a question is part of the question`() {
        val questions = listOf(
            "מה מזג האוויר בשבע בערב",
            "מה מזג האוויר מחר בערב",
            "מה יהיה מזג האוויר היום אחר הצהריים",
            "תגיד לי מה מזג האוויר בשבע בבוקר",
            "בשבע בערב מה מזג האוויר",
            "איך התנועה בכביש בשבע בערב",
            "יש פקקים בכביש בשמונה בבוקר",
            "איך מגיעים לירושלים בשבע בבוקר",
        )
        for (text in questions) assertNull(asking.recognizeCompound(text, context), text)
        // Said to come again and again, or told to the assistant for later, it is when to ask.
        for (text in listOf("מה מזג האוויר כל יום בשבע", "כל יום בשבע מה מזג האוויר")) {
            val c = compound(text, asking)
            assertEquals("trigger.time.at", c.trigger?.toolId, text)
            assertEquals(Repeat.ALWAYS, c.repeat, text)
        }
        val told = compound("בשבע בבוקר תגיד לי מה מזג האוויר", asking)
        assertEquals("07:00", render(told.trigger!!.params.getValue("time")))
        assertEquals(listOf("weather.show"), told.steps.map { it.toolId })
    }

    @Test
    fun `a clause without a marker names what happens`() {
        // The speakers are what is muted: nothing is said to happen to them.
        assertNull(asking.recognizeCompound("תשתיק את הרמקולים", context))
        assertNull(asking.recognizeCompound("תשתיקי בבקשה את הרמקול", context))
        assertEquals("trigger.bluetooth", compound("כשהטלפון מתחבר לרמקולים תדליק את הפנס", asking).trigger?.toolId)
    }

    @Test
    fun `an hour that a step lacks is the step's own`() {
        // Both are one alarm. As an automation they would set one without an hour.
        for (text in listOf("תעיר אותי ביום שני בשש", "כל יום בשש תעיר אותי")) {
            assertNull(recognizer.recognizeCompound(text, context), text)
        }
        // A reminder's time is the one the automation runs at.
        val c = compound("חצי שעה לפני כניסת שבת תזכיר לי לכבות את הדוד")
        assertEquals("trigger.zmanim", c.trigger?.toolId)
        assertEquals(listOf("when"), c.steps.single().missing)
    }

    @Test
    fun `a request whose own template has the days and time stays one request`() {
        // A repeating reminder and an alarm take the time themselves: no automation around them.
        assertNull(recognizer.recognizeCompound("תזכיר לי כל יום בתשע בערב לקחת כדור", context))
        assertNull(recognizer.recognizeCompound("כל יום בתשע בערב תזכיר לי לקחת כדור", context))
        assertNull(recognizer.recognizeCompound("תעיר אותי בשבע", context))
        assertNull(recognizer.recognizeCompound("תזכיר לי מחר בשמונה לקנות חלב", context))
    }

    @Test
    fun `a trigger or a condition alone is not a request`() {
        assertTrue(recognizer.recognize("כל יום בשבע", context.copy(kinds = setOf(IntentKind.TRIGGER))).isNotEmpty())
        assertNull(recognizer.recognizeCompound("כל יום בשבע", context))
    }

    @Test
    fun `single requests have no compound reading`() {
        assertNull(recognizer.recognizeCompound("תדליק את הפנס", context))
        assertNull(recognizer.recognizeCompound("תזכיר לי מחר בשמונה לקנות חלב וביצים", context))
        // "וגם ביצים" is part of the reminder, not a new command.
        assertNull(recognizer.recognizeCompound("תזכיר לי לקנות חלב וגם ביצים", context))
        assertNull(recognizer.recognizeCompound("תוסיף חלב ולחם לרשימת הקניות", context))
        // "ולהתקשר" is a soft cut: two strong parts do not beat the one reminder that holds both.
        assertNull(recognizer.recognizeCompound("תזכיר לי לקנות חלב ולהתקשר לאמא", context))
    }

    @Test
    fun `an item of a list ends where another request starts`() {
        val requests = mapOf(
            "תוסיף חלב ותתקשר לאמא" to listOf("lists.add", "phone.call"),
            "תוסיף חלב, ותתקשר לאמא" to listOf("lists.add", "phone.call"),
            "תוסיף לחם וחלב ותכוון טיימר לעשר דקות" to listOf("lists.add", "timer.set"),
            "תוסיף חלב לקניות ותזכיר לי בחמש ללכת לסופר" to listOf("lists.add", "reminders.create"),
            "תוסיף חלב לקניות ואז תתקשר לאמא" to listOf("lists.add", "phone.call"),
            // The item can take the request before it too.
            "תדליק את הפנס ותוסיף חלב לרשימת הקניות" to listOf("torch.set", "lists.add"),
        )
        for ((text, tools) in requests) {
            assertTrue(recognizer.recognize(text, context).first().mayBeSeveral, text)
            val c = compound(text)
            assertEquals(CompoundKind.IMMEDIATE, c.kind, text)
            assertEquals(tools, c.steps.map { it.toolId }, text)
        }
        val milk = compound("תוסיף חלב ותתקשר לאמא")
        assertEquals("חלב", render(milk.steps[0].params.getValue("item")))
        assertEquals("אמא", render(milk.steps[1].params.getValue("contact")))
        assertTrue(milk.score < NluConfig().executeThreshold, "no list was said, so it is asked about")
    }

    @Test
    fun `an item that only sounds like a command stays one item`() {
        // "ספר" is a book and also "tell". What comes after it is no request of its own.
        for (text in listOf("תוסיף מחברת וספר לרשימת הקניות", "תוסיף לתקן את הברז ולהתקשר לשרברב לרשימת המטלות")) {
            assertEquals("lists.add", recognizer.recognize(text, context).first().toolId, text)
            assertNull(recognizer.recognizeCompound(text, context), text)
        }
        // What is written or said to somebody holds any words.
        val note = recognizer.recognize("תרשום פתק לקנות חלב ותתקשר לאמא", context).first()
        assertEquals("notes.create", note.toolId)
        assertFalse(note.mayBeSeveral)
    }

    @Test
    fun `a trigger inside a request, or at its end, says what a reminder lacks`() {
        val requests = mapOf(
            "תזכיר לי כל יום עשרים דקות לפני השקיעה להתפלל" to Triple("trigger.zmanim", "להתפלל", Repeat.ALWAYS),
            "תזכירי לי להתפלל כל יום עשרים דקות לפני השקיעה" to Triple("trigger.zmanim", "להתפלל", Repeat.ALWAYS),
            "בבקשה תזכיר לי כשנכנסת שבת לכבות את הדוד" to Triple("trigger.zmanim", "לכבות את הדוד", Repeat.ONCE),
            "תזכיר לי לכבות את הדוד כשנכנסת שבת" to Triple("trigger.zmanim", "לכבות את הדוד", Repeat.ONCE),
            "תזכיר לי כשאני מגיע הביתה לקחת את הכביסה" to
                Triple("trigger.location.arrive", "לקחת את הכביסה", Repeat.ONCE),
        )
        for ((text, expected) in requests) {
            val c = compound(text)
            assertEquals(CompoundKind.AUTOMATION, c.kind, text)
            assertEquals(expected.first, c.trigger?.toolId, text)
            assertEquals(expected.third, c.repeat, text)
            val step = c.steps.single()
            assertEquals("reminders.create", step.toolId, text)
            assertEquals(expected.second, render(step.params.getValue("text")), text)
            assertTrue(c.score >= NluConfig().executeThreshold, "$text: ${c.score}")
        }
    }

    @Test
    fun `a clause by a zman is taken whole`() {
        // Not "לפני השקיעה" once, to remind of "להתפלל כל יום עשרים דקות".
        for (text in listOf(
            "תזכיר לי להתפלל כל יום עשרים דקות לפני השקיעה",
            "תזכיר לי כל יום עשרים דקות לפני השקיעה להתפלל",
            "כל יום עשרים דקות לפני השקיעה תזכיר לי להתפלל",
        )) {
            val c = compound(text)
            assertEquals("להתפלל", render(c.steps.single().params.getValue("text")), text)
            val clause = c.trigger!!.params
            assertEquals(setOf("days", "before", "event"), clause.keys, text)
            assertEquals("1200", render(clause.getValue("before")), text)
            assertEquals(Repeat.ALWAYS, c.repeat, text)
        }
        val lead = compound("תזכיר לי להתפלל כל יום לפני השקיעה").trigger!!.params
        assertEquals(setOf("days", "lead", "event"), lead.keys)
    }

    @Test
    fun `a request with a tool of its own, or a name that goes on, is not cut inside`() {
        val whole = listOf(
            // The repeating reminder has the days and the hour.
            "תזכיר לי כל יום בשמונה לקחת כדור",
            // Not every evening, and then "שבת להדליק".
            "תזכיר לי כל ערב שבת להדליק את הפלטה",
            "תזכיר לי כל ערב חג להדליק את הפלטה",
            "כל ערב שבת תזכיר לי להדליק את הפלטה",
            "תזכיר לי לקנות חלב",
        )
        for (text in whole) assertNull(recognizer.recognizeCompound(text, context), text)
    }

    @Test
    fun `a call waits for what comes after the name`() {
        val c = compound("תתקשר לאמא כשנכנסת שבת")
        assertEquals("trigger.zmanim", c.trigger?.toolId)
        assertEquals("אמא", render(c.steps.single().params.getValue("contact")))
        // As one request it is not sure enough to call at once, to somebody called "אמא כשאני יוצא".
        for (text in listOf("תתקשר לאמא כשאני יוצא", "תתקשר לאמא אם הסוללה חלשה")) {
            val call = recognizer.recognize(text, context).first { it.toolId == "phone.call" }
            assertTrue(call.score < NluConfig().executeThreshold, "$text: $call")
        }
        // "כשרות" starts like "כש…", and is a part of a name.
        val name = recognizer.recognize("תתקשר לוועד הכשרות", context).first()
        assertEquals("וועד הכשרות", render(name.params.getValue("contact")))
    }

    @Test
    fun `what is said ends where the command starts`() {
        val cases = listOf(
            Triple("כשאני אומר לילה טוב תכבה את הפנס", "לילה טוב", listOf("torch.set")),
            Triple("כשאני אומרת לילה טוב, תכבו את הפנס", "לילה טוב", listOf("torch.set")),
            // Words that are skipped at the edges of any other text are what is said here.
            Triple("כשאני אומר שלום בית תדליק את הפנס", "שלום בית", listOf("torch.set")),
            Triple("כשאני אומר שלום תדליק את הפנס", "שלום", listOf("torch.set")),
            Triple("כשאני אומר בוקר טוב תגידו לי מה מזג האוויר", "בוקר טוב", listOf("weather.show")),
            // Several things to do, one after the other.
            Triple(
                "כשאני אומר לילה טוב תכבה את הפנס ותכוון טיימר לעשר דקות ואז תפתח את וייז",
                "לילה טוב",
                listOf("torch.set", "timer.set", "apps.open"),
            ),
        )
        for ((text, phrase, steps) in cases) {
            val c = compound(text, Fixtures.commands)
            assertEquals(CompoundKind.AUTOMATION, c.kind, text)
            assertEquals("trigger.said", c.trigger?.toolId, text)
            assertEquals(phrase, render(c.trigger!!.params.getValue("phrase")), text)
            assertEquals(steps, c.steps.map { it.toolId }, text)
        }
        assertEquals(
            "false",
            render(compound(cases[0].first, Fixtures.commands).steps.single().params.getValue("state")),
        )
    }

    @Test
    fun `what is said can be a command itself`() {
        val c = compound("כשאני אומר תדליק אור תדליק את הפנס", Fixtures.commands)
        assertEquals("תדליק אור", render(c.trigger!!.params.getValue("phrase")))
        assertEquals(listOf("torch.set"), c.steps.map { it.toolId })
        assertEquals("true", render(c.steps.single().params.getValue("state")))
    }

    /** The fixtures, with a part of the day as a condition, a place by its name, a call and an agenda. */
    private val holding: RuleRecognizer by lazy {
        val pack = LexiconYaml.parse(
            """
            lists:
              day_period:
                - { id: morning, he: [בוקר, הבוקר] }
                - { id: evening, he: [ערב, הערב] }
                - { id: night, he: [לילה, הלילה] }
            """.trimIndent(),
        )
        val more = listOf(
            IntentSpec(
                "condition.part_of_day",
                kind = IntentKind.CONDITION,
                sentences = listOf("[(זה|עכשיו)] [(ב|באמצע)] {period}"),
                slots = mapOf("period" to SlotSpec(SlotType.ENUM, required = false, list = "day_period")),
                lexicon = pack,
            ),
            IntentSpec(
                "trigger.place.new",
                kind = IntentKind.TRIGGER,
                sentences = listOf("(אני|אנחנו) (מגיע|מגיעה|מגיעים) ל{name}"),
                slots = mapOf("name" to SlotSpec(SlotType.TEXT)),
            ),
            IntentSpec(
                "trigger.call",
                kind = IntentKind.TRIGGER,
                sentences = listOf("{from} (מתקשר|מתקשרת)"),
                slots = mapOf("from" to SlotSpec(SlotType.CONTACT)),
            ),
            IntentSpec(
                "trigger.said",
                kind = IntentKind.TRIGGER,
                sentences = listOf("[(אני|אנחנו)] (אומר|אומרת|אומרים) {phrase}"),
                slots = mapOf("phrase" to SlotSpec(SlotType.TEXT, asSaid = true)),
            ),
            IntentSpec(
                "agenda.today",
                kind = IntentKind.QUERY,
                sentences = listOf("[~tell [לי]] מה יש [לי] היום"),
            ),
        )
        RuleRecognizer(Fixtures.intents + more, Fixtures.global)
    }

    private fun CompoundInterpretation.held(): List<String> =
        conditions.map { c -> (listOf(c.toolId) + c.params.values.map(::render)).joinToString(" ") }

    @Test
    fun `when an automation holds is its condition`() {
        val night = "condition.part_of_day night"
        val evening = "condition.part_of_day evening"
        val workDays = "condition.weekday MONDAY,TUESDAY,WEDNESDAY,THURSDAY,SUNDAY"
        val weekend = "condition.weekday FRIDAY,SATURDAY"
        val home = "trigger.location.arrive"
        for ((text, trigger, held) in listOf(
            Triple("כשאני מגיע הביתה בלילה תדליק את הפנס", home, listOf(night)),
            Triple("כשאני מגיע הביתה תדליק את הפנס רק בלילה", home, listOf(night)),
            Triple("תדליק את הפנס כשאני מגיע הביתה רק בלילה", home, listOf(night)),
            Triple("רק בלילה כשאני מגיע הביתה תדליק את הפנס", home, listOf(night)),
            Triple("כשאני מגיע הביתה בשעות הערב תדליק את הפנס", home, listOf(evening)),
            Triple("כשאמא מתקשרת רק בסופי שבוע תדליק את הפנס", "trigger.call", listOf(weekend)),
            Triple("כשאני מגיע הביתה בשבת תדליק את הפנס", home, listOf("condition.is_shabbat")),
            Triple(
                "כשאני מגיע הביתה בין שמונה לעשר בערב תדליק את הפנס",
                home,
                listOf("condition.time.between 20:00 22:00"),
            ),
            // The days are no part of the name of the place, whether it is known or not.
            Triple("כשאני מגיע לעבודה בימי ראשון עד חמישי תדליק את הפנס", home, listOf(workDays)),
            Triple("כשאני מגיע לעבודה מיום ראשון עד יום חמישי תדליק את הפנס", home, listOf(workDays)),
            Triple("כשאני מגיע לקניון בימי חול תדליק את הפנס", "trigger.place.new", listOf(workDays)),
            // Two of them, and one beside another condition.
            Triple("כשאני מגיע לעבודה בימי חול בערב תדליק את הפנס", home, listOf(workDays, evening)),
            Triple(
                "כשאני מגיע הביתה בלילה תדליק את הפנס אם הסוללה חלשה",
                home,
                listOf("condition.battery.below", night),
            ),
        )) {
            val c = compound(text, holding)
            assertEquals(CompoundKind.AUTOMATION, c.kind, text)
            assertEquals(trigger, c.trigger?.toolId, text)
            assertEquals(held, c.held(), text)
            assertEquals(listOf("torch.set"), c.steps.map { it.toolId }, text)
            assertTrue(c.leftOut.isEmpty(), text)
            assertTrue(c.score >= NluConfig().executeThreshold, "$text: ${c.score}")
        }
        val mall = compound("כשאני מגיע לקניון בימי חול תדליק את הפנס", holding).trigger!!
        assertEquals("קניון", render(mall.params.getValue("name")))
        // Before the command it is when the automation holds, and not when to remind.
        val reminder = compound("כשאני מגיע הביתה בלילה תזכיר לי להוציא את הזבל", holding)
        assertEquals(listOf(night), reminder.held())
        assertEquals(setOf("text"), reminder.steps.single().params.keys)
    }

    @Test
    fun `when an automation holds is told when no condition says it`() {
        for ((text, leftOut) in listOf(
            "כשאמא מתקשרת מחר תדליק את הפנס" to "מחר",
            "כשאני מגיע הביתה הערב תדליק את הפנס" to "הערב",
            "כשאני מגיע הביתה בשבע בערב תדליק את הפנס" to "בשבע בערב",
            "כשאני מגיע הביתה 20 דקות אחרי השקיעה תדליק את הפנס" to "20 דקות אחרי השקיעה",
            // Neither the opposite, nor one of the two.
            "כשאני מגיע הביתה תדליק את הפנס חוץ משבת" to "חוץ משבת",
            "כשאני מגיע הביתה בבוקר ובערב תדליק את הפנס" to "בבוקר ובערב",
        )) {
            val c = compound(text, holding)
            assertEquals(listOf(leftOut), c.leftOut, text)
            assertTrue(c.conditions.isEmpty(), "$text: ${c.held()}")
            assertEquals(listOf("torch.set"), c.steps.map { it.toolId }, text)
        }
        assertNull(holding.recognizeCompound("כשאני מגיע הביתה תדליק את הפנס אבל לא בשבת", context))
    }

    @Test
    fun `words of time that have a use are no condition`() {
        for ((text, trigger, step) in listOf(
            // Triggers that are times.
            Triple("כל יום בשמונה בבוקר תדליק את הפנס", "trigger.time.at", "torch.set"),
            Triple("בכל לילה ב-23:00 תדליק את הפנס", "trigger.time.at", "torch.set"),
            Triple("כשהשעה עשר בלילה תכבה את הפנס", "trigger.time.at", "torch.set"),
            Triple("כשיוצאת שבת בלילה תדליק את הפנס", "trigger.zmanim", "torch.set"),
            // The words of a command.
            Triple("כשאני אומר לילה טוב תכבה את הפנס", "trigger.said", "torch.set"),
            Triple("כשאני אומר נתראה בערב תכבה את הפנס", "trigger.said", "torch.set"),
            // What the step says.
            Triple("כשאני מגיע הביתה תעיר אותי בשבע בבוקר", "trigger.location.arrive", "alarm.set"),
            Triple("כשאני מגיע הביתה תזכיר לי בלילה להוציא את הזבל", "trigger.location.arrive", "reminders.create"),
            Triple("כשאני מגיע הביתה תזכיר לי מחר לקנות חלב", "trigger.location.arrive", "reminders.create"),
            Triple("כשאני מגיע הביתה תגיד לי מה יש היום", "trigger.location.arrive", "agenda.today"),
            // "בוקר" is of the name of a place.
            Triple("כשאני מגיע לשדה בוקר תדליק את הפנס", "trigger.place.new", "torch.set"),
        )) {
            val c = compound(text, holding)
            assertEquals(trigger, c.trigger?.toolId, text)
            assertEquals(listOf(step), c.steps.map { it.toolId }, text)
            assertTrue(c.conditions.isEmpty(), "$text: ${c.held()}")
            assertTrue(c.leftOut.isEmpty(), "$text: ${c.leftOut}")
        }
        val said = compound("כשאני אומר נתראה בערב תכבה את הפנס", holding)
        assertEquals("נתראה בערב", render(said.trigger!!.params.getValue("phrase")))
        val reminder = compound("כשאני מגיע הביתה תזכיר לי בלילה להוציא את הזבל", holding)
        assertEquals("2026-12-16T22:00", render(reminder.steps.single().params.getValue("when")))
    }

    @Test
    fun `kinds of the context restrict the parts`() {
        val c = recognizer.recognizeCompound(
            "תכוון טיימר לעשר דקות ואז תדליק את הפנס",
            context.copy(kinds = setOf(IntentKind.QUERY)),
        )
        assertNull(c)
    }
}

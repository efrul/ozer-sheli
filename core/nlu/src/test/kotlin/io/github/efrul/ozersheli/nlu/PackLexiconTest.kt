package io.github.efrul.ozersheli.nlu

import io.github.efrul.ozersheli.nlu.Fixtures.context
import io.github.efrul.ozersheli.nlu.template.TemplateSyntaxException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

/** A pack's lexicon applies to its own tools only (docs/nlu/stage1-rules.md §2.2). */
class PackLexiconTest {
    private val frogs = Lexicon(
        verbs = mapOf("jump" to VerbForms(fut = listOf("תקפוץ", "תקפצי"), inf = listOf("לקפוץ"))),
        rules = mapOf("thing" to "(צפרדע|צפרדעים)", "me" to "(עבורי)"),
        fillers = setOf("בחייאת"),
    )
    private val zoo = Lexicon(rules = mapOf("thing" to "(ג׳ירפה|ג׳ירפות)"))

    private val recognizer = RuleRecognizer(
        listOf(
            IntentSpec("frogs.jump", sentences = listOf("~jump [על] <thing>"), lexicon = frogs),
            IntentSpec("frogs.order", sentences = listOf("תזמין <me> <thing>"), lexicon = frogs),
            IntentSpec("zoo.show", sentences = listOf("תראה <me> <thing>"), lexicon = zoo),
        ),
        Fixtures.global,
    )

    private fun top(text: String) = recognizer.recognize(text, context).firstOrNull()

    @Test
    fun `same rule name means a different thing in each pack`() {
        assertEquals("frogs.jump", top("תקפוץ על צפרדע")?.toolId)
        assertEquals("zoo.show", top("תראה לי ג׳ירפה")?.toolId)
        val wrong = top("תראה לי צפרדע")
        assertTrue(wrong == null || wrong.score < 0.85, "zoo saw the frogs rule: $wrong")
        val wrong2 = top("תקפוץ על ג׳ירפה")
        assertTrue(wrong2 == null || wrong2.score < 0.85, "frogs saw the zoo rule: $wrong2")
    }

    @Test
    fun `a pack rule with a global name adds alternatives in that pack only`() {
        // Global <me> is (לי|לנו|אותי|אותנו); frogs adds (עבורי).
        assertEquals(1.0, top("תזמין עבורי צפרדע")!!.score, 1e-9)
        assertEquals(1.0, top("תזמין לי צפרדע")!!.score, 1e-9)
        val zooOnly = recognizer.recognize("תראה עבורי ג׳ירפה", context).first { it.toolId == "zoo.show" }
        assertTrue(zooOnly.score < 1.0, "zoo saw the frogs alternative of <me>")
    }

    /** `{title:event_noun}` (docs/nlu/stage1-rules.md §2.6): the word that says what it is stays in the text. */
    @Test
    fun `a text that starts with a given word keeps it, and needs it`() {
        val slots = mapOf("title" to SlotSpec(SlotType.TEXT), "when" to SlotSpec(SlotType.DATETIME))
        val recognizer = RuleRecognizer(
            listOf(
                IntentSpec(
                    "calendar.add",
                    sentences = listOf("תקבע [לי] {title:meeting} {when}", "תקבע [לי] {when} {title:meeting}"),
                    slots = slots,
                    lexicon = Lexicon(rules = mapOf("meeting" to "(פגישה|ישיבה|ישיבת)")),
                ),
            ),
            Fixtures.global,
        )

        fun read(text: String) = recognizer.recognize(text, context).firstOrNull()

        fun title(text: String) = (read(text)?.params?.get("title") as? SlotValue.Text)?.value

        assertEquals("פגישה עם דני", title("תקבע לי פגישה עם דני מחר בשתיים"))
        assertEquals("ישיבת ועד", title("תקבע מחר בשתיים ישיבת ועד"))
        assertEquals("פגישה", title("תקבע את הפגישה מחר בשתיים"))
        assertTrue(read("תקבע לי פגישה עם דני מחר בשתיים")!!.score > 0.95)
        // "שהפגישה עברה" is a sentence, and no name of a meeting.
        assertTrue((read("תקבע שהפגישה עברה מחר בשתיים")?.score ?: 0.0) < 0.85)
        // What comes after its word is free, and another word does not start it.
        val other = read("תקבע לי שעון מעורר מחר בשתיים")
        assertTrue(other == null || other.score < 0.85, "$other")
    }

    /** "יום הולדת" of a rule: both words are needed, and "יום" alone starts nothing. */
    @Test
    fun `a text can start with two given words`() {
        val recognizer = RuleRecognizer(
            listOf(
                IntentSpec(
                    "calendar.find",
                    sentences = listOf("מתי {what:yearly}"),
                    slots = mapOf("what" to SlotSpec(SlotType.TEXT)),
                    lexicon = Lexicon(
                        rules = mapOf(
                            "yearly" to "(<birthday>|אזכרה)",
                            "birthday" to "(יום הולדת|יומולדת)",
                        ),
                    ),
                ),
            ),
            Fixtures.global,
        )

        fun what(text: String) = recognizer.recognize(text, context).firstOrNull()?.takeIf { it.score > 0.9 }
            ?.let { (it.params["what"] as SlotValue.Text).value }

        assertEquals("יום הולדת של רותם", what("מתי יום הולדת של רותם"))
        assertEquals("יום ההולדת של רותם", what("מתי יום ההולדת של רותם"))
        assertEquals("אזכרה של סבא", what("מתי האזכרה של סבא"))
        assertNull(what("מתי יום הטיול"))
        assertNull(what("מתי יום"))
    }

    @Test
    fun `a text that starts with a given word is no part of a question`() {
        val lexicon = Lexicon(
            verbs = mapOf("tell" to VerbForms(fut = listOf("תגיד", "תגידי"))),
            rules = mapOf("tell_me" to "~tell (לי|לנו)", "to_do" to "(לקחת|לקנות|להכין)"),
        )
        val recognizer = RuleRecognizer(
            listOf(
                IntentSpec(
                    "reminders.create",
                    sentences = listOf("<tell_me!> {text:to_do!}"),
                    slots = mapOf("text" to SlotSpec(SlotType.TEXT)),
                    lexicon = lexicon,
                ),
            ),
            Fixtures.global,
        )

        fun text(request: String) =
            (recognizer.recognize(request, context).firstOrNull()?.params?.get("text") as? SlotValue.Text)?.value

        assertEquals("לקחת כדור", text("תגיד לי לקחת כדור"))
        // What is asked in front of the request itself asks nothing of it.
        assertEquals("לקנות חלב", text("מה נשמע, תגידי לי לקנות חלב"))
        val questions = listOf(
            "תגיד לי איך להכין פסטה",
            "תגיד לי איפה אפשר לקנות חלב",
            "תגיד לי אם צריך לקחת מטריה",
            "תגיד לי מה השעה",
        )
        for (question in questions) assertEquals(null, text(question), question)
    }

    @Test
    fun `pack fillers are skipped only for that pack`() {
        val frog = top("בחייאת תקפוץ על צפרדע")!!
        assertEquals("frogs.jump", frog.toolId)
        assertTrue(frog.score >= 0.95, "${frog.score}")
        val withFiller = recognizer.recognize("בחייאת תראה לי ג׳ירפה", context).first { it.toolId == "zoo.show" }
        val without = recognizer.recognize("תראה לי ג׳ירפה", context).first { it.toolId == "zoo.show" }
        assertTrue(withFiller.score < without.score - 0.1, "${withFiller.score} vs ${without.score}")
    }

    @Test
    fun `pack verbs are not visible to other packs`() {
        val e = assertThrows<TemplateSyntaxException> {
            RuleRecognizer(listOf(IntentSpec("zoo.jump", sentences = listOf("~jump"), lexicon = zoo)), Fixtures.global)
        }
        assertEquals("zoo.jump", e.toolId)
        assertTrue(e.reason.contains("~jump"), e.reason)
    }

    @Test
    fun `a pack verb with a global name adds forms`() {
        val pack = Lexicon(verbs = mapOf("turn_on" to VerbForms(fut = listOf("תבעיר"))))
        val r = RuleRecognizer(
            listOf(
                IntentSpec("fire.on", sentences = listOf("~turn_on [את] האש"), lexicon = pack),
                IntentSpec("lamp.on", sentences = listOf("~turn_on [את] המנורה")),
            ),
            Fixtures.global,
        )
        assertEquals("fire.on", r.recognize("תבעיר את האש", context).first().toolId)
        assertEquals("fire.on", r.recognize("תדליק את האש", context).first().toolId)
        val lamp = r.recognize("תבעיר את המנורה", context).firstOrNull { it.toolId == "lamp.on" }
        assertTrue(lamp == null || lamp.score < 0.85, "lamp saw the fire verb: $lamp")
    }

    @Test
    fun `each pack reads the same words as values of its own`() {
        fun intent(pack: String, on: String) = IntentSpec(
            "$pack.set",
            sentences = listOf("צבע {color}", "מצב {state}"),
            slots = mapOf("color" to SlotSpec(SlotType.ENUM, list = "color"), "state" to SlotSpec(SlotType.BOOLEAN)),
            lexicon = Lexicon(
                verbs = mapOf("turn_on" to VerbForms(imp = listOf(on))),
                lists = mapOf("color" to listOf(ListEntry(pack, listOf("ורוד")))),
            ),
        )
        val r = RuleRecognizer(listOf(intent("frogs", "הבער"), intent("zoo", "האר")), Fixtures.global)
        fun values(text: String, slot: String) =
            r.recognize(text, context).filter { slot in it.params }.associate { it.toolId to it.params.getValue(slot) }

        val colors = values("צבע ורוד", "color").mapValues { (it.value as SlotValue.Enum).id }
        assertEquals(mapOf("frogs.set" to "frogs", "zoo.set" to "zoo"), colors)
        assertEquals(setOf("frogs.set"), values("מצב הבער", "state").keys)
        assertEquals(setOf("zoo.set"), values("מצב האר", "state").keys)
    }

    @Test
    fun `only the pack that asks is told how a day was said`() {
        fun intent(pack: String, asSaid: Boolean) = IntentSpec(
            "$pack.add",
            sentences = listOf("קבע ל{when}"),
            slots = mapOf("when" to SlotSpec(SlotType.DATETIME, asSaid = asSaid)),
        )
        val both = listOf(intent("reminders", asSaid = false), intent("calendar", asSaid = true))
        // In both orders: what the first one read must not be what the second one gets.
        for (intents in listOf(both, both.reversed())) {
            val read = RuleRecognizer(intents, Fixtures.global).recognize("קבע לכ״ו בטבת", context)
                .associate { it.toolId to (it.params.getValue("when") as SlotValue.DateTime).dayOnly }
            assertEquals(mapOf("reminders.add" to false, "calendar.add" to true), read)
        }
    }

    @Test
    fun `overlay adds and never removes`() {
        val global = Lexicon(
            verbs = mapOf("open" to VerbForms(fut = listOf("תפתח"))),
            rules = mapOf("me" to "(לי|לנו)"),
            fillers = setOf("בבקשה"),
            lists = mapOf("color" to listOf(ListEntry("red", listOf("אדום")))),
            sequenceConnectors = listOf("ואז"),
        )
        val pack = Lexicon(
            verbs = mapOf("open" to VerbForms(fut = listOf("תפתחי")), "pack_only" to VerbForms(imp = listOf("קפוץ"))),
            rules = mapOf("me" to "(עבורי)", "own" to "(שלי)"),
            fillers = setOf("נו כבר"),
            lists = mapOf("color" to listOf(ListEntry("red", listOf("ורוד")), ListEntry("blue", listOf("כחול")))),
        )
        val o = global.overlay(pack)
        assertEquals(listOf("תפתח", "תפתחי"), o.verbs.getValue("open").fut)
        assertEquals(listOf("קפוץ"), o.verbs.getValue("pack_only").imp)
        assertEquals("((לי|לנו)|(עבורי))", o.rules["me"])
        assertEquals("(שלי)", o.rules["own"])
        assertEquals(setOf("בבקשה", "נו כבר"), o.fillers)
        assertEquals(listOf("red", "blue"), o.lists.getValue("color").map { it.id })
        assertEquals(listOf("אדום"), o.lists.getValue("color")[0].synonyms)
        assertEquals(listOf("ואז"), o.sequenceConnectors)
        assertSame(global, global.overlay(Lexicon()))
    }
}

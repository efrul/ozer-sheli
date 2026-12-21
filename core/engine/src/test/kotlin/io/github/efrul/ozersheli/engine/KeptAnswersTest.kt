package io.github.efrul.ozersheli.engine

import io.github.efrul.ozersheli.engine.EngineFixtures.NOW
import io.github.efrul.ozersheli.engine.EngineFixtures.interpretation
import io.github.efrul.ozersheli.nlu.Interpretation
import io.github.efrul.ozersheli.nlu.SlotType
import io.github.efrul.ozersheli.nlu.SlotValue
import io.github.efrul.ozersheli.skills.InstalledPack
import io.github.efrul.ozersheli.skills.PackLoader
import io.github.efrul.ozersheli.skills.SkillRegistry
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/** "תמיד בפרדס" to "בפרדס או בספריא?": the answer is kept, and the question is not asked again ([ChoiceStore]). */
class KeptAnswersTest {
    private val yaml =
        """
        format: ozer-pack/1
        id: test.sources
        version: 1.0.0
        engine: ">=0.1.0"
        name: { he: "מקורות" }
        category: tools
        lists:
          reader:
            - { id: pardes, he: [בפרדס, פרדס] }
            - { id: sefaria, he: [בספריא, ספריא] }
        tools:
          - id: source.book
            name: { he: "פרק" }
            params:
              book: { type: text, required: true, ask: { he: "איזה ספר?" } }
              app: { type: enum, list: reader, required: true, ask: { he: "בפרדס או בספריא?" }, suggest: [pardes, sefaria, "תמיד בפרדס"] }
            run:
              steps:
                - { call: pardes.open, args: { ref: "{book}" }, if: "app == 'pardes'" }
                - { call: sefaria.open, args: { ref: "{book}" }, if: "app == 'sefaria'" }
            confirm: never
            say: { he: "פתחתי את המקור.", he.fail: "לא הצלחתי לפתוח את המקור." }
          - id: source.daf
            name: { he: "דף" }
            params:
              daf: { type: text, required: true }
              app: { type: enum, list: reader, required: true, ask: { he: "בפרדס או בספריא?" } }
            run:
              steps:
                - { call: pardes.open, args: { ref: "{daf}" }, if: "app == 'pardes'" }
                - { call: sefaria.open, args: { ref: "{daf}" }, if: "app == 'sefaria'" }
            confirm: never
            say: { he: "פתחתי את הדף." }
          - id: pardes.open
            name: { he: "פרדס" }
            params: { ref: { type: text, required: true } }
            run: { intent: { action: android.intent.action.VIEW, data: "zayit://ref/{ref}", package: test.pardes } }
          - id: sefaria.open
            name: { he: "ספריא" }
            params: { ref: { type: text, required: true } }
            run: { intent: { action: android.intent.action.VIEW, data: "https://sefaria/{ref}", package: test.sefaria } }
          - id: apps.open
            name: { he: "פתיחת אפליקציה" }
            params: { app: { type: app, required: true } }
            run: { intent: { action: android.intent.action.MAIN, package: test.home } }
            say: { he: "פתחתי את {app}." }
        """.trimIndent()

    private val registry = PackLoader.parsePack(yaml).let { parsed ->
        check(parsed.issues.isEmpty()) { parsed.issues.joinToString("\n") { it.format() } }
        SkillRegistry.build(listOf(InstalledPack(parsed.pack!!)))
    }

    private fun source(vararg app: Pair<String, SlotValue>) =
        Interpretation("source.book", mapOf("book" to SlotValue.Text("Genesis.23"), *app), 1.0)

    private val recognizer = TableRecognizer(
        mapOf(
            "בראשית כג" to listOf(source()),
            "בראשית כג בספריא" to listOf(source("app" to SlotValue.Enum("sefaria", "בספריא"))),
            "סנהדרין לז" to listOf(Interpretation("source.daf", mapOf("daf" to SlotValue.Text("Sanhedrin.37a")), 1.0)),
            // The name of an installed app alone is a request of its own (docs/nlu/stage1-rules.md §2.3).
            "פרדס" to listOf(interpretation("apps.open", "app" to SlotValue.Entity(SlotType.APP, "פרדס"), score = 1.0)),
        ),
    )

    private val choices = MemoryChoiceStore()
    private val launcher = RecordingLauncher()

    private fun engine(launcher: IntentLauncher = this.launcher) =
        DefaultAssistantEngine(recognizer, registry, emptyList(), launcher, options = EngineOptions(choices = choices))

    private suspend fun AssistantEngine.say(text: String) = handle(Request(text, now = NOW))

    private fun opened() = launcher.launched.map { it.data }

    private fun done(response: Response) = assertInstanceOf(Response.Done::class.java, response)

    private fun asked(response: Response) = assertInstanceOf(Response.NeedsInput::class.java, response)

    @Test
    fun `an answer with always is kept, for every tool that asks the same question`() = runTest {
        val engine = engine()
        val question = asked(engine.say("בראשית כג"))
        assertEquals("בפרדס או בספריא?", question.question)
        assertEquals(listOf("בפרדס", "בספריא", "תמיד בפרדס"), question.suggestions)

        assertEquals("פתחתי את המקור. מעכשיו תמיד בפרדס.", done(engine.say("תמיד בפרדס")).say)
        assertEquals("פתחתי את המקור.", done(engine.say("בראשית כג")).say)
        // The other tool of the pack, and an engine that starts later.
        assertEquals("פתחתי את הדף.", done(engine().say("סנהדרין לז")).say)
        assertEquals(listOf("zayit://ref/Genesis.23", "zayit://ref/Genesis.23", "zayit://ref/Sanhedrin.37a"), opened())
    }

    @Test
    fun `an answer without always is for this request only, and a request may name another`() = runTest {
        val engine = engine()
        engine.say("בראשית כג")
        assertEquals("פתחתי את המקור.", done(engine.say("בפרדס")).say)
        asked(engine.say("בראשית כג"))
        engine.say("תמיד בפרדס")

        done(engine.say("בראשית כג בספריא"))
        assertEquals("https://sefaria/Genesis.23", opened().last())
        engine.say("בראשית כג")
        assertEquals("zayit://ref/Genesis.23", opened().last())
    }

    @Test
    fun `the name of an installed app answers the question, and does not open the app`() = runTest {
        val engine = engine()
        engine.say("בראשית כג")
        assertEquals("פתחתי את המקור.", done(engine.say("פרדס")).say)
        assertEquals(listOf("zayit://ref/Genesis.23"), opened())
        // With no question open it is the request it was.
        engine.say("פרדס")
        assertEquals("test.home", launcher.launched.last().packageName)
    }

    @Test
    fun `after an action the answer can be kept, changed and forgotten`() = runTest {
        val engine = engine()
        done(engine.say("בראשית כג בספריא"))
        assertEquals("מעכשיו תמיד בספריא.", done(engine.say("תמיד בספריא")).say)
        done(engine.say("בראשית כג"))
        assertEquals("מעכשיו תמיד בפרדס.", done(engine.say("מעכשיו תמיד בפרדס")).say)
        assertEquals("pardes", choices.get("test.sources/reader"))

        assertEquals("בסדר, אשאל בכל פעם.", done(engine.say("תשאלו אותי בכל פעם")).say)
        assertNull(choices.get("test.sources/reader"))
        asked(engine.say("בראשית כג"))
    }

    @Test
    fun `a kept answer is forgotten also when its action is no longer open`() = runTest {
        val engine = engine()
        choices.set("test.sources/reader", "pardes")
        done(engine.say("בראשית כג"))
        val later = engine.handle(Request("תשאל אותי כל פעם", now = NOW.plusHours(1)))
        assertEquals("בסדר, אשאל בכל פעם.", done(later).say)
        assertNull(choices.get("test.sources/reader"))
        // Nothing was kept or asked in this engine: the words mean nothing here.
        assertInstanceOf(Response.NotUnderstood::class.java, engine().say("תשאל אותי כל פעם"))
    }

    @Test
    fun `an answer that did not work is not kept, nor one that a pack update dropped`() = runTest {
        val engine = engine(RecordingLauncher(missing = setOf("test.pardes")))
        engine.say("בראשית כג")
        assertInstanceOf(Response.Failed::class.java, engine.say("תמיד בפרדס"))
        assertNull(choices.get("test.sources/reader"))

        choices.set("test.sources/reader", "another")
        asked(engine.say("בראשית כג"))
    }

    /** A phone on which opening a source waits for it to be unlocked ([PrivacyGate]). */
    private class Phone : PrivacyGate {
        var locked = true

        override fun isPrivate(id: String): Boolean = id == "source.book"

        override suspend fun isClosed(): Boolean = locked
    }

    private fun engine(phone: Phone) = DefaultAssistantEngine(
        recognizer,
        registry,
        emptyList(),
        launcher,
        options = EngineOptions(choices = choices, privacy = phone),
    )

    private fun held(response: Response) =
        assertEquals(PrivacyGate.LOCKED, assertInstanceOf(Response.Failed::class.java, response).reason)

    @Test
    fun `always on a locked phone is not kept, and is answered as usual once it is unlocked`() = runTest {
        val phone = Phone().apply { locked = false }
        val engine = engine(phone)
        asked(engine.say("בראשית כג"))

        phone.locked = true
        held(engine.say("תמיד בפרדס"))
        assertNull(choices.get("test.sources/reader"))
        assertEquals(emptyList<String?>(), opened())

        phone.locked = false
        assertEquals("פתחתי את המקור. מעכשיו תמיד בפרדס.", done(engine.say("תמיד בפרדס")).say)
        assertEquals("pardes", choices.get("test.sources/reader"))
        assertEquals(listOf("zayit://ref/Genesis.23"), opened())
    }

    @Test
    fun `a request that a locked phone holds back does not read the kept answer`() = runTest {
        val phone = Phone()
        val engine = engine(phone)
        choices.set("test.sources/reader", "pardes")
        held(engine.say("בראשית כג"))
        // Nothing was answered with it here, so these words are not about it.
        assertInstanceOf(Response.NotUnderstood::class.java, engine.say("תשאלו אותי בכל פעם"))
        assertEquals("pardes", choices.get("test.sources/reader"))

        phone.locked = false
        assertEquals("פתחתי את המקור.", done(engine.say("בראשית כג")).say)
    }
}

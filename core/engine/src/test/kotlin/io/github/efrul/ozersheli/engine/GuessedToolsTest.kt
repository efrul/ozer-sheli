package io.github.efrul.ozersheli.engine

import io.github.efrul.ozersheli.engine.EngineFixtures.NOW
import io.github.efrul.ozersheli.engine.EngineFixtures.interpretation
import io.github.efrul.ozersheli.nlu.CompoundInterpretation
import io.github.efrul.ozersheli.nlu.CompoundKind
import io.github.efrul.ozersheli.nlu.Guess
import io.github.efrul.ozersheli.nlu.InstalledApps
import io.github.efrul.ozersheli.nlu.Interpretation
import io.github.efrul.ozersheli.nlu.LikelyTool
import io.github.efrul.ozersheli.nlu.SlotType
import io.github.efrul.ozersheli.nlu.SlotValue
import io.github.efrul.ozersheli.nlu.Source
import io.github.efrul.ozersheli.nlu.Specificity
import io.github.efrul.ozersheli.nlu.ToolGuesser
import io.github.efrul.ozersheli.skills.InstalledPack
import io.github.efrul.ozersheli.skills.PackLoader
import io.github.efrul.ozersheli.skills.SkillRegistry
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalTime

/**
 * What the assistant does with tools that were guessed ([EngineOptions.guesser], docs/nlu/learned-layer.md §4): it
 * offers them, asks instead of running when the guess is sure of another tool, and never runs a guess.
 */
class GuessedToolsTest {
    private val more = PackLoader.parsePack(
        """
        format: ozer-pack/1
        id: test.more
        version: 1.0.0
        engine: ">=0.1.0"
        name: { he: "עוד כלים" }
        category: tools
        lists:
          switch:
            - { id: wifi, he: [וויפי] }
        tools:
          - id: setting.toggle
            name: { he: "החלפת מצב" }
            params:
              setting: { type: enum, list: switch, required: true, ask: { he: "מה להחליף?" } }
            run: { intent: { action: android.settings.WIFI_SETTINGS } }
            say: { he: "פתחתי" }
          - id: web.search
            name: { he: "חיפוש ברשת" }
            params:
              query: { type: text, required: true, ask: { he: "מה לחפש?" } }
            run: { intent: { action: android.intent.action.WEB_SEARCH, extras: { query: "{query}" } } }
            say: { he: "פתחתי חיפוש: {query}" }
          - id: apps.open
            name: { he: "פתיחת אפליקציה" }
            params:
              app: { type: app, required: true }
            run: { intent: { action: android.intent.action.MAIN } }
            say: { he: "פתחתי את {app}" }
          - id: phone.emergency
            name: { he: "חיוג לחירום" }
            params:
              service: { type: text, required: true }
            run: { intent: { action: android.intent.action.DIAL } }
            say: { he: "חייגתי" }
        """.trimIndent(),
    ).let { parsed ->
        check(parsed.issues.isEmpty()) { parsed.issues.joinToString("\n") { it.format() } }
        parsed.pack!!
    }

    private val torch = FakeBuiltin("torch.set")
    private val notes = FakeBuiltin("notes.create")
    private val atTime = FakeBuiltin("trigger.time.at") { BuiltinResult(data = mapOf("text" to "ב-07:00")) }
    private val launcher = RecordingLauncher()
    private val saved = mutableListOf<Plan>()

    private val on = SlotValue.Enum("on", "תדליק")
    private val milk = SlotValue.Text("לקנות חלב")

    private val atSeven = CompoundInterpretation(
        CompoundKind.AUTOMATION,
        trigger = interpretation("trigger.time.at", "time" to SlotValue.Time(LocalTime.of(7, 0), "בשבע")),
        steps = listOf(interpretation("notes.create", "text" to SlotValue.Text("פגישה"))),
        score = 0.9,
    )

    /** Something to do with milk, and then the torch, said as [next]. */
    private fun several(first: String, next: String, score: Double) = CompoundInterpretation(
        CompoundKind.IMMEDIATE,
        steps = listOf(
            interpretation(first, (if (first == "web.search") "query" else "text") to milk),
            interpretation("torch.set", "state" to on, score = 1.0),
        ),
        score = score,
        said = listOf("חלב", next),
    )

    private val recognizer = TableRecognizer(
        single = mapOf(
            "תדליק את הפנס" to listOf(interpretation("torch.set", "state" to on)),
            "תרשום לקנות חלב" to listOf(
                interpretation("notes.create", "text" to milk, score = 0.8),
                interpretation("lists.add", "item" to milk, score = 0.75),
            ),
            "אפשר להאיר פה" to listOf(
                interpretation("torch.set", "state" to on, score = 0.78)
                    .copy(specificity = Specificity(typedSlots = 1, literalWords = 1)),
            ),
            "תדליקו פנס" to listOf(
                interpretation("torch.set", "state" to on, score = 1.0)
                    .copy(specificity = Specificity(typedSlots = 1, literalWords = 1, whole = true)),
            ),
            "תזכיר לי לקנות חלב" to listOf(
                Interpretation("reminders.create", mapOf("text" to milk), 0.92, missing = listOf("when")),
            ),
            "תפתח את פנס" to listOf(interpretation("apps.open", "app" to SlotValue.Entity(SlotType.APP, "פנס"))),
            "פנסס" to listOf(interpretation("apps.open", "app" to SlotValue.Entity(SlotType.APP, "פנס"), score = 0.7)),
            "תרשום לקנות חלב בשמונה" to listOf(
                interpretation("notes.create", "text" to milk, score = 0.8).copy(unparsed = listOf("בשמונה")),
            ),
            "תרשום מה זה פלא יועץ" to listOf(
                interpretation("notes.create", "text" to SlotValue.Text("מה זה פלא יועץ")),
                interpretation("web.search", "query" to SlotValue.Text("פלא יועץ"), score = 0.8),
            ),
            "כמה חלב" to listOf(
                interpretation("web.search", "query" to milk, score = 0.7).copy(specificity = Specificity(1, 0, 1)),
                interpretation("notes.create", "text" to milk, score = 0.68),
            ),
            "תרשום ששכחתי חלב ותדליק את הפנס" to listOf(
                interpretation("notes.create", "text" to SlotValue.Text("שכחתי חלב ותדליק את הפנס"), score = 0.98),
            ),
            "תזכיר לי מחר לקנות חלב ולהדליק את הפנס" to listOf(
                interpretation("notes.create", "text" to SlotValue.Text("לקנות חלב ולהדליק את הפנס"), score = 0.98),
            ),
            "תחפש חלב על 30 ותדליק את הפנס" to listOf(
                interpretation("web.search", "query" to SlotValue.Text("חלב"), score = 0.88),
            ),
            "תתקשר למשטרה" to listOf(interpretation("phone.emergency", "service" to SlotValue.Text("100"))),
        ),
        compound = mapOf(
            "תרשום ששכחתי חלב ותדליק את הפנס" to several("notes.create", "תדליק את הפנס", 0.94),
            "תזכיר לי מחר לקנות חלב ולהדליק את הפנס" to several("notes.create", "להדליק את הפנס", 0.94),
            "תחפש חלב על 30 ותדליק את הפנס" to several("web.search", "תדליק את הפנס", 0.93),
            "מה קורה אם אין חלב" to CompoundInterpretation(
                CompoundKind.IMMEDIATE,
                steps = listOf(Interpretation("notes.create", emptyMap(), 0.7, missing = listOf("text"))),
                score = 0.75,
                marked = true,
            ),
            "תרשום פגישה מחר בשבע" to atSeven,
            "כשהשעה שבע תרשום פגישה" to atSeven.copy(marked = true),
        ),
        guessed = mapOf(
            "אני חייבת לקום בשש" to listOf(
                interpretation("alarm.set", "time" to SlotValue.Time(LocalTime.of(6, 0), "בשש")),
                Interpretation("reminders.create", emptyMap(), 0.0, missing = listOf("text", "when")),
            ),
            "תרשום לקנות חלב" to listOf(
                Interpretation("setting.toggle", emptyMap(), 0.0, Source.MODEL, missing = listOf("setting")),
            ),
        ),
    )

    private var guess = Guess.NOTHING
    private var apps = InstalledApps.NONE
    private var gate: PrivacyGate? = null

    private fun likely(vararg tools: Pair<String, Double>) = Guess(tools.map { LikelyTool(it.first, it.second) }, 0.0)

    private fun engine(guesser: ToolGuesser? = ToolGuesser { guess }, recognizer: TableRecognizer = this.recognizer) =
        DefaultAssistantEngine(
            recognizer,
            SkillRegistry.build(
                listOf(InstalledPack(EngineFixtures.pack), InstalledPack(more)),
                builtins = EngineFixtures.specs,
            ),
            listOf(torch, notes, atTime),
            launcher,
            options = EngineOptions(guesser = guesser, apps = {
                apps
            }, privacy = gate, automations = { saved.add(it) }),
        )

    private fun request(text: String, vararg alternatives: String) =
        Request(text, alternatives = alternatives.toList(), now = NOW)

    private suspend fun offered(engine: AssistantEngine, request: Request): List<String> =
        assertInstanceOf(Response.DidYouMean::class.java, engine.handle(request)).options.map { it.toolId }

    @Test
    fun `a request that no sentence reads offers what it may be about`() = runTest {
        guess = likely("alarm.set" to 0.6, "reminders.create" to 0.2, "torch.set" to 0.05, "notes.create" to 0.01)
        val engine = engine()
        val asked = assertInstanceOf(Response.DidYouMean::class.java, engine.handle(request("אני חייבת לקום בשש")))
        assertEquals(listOf("alarm.set", "reminders.create", "torch.set"), asked.options.map { it.toolId })
        // The value that was said is on the button, and in the alarm.
        assertEquals("שעון מעורר: 06:00", asked.options.first().label)
        assertTrue(launcher.launched.isEmpty())
        val done = engine.handle(Request(asked.options.first().text, tool = "alarm.set", now = NOW))
        assertEquals("כיוונתי שעון מעורר ל-06:00", assertInstanceOf(Response.Done::class.java, done).say)
    }

    @Test
    fun `the meaning of a request is told without doing or remembering anything`() = runTest {
        guess = likely("alarm.set" to 0.6, "reminders.create" to 0.2)
        val engine = engine()
        val asked = engine.meaning("אני חייבת לקום בשש")!!
        assertEquals(Meaning.Does.ASK, asked.does)
        assertEquals(listOf("שעון מעורר: 06:00", "תזכורת חדשה"), asked.readings.map { it.summary })
        guess = Guess.NOTHING
        assertEquals(Meaning(Meaning.Does.ASK, emptyList()), engine.meaning("אבגדה"))
        val call = engine.meaning("תתקשר למשטרה")!!
        assertEquals(Meaning.Does.RUN to "phone.emergency", call.does to call.readings.single().toolId)
        assertEquals(Meaning.Does.SEVERAL, engine.meaning("כשהשעה שבע תרשום פגישה")!!.does)
        assertTrue(launcher.launched.isEmpty() && saved.isEmpty())
        assertNull(engine.lastUnderstood())
        // Nothing was asked, so that "כן" answers nothing.
        assertInstanceOf(Response.NotUnderstood::class.java, engine.handle(request("כן")))
    }

    @Test
    fun `what a guessed tool lacks is asked for once it is chosen`() = runTest {
        guess = likely("reminders.create" to 0.7, "alarm.set" to 0.2)
        val engine = engine()
        val asked = assertInstanceOf(Response.DidYouMean::class.java, engine.handle(request("אני חייבת לקום בשש")))
        assertEquals("תזכורת חדשה", asked.options.first().label)
        val question = engine.handle(Request(asked.options.first().text, tool = "reminders.create", now = NOW))
        assertEquals("על מה להזכיר?", assertInstanceOf(Response.NeedsInput::class.java, question).question)
    }

    @Test
    fun `one likely tool is asked about, and runs on yes`() = runTest {
        guess = likely("torch.set" to 0.97, "alarm.set" to 0.01)
        val engine = engine()
        val asked = assertInstanceOf(Response.NeedsConfirmation::class.java, engine.handle(request("חשוך לי פה")))
        assertEquals("התכוונתם לזה: פנס: תדליק?", asked.summary)
        assertTrue(torch.calls.isEmpty())
        assertInstanceOf(Response.Done::class.java, engine.handle(request("כן")))
        assertEquals(1, torch.calls.size)
    }

    @Test
    fun `a guess that is not sure of anything is not offered`() = runTest {
        guess = likely("torch.set" to 0.19, "alarm.set" to 0.1)
        assertInstanceOf(Response.NotUnderstood::class.java, engine().handle(request("קר לי")))
        guess = Guess.NOTHING
        assertInstanceOf(Response.NotUnderstood::class.java, engine().handle(request("קר לי")))
        assertInstanceOf(Response.NotUnderstood::class.java, engine(guesser = null).handle(request("קר לי")))
    }

    @Test
    fun `a weak reading that the guess finds unlikely was not understood`() = runTest {
        guess = likely("torch.set" to 0.1, "notes.create" to 0.001, "lists.add" to 0.001, "apps.open" to 0.001)
        assertInstanceOf(Response.NotUnderstood::class.java, engine().handle(request("תרשום לקנות חלב")))
        assertEquals(
            listOf("notes.create", "lists.add"),
            offered(engine(guesser = null), request("תרשום לקנות חלב")),
        )
        // A name of this device is not among the words that it knows.
        assertInstanceOf(Response.NotUnderstood::class.java, engine().handle(request("פנסס")))
        apps = InstalledApps(listOf("פנס"))
        val asked = assertInstanceOf(Response.NeedsConfirmation::class.java, engine().handle(request("פנסס")))
        assertEquals("התכוונתם לזה: פתיחת אפליקציה: פנס?", asked.summary)
    }

    @Test
    fun `the guess leads the readings that do not run`() = runTest {
        guess = likely("reminders.create" to 0.5, "lists.add" to 0.2, "notes.create" to 0.1)
        assertEquals(
            listOf("reminders.create", "notes.create", "lists.add"),
            offered(engine(), request("תרשום לקנות חלב")),
        )
        // A reading that the guess finds unlikely is offered only as the first of them.
        guess = likely("reminders.create" to 0.5, "torch.set" to 0.2, "notes.create" to 0.01, "lists.add" to 0.01)
        assertEquals(
            listOf("reminders.create", "notes.create", "torch.set"),
            offered(engine(), request("תרשום לקנות חלב")),
        )
        guess = likely("torch.set" to 0.1)
        assertEquals(listOf("notes.create", "lists.add"), offered(engine(), request("תרשום לקנות חלב")))
    }

    @Test
    fun `a guess that says nothing of which one it is about is offered last`() = runTest {
        // "החלפת מצב" of nothing that was said, and two that say what to write down.
        guess = likely("setting.toggle" to 0.6, "notes.create" to 0.3, "lists.add" to 0.1)
        assertEquals(
            listOf("notes.create", "lists.add", "setting.toggle"),
            offered(engine(), request("תרשום לקנות חלב")),
        )
    }

    @Test
    fun `a tool that would run is asked about when the guess is sure of another`() = runTest {
        guess = likely("web.search" to 0.95, "notes.create" to 0.03)
        assertEquals(listOf("web.search", "torch.set"), offered(engine(), request("תדליק את הפנס")))
        assertTrue(torch.calls.isEmpty())
        guess = likely("web.search" to 0.85)
        assertInstanceOf(Response.Done::class.java, engine().handle(request("תדליק את הפנס")))
        guess = likely("torch.set" to 0.95)
        assertInstanceOf(Response.Done::class.java, engine().handle(request("תדליק את הפנס")))
        assertEquals(2, torch.calls.size)
        // A question about what is missing counts as running it.
        guess = likely("web.search" to 0.95)
        assertEquals(listOf("web.search", "reminders.create"), offered(engine(), request("תזכיר לי לקנות חלב")))
    }

    @Test
    fun `what the rules are not sure of runs when the guess is sure of the same`() = runTest {
        val understood = "כמה חלב"
        suspend fun does(request: String = understood, recognizer: TableRecognizer = this@GuessedToolsTest.recognizer) =
            engine(recognizer = recognizer).meaning(request)!!.let { it.does to it.readings.first().toolId }
        guess = likely("web.search" to 0.8)
        assertEquals(Meaning.Does.ASK to "web.search", does())
        guess = likely("web.search" to 0.95)
        assertEquals(Meaning.Does.RUN to "web.search", does())
        val read = interpretation("web.search", "query" to milk, score = 0.7).copy(specificity = Specificity(1, 0, 1))
        val unsure = listOf(
            // A word that may make it another request, and a value that went nowhere.
            read.copy(strange = listOf("בסלון")),
            read.copy(unparsed = listOf("בשמונה")),
        )
        for (reading in unsure) {
            val one = TableRecognizer(single = mapOf(understood to listOf(reading)))
            assertEquals(Meaning.Does.ASK, does(recognizer = one).first, "$reading")
        }
    }

    @Test
    fun `a request after a clear one is done too`() = runTest {
        guess = Guess.NOTHING
        suspend fun does(text: String) = engine().meaning(text)!!.readings.map { it.toolId }
        // It was left out, or fell into the note.
        assertEquals(listOf("web.search", "torch.set"), does("תחפש חלב על 30 ותדליק את הפנס"))
        assertEquals(listOf("notes.create", "torch.set"), does("תרשום ששכחתי חלב ותדליק את הפנס"))
        // Two things to write down in one.
        assertEquals(listOf("notes.create"), does("תזכיר לי מחר לקנות חלב ולהדליק את הפנס"))
    }

    @Test
    fun `what the rules read for the tool that the guess has is offered with it`() = runTest {
        guess = likely("web.search" to 0.95)
        val asked = engine().handle(request("תרשום מה זה פלא יועץ"))
        val labels = assertInstanceOf(Response.DidYouMean::class.java, asked).options.map { it.label }
        assertEquals(listOf("חיפוש ברשת: פלא יועץ", "פתק חדש: מה זה פלא יועץ"), labels)
    }

    /** From the owner's use (2026-12-22): "ניגון לפי שם" after the question played a song called "פי שם". */
    @Test
    fun `an option is picked by its name, and with another value`() = runTest {
        guess = likely("web.search" to 0.5)
        suspend fun answer(reply: String): Response {
            val engine = engine()
            assertEquals(listOf("web.search", "notes.create", "lists.add"), offered(engine, request("תרשום לקנות חלב")))
            return engine.handle(request(reply))
        }
        assertEquals("רשמתי: לקנות חלב", assertInstanceOf(Response.Done::class.java, answer("פתק חדש")).say)
        assertEquals(
            "פתחתי חיפוש: תרשום לקנות חלב",
            assertInstanceOf(Response.Done::class.java, answer("חיפוש ברשת.")).say,
        )
        val other = answer("אז חיפוש ברשת מתכון לעוגה")
        assertEquals("פתחתי חיפוש: מתכון לעוגה", assertInstanceOf(Response.Done::class.java, other).say)
        // Words that only start like a name are a request of their own.
        assertInstanceOf(Response.Done::class.java, answer("תדליק את הפנס"))
        assertEquals(1, torch.calls.size)
    }

    @Test
    fun `the one option that is asked about is confirmed by its name`() = runTest {
        apps = InstalledApps(listOf("פנס"))
        val engine = engine()
        assertInstanceOf(Response.NeedsConfirmation::class.java, engine.handle(request("פנסס")))
        assertEquals(
            "פתחתי את פנס",
            assertInstanceOf(Response.Done::class.java, engine.handle(request("פתיחת אפליקציה"))).say,
        )
    }

    @Test
    fun `a tool that would run is asked about when the guess is sure that none fits`() = runTest {
        guess = likely("torch.set" to 0.001, "notes.create" to 0.001, "reminders.create" to 0.001).copy(none = 0.95)
        val engine = engine()
        val asked = assertInstanceOf(Response.NeedsConfirmation::class.java, engine.handle(request("תדליק את הפנס")))
        assertEquals("התכוונתם לזה: פנס: תדליק?", asked.summary)
        assertTrue(torch.calls.isEmpty())
        assertInstanceOf(Response.Done::class.java, engine.handle(request("כן")))
        assertEquals(1, torch.calls.size)
        guess = guess.copy(none = 0.85)
        assertInstanceOf(Response.Done::class.java, engine().handle(request("תדליק את הפנס")))
        // Between another tool and none, it is still not this one.
        guess = likely("web.search" to 0.5, "torch.set" to 0.01).copy(none = 0.45)
        assertEquals(listOf("web.search", "torch.set"), offered(engine(), request("תדליק את הפנס")))
        // It does not know this tool: its pack was just installed, and is still being learned.
        guess = likely("notes.create" to 0.001).copy(none = 0.95)
        assertInstanceOf(Response.Done::class.java, engine().handle(request("תדליק את הפנס")))
        assertEquals(3, torch.calls.size)
    }

    @Test
    fun `a reading that was not sure runs when the guess is sure of it too`() = runTest {
        assertInstanceOf(Response.NeedsConfirmation::class.java, engine().handle(request("אפשר להאיר פה")))
        guess = likely("torch.set" to 0.97)
        assertInstanceOf(Response.Done::class.java, engine().handle(request("אפשר להאיר פה")))
        assertEquals(1, torch.calls.size)
    }

    @Test
    fun `a whole sentence of a tool is not doubted`() = runTest {
        guess = likely("web.search" to 0.99)
        assertInstanceOf(Response.Done::class.java, engine().handle(request("תדליקו פנס")))
    }

    @Test
    fun `a call to an emergency service is never held back by a guess`() = runTest {
        guess = likely("torch.set" to 0.99, "phone.emergency" to 0.01)
        assertInstanceOf(Response.Done::class.java, engine().handle(request("תתקשר למשטרה")))
        guess = likely("phone.emergency" to 0.01).copy(none = 0.99)
        assertInstanceOf(Response.Done::class.java, engine().handle(request("תתקשר למשטרה")))
        assertEquals(2, launcher.launched.size)
    }

    @Test
    fun `a tool is not doubted because of another one of its pack`() = runTest {
        guess = likely("alarm.set" to 0.99)
        assertInstanceOf(Response.Done::class.java, engine().handle(request("תדליק את הפנס")))
        assertInstanceOf(Response.NeedsInput::class.java, engine().handle(request("תזכיר לי לקנות חלב")))
    }

    @Test
    fun `a name of this device is not doubted`() = runTest {
        guess = likely("torch.set" to 0.99)
        apps = InstalledApps(listOf("פנס"))
        assertInstanceOf(Response.Done::class.java, engine().handle(request("תפתח את פנס")))
        guess = likely("apps.open" to 0.01).copy(none = 0.99)
        assertInstanceOf(Response.Done::class.java, engine().handle(request("תפתח את פנס")))
        guess = likely("torch.set" to 0.99)
        apps = InstalledApps(listOf("וייז"))
        assertEquals(listOf("torch.set", "apps.open"), offered(engine(), request("תפתח את פנס")))
    }

    @Test
    fun `an emergency call and a tool that is not installed are never guessed`() = runTest {
        guess = likely("phone.emergency" to 0.9, "torch.set" to 0.05)
        assertInstanceOf(Response.NotUnderstood::class.java, engine().handle(request("תקריאו לי")))
        assertInstanceOf(Response.Done::class.java, engine().handle(request("תדליק את הפנס")))
        guess = likely("no.such.tool" to 0.95, "notes.create" to 0.04)
        assertInstanceOf(Response.Done::class.java, engine().handle(request("תדליק את הפנס")))
    }

    @Test
    fun `a question for the web is searched as it was asked`() = runTest {
        guess = likely("web.search" to 0.9, "notes.create" to 0.05)
        val engine = engine()
        val asked = assertInstanceOf(Response.DidYouMean::class.java, engine.handle(request("כמה גבוה החרמון")))
        assertEquals("חיפוש ברשת: כמה גבוה החרמון", asked.options.first().label)
        engine.handle(Request("כמה גבוה החרמון", tool = "web.search", now = NOW))
        assertEquals(ExtraValue.Str("כמה גבוה החרמון"), launcher.launched.single().extras["query"])
    }

    @Test
    fun `a value that went into no slot is asked about only when the tool is the right one`() = runTest {
        val text = "תרשום לקנות חלב בשמונה"
        guess = likely("notes.create" to 0.6, "reminders.create" to 0.3)
        assertInstanceOf(Response.NeedsConfirmation::class.java, engine().handle(request(text)))
            .also { assertTrue("אבל לא את" in it.summary, it.summary) }
        guess = likely("notes.create" to 0.01).copy(none = 0.98)
        assertInstanceOf(Response.NeedsConfirmation::class.java, engine().handle(request(text)))
            .also { assertTrue("אבל לא את" in it.summary, it.summary) }
        guess = likely("reminders.create" to 0.6, "notes.create" to 0.3)
        assertEquals(listOf("reminders.create", "notes.create"), offered(engine(), request(text)))
    }

    @Test
    fun `parts that lack something are one other request when the guess is sure of it`() = runTest {
        val text = "מה קורה אם אין חלב"
        guess = likely("web.search" to 0.95, "notes.create" to 0.01)
        val asked = assertInstanceOf(Response.NeedsConfirmation::class.java, engine().handle(request(text)))
        assertEquals("התכוונתם לזה: חיפוש ברשת: מה קורה אם אין חלב?", asked.summary)
        // Another tool of the same pack is another one too: the parts say nothing as they are.
        guess = likely("torch.set" to 0.95)
        assertInstanceOf(Response.NeedsConfirmation::class.java, engine().handle(request(text)))
        // Not sure of it, sure of the very part that lacks something, sure that nothing fits, or with no guess at all.
        val guesses = listOf(
            likely("web.search" to 0.6, "notes.create" to 0.3),
            likely("notes.create" to 0.95),
            likely("notes.create" to 0.01).copy(none = 0.98),
        )
        for (one in guesses) {
            guess = one
            val answer = assertInstanceOf(Response.NotUnderstood::class.java, engine().handle(request(text)))
            assertEquals(Texts.PARTS_MISSING, answer.say)
        }
        assertInstanceOf(Response.NotUnderstood::class.java, engine(guesser = null).handle(request(text)))
    }

    @Test
    fun `an hour makes no automation of a request that the guess is sure is another`() = runTest {
        val text = "תרשום פגישה מחר בשבע"
        guess = likely("web.search" to 0.95, "notes.create" to 0.01)
        val asked = assertInstanceOf(Response.NeedsConfirmation::class.java, engine().handle(request(text)))
        assertEquals("התכוונתם לזה: חיפוש ברשת: $text?", asked.summary)
        assertTrue(saved.isEmpty())
        // With a word that makes it one it is an automation, and so it is when the guess agrees, is not sure, or is sure
        // of another tool of that pack.
        engine().run {
            handle(request("כשהשעה שבע תרשום פגישה"))
            handle(request("כן"))
        }
        for (one in listOf(likely("notes.create" to 0.95), likely("web.search" to 0.7), likely("alarm.set" to 0.95))) {
            guess = one
            val engine = engine()
            engine.handle(request(text))
            engine.handle(request("כן"))
        }
        assertEquals(4, saved.size)
        assertEquals(setOf(listOf("notes.create")), saved.map { plan -> plan.steps.map { it.call } }.toSet())
    }

    @Test
    fun `a step that the guess has too, by its own words, waits for the hour`() = runTest {
        val whole = "תרשום פגישה מחר בשבע"
        val guesser = ToolGuesser { text ->
            if (text == whole) likely("web.search" to 0.95) else likely("notes.create" to 0.6)
        }
        val known = TableRecognizer(emptyMap(), mapOf(whole to atSeven.copy(said = listOf("תרשום פגישה"))))
        val asked = engine(guesser, known).handle(request(whole))
        val summary = assertInstanceOf(Response.NeedsConfirmation::class.java, asked).summary
        assertTrue("לשמור אוטומציה?" in summary, summary)
    }

    @Test
    fun `a weak part that the guess does not have by its words is no part`() = runTest {
        val text = "בעוד חמש דקות לבדוק את האורז"
        val weak = interpretation("torch.set", "state" to on, score = 0.67)
        val parts = CompoundInterpretation(
            CompoundKind.IMMEDIATE,
            steps = listOf(interpretation("notes.create", "text" to milk), weak),
            score = 0.7,
            said = listOf("בעוד חמש דקות", "לבדוק את האורז"),
        )
        val known = TableRecognizer(emptyMap(), mapOf(text to parts))
        val other = ToolGuesser { said -> likely((if (said == text) "web.search" else "apps.open") to 0.8) }
        assertEquals(listOf("web.search"), engine(other, known).meaning(text).readings.map { it.toolId })
        // Its own words are the torch to the guess too, or there is no guess: the parts are offered.
        val same = ToolGuesser { said -> if (said == text) likely("web.search" to 0.5) else likely("torch.set" to 0.9) }
        for (guesser in listOf(same, null)) {
            assertEquals(Meaning.Does.SEVERAL, engine(guesser, known).meaning(text).does)
        }
    }

    @Test
    fun `parts are not offered instead of the one request that both readings have`() = runTest {
        val text = "שיהיה פה אור, תדליק את הפנס"
        val parts = CompoundInterpretation(
            CompoundKind.IMMEDIATE,
            steps = listOf(
                interpretation("web.search", "query" to SlotValue.Text("פה אור"), score = 0.62),
                interpretation("torch.set", "state" to on, score = 1.0),
            ),
            score = 0.76,
            said = listOf("שיהיה פה אור", "תדליק את הפנס"),
        )
        val one = interpretation("torch.set", "state" to on, score = 0.67)
        val known = TableRecognizer(mapOf(text to listOf(one)), mapOf(text to parts))
        guess = likely("torch.set" to 0.99)
        val meaning = engine(recognizer = known).meaning(text)
        assertEquals(listOf("torch.set"), meaning.readings.map { it.toolId })
    }

    @Test
    fun `the speech hypothesis that is the most like a request is offered`() = runTest {
        val guesser = ToolGuesser { text ->
            if (text == "אני חייבת לקום בשש") likely("alarm.set" to 0.9) else likely("torch.set" to 0.3)
        }
        val answer = engine(guesser).handle(request("אני חייבת לקנות גש", "אני חייבת לקום בשש"))
        val asked = assertInstanceOf(Response.NeedsConfirmation::class.java, answer)
        assertEquals("התכוונתם לזה: שעון מעורר: 06:00?", asked.summary)
    }

    @Test
    fun `on a locked phone nothing private is offered alone`() = runTest {
        gate = object : PrivacyGate {
            override fun isPrivate(id: String) = id.startsWith("notes") || id.startsWith("reminders")

            override suspend fun isClosed() = true
        }
        guess = likely("notes.create" to 0.6, "reminders.create" to 0.3)
        val answer = assertInstanceOf(Response.Failed::class.java, engine().handle(request("שלא אשכח חלב")))
        assertEquals(PrivacyGate.LOCKED, answer.reason)
        guess = likely("notes.create" to 0.6, "torch.set" to 0.3)
        assertInstanceOf(Response.DidYouMean::class.java, engine().handle(request("שלא אשכח חלב")))
    }

    @Test
    fun `chosen after the choice is gone, the values that were said are kept`() = runTest {
        guess = likely("alarm.set" to 0.6, "reminders.create" to 0.2)
        val engine = engine()
        engine.handle(request("אני חייבת לקום בשש"))
        val later = NOW.plusMinutes(10)
        val done = engine.handle(Request("אני חייבת לקום בשש", tool = "alarm.set", now = later))
        assertEquals("כיוונתי שעון מעורר ל-06:00", assertInstanceOf(Response.Done::class.java, done).say)
    }
}

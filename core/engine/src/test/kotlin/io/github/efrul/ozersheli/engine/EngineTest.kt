package io.github.efrul.ozersheli.engine

import io.github.efrul.ozersheli.engine.EngineFixtures.NOW
import io.github.efrul.ozersheli.engine.EngineFixtures.interpretation
import io.github.efrul.ozersheli.nlu.CompoundInterpretation
import io.github.efrul.ozersheli.nlu.CompoundKind
import io.github.efrul.ozersheli.nlu.InstalledApps
import io.github.efrul.ozersheli.nlu.IntentKind
import io.github.efrul.ozersheli.nlu.Interpretation
import io.github.efrul.ozersheli.nlu.RecognitionContext
import io.github.efrul.ozersheli.nlu.Recognizer
import io.github.efrul.ozersheli.nlu.Repeat
import io.github.efrul.ozersheli.nlu.SaidCalendar
import io.github.efrul.ozersheli.nlu.SlotType
import io.github.efrul.ozersheli.nlu.SlotValue
import io.github.efrul.ozersheli.nlu.Specificity
import io.github.efrul.ozersheli.skills.LocalizedText
import io.github.efrul.ozersheli.skills.ParamSpec
import io.github.efrul.ozersheli.skills.ParamType
import io.github.efrul.ozersheli.skills.TimePrefer
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.concurrent.Executors

class EngineTest {
    private val zone = ZoneId.of("Asia/Jerusalem")
    private val clock = Clock.fixed(NOW.atZone(zone).toInstant(), zone)
    private val notes = FakeBuiltin("notes.create")
    private val reminders = FakeBuiltin("reminders.create") { BuiltinResult(undo = {}) }
    private var torchState = "off"
    private val torch = FakeBuiltin("torch.set") { args ->
        val before = torchState
        torchState = args["state"].toString()
        BuiltinResult(undo = { torchState = before })
    }
    private val sms = FakeBuiltin("sms.send")
    private val arrive = FakeBuiltin("trigger.location.arrive")
    private val charged = FakeBuiltin("trigger.charged") { args ->
        val text = if (args["state"] == "full") "כשהסוללה מתמלאת" else "כשמחברים את הטלפון לטעינה"
        BuiltinResult(data = mapOf("watch" to "power", "text" to text))
    }
    private val launcher = RecordingLauncher()

    private val on = SlotValue.Enum("on", "תדליק")
    private val milk = SlotValue.Text("לקנות חלב")
    private val tomorrowAtEight = SlotValue.DateTime(LocalDateTime.of(2026, 12, 17, 8, 0), "מחר בשמונה")

    private fun tomorrowAt(hour: Int, text: String) = SlotValue.DateTime(LocalDateTime.of(2026, 12, 17, hour, 0), text)

    private val single = mapOf(
        "תרשום פתק לקנות חלב" to listOf(interpretation("notes.create", "text" to milk)),
        "תזכיר לי לקנות חלב" to listOf(
            Interpretation("reminders.create", mapOf("text" to milk), 0.92, missing = listOf("when")),
        ),
        "תזכיר לי לקנות חלב מחר בשמונה" to listOf(
            interpretation("reminders.create", "text" to milk, "when" to tomorrowAtEight),
        ),
        "תזכיר לי לקנות חלב מחר בשמונה בערב" to listOf(
            interpretation("reminders.create", "text" to milk, "when" to tomorrowAt(20, "מחר בשמונה בערב")),
        ),
        "תזכיר לי מחר בערב לקנות חלב" to listOf(
            interpretation("reminders.create", "text" to milk, "when" to tomorrowAt(19, "מחר בערב")),
        ),
        "תכוון שעון מעורר" to listOf(Interpretation("alarm.set", emptyMap(), 0.93, missing = listOf("time"))),
        "תדליק את הפנס" to listOf(interpretation("torch.set", "state" to on)),
        "תדליק" to listOf(
            interpretation("torch.set", "state" to on, score = 0.75),
            interpretation("notes.create", "text" to SlotValue.Text("תדליק"), score = 0.7),
        ),
        "פנס" to listOf(interpretation("torch.set", score = 0.7)),
        "תדליק את הפנס לחמש דקות" to listOf(
            Interpretation("torch.set", mapOf("state" to on), 0.95, unparsed = listOf("לחמש דקות")),
        ),
        "קרוב" to listOf(
            interpretation("torch.set", "state" to on, score = 0.9),
            interpretation("notes.create", "text" to SlotValue.Text("קרוב"), score = 0.86),
        ),
        "חלש" to listOf(interpretation("notes.create", "text" to SlotValue.Text("חלש"), score = 0.4)),
        "תשלח לאבא שלום" to listOf(
            interpretation("sms.send", "number" to SlotValue.Text("0521234567"), "text" to SlotValue.Text("שלום")),
        ),
        "תשלח שלום" to listOf(
            interpretation(
                "sms.send",
                "number" to SlotValue.Text("0521234567"),
                "text" to SlotValue.Text("שלום"),
                score = 0.75,
            ),
            interpretation("notes.create", "text" to SlotValue.Text("תשלח שלום"), score = 0.7),
        ),
        "בטל את הפעולה" to listOf(interpretation("assistant.undo")),
        "לא תודה" to listOf(interpretation("assistant.undo", score = 0.65)),
        "מה אמרת" to listOf(interpretation("assistant.repeat")),
        "תנווט לדיזנגוף" to listOf(
            interpretation("navigate.to", "destination" to SlotValue.Entity(SlotType.PLACE, "דיזנגוף")),
        ),
    )

    private val sequence = CompoundInterpretation(
        kind = CompoundKind.IMMEDIATE,
        steps = listOf(
            interpretation("torch.set", "state" to on),
            interpretation("notes.create", "text" to milk),
        ),
        score = 0.9,
    )

    private val automation = CompoundInterpretation(
        kind = CompoundKind.AUTOMATION,
        trigger = interpretation(
            "trigger.location.arrive",
            "place" to SlotValue.Entity(SlotType.PLACE, "הבית"),
        ),
        steps = listOf(interpretation("torch.set", "state" to on)),
        score = 0.9,
    )

    private val recognizer = TableRecognizer(
        single,
        mapOf(
            "תדליק את הפנס ואז תרשום פתק לקנות חלב" to sequence,
            "כשאגיע הביתה תדליק את הפנס" to automation,
            "כשהטלפון נטען תדליק את הפנס" to automation.copy(trigger = interpretation("trigger.charged")),
            "כשהטלפון נטען תזכיר לי לנתק אותו" to automation.copy(
                trigger = interpretation("trigger.charged"),
                steps = listOf(interpretation("notes.create", "text" to SlotValue.Text("לנתק אותו"))),
            ),
        ),
    )

    private fun engine(
        options: EngineOptions = EngineOptions(),
        recognizer: Recognizer = this.recognizer,
        launcher: IntentLauncher = this.launcher,
        builtins: List<Builtin> = emptyList(),
        capabilities: CapabilityChecker = AllCapabilities,
    ) = DefaultAssistantEngine(
        recognizer,
        EngineFixtures.registry(),
        listOf(notes, reminders, torch, sms, contactsFinder(), arrive, charged) + builtins,
        launcher,
        capabilities,
        clock = clock,
        options = options,
    )

    private fun request(text: String, vararg alternatives: String, now: LocalDateTime = NOW) =
        Request(text, alternatives.toList(), now = now)

    /** Reading a request takes a phone a moment, and a screen that waits for it on its own thread stands still. */
    @Test
    fun `a request is read where the options say, and its tool runs where the call came from`() = runTest {
        val threads = mutableListOf<String>()
        val table = recognizer
        val watched = object : Recognizer {
            override fun recognize(text: String, context: RecognitionContext): List<Interpretation> =
                table.recognize(text, context).also { threads += Thread.currentThread().name }

            override fun recognizeCompound(text: String, context: RecognitionContext): CompoundInterpretation? =
                table.recognizeCompound(text, context).also { threads += Thread.currentThread().name }
        }
        val caller = Thread.currentThread()
        var ranOn: Thread? = null
        val note = object : Builtin {
            override val id = "notes.create"

            override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
                ranOn = Thread.currentThread()
                return BuiltinResult()
            }
        }
        Executors.newSingleThreadExecutor { Thread(it, "reading") }.asCoroutineDispatcher().use { background ->
            val engine = engine(EngineOptions(reading = background), watched, builtins = listOf(note))
            assertInstanceOf(Response.Done::class.java, engine.handle(request("תרשום פתק לקנות חלב")))
        }
        assertTrue(threads.isNotEmpty() && threads.all { it.startsWith("reading") }, threads.toString())
        assertSame(caller, ranOn)
    }

    @Test
    fun `a confident request runs and says what was done`() = runTest {
        val plans = mutableListOf<Plan>()
        val listener = object : InvocationListener {
            override fun onPlan(plan: Plan) {
                plans += plan
            }
        }
        val response = engine(EngineOptions(listener = listener)).handle(request("תרשום פתק לקנות חלב"))
        val done = assertInstanceOf(Response.Done::class.java, response)
        assertEquals(listOf("notes.create"), plans.single().steps.map { it.call })
        assertEquals("תרשום פתק לקנות חלב", plans.single().source?.utterance)
        assertEquals("רשמתי: לקנות חלב", done.say)
        assertEquals(mapOf("text" to "לקנות חלב"), notes.calls.single())
        assertEquals("פתק חדש", done.card?.title)
        assertEquals("notes.create", done.card?.toolId)
        assertFalse(done.undoable)
    }

    @Test
    fun `an action runs its plan as a request would, asks first for a sensitive tool, and can be undone`() = runTest {
        val engine = engine()
        val torchOn = Plan(listOf(PlanStep("s1", "torch.set", mapOf("state" to JsonPrimitive("on")))))
        assertInstanceOf(Response.Done::class.java, engine.run(torchOn, "פנס"))
        assertEquals("on", torchState)
        assertEquals(Understood("torch.set", "פנס", 1.0), engine.lastUnderstood())
        assertInstanceOf(Response.Done::class.java, engine.undo())
        assertEquals("off", torchState)

        val text = Plan(
            listOf(
                PlanStep(
                    "s1",
                    "sms.send",
                    mapOf("number" to JsonPrimitive("0500000000"), "text" to JsonPrimitive("בדרך")),
                ),
            ),
        )
        val asked = assertInstanceOf(Response.NeedsConfirmation::class.java, engine.run(text, "הודעה לדני"))
        assertTrue(sms.calls.isEmpty())
        engine.confirm(asked.token)
        assertEquals(1, sms.calls.size)
        assertInstanceOf(Response.Failed::class.java, engine.run(Plan(emptyList()), "ריק"))
    }

    /** "לשאול בכל פעם" (U45): what a step was made without is asked each time, before the approval and before any step runs. */
    @Test
    fun `an action asks for what its steps were made without`() = runTest {
        val engine = engine()
        val note = PlanStep("s2", "notes.create")
        val torchOn = PlanStep("s1", "torch.set", mapOf("state" to JsonPrimitive("on")))
        assertEquals(listOf("מה לרשום?"), engine.questions(PlanCall(note.call)))
        assertEquals(emptyList<String>(), engine.questions(PlanCall(torchOn.call, torchOn.args)))

        assertInstanceOf(AutomationCheck.Ok::class.java, engine.check(Plan(listOf(note)), listOf("פתק")))
        val plan = Plan(listOf(torchOn, note), options = PlanOptions(confirm = ConfirmOption.ALWAYS))
        val asked = assertInstanceOf(Response.NeedsInput::class.java, engine.run(plan, "פתק באור"))
        assertEquals("מה לרשום?", asked.question)
        assertEquals("off", torchState)
        val approve = assertInstanceOf(Response.NeedsConfirmation::class.java, engine.handle(Request("לקחת מטרייה")))
        assertTrue("לקחת מטרייה" in approve.summary, approve.summary)
        assertTrue(notes.calls.isEmpty())
        engine.confirm(approve.token)
        assertEquals("on", torchState)
        assertEquals("לקחת מטרייה", notes.calls.single()["text"])

        // The next time it asks again, and it can be let go.
        assertInstanceOf(Response.NeedsInput::class.java, engine.run(plan, "פתק באור"))
        assertInstanceOf(Response.Done::class.java, engine.handle(Request("ביטול")))
        assertEquals(1, notes.calls.size)
        assertInstanceOf(Response.NotUnderstood::class.java, engine.handle(Request("לקחת מטרייה")))
    }

    @Test
    fun `holds says whether a plan's conditions hold now, and runs no step`() = runTest {
        var friday = true
        val weekday = FakeBuiltin("condition.weekday") { BuiltinResult(data = mapOf("value" to friday)) }
        val engine = engine(builtins = listOf(weekday))
        val days = ConditionNode.Call(PlanCall("condition.weekday", mapOf("days" to JsonPrimitive("fri"))))
        val torchOn = PlanStep("s1", "torch.set", mapOf("state" to JsonPrimitive("on")))
        val plan = Plan(listOf(torchOn), conditions = days)
        assertEquals(true, engine.holds(plan))
        friday = false
        assertEquals(false, engine.holds(plan))
        assertEquals("off", torchState)
        assertEquals(true, engine.holds(Plan(emptyList())), "no conditions: always")
        val broken = FakeBuiltin("condition.weekday") { BuiltinResult.fail("no access") }
        assertEquals(null, engine(builtins = listOf(broken)).holds(plan), "could not be checked: no guess")
    }

    @Test
    fun `every request is read with the apps installed at the time`() = runTest {
        val recognizer = TableRecognizer(mapOf("תרשום פתק לקנות חלב" to listOf(interpretation("notes.create"))))
        var installed = InstalledApps(listOf("מחשבון"))
        val engine = engine(EngineOptions(apps = { installed }), recognizer)
        engine.handle(request("תרשום פתק לקנות חלב"))
        assertTrue(recognizer.contexts.isNotEmpty())
        assertTrue(recognizer.contexts.all { it.apps === installed })
        installed = InstalledApps(listOf("וייז"))
        recognizer.contexts.clear()
        engine.handle(request("תרשום פתק לקנות חלב"))
        assertTrue(recognizer.contexts.isNotEmpty())
        assertTrue(recognizer.contexts.all { it.apps === installed })
        // Without a source of apps, requests are read with none.
        recognizer.contexts.clear()
        engine(recognizer = recognizer).handle(request("תרשום פתק לקנות חלב"))
        assertTrue(recognizer.contexts.all { it.apps === InstalledApps.NONE })
    }

    @Test
    fun `a done request offers the follow-ups that would be understood`() = runTest {
        val engine = engine()
        val done = assertInstanceOf(
            Response.Done::class.java,
            engine.handle(request("תזכיר לי לקנות חלב מחר בשמונה")),
        )
        // "תזכיר לי לקנות חלב" lacks a time, so it is left out; a prefill is finished in the keyboard, so it stays.
        assertEquals(
            listOf(
                listOf("להזכיר גם בערב", "תזכיר לי מחר בערב לקנות חלב", false, "reminders.create"),
                listOf("עוד תזכורת", "תזכיר לי", true, null),
            ),
            done.followUps.map { listOf(it.label, it.text, it.prefill, it.toolId) },
        )
        // Already in the evening: the condition hides "להזכיר גם בערב".
        val evening = assertInstanceOf(
            Response.Done::class.java,
            engine.handle(request("תזכיר לי לקנות חלב מחר בשמונה בערב")),
        )
        assertEquals(listOf("עוד תזכורת"), evening.followUps.map { it.label })
        // A tool without follow-ups, and answers that are not results, have none.
        val note = assertInstanceOf(Response.Done::class.java, engine.handle(request("תרשום פתק לקנות חלב")))
        assertEquals(emptyList<FollowUp>(), note.followUps)
    }

    @Test
    fun `a missing value is asked for, and the answer completes the request`() = runTest {
        val engine = engine()
        val asked = assertInstanceOf(Response.NeedsInput::class.java, engine.handle(request("תזכיר לי לקנות חלב")))
        assertEquals("מתי להזכיר?", asked.question)
        assertEquals("when", asked.param)
        assertEquals(listOf("בעוד שעה", "מחר בבוקר"), asked.suggestions)
        assertTrue(reminders.calls.isEmpty())

        // The reply is recognized together with the request ("תזכיר לי לקנות חלב מחר בשמונה").
        val done = assertInstanceOf(Response.Done::class.java, engine.handle(request("מחר בשמונה")))
        assertEquals("כיוונתי תזכורת ל17 בדצמבר ב-08:00: לקנות חלב", done.say)
        assertEquals(mapOf("text" to "לקנות חלב", "when" to "2026-12-17T08:00"), reminders.calls.single())
        assertTrue(done.undoable)
    }

    @Test
    fun `replies the NLU does not understand go to the answer parser`() = runTest {
        val engine = engine()
        val asked = assertInstanceOf(Response.NeedsInput::class.java, engine.handle(request("תכוון שעון מעורר")))
        assertEquals("לאיזו שעה?", asked.question)

        val retry = assertInstanceOf(Response.NeedsInput::class.java, engine.handle(request("מתי שבא לך")))
        assertEquals("לא הבנתי. לאיזו שעה?", retry.question)

        val done = assertInstanceOf(Response.Done::class.java, engine.handle(request("7:30")))
        assertEquals("כיוונתי שעון מעורר ל-07:30", done.say)
        val intent = launcher.launched.single()
        assertEquals(ExtraValue.IntV(7), intent.extras["android.intent.extra.alarm.HOUR"])
        assertEquals(ExtraValue.IntV(30), intent.extras["android.intent.extra.alarm.MINUTES"])

        // Hebrew words are read as in a request: at 14:00, "בשבע וחצי" is the next 7:30.
        engine.handle(request("תכוון שעון מעורר"))
        val words = assertInstanceOf(Response.Done::class.java, engine.handle(request("בשבע וחצי")))
        assertEquals("כיוונתי שעון מעורר ל-19:30", words.say)
    }

    @Test
    fun `a question can be cancelled, replaced by a new request, or expire`() = runTest {
        val engine = engine()
        engine.handle(request("תזכיר לי לקנות חלב"))
        assertEquals(Response.Done("בסדר, ביטלתי."), engine.handle(request("עזבו")))

        engine.handle(request("תזכיר לי לקנות חלב"))
        val other = assertInstanceOf(Response.Done::class.java, engine.handle(request("תרשום פתק לקנות חלב")))
        assertEquals("רשמתי: לקנות חלב", other.say)
        assertTrue(reminders.calls.isEmpty())

        engine.handle(request("תזכיר לי לקנות חלב"))
        val late = engine.handle(request("מחר בשמונה", now = NOW.plusMinutes(12)))
        assertInstanceOf(Response.NotUnderstood::class.java, late)
        assertTrue(reminders.calls.isEmpty())
    }

    @Test
    fun `a reply with no request in it answers a question that takes any words`() = runTest {
        // A place alone is read as a request to go there, with no word of the request itself in it.
        fun going(literal: Int) = listOf(
            Interpretation(
                "navigate.to",
                mapOf("destination" to SlotValue.Entity(SlotType.PLACE, "רמב״ם 15", "רמב״ם 15")),
                0.95,
                specificity = Specificity(typedSlots = 1, literalWords = literal),
            ),
        )
        val table = TableRecognizer(
            single + mapOf(
                "תרשום פתק" to listOf(Interpretation("notes.create", emptyMap(), 0.93, missing = listOf("text"))),
                "רמב״ם 15" to going(literal = 0),
                "ניווט לרמב״ם 15" to going(literal = 1),
                "דולק כל הלילה" to listOf(
                    Interpretation(
                        "torch.set",
                        mapOf("state" to SlotValue.Enum("on", "דולק")),
                        0.95,
                        specificity = Specificity(typedSlots = 1, literalWords = 2, listItems = 1),
                    ),
                ),
            ),
        )
        val engine = engine(recognizer = table)
        assertInstanceOf(Response.NeedsInput::class.java, engine.handle(request("תרשום פתק")))
        val note = assertInstanceOf(Response.Done::class.java, engine.handle(request("רמב״ם 15")))
        assertEquals("רשמתי: רמב״ם 15", note.say)
        assertTrue(launcher.launched.isEmpty())

        // Nor does a request start with a name from a list.
        engine.handle(request("תרשום פתק"))
        val named = assertInstanceOf(Response.Done::class.java, engine.handle(request("דולק כל הלילה")))
        assertTrue(named.say.endsWith(": דולק כל הלילה"), named.say)
        assertTrue(torch.calls.isEmpty())

        // A word of the request makes it a new one.
        engine.handle(request("תרשום פתק"))
        val going = assertInstanceOf(Response.Done::class.java, engine.handle(request("ניווט לרמב״ם 15")))
        assertEquals("מתחילים ניווט לרמב״ם 15.", going.say)

        // So does a question with values of its own ("לאיזו שעה?"), which this is not one of.
        engine.handle(request("תכוון שעון מעורר"))
        val instead = assertInstanceOf(Response.Done::class.java, engine.handle(request("רמב״ם 15")))
        assertEquals("מתחילים ניווט לרמב״ם 15.", instead.say)
    }

    @Test
    fun `a reply that says the request again in full starts it over, keeping what it leaves out`() = runTest {
        // The rules engine says how many words were the request's own ("תרשום", "פתק"): a restated request has some.
        fun said(toolId: String, vararg params: Pair<String, SlotValue>, literal: Int) =
            listOf(Interpretation(toolId, params.toMap(), 0.97, specificity = Specificity(1, 2, literal)))
        val callMom = SlotValue.Text("להתקשר לאמא")
        val work = SlotValue.Text("עבודה")
        val restated = TableRecognizer(
            single + mapOf(
                "תרשום פתק" to listOf(Interpretation("notes.create", emptyMap(), 0.93, missing = listOf("text"))),
                "תרשום פתק לקנות חלב" to said("notes.create", "text" to milk, literal = 2),
                "תזכיר לי מחר בשמונה להתקשר לאמא" to
                    said("reminders.create", "text" to callMom, "when" to tomorrowAtEight, literal = 2),
                "תכוון שעון מעורר בשם עבודה" to
                    listOf(Interpretation("alarm.set", mapOf("label" to work), 0.93, missing = listOf("time"))),
                "תכוון שעון מעורר לשבע" to
                    said("alarm.set", "time" to SlotValue.Time(LocalTime.of(7, 0), "לשבע"), literal = 4),
            ),
        )
        val engine = engine(recognizer = restated)
        assertInstanceOf(Response.NeedsInput::class.java, engine.handle(request("תרשום פתק")))
        // Not "תרשום פתק לקנות חלב" as the note's text.
        val note = assertInstanceOf(Response.Done::class.java, engine.handle(request("תרשום פתק לקנות חלב")))
        assertEquals("רשמתי: לקנות חלב", note.say)
        assertEquals("לקנות חלב", notes.calls.single()["text"])

        // A text said again replaces the first one.
        engine.handle(request("תזכיר לי לקנות חלב"))
        assertInstanceOf(Response.Done::class.java, engine.handle(request("תזכיר לי מחר בשמונה להתקשר לאמא")))
        assertEquals(mapOf("text" to "להתקשר לאמא", "when" to "2026-12-17T08:00"), reminders.calls.single())

        // What the reply leaves out stays: the alarm keeps its name.
        assertInstanceOf(Response.NeedsInput::class.java, engine.handle(request("תכוון שעון מעורר בשם עבודה")))
        val alarm = assertInstanceOf(Response.Done::class.java, engine.handle(request("תכוון שעון מעורר לשבע")))
        assertEquals("כיוונתי שעון מעורר ל-07:00", alarm.say)
        val message = launcher.launched.single().extras["android.intent.extra.alarm.MESSAGE"]
        assertEquals(ExtraValue.Str("עבודה"), message)
    }

    @Test
    fun `several medium candidates become did you mean, and an ordinal picks one`() = runTest {
        val engine = engine()
        val options = assertInstanceOf(Response.DidYouMean::class.java, engine.handle(request("תדליק"))).options
        assertEquals(listOf("פנס: תדליק", "פתק חדש: תדליק"), options.map { it.label })
        assertEquals(listOf("torch.set", "notes.create"), options.map { it.toolId })

        val done = assertInstanceOf(Response.Done::class.java, engine.handle(request("הראשון")))
        assertEquals("הפנס on.", done.say)
        assertEquals("on", torchState)
        assertTrue(notes.calls.isEmpty())
    }

    @Test
    fun `a picked option reads the original words as its tool, also once the choice is gone`() = runTest {
        // U54: an option used to be sent as its label, which "נסו שוב", history and a second tap read as a new request.
        val engine = engine()
        val options = assertInstanceOf(Response.DidYouMean::class.java, engine.handle(request("קרוב"))).options
        assertEquals(listOf("קרוב", "קרוב"), options.map { it.text })
        val note = options.single { it.toolId == "notes.create" }

        val first = Request(note.text, now = NOW, tool = note.toolId)
        assertEquals("רשמתי: קרוב", assertInstanceOf(Response.Done::class.java, engine.handle(first)).say)
        assertEquals("notes.create", engine.lastUnderstood()?.toolId)
        // Sent again with nothing open: the same words, as the same tool, and not the torch that reads them best.
        assertInstanceOf(Response.Done::class.java, engine.handle(first.copy(now = NOW.plusMinutes(5))))
        assertEquals(listOf(mapOf("text" to "קרוב"), mapOf("text" to "קרוב")), notes.calls)
        assertEquals("off", torchState)
    }

    @Test
    fun `a pick settles what was meant, and a tool that always asks still asks`() = runTest {
        val engine = engine()
        assertInstanceOf(Response.DidYouMean::class.java, engine.handle(request("תשלח שלום")))
        assertInstanceOf(Response.NeedsConfirmation::class.java, engine.handle(request("הראשון")))
        assertTrue(sms.calls.isEmpty())

        assertInstanceOf(Response.DidYouMean::class.java, engine.handle(request("תשלח שלום")))
        val picked = Request("תשלח שלום", now = NOW, tool = "sms.send")
        assertInstanceOf(Response.NeedsConfirmation::class.java, engine.handle(picked))
        // Sent again from history, with no choice open: it asks again.
        assertInstanceOf(Response.NeedsConfirmation::class.java, engine.handle(picked))
        assertTrue(sms.calls.isEmpty())
    }

    @Test
    fun `what was picked for the same words before is not asked about again`() = runTest {
        val picks = MemoryChoiceStore()
        val first = engine(EngineOptions(picks = picks))
        assertInstanceOf(Response.DidYouMean::class.java, first.handle(request("קרוב")))
        assertInstanceOf(Response.Done::class.java, first.handle(request("השני")))

        // Also after the engine was made anew. A mark or a space more is the same request.
        val engine = engine(EngineOptions(picks = picks))
        val later = NOW.plusHours(1)
        assertInstanceOf(Response.Done::class.java, engine.handle(request("קרוב ", now = later)))
        assertEquals(2, notes.calls.size)
        assertEquals("off", torchState)
        // Said again at once: it may not have been what was wanted.
        assertInstanceOf(Response.DidYouMean::class.java, engine.handle(request("קרוב", now = later.plusSeconds(20))))
        assertInstanceOf(Response.Done::class.java, engine.handle(request("הראשון", now = later.plusSeconds(30))))
        assertInstanceOf(Response.Done::class.java, engine.handle(request("קרוב", now = later.plusHours(1))))
        assertEquals(2, notes.calls.size)
        assertInstanceOf(Response.DidYouMean::class.java, engine.handle(request("תדליק", now = later.plusHours(2))))
    }

    @Test
    fun `a high score with a small margin is not run without asking`() = runTest {
        val engine = engine()
        val options = assertInstanceOf(Response.DidYouMean::class.java, engine.handle(request("קרוב"))).options
        assertEquals(listOf("torch.set", "notes.create"), options.map { it.toolId })
        assertInstanceOf(Response.Done::class.java, engine.handle(request("פתק חדש: קרוב")))
        assertEquals(mapOf("text" to "קרוב"), notes.calls.single())
    }

    @Test
    fun `no thanks with nothing asked declines`() = runTest {
        val engine = engine()
        assertEquals(Response.Done("בסדר."), engine.handle(request("לא תודה")))
        assertEquals(Response.Done("בסדר."), engine.handle(request("לא")))
    }

    @Test
    fun `did you mean offers no reading that lacks a value next to one that has them all`() = runTest {
        val text = "מה מצב"
        val lists = interpretation("notes.create", "text" to milk, score = 0.74)
        val emergency = Interpretation("torch.set", emptyMap(), 0.70, missing = listOf("state"))
        val engine = engine(recognizer = TableRecognizer(mapOf(text to listOf(lists, emergency)), emptyMap()))
        val asked = engine.handle(request(text))
        assertInstanceOf(Response.NeedsConfirmation::class.java, asked)
    }

    @Test
    fun `a compound reading that lacks a value does not beat a complete single one`() = runTest {
        val text = "פנס בשבת"
        val single = Interpretation("torch.set", mapOf("state" to on), 0.78, unparsed = listOf("שבת"))
        val lacking = CompoundInterpretation(
            kind = CompoundKind.AUTOMATION,
            trigger = interpretation("trigger.location.arrive", "place" to SlotValue.Entity(SlotType.PLACE, "הבית")),
            steps = listOf(Interpretation("notes.create", emptyMap(), 0.89, missing = listOf("text"))),
            score = 0.89,
        )
        val engine = engine(recognizer = TableRecognizer(mapOf(text to listOf(single)), mapOf(text to lacking)))
        val asked = assertInstanceOf(Response.NeedsConfirmation::class.java, engine.handle(request(text)))
        assertTrue(asked.summary.contains("שבת"), asked.summary)
        assertTrue(notes.calls.isEmpty())
    }

    @Test
    fun `a clear reading that holds the next request gives way to the two of them`() = runTest {
        val text = "תרשום חלב ותדליק את הפנס"
        val one = interpretation("notes.create", "text" to SlotValue.Text("חלב ותדליק את הפנס"))
        val two = CompoundInterpretation(
            kind = CompoundKind.IMMEDIATE,
            steps = listOf(
                interpretation("notes.create", "text" to SlotValue.Text("חלב")),
                interpretation("torch.set", "state" to on),
            ),
            score = 0.9,
        )
        suspend fun handle(reading: Interpretation, parts: CompoundInterpretation?): Response {
            notes.calls.clear()
            torch.calls.clear()
            val compounds = if (parts == null) emptyMap() else mapOf(text to parts)
            return engine(recognizer = TableRecognizer(mapOf(text to listOf(reading)), compounds)).handle(request(text))
        }

        val done = assertInstanceOf(Response.Done::class.java, handle(one.copy(mayBeSeveral = true), two))
        assertTrue("חלב. הפנס" in done.say, "a full stop between what the two say: ${done.say}")
        assertEquals("חלב", notes.calls.single()["text"])
        assertEquals("on", torch.calls.single()["state"])

        // One part is not sure ("תוסיף חלב" does not say to what): both are asked about, and none is done.
        assertInstanceOf(
            Response.NeedsConfirmation::class.java,
            handle(one.copy(mayBeSeveral = true), two.copy(score = 0.78)),
        )
        assertTrue(notes.calls.isEmpty() && torch.calls.isEmpty())

        // The second one lacks a value: that is said, and the whole is not written as one note.
        val lacking = interpretation("reminders.create", "text" to milk).copy(missing = listOf("when"))
        assertInstanceOf(
            Response.NotUnderstood::class.java,
            handle(one.copy(mayBeSeveral = true), two.copy(steps = listOf(two.steps[0], lacking))),
        )
        assertTrue(notes.calls.isEmpty())

        // No parts were found ("תוסיף מחברת וספר לקניות"), or the reading holds no command: it is what was said.
        for ((reading, parts) in listOf(one.copy(mayBeSeveral = true) to null, one to two)) {
            assertInstanceOf(Response.Done::class.java, handle(reading, parts))
            assertEquals("חלב ותדליק את הפנס", notes.calls.single()["text"])
        }
    }

    @Test
    fun `a reminder without its time gives way to an automation that has it`() = runTest {
        val text = "תזכיר לי כל יום לפני השקיעה לקנות חלב"
        val asks = Interpretation("reminders.create", mapOf("text" to milk), 0.98, missing = listOf("when"))
        val compound = automation.copy(steps = listOf(asks), score = 0.93)
        val said = TableRecognizer(mapOf(text to listOf(asks)), mapOf(text to compound))
        val offered = assertInstanceOf(
            Response.NeedsConfirmation::class.java,
            engine(recognizer = said).handle(request(text)),
        )
        assertTrue(offered.summary.startsWith("לשמור אוטומציה?"), offered.summary)

        // Parts that are not sure, or lack something themselves, do not: the time is asked for.
        val unsure = compound.copy(score = 0.7)
        val lacking = compound.copy(steps = listOf(asks.copy(missing = listOf("text", "when"))))
        for (other in listOf(unsure, lacking)) {
            val table = TableRecognizer(mapOf(text to listOf(asks)), mapOf(text to other))
            val response = engine(recognizer = table).handle(request(text))
            assertEquals("מתי להזכיר?", assertInstanceOf(Response.NeedsInput::class.java, response).question)
        }
    }

    @Test
    fun `a step whose time the trigger says lacks nothing`() = runTest {
        // "בכל ערב שבת, שעה לפני הדלקת נרות, תזכיר לי לכבות את הדוד": the clause alone is read too, weakly and whole.
        val text = "בהגעה הביתה תזכיר לי לקנות חלב"
        val clause = interpretation("trigger.location.arrive", "place" to SlotValue.Text("הביתה"), score = 0.55)
        fun automation(step: Interpretation) = CompoundInterpretation(
            kind = CompoundKind.AUTOMATION,
            trigger = interpretation("trigger.location.arrive", "place" to SlotValue.Text("הביתה")),
            steps = listOf(step),
            score = 0.93,
        )
        val timed = Interpretation("reminders.create", mapOf("text" to milk), 0.98, missing = listOf("when"))
        val saves = object : AutomationSink {
            override suspend fun save(plan: Plan): Boolean = true
        }
        val arriving = FakeBuiltin("trigger.location.arrive") { BuiltinResult(data = mapOf("watch" to "place")) }
        suspend fun answer(step: Interpretation): Response {
            val recognizer = TableRecognizer(mapOf(text to listOf(clause)), mapOf(text to automation(step)))
            val options = EngineOptions(automations = saves)
            return engine(options, recognizer, builtins = listOf(arriving)).handle(request(text))
        }

        val offered = assertInstanceOf(Response.NeedsConfirmation::class.java, answer(timed))
        assertTrue(offered.summary.startsWith("לשמור אוטומציה?"), offered.summary)
        // What to remind of is said by nobody.
        val untold = timed.copy(params = emptyMap(), missing = listOf("text", "when"))
        assertInstanceOf(Response.NotUnderstood::class.java, answer(untold))
    }

    @Test
    fun `a request with a part no slot took says what it understood and asks`() = runTest {
        val engine = engine()
        val asked = assertInstanceOf(
            Response.NeedsConfirmation::class.java,
            engine.handle(request("תדליק את הפנס לחמש דקות")),
        )
        assertTrue(asked.summary.startsWith("הבנתי: "), asked.summary)
        assertTrue(asked.summary.endsWith("אבל לא את \"לחמש דקות\". לעשות בלי זה?"), asked.summary)
        assertEquals("off", torchState)
        assertInstanceOf(Response.Done::class.java, engine.handle(request("כן")))
        assertEquals("on", torchState)
    }

    @Test
    fun `a single medium candidate is confirmed first`() = runTest {
        val engine = engine()
        val asked = assertInstanceOf(Response.NeedsConfirmation::class.java, engine.handle(request("פנס")))
        assertEquals("התכוונתם לזה: פנס: תדליק?", asked.summary)
        assertEquals("off", torchState)
        assertInstanceOf(Response.Done::class.java, engine.handle(request("כן")))
        assertEquals("on", torchState)

        val again = assertInstanceOf(Response.NeedsConfirmation::class.java, engine.handle(request("פנס")))
        assertEquals(Response.Done("בסדר, לא עשיתי כלום."), engine.handle(request("לא")))
        assertEquals(
            Response.Failed("הבקשה כבר לא בתוקף. אפשר לבקש שוב.", "unknown token"),
            engine.confirm(again.token),
        )
    }

    @Test
    fun `confirm always tools wait for confirm`() = runTest {
        val engine = engine()
        val asked = assertInstanceOf(Response.NeedsConfirmation::class.java, engine.handle(request("תשלח לאבא שלום")))
        assertEquals("שליחת SMS: 0521234567, שלום. לבצע?", asked.summary)
        assertEquals(mapOf("number" to "0521234567", "text" to "שלום"), asked.card?.data)
        assertTrue(sms.calls.isEmpty())
        val plan = engine.pendingPlan(asked.token)!!
        assertEquals(listOf("sms.send"), plan.toolIds)

        val done = assertInstanceOf(Response.Done::class.java, engine.confirm(asked.token))
        assertEquals("שלחתי.", done.say)
        assertEquals(mapOf("number" to "0521234567", "text" to "שלום"), sms.calls.single())
        assertInstanceOf(Response.Failed::class.java, engine.confirm(asked.token))
    }

    @Test
    fun `undo reverts the last action, from the api and from the undo tool`() = runTest {
        val engine = engine()
        val done = assertInstanceOf(Response.Done::class.java, engine.handle(request("תדליק את הפנס")))
        assertTrue(done.undoable)
        assertEquals(listOf("ביטול"), done.card?.actions)
        assertEquals("on", torchState)
        assertEquals(Response.Done("ביטלתי: פנס (תדליק)."), engine.undo())
        assertEquals("off", torchState)
        assertEquals(Response.Failed("אין פעולה שאפשר לבטל.", "nothing to undo"), engine.undo())

        engine.handle(request("תדליק את הפנס"))
        val undone = assertInstanceOf(Response.Done::class.java, engine.handle(request("בטל את הפעולה")))
        assertEquals("ביטלתי: פנס (תדליק).", undone.say)
        assertEquals("off", torchState)
        val nothing = assertInstanceOf(Response.Failed::class.java, engine.handle(request("בטל את הפעולה")))
        assertEquals("אין פעולה שאפשר לבטל.", nothing.say)
    }

    @Test
    fun `to undo a deletion says that it is back`() {
        assertEquals("החזרתי את מה שבוטל: כל התזכורות.", Texts.undone("ביטול כל התזכורות"))
        assertEquals("החזרתי את מה שנמחק: רשימה (קניות).", Texts.undone("מחיקת רשימה (קניות)"))
    }

    @Test
    fun `an engine that was built anew undoes what the one before it did`() = runTest {
        // The app builds another engine when a place gets a name: "בטל" right after is about naming it.
        val undo = UndoStack()
        engine(EngineOptions(undo = undo)).handle(request("תדליק את הפנס"))
        val done = engine(EngineOptions(undo = undo)).handle(request("בטל את הפעולה"))
        assertEquals("ביטלתי: פנס (תדליק).", assertInstanceOf(Response.Done::class.java, done).say)
        assertEquals("off", torchState)
    }

    @Test
    fun `a trigger's choice is taken from the rest of the request, and asked for when it does not say it`() = runTest {
        // U52: "כשהטלפון נטען" is when charging starts or when the battery is full.
        val engine = engine(EngineOptions(automations = { true }))
        val said = engine.handle(request("כשהטלפון נטען תזכיר לי לנתק אותו"))
        assertEquals("full", charged.calls.last()["state"])
        assertInstanceOf(Response.NeedsConfirmation::class.java, said)

        val asked =
            assertInstanceOf(Response.NeedsInput::class.java, engine.handle(request("כשהטלפון נטען תדליק את הפנס")))
        assertEquals("כשמתחילים לטעון, או כשהסוללה מלאה?", asked.question)
        val again = assertInstanceOf(Response.NeedsInput::class.java, engine.handle(request("משהו אחר לגמרי")))
        assertEquals("לא הבנתי. כשמתחילים לטעון, או כשהסוללה מלאה?", again.question)
        val save = assertInstanceOf(Response.NeedsConfirmation::class.java, engine.handle(request("בהתחלה")))
        assertEquals("connected", charged.calls.last()["state"])
        assertTrue(save.summary.contains("שמחברים את הטלפון לטעינה"), save.summary)
    }

    @Test
    fun `undo in words after a question asks first which action it undoes, and says what it undid`() = runTest {
        // U50: "בטל" after "מה אמרת?" used to remove the reminder set before it, with only "ביטלתי.".
        var undone = 0
        val reminders = FakeBuiltin("reminders.create") { BuiltinResult(undo = { undone++ }) }
        val engine = engine(builtins = listOf(reminders))
        assertInstanceOf(Response.Done::class.java, engine.handle(request("תזכיר לי לקנות חלב מחר בשמונה")))
        assertInstanceOf(Response.Done::class.java, engine.handle(request("מה אמרת")))

        val asked = assertInstanceOf(Response.NeedsConfirmation::class.java, engine.handle(request("בטל את הפעולה")))
        assertEquals(0, undone)
        assertEquals(
            "הפעולה האחרונה שאפשר לבטל: תזכורת חדשה (לקנות חלב, מחר ב-08:00). לבטל אותה?",
            asked.summary,
        )
        val done = assertInstanceOf(Response.Done::class.java, engine.handle(request("כן")))
        assertEquals("ביטלתי: תזכורת חדשה (לקנות חלב, מחר ב-08:00).", done.say)
        assertEquals(1, undone)
        val nothing = assertInstanceOf(Response.Failed::class.java, engine.handle(request("בטל את הפעולה")))
        assertEquals("אין פעולה שאפשר לבטל.", nothing.say)
    }

    @Test
    fun `undo in words after a request not understood undoes nothing without asking`() = runTest {
        val engine = engine()
        engine.handle(request("תדליק את הפנס"))
        assertInstanceOf(Response.NotUnderstood::class.java, engine.handle(request("משהו אחר לגמרי")))
        assertInstanceOf(Response.NeedsConfirmation::class.java, engine.handle(request("בטל את הפעולה")))
        assertEquals("on", torchState)
        assertInstanceOf(Response.Done::class.java, engine.handle(request("לא")))
        assertEquals("on", torchState)
    }

    @Test
    fun `thanks after an action undoes nothing, and undo right after it still undoes the action`() = runTest {
        val engine = engine()
        engine.handle(request("תדליק את הפנס"))
        // "לא תודה" declines (#114): "בסדר.", and nothing is undone.
        assertEquals(Response.Done("בסדר."), engine.handle(request("לא תודה")))
        assertEquals("on", torchState)
        engine.handle(request("תודה"))
        val undone = assertInstanceOf(Response.Done::class.java, engine.handle(request("בטל את הפעולה")))
        assertEquals("ביטלתי: פנס (תדליק).", undone.say)
        assertEquals("off", torchState)
    }

    @Test
    fun `undo in words long after the action asks first`() = runTest {
        var now = NOW
        val engine = engine()
        engine.handle(Request("תדליק את הפנס", now = now))
        now = now.plusMinutes(10)
        val asked = engine.handle(Request("בטל את הפעולה", now = now))
        assertInstanceOf(Response.NeedsConfirmation::class.java, asked)
        assertEquals("on", torchState)
    }

    @Test
    fun `repeat says the last answer again, and a question stays open`() = runTest {
        val engine = engine()
        val nothing = assertInstanceOf(Response.Failed::class.java, engine.handle(request("מה אמרת")))
        assertEquals("עוד לא אמרתי כלום שאפשר לחזור עליו.", nothing.say)

        val done = assertInstanceOf(Response.Done::class.java, engine.handle(request("תרשום פתק לקנות חלב")))
        val again = assertInstanceOf(Response.Done::class.java, engine.handle(request("מה אמרת")))
        assertEquals(done.say, again.say)
        assertEquals(done.say, assertInstanceOf(Response.Done::class.java, engine.handle(request("מה אמרת"))).say)

        // A question is asked again and can still be answered.
        val asked = assertInstanceOf(Response.NeedsInput::class.java, engine.handle(request("תזכיר לי לקנות חלב")))
        assertEquals(asked, engine.handle(request("מה אמרת")))
        assertInstanceOf(Response.Done::class.java, engine.handle(request("מחר בשמונה")))
        assertEquals(1, reminders.calls.size)

        // So is a confirmation, with the same token.
        val confirm = assertInstanceOf(Response.NeedsConfirmation::class.java, engine.handle(request("תשלח לאבא שלום")))
        assertEquals(confirm, engine.handle(request("מה אמרת")))
        assertInstanceOf(Response.Done::class.java, engine.confirm(confirm.token))
    }

    @Test
    fun `yes and no answer the last confirmation asked, also when the request was said again`() = runTest {
        // The use review, U10: nothing was heard after "לבצע?", so the request is said once more.
        val engine = engine()
        engine.handle(request("תשלח לאבא שלום"))
        engine.handle(request("תשלח לאבא שלום"))
        assertEquals("שלחתי.", assertInstanceOf(Response.Done::class.java, engine.handle(request("כן"))).say)
        assertEquals(1, sms.calls.size)
        // The first question was the same one: nothing is left to confirm.
        assertInstanceOf(Response.NotUnderstood::class.java, engine.handle(request("כן")))

        val torchFirst = assertInstanceOf(Response.NeedsConfirmation::class.java, engine.handle(request("פנס")))
        engine.handle(request("תשלח לאבא שלום"))
        assertEquals(Response.Done("בסדר, לא עשיתי כלום."), engine.handle(request("לא")))
        assertEquals(1, sms.calls.size)
        // Another question that was left open keeps its buttons.
        assertInstanceOf(Response.Done::class.java, engine.confirm(torchFirst.token))
        assertEquals("on", torchState)
    }

    @Test
    fun `a tool that runs steps shows its own answer on the card`() = runTest {
        // Found on the emulator: "בוקר טוב" showed "הסוללה ב-100%, בטעינה" under the whole summary.
        val battery = FakeBuiltin("battery.status") {
            BuiltinResult(data = mapOf("percent" to 80, "text" to "הסוללה ב-80%, בטעינה"))
        }
        val engine = DefaultAssistantEngine(
            TableRecognizer(mapOf("בוקר טוב" to listOf(interpretation("assistant.morning")))),
            EngineFixtures.registry(),
            listOf(battery),
            launcher,
            clock = clock,
        )
        val done = assertInstanceOf(Response.Done::class.java, engine.handle(request("בוקר טוב")))
        assertEquals("בוקר טוב! הסוללה ב-80%.", done.say)
        assertEquals(done.say, done.card?.body)
    }

    @Test
    fun `builtins get the time zone of the engine's fields`() = runTest {
        val contexts = mutableListOf<BuiltinContext>()
        val recording = object : Builtin {
            override val id: String = "notes.create"

            override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
                contexts += context
                return BuiltinResult()
            }
        }
        val newYork = ZoneId.of("America/New_York")
        val engine = DefaultAssistantEngine(
            recognizer,
            EngineFixtures.registry(),
            listOf(recording),
            launcher,
            clock = clock,
            options = EngineOptions(fields = ValueFields(zone = newYork)),
        )
        assertInstanceOf(Response.Done::class.java, engine.handle(request("תרשום פתק לקנות חלב")))
        assertEquals(newYork, contexts.single().zone)
        assertEquals(NOW.atZone(newYork), contexts.single().zoned)
        // In the hour that repeats when summer time ends, the offset says which of the two times it is.
        val repeated = LocalDateTime.of(2027, 10, 31, 1, 30)
        assertEquals(ZoneOffset.ofHours(3), BuiltinContext(repeated, zone = zone).zoned.offset)
        val second = BuiltinContext(repeated, zone = zone, offset = ZoneOffset.ofHours(2))
        assertEquals(ZoneOffset.ofHours(2), second.zoned.offset)
        // An offset the zone does not have at that time is ignored.
        val summer = BuiltinContext(LocalDateTime.of(2027, 7, 1, 12, 0), zone = zone, offset = ZoneOffset.ofHours(2))
        assertEquals(ZoneOffset.ofHours(3), summer.zoned.offset)
    }

    @Test
    fun `requests that are not understood get a Hebrew answer`() = runTest {
        val engine = engine()
        val expected = "לא הבנתי את הבקשה. אפשר לנסח אותה אחרת, או לבקש \"עזרה\"."
        assertEquals(Response.NotUnderstood(expected), engine.handle(request("בלה בלה")))
        assertEquals(Response.NotUnderstood(expected), engine.handle(request("חלש")))
        assertEquals(Response.NotUnderstood("לא שמעתי בקשה."), engine.handle(request("  ")))
        assertTrue(notes.calls.isEmpty())
    }

    @Test
    fun `the best speech hypothesis wins`() = runTest {
        val engine = engine()
        val response = engine.handle(request("פנס", "תדליק את הפנס"))
        assertInstanceOf(Response.Done::class.java, response)
        assertEquals("on", torchState)
    }

    @Test
    fun `sequences run in order and automations are saved after confirmation`() = runTest {
        val saved = mutableListOf<Plan>()
        val engine = engine(EngineOptions(automations = { plan -> saved.add(plan) }))
        val done = assertInstanceOf(
            Response.Done::class.java,
            engine.handle(request("תדליק את הפנס ואז תרשום פתק לקנות חלב")),
        )
        assertEquals("הפנס on. רשמתי: לקנות חלב", done.say)
        assertEquals("on", torchState)

        val asked = assertInstanceOf(
            Response.NeedsConfirmation::class.java,
            engine.handle(request("כשאגיע הביתה תדליק את הפנס")),
        )
        assertEquals("לשמור אוטומציה? כאשר הגעה למקום: הבית: פנס: תדליק", asked.summary)
        assertEquals(Response.Done("שמרתי את האוטומציה."), engine.confirm(asked.token))
        val plan = saved.single()
        assertEquals(PlanKind.AUTOMATION, plan.kind)
        assertEquals("trigger.location.arrive", plan.trigger?.call)
        assertEquals(listOf("torch.set"), plan.toolIds.drop(1))

        val noSink = engine()
        val token = (noSink.handle(request("כשאגיע הביתה תדליק את הפנס")) as Response.NeedsConfirmation).token
        assertEquals("עוד אי אפשר לשמור אוטומציות בגרסה הזו.", (noSink.confirm(token) as Response.Failed).say)
    }

    @Test
    fun `an automation that waits to be saved goes to the editor once, and is not saved by a yes`() = runTest {
        val saved = mutableListOf<Plan>()
        val engine = engine(EngineOptions(automations = { plan -> saved.add(plan) }))
        val text = "כשאגיע הביתה תדליק את הפנס"
        val asked = assertInstanceOf(Response.NeedsConfirmation::class.java, engine.handle(request(text)))
        assertTrue(asked.saves)

        val parts = engine.toEdit(asked.token)!!
        assertEquals("trigger.location.arrive", parts.trigger?.call)
        assertEquals(listOf("torch.set"), parts.steps.map { it.step.call })
        assertEquals(engine.draft(text)?.steps, parts.steps)
        assertNull(engine.toEdit(asked.token))
        engine.handle(request("כן"))
        assertInstanceOf(Response.Failed::class.java, engine.confirm(asked.token))
        assertEquals(emptyList<Plan>(), saved)
    }

    @Test
    fun `a trigger that cannot be saved says why in its tool's words`() = runTest {
        val unsaved = FakeBuiltin("trigger.location.arrive") { BuiltinResult.fail("no position saved for home") }
        val engine = engine(EngineOptions(automations = { true }), builtins = listOf(unsaved))
        val failed = assertInstanceOf(Response.Failed::class.java, engine.handle(request("כשאגיע הביתה תדליק את הפנס")))
        assertEquals("צריך לשמור קודם איפה המקום.", failed.say)
        assertEquals("no position saved for home", failed.reason)
        assertEquals("off", torchState)
    }

    @Test
    fun `an automation is offered as its trigger and conditions say themselves`() = runTest {
        // As trigger.time.at answers: "ב-07:00" without days, which the automation's repeat makes once or every day.
        val timeAt = FakeBuiltin("trigger.time.at") { args ->
            if (args["time"] ==
                "06:00"
            ) {
                return@FakeBuiltin BuiltinResult.fail("it does not fire after 2026-12-16T14:00")
            }
            val text = if (args["days"] == null) "ב-07:00" else "כל יום ב-07:00"
            BuiltinResult(data = mapOf("at" to "2026-12-17T07:00+02:00", "text" to text, "nextText" to "מחר ב-07:00"))
        }
        val weekend = FakeBuiltin("condition.weekday") {
            BuiltinResult(
                data = mapOf(
                    "value" to true,
                    "text" to "בסופי שבוע",
                ),
            )
        }
        val battery = FakeBuiltin("condition.battery.below") { BuiltinResult(data = mapOf("value" to true)) }
        fun at(hour: Int, vararg days: DayOfWeek) = interpretation(
            "trigger.time.at",
            *listOfNotNull(
                "time" to SlotValue.Time(LocalTime.of(hour, 0), "ב-$hour"),
                days.takeIf { it.isNotEmpty() }?.let { "days" to SlotValue.Weekdays(it.toSet(), "כל יום") },
            ).toTypedArray(),
        )
        val torchOn = listOf(interpretation("torch.set", "state" to on))
        val everyDay = DayOfWeek.entries.toTypedArray()
        val weekendDays = SlotValue.Weekdays(setOf(DayOfWeek.FRIDAY, DayOfWeek.SATURDAY), "בסופי שבוע")
        val buyMilk = Interpretation("reminders.create", mapOf("text" to milk), 0.92, missing = listOf("when"))
        fun automation(
            trigger: Interpretation,
            repeat: Repeat,
            steps: List<Interpretation> = torchOn,
            vararg conditions: Interpretation,
        ) = CompoundInterpretation(CompoundKind.AUTOMATION, trigger, conditions.toList(), steps, repeat, score = 0.9)
        val recognizer = TableRecognizer(
            single,
            mapOf(
                "כל יום בשבע תדליק את הפנס" to automation(at(7, *everyDay), Repeat.ALWAYS),
                "בשבע תדליק את הפנס" to automation(at(7), Repeat.ONCE),
                "בכל פעם שהשעה שבע תדליק את הפנס" to automation(at(7), Repeat.ALWAYS),
                "כל יום בשבע תדליק את הפנס אם זה סוף שבוע והסוללה חלשה" to automation(
                    at(7, *everyDay),
                    Repeat.ALWAYS,
                    torchOn,
                    interpretation("condition.weekday", "days" to weekendDays),
                    interpretation("condition.battery.below", "percent" to SlotValue.Number(20.0, "20")),
                ),
                "כל יום בשבע תזכיר לי לקנות חלב" to automation(at(7, *everyDay), Repeat.ALWAYS, listOf(buyMilk)),
                "בשש תדליק את הפנס" to automation(at(6), Repeat.ONCE),
                "כל יום בשבע תדליק את הפנס אם זה לא סוף שבוע" to automation(
                    at(7, *everyDay),
                    Repeat.ALWAYS,
                    torchOn,
                    interpretation("condition.weekday", "days" to weekendDays).copy(negated = true),
                ),
                "כל יום בשבע תדליק את הפנס אם זה סוף שבוע והסוללה לא חלשה" to automation(
                    at(7, *everyDay),
                    Repeat.ALWAYS,
                    torchOn,
                    interpretation("condition.weekday", "days" to weekendDays),
                    interpretation("condition.battery.below", "percent" to SlotValue.Number(20.0, "20"))
                        .copy(negated = true),
                ),
            ),
        )
        val saved = mutableListOf<Plan>()
        val texts = mutableListOf<AutomationText>()
        val sink = object : AutomationSink {
            override suspend fun save(plan: Plan): Boolean = saved.add(plan)

            override suspend fun save(plan: Plan, text: AutomationText): Boolean {
                texts += text
                return saved.add(plan)
            }
        }
        val engine = engine(EngineOptions(automations = sink), recognizer, builtins = listOf(timeAt, weekend, battery))
        suspend fun offered(text: String) =
            assertInstanceOf(Response.NeedsConfirmation::class.java, engine.handle(request(text))).summary

        assertEquals("לשמור אוטומציה? כל יום ב-07:00: פנס: תדליק", offered("כל יום בשבע תדליק את הפנס"))
        assertEquals("לשמור אוטומציה? פעם אחת, מחר ב-07:00: פנס: תדליק", offered("בשבע תדליק את הפנס"))
        assertEquals("לשמור אוטומציה? בכל פעם, ב-07:00: פנס: תדליק", offered("בכל פעם שהשעה שבע תדליק את הפנס"))
        // A condition that says nothing of itself is said by its tool and values.
        assertEquals(
            "לשמור אוטומציה? כל יום ב-07:00, רק בסופי שבוע, אם סוללה נמוכה: 20: פנס: תדליק",
            offered("כל יום בשבע תדליק את הפנס אם זה סוף שבוע והסוללה חלשה"),
        )
        // The trigger and the conditions were asked as dry runs; nothing ran.
        assertEquals("off", torchState)
        assertTrue(timeAt.calls.isNotEmpty() && weekend.calls.size == 1 && battery.calls.size == 1)

        // A reminder without a time is set when the automation fires.
        val reminder = engine.handle(request("כל יום בשבע תזכיר לי לקנות חלב")) as Response.NeedsConfirmation
        assertEquals("לשמור אוטומציה? כל יום ב-07:00: תזכורת חדשה: לקנות חלב", reminder.summary)
        engine.confirm(reminder.token)
        assertEquals(JsonPrimitive("{now}"), saved.single().steps.single().args["when"])
        assertTrue(reminders.calls.isEmpty())
        // The app keeps the automation by what was confirmed, without when it fires next ("מחר"), which goes stale.
        assertEquals("כל יום ב-07:00: תזכורת חדשה: לקנות חלב", texts.single().title)
        // In the parts its card shows: when, if, then, and the trigger's tool for its icon.
        assertEquals(
            AutomationText("כל יום ב-07:00", null, "תזכורת חדשה: לקנות חלב", "trigger.time.at"),
            texts.single(),
        )
        val once = engine.handle(request("בשבע תדליק את הפנס")) as Response.NeedsConfirmation
        assertEquals(Response.Done("שמרתי את האוטומציה."), engine.confirm(once.token))
        assertEquals("פעם אחת, ב-07:00: פנס: תדליק", texts.last().title)
        // The app arms the saved automation and runs it with the engine's own tools.
        val runner = checkNotNull(engine.automations())
        val automation = Automation("once", saved.last())
        val next = assertInstanceOf(NextFire.At::class.java, runner.next(automation, NOW.atZone(zone)))
        assertEquals(Instant.parse("2026-12-17T05:00:00Z"), next.at)
        val fired = runner.fire(automation, next.at.atZone(zone), next.data)
        assertEquals(FireOutcome.RAN, fired.run.outcome)
        assertEquals("on", torchState)
        torchState = "off"

        val never = assertInstanceOf(Response.Failed::class.java, engine.handle(request("בשש תדליק את הפנס")))
        assertEquals("לא מצאתי מתי האוטומציה תופעל: אולי הזמן שלה כבר עבר.", never.say)

        // A condition said in the negative is said with "לא", and saved as a "not".
        val notWeekend = engine.handle(request("כל יום בשבע תדליק את הפנס אם זה לא סוף שבוע"))
        assertEquals(
            "לשמור אוטומציה? כל יום ב-07:00, לא בסופי שבוע: פנס: תדליק",
            assertInstanceOf(Response.NeedsConfirmation::class.java, notWeekend).summary,
        )
        engine.confirm((notWeekend as Response.NeedsConfirmation).token)
        assertEquals("לא בסופי שבוע", texts.last().conditions)
        val not = assertInstanceOf(ConditionNode.Not::class.java, saved.last().conditions)
        assertEquals("condition.weekday", assertInstanceOf(ConditionNode.Call::class.java, not.item).call.call)
        assertEquals(
            "לשמור אוטומציה? כל יום ב-07:00, רק בסופי שבוע, אם לא סוללה נמוכה: 20: פנס: תדליק",
            offered("כל יום בשבע תדליק את הפנס אם זה סוף שבוע והסוללה לא חלשה"),
        )
    }

    @Test
    fun `an automation that holds at a time no condition says is asked about without it`() = runTest {
        val arrive = FakeBuiltin("trigger.location.arrive") {
            BuiltinResult(data = mapOf("watch" to "place", "text" to "כשמגיעים הביתה"))
        }
        val home = interpretation(
            "trigger.location.arrive",
            "place" to SlotValue.Entity(SlotType.PLACE, "הביתה"),
        )
        val text = "כשאני מגיע הביתה מחר תדליק את הפנס"
        val tomorrow = CompoundInterpretation(
            CompoundKind.AUTOMATION,
            home,
            steps = listOf(interpretation("torch.set", "state" to on)),
            score = 0.9,
            leftOut = listOf("מחר"),
        )
        val saved = mutableListOf<Plan>()
        val engine = engine(
            EngineOptions(automations = { plan -> saved.add(plan) }),
            TableRecognizer(single, mapOf(text to tomorrow)),
            builtins = listOf(arrive),
        )
        val asked = assertInstanceOf(Response.NeedsConfirmation::class.java, engine.handle(request(text)))
        assertEquals("הבנתי: בכל פעם שמגיעים הביתה: פנס: תדליק, אבל לא את \"מחר\". לשמור בלי זה?", asked.summary)
        assertTrue(saved.isEmpty())
        assertEquals(Response.Done("שמרתי את האוטומציה."), engine.confirm(asked.token))
        assertEquals("trigger.location.arrive", saved.single().trigger?.call)
        assertNull(engine.draft(text), "no page opens as if it had not been said")
    }

    @Test
    fun `a condition said in the negative runs the steps when it does not hold`() = runTest {
        var low = true
        val battery = FakeBuiltin("condition.battery.below") { BuiltinResult(data = mapOf("value" to low)) }
        val notLow = CompoundInterpretation(
            kind = CompoundKind.IMMEDIATE,
            conditions = listOf(
                interpretation(
                    "condition.battery.below",
                    "percent" to SlotValue.Number(20.0, "20"),
                ).copy(negated = true),
            ),
            steps = listOf(interpretation("torch.set", "state" to on)),
            score = 0.95,
        )
        val engine = engine(
            recognizer = TableRecognizer(single, mapOf("אם הסוללה לא חלשה תדליק את הפנס" to notLow)),
            builtins = listOf(battery),
        )
        val blocked = engine.handle(request("אם הסוללה לא חלשה תדליק את הפנס"))
        assertEquals("התנאי לא התקיים, ולכן לא עשיתי כלום.", assertInstanceOf(Response.Done::class.java, blocked).say)
        assertEquals("off", torchState)
        low = false
        assertInstanceOf(Response.Done::class.java, engine.handle(request("אם הסוללה לא חלשה תדליק את הפנס")))
        assertEquals("on", torchState)
    }

    @Test
    fun `a device trigger asks for its permission before it is saved, and repeats`() = runTest {
        val connect = "android.permission.BLUETOOTH_CONNECT"
        // As trigger.bluetooth answers: what to watch, its text, and the permission the app needs to see it.
        val bluetooth = FakeBuiltin("trigger.bluetooth") { args ->
            BuiltinResult(
                data = mapOf(
                    "watch" to "bluetooth",
                    "state" to "connected",
                    "kind" to args["kind"],
                    "text" to "כשהטלפון מתחבר לרכב בבלוטות'",
                    "permissions" to listOf(connect),
                ),
            )
        }
        val car = CompoundInterpretation(
            CompoundKind.AUTOMATION,
            trigger = interpretation("trigger.bluetooth", "kind" to SlotValue.Text("car")),
            steps = listOf(interpretation("torch.set", "state" to on)),
            repeat = Repeat.ONCE,
            score = 0.9,
        )
        val said = "כשאני מתחבר לרכב תדליק את הפנס"
        val granted = mutableSetOf<String>()
        val capabilities = object : CapabilityChecker {
            override fun isInstalled(packageName: String): Boolean = true

            override fun hasPermission(permission: String): Boolean = permission in granted

            override val sdkInt: Int = 34
        }
        val saved = mutableListOf<Plan>()
        val engine = engine(
            EngineOptions(automations = { plan -> saved.add(plan) }),
            TableRecognizer(single, mapOf(said to car)),
            builtins = listOf(bluetooth),
            capabilities = capabilities,
        )
        // The app turns "missing permissions: …" into a button that asks for it, and asks again once it is granted.
        val denied = assertInstanceOf(Response.Failed::class.java, engine.handle(request(said)))
        assertEquals("חסרה הרשאה כדי לעשות את זה.", denied.say)
        assertEquals("missing permissions: $connect", denied.reason)
        assertTrue(saved.isEmpty())

        granted += connect
        val asked = assertInstanceOf(Response.NeedsConfirmation::class.java, engine.handle(request(said)))
        assertEquals("לשמור אוטומציה? בכל פעם שהטלפון מתחבר לרכב בבלוטות': פנס: תדליק", asked.summary)
        assertEquals(Response.Done("שמרתי את האוטומציה."), engine.confirm(asked.token))
        // Said without "בכל פעם", an automation that waits for an event is still a rule.
        assertEquals(RepeatOption.Always, saved.single().options.repeat)
        assertEquals("off", torchState)
    }

    @Test
    fun `a condition that reads the phone asks for its permission, and one that cannot be checked is not saved`() =
        runTest {
            val location = "android.permission.ACCESS_BACKGROUND_LOCATION"
            val bluetooth = FakeBuiltin("trigger.bluetooth") {
                BuiltinResult(data = mapOf("watch" to "bluetooth", "text" to "כשהטלפון מתחבר לבלוטות'"))
            }
            // As device conditions answer in a dry run: no value, the text, and the permission to read the phone.
            val battery = FakeBuiltin("condition.battery.below") { args ->
                val percent = (args["percent"] as Number).toInt()
                if (percent !in 1..99) return@FakeBuiltin BuiltinResult.fail("'percent' is 1 to 99")
                BuiltinResult(data = mapOf("text" to "כשהסוללה ב-$percent% או פחות", "permissions" to location))
            }
            fun automation(percent: Double) = CompoundInterpretation(
                CompoundKind.AUTOMATION,
                trigger = interpretation("trigger.bluetooth"),
                conditions = listOf(
                    interpretation("condition.battery.below", "percent" to SlotValue.Number(percent, "$percent")),
                ),
                steps = listOf(interpretation("torch.set", "state" to on)),
                score = 0.9,
            )
            val granted = mutableSetOf<String>()
            val capabilities = object : CapabilityChecker {
                override fun isInstalled(packageName: String): Boolean = true

                override fun hasPermission(permission: String): Boolean = permission in granted

                override val sdkInt: Int = 34
            }
            val saved = mutableListOf<Plan>()
            val engine = engine(
                EngineOptions(automations = { plan -> saved.add(plan) }),
                TableRecognizer(single, mapOf("20" to automation(20.0), "150" to automation(150.0))),
                builtins = listOf(bluetooth, battery),
                capabilities = capabilities,
            )
            val denied = assertInstanceOf(Response.Failed::class.java, engine.handle(request("20")))
            assertEquals("missing permissions: $location", denied.reason)

            granted += location
            val asked = assertInstanceOf(Response.NeedsConfirmation::class.java, engine.handle(request("20")))
            assertEquals(
                "לשמור אוטומציה? בכל פעם שהטלפון מתחבר לבלוטות', רק כשהסוללה ב-20% או פחות: פנס: תדליק",
                asked.summary,
            )

            val never = assertInstanceOf(Response.Failed::class.java, engine.handle(request("150")))
            assertEquals("לא הצלחתי להבין איך לבדוק את התנאי, ולכן לא שמרתי את האוטומציה.", never.say)
            assertEquals("'percent' is 1 to 99", never.reason)
            assertTrue(saved.isEmpty())
        }

    @Test
    fun `a trigger alone is not a request`() = runTest {
        val arrive = interpretation("trigger.location.arrive", "place" to SlotValue.Entity(SlotType.PLACE, "הבית"))
        val recognizer = TableRecognizer(
            single = mapOf("כשאגיע הביתה" to listOf(arrive)),
            kinds = mapOf("trigger.location.arrive" to IntentKind.TRIGGER),
        )
        val response = engine(recognizer = recognizer).handle(request("כשאגיע הביתה"))
        assertInstanceOf(Response.NotUnderstood::class.java, response)
        assertTrue(recognizer.contexts.all { it.kinds == setOf(IntentKind.ACTION, IntentKind.QUERY) })
    }

    @Test
    fun `the last tool is a follow-up context for 60 seconds`() = runTest {
        val engine = engine()
        engine.handle(request("תרשום פתק לקנות חלב"))
        engine.handle(request("בלה", now = NOW.plusSeconds(30)))
        engine.handle(request("בלה", now = NOW.plusSeconds(120)))
        assertEquals(listOf(null, "notes.create", null), recognizer.contexts.map { it.lastToolId })
    }

    @Test
    fun `a failed run says the tool's failure text`() = runTest {
        val none = object : IntentLauncher {
            override suspend fun launch(intent: ResolvedIntent): LaunchResult = LaunchResult.NoHandler
        }
        val failed = assertInstanceOf(
            Response.Failed::class.java,
            engine(launcher = none).handle(request("תנווט לדיזנגוף")),
        )
        assertEquals("לא מצאתי אפליקציית ניווט.", failed.say)
        assertEquals(ToolInvoker.NO_HANDLER, failed.reason)
    }

    @Test
    fun `the answer parser reads simple replies`() {
        val parser = SimpleAnswerParser { if (it == "שלוש") 3.0 else null }
        val pack = EngineFixtures.pack
        fun spec(tool: String, param: String) = pack.tool(tool)!!.params.getValue(param)
        // No `prefer`: the next 7 o'clock after 14:00, as the NLU reads "ב-7".
        assertEquals(
            SlotValue.Time(LocalTime.of(19, 0), "ב-7"),
            parser.parse("ב-7", spec("alarm.set", "time"), emptyList(), NOW),
        )
        assertEquals(
            LocalTime.of(19, 15),
            (parser.parse("19:15", spec("alarm.set", "time"), emptyList(), NOW) as SlotValue.Time).time,
        )
        assertNull(parser.parse("מחר", spec("alarm.set", "time"), emptyList(), NOW))
        val power = EngineFixtures.registry().listEntries("torch.set", "state")!!
        assertEquals("off", (parser.parse("תכבה", spec("torch.set", "state"), power, NOW) as SlotValue.Enum).id)
        assertEquals("on", (parser.parse("on", spec("torch.set", "state"), power, NOW) as SlotValue.Enum).id)
        val place = parser.parse("ל-תל אביב", spec("navigate.to", "destination"), emptyList(), NOW) as SlotValue.Entity
        assertEquals("תל אביב", place.query)
        assertEquals(
            3.0,
            (
                parser.parse(
                    "שלוש",
                    spec("condition.battery.below", "percent"),
                    emptyList(),
                    NOW,
                ) as SlotValue.Number
                ).value,
        )
        assertEquals(SlotValue.Text("שלום"), parser.parse("שלום.", spec("notes.create", "text"), emptyList(), NOW))
    }

    @Test
    fun `answers are read like the same words in a request`() {
        val parser = SimpleAnswerParser()
        fun parse(text: String, type: ParamType, prefer: TimePrefer? = null) =
            parser.parse(text, ParamSpec(type = type, required = true, prefer = prefer), emptyList(), NOW)
        fun time(text: String, prefer: TimePrefer? = null) =
            (parse(text, ParamType.TIME, prefer) as SlotValue.Time).time
        fun number(text: String, type: ParamType) = (parse(text, type) as SlotValue.Number).value

        assertEquals(LocalTime.of(10, 0), time("בעשר", TimePrefer.DAYTIME))
        assertEquals(LocalTime.of(7, 0), time("בשבע", TimePrefer.MORNING))
        assertEquals(LocalTime.of(19, 45), time("רבע לשמונה"))
        assertEquals(LocalTime.of(16, 0), time("בארבע אחרי הצהריים", TimePrefer.MORNING))
        assertNull(parse("בשבוע הבא", ParamType.TIME))

        assertEquals(10.0, number("ב-10", ParamType.INTEGER))
        assertEquals(10.0, number("בעשירי", ParamType.INTEGER))
        assertEquals(10.0, number("עשרה", ParamType.INTEGER))
        assertEquals(21.0, number("עשרים ואחת", ParamType.NUMBER))
        assertEquals(20.0, number("עשרים אחוז", ParamType.PERCENT))
        assertNull(parse("2.5", ParamType.INTEGER))
        assertNull(parse("בבית", ParamType.INTEGER))

        // Words that repeat the question are left out, when the reply is not a value with them.
        val day = ParamSpec(type = ParamType.INTEGER, required = true, ask = LocalizedText(he = "באיזה יום בחודש?"))
        assertEquals(10.0, (parser.parse("בעשירי לחודש", day, emptyList(), NOW) as SlotValue.Number).value)
        assertEquals(10.0, (parser.parse("ביום העשירי בחודש", day, emptyList(), NOW) as SlotValue.Number).value)
        assertEquals(15.0, (parser.parse("ה-15 בחודש", day, emptyList(), NOW) as SlotValue.Number).value)
        assertNull(parser.parse("בחודש הבא", day, emptyList(), NOW))

        assertEquals(900L, (parse("רבע שעה", ParamType.DURATION) as SlotValue.Duration).seconds)
        assertEquals(600L, (parse("עשר", ParamType.DURATION) as SlotValue.Duration).seconds)
        assertEquals(LocalDate.of(2026, 12, 22), (parse("ביום שלישי", ParamType.DATE) as SlotValue.Date).date)
        assertEquals(
            LocalDateTime.of(2026, 12, 17, 8, 0),
            (parse("מחר בשמונה", ParamType.DATETIME) as SlotValue.DateTime).dateTime,
        )
    }

    @Test
    fun `an answer with a day alone stays a day when the param asks how it was said`() {
        val parser = SimpleAnswerParser()
        val spec = ParamSpec(type = ParamType.DATETIME, required = true, asSaid = true)
        fun parse(text: String) = parser.parse(text, spec, emptyList(), NOW) as SlotValue.DateTime
        assertEquals(true, parse("מחר").dayOnly)
        assertEquals(false, parse("מחר בשמונה").dayOnly)
        assertEquals(SaidCalendar.HEBREW, parse("בי״ז בתמוז").calendar)
        assertEquals(
            false,
            (parser.parse("מחר", spec.copy(asSaid = false), emptyList(), NOW) as SlotValue.DateTime).dayOnly,
        )
    }

    @Test
    fun `an answer to which days can be one day`() {
        val parser = SimpleAnswerParser()
        val days = ParamSpec(type = ParamType.WEEKDAYS, required = true)
        assertEquals(
            SlotValue.Weekdays(setOf(DayOfWeek.TUESDAY), "ביום שלישי"),
            parser.parse("ביום שלישי.", days, emptyList(), NOW),
        )
        val workDays = parser.parse("בימי חול", days, emptyList(), NOW) as SlotValue.Weekdays
        assertEquals(5, workDays.days.size)
        assertNull(parser.parse("בשמונה", days, emptyList(), NOW))
    }
}

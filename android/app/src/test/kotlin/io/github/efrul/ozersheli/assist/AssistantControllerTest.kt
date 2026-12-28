package io.github.efrul.ozersheli.assist

import io.github.efrul.ozersheli.designsystem.component.ChipItem
import io.github.efrul.ozersheli.designsystem.component.ResultTone
import io.github.efrul.ozersheli.engine.AssistantEngine
import io.github.efrul.ozersheli.engine.InputSource
import io.github.efrul.ozersheli.engine.Plan
import io.github.efrul.ozersheli.engine.PlanStep
import io.github.efrul.ozersheli.engine.Request
import io.github.efrul.ozersheli.engine.Response
import io.github.efrul.ozersheli.engine.ResultRow
import io.github.efrul.ozersheli.engine.RunReport
import io.github.efrul.ozersheli.engine.Suggestion
import io.github.efrul.ozersheli.nlu.HeardFix
import io.github.efrul.ozersheli.stt.SpeechError
import io.github.efrul.ozersheli.stt.SpeechEvent
import io.github.efrul.ozersheli.stt.SpeechPort
import io.github.efrul.ozersheli.tts.SpeakerPort
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneId

class AssistantControllerTest {
    private val clock = Clock.fixed(Instant.parse("2026-12-16T10:00:00Z"), ZoneId.of("Asia/Jerusalem"))

    private class FakeEngine : AssistantEngine {
        val requests = mutableListOf<Request>()
        val confirmed = mutableListOf<String>()
        var undos = 0
        var next: Response = Response.Done("רשמתי: לקנות חלב", undoable = true)

        /** What each text gets, in place of [next]. */
        var nextFor: ((String) -> Response)? = null

        override suspend fun handle(request: Request): Response {
            requests += request
            return nextFor?.invoke(request.text) ?: next
        }

        override suspend fun confirm(token: String): Response {
            confirmed += token
            return Response.Done("שלחתי.")
        }

        override suspend fun undo(): Response {
            undos++
            return Response.Done("ביטלתי.")
        }

        val ran = mutableListOf<String>()
        var nextRun: Response = Response.Done("הדלקתי את הפנס.")

        override suspend fun run(plan: Plan, label: String, onRan: (suspend (RunReport) -> Unit)?): Response {
            ran += label
            return nextRun
        }
    }

    private class FakeSpeech : SpeechPort {
        var onEvent: ((SpeechEvent) -> Unit)? = null
        var biasing: List<String> = emptyList()
        var starts = 0
        var stops = 0

        override fun start(biasing: List<String>, onEvent: (SpeechEvent) -> Unit) {
            this.biasing = biasing
            this.onEvent = onEvent
            starts++
        }

        override fun stop() {
            stops++
        }

        override fun cancel() = Unit

        override fun release() = Unit
    }

    private class FakeSpeaker : SpeakerPort {
        val said = mutableListOf<String>()
        var stops = 0
        var released = false
        private var onDone: ((Boolean) -> Unit)? = null

        override fun speak(text: String, onDone: (cutOff: Boolean) -> Unit) {
            said += text
            this.onDone = onDone
        }

        /** The voice reached the end of what it was given last, or another app [cutOff] what it said. */
        fun finish(cutOff: Boolean = false) {
            onDone?.invoke(cutOff)
            onDone = null
        }

        override fun stop() {
            stops++
            onDone = null
        }

        override fun release() {
            released = true
        }
    }

    private fun TestScope.controller(
        engine: AssistantEngine,
        speech: SpeechPort? = null,
        handled: MutableList<Pair<Request, Response>> = mutableListOf(),
        speaker: SpeakerPort? = null,
        speakReplies: (spoken: Boolean) -> Boolean = { it },
        listenAfterQuestion: () -> Boolean = { true },
        byName: suspend (Request) -> Response? = { null },
        hearing: () -> List<HeardFix> = { emptyList() },
    ) = AssistantController(
        engine = engine,
        scope = this,
        speech = speech,
        clock = clock,
        otherLabel = "אחר…",
        failedSay = { FAILED },
        biasing = { listOf("קניות") },
        onHandled = { request, response -> handled += request to response },
        speaker = speaker,
        speakReplies = speakReplies,
        listenAfterQuestion = listenAfterQuestion,
        byName = byName,
        hearing = hearing,
    )

    private fun FakeSpeech.say(text: String) = onEvent!!(SpeechEvent.Final(listOf(text), emptyList()))

    @Test
    fun `a personal action's name runs it, but not as the answer to a question`() = runTest {
        val engine = FakeEngine()
        val asked = mutableListOf<String>()
        val c = controller(engine, byName = { request ->
            asked += request.text
            if (request.text == "שלום בית") Response.Done("התקשרתי לנועה.") else null
        })

        c.submitText("שלום בית")
        advanceUntilIdle()
        assertEquals("התקשרתי לנועה.", c.state.value.result?.title)
        assertEquals("the engine did not see it", emptyList<Request>(), engine.requests)

        c.submitText("מה השעה")
        advanceUntilIdle()
        assertEquals(listOf("מה השעה"), engine.requests.map { it.text })

        engine.next = Response.NeedsInput("מה לרשום?", "text", emptyList())
        c.submitText("תרשום פתק")
        advanceUntilIdle()
        c.submitText("שלום בית")
        advanceUntilIdle()
        assertEquals("an answer goes to the question", "שלום בית", engine.requests.last().text)
        assertEquals(listOf("שלום בית", "מה השעה", "תרשום פתק"), asked)
    }

    @Test
    fun `a spoken conversation is answered aloud, a typed one is not`() = runTest {
        val engine = FakeEngine()
        val speech = FakeSpeech()
        val speaker = FakeSpeaker()
        var enabled = true
        val c = controller(engine, speech, speaker = speaker, speakReplies = { it && enabled })

        c.submitText("תוסיף חלב")
        advanceUntilIdle()
        assertEquals("typed: no voice", emptyList<String>(), speaker.said)

        engine.next = Response.NeedsInput("מתי להזכיר?", "when", listOf("בעוד שעה"))
        c.startListening()
        advanceUntilIdle()
        speech.say("תזכיר לי לקנות חלב")
        advanceUntilIdle()
        assertEquals(listOf("מתי להזכיר?"), speaker.said)

        engine.next = Response.Done("כיוונתי תזכורת ב-08:00 🔔")
        c.onChip(c.state.value.result!!.chips.first())
        advanceUntilIdle()
        assertEquals("a chip in a spoken conversation keeps the voice", "כיוונתי תזכורת ב08:00", speaker.said.last())

        c.startTyping()
        assertTrue("typing silences the answer", speaker.stops > 0)
        c.submitTyped()
        c.onTextChange("עוד משהו")
        c.submitTyped()
        advanceUntilIdle()
        assertEquals(2, speaker.said.size)

        enabled = false
        c.startListening()
        advanceUntilIdle()
        speech.say("מה השעה")
        advanceUntilIdle()
        assertEquals("the setting turns it off", 2, speaker.said.size)

        c.release()
        assertTrue(speaker.released)
    }

    @Test
    fun `with always, a typed request is answered aloud too, and its question opens no microphone`() = runTest {
        val engine = FakeEngine()
        val speech = FakeSpeech()
        val speaker = FakeSpeaker()
        val c = controller(engine, speech, speaker = speaker, speakReplies = { true })
        engine.next = Response.NeedsInput("מתי להזכיר?", "when")
        c.submitText("תזכיר לי לקנות חלב")
        advanceUntilIdle()
        assertEquals(listOf("מתי להזכיר?"), speaker.said)
        speaker.finish()
        advanceUntilIdle()
        assertEquals("the answer is typed as well", 0, speech.starts)
    }

    @Test
    fun `which of the rows was meant is asked aloud, and its answer listened to`() = runTest {
        val engine = FakeEngine()
        val speech = FakeSpeech()
        val speaker = FakeSpeaker()
        val c = controller(engine, speech, speaker = speaker)
        val rows = listOf("נועם לוי", "נועם כהן").map { ResultRow(it, request = "להתקשר ל$it") }
        engine.next = Response.Done("לאיזה נועם? נועם לוי או נועם כהן?", rows = rows)
        c.startListening()
        advanceUntilIdle()
        speech.say("תתקשר לנועם")
        advanceUntilIdle()
        assertEquals("not while it is being asked", 1, speech.starts)
        speaker.finish()
        advanceUntilIdle()
        assertEquals(2, speech.starts)
        assertEquals("the rows stay to be tapped", rows, c.state.value.result!!.rows)
        assertTrue(c.state.value.showsResult)

        engine.next = Response.Done("מתקשרים לנועם לוי.")
        speech.say("לוי")
        advanceUntilIdle()
        assertEquals("the engine picks the row", "לוי", engine.requests.last().text)
    }

    @Test
    fun `a tapped row answers in the same sheet, and back brings the card it was on (screens 18)`() = runTest {
        val engine = FakeEngine()
        val c = controller(engine)
        val row = ResultRow("לגילה", value = "4 דק׳", badge = "71", request = "קו 71 תחנה 2186")
        engine.next = Response.Done("בתחנה סילבר/הדקל:\nקו 71 לגילה: בעוד 4 דקות", rows = listOf(row))
        c.submitText("תחנה 2186")
        advanceUntilIdle()
        val stop = c.state.value
        assertFalse("a first answer has nowhere to go back to", ResultAction.BACK in stop.result!!.actions)

        engine.next = Response.Done("קו 71 בתחנה סילבר/הדקל: בעוד 4 דקות.")
        c.onChip(ChipItem(label = row.title, key = ChipKeys.row(row.request!!)))
        advanceUntilIdle()
        assertEquals("קו 71 תחנה 2186", engine.requests.last().text)
        assertEquals(ResultAction.BACK, c.state.value.result!!.actions.first())

        assertTrue(c.onAction(ResultAction.BACK))
        assertEquals(stop, c.state.value)

        // A request that is not a row starts over.
        c.submitText("מה השעה")
        advanceUntilIdle()
        assertNull(c.state.value.back)
        assertFalse(ResultAction.BACK in c.state.value.result!!.actions)
    }

    @Test
    fun `an answer that failed is tried again as the answer to its request`() = runTest {
        val engine = FakeEngine()
        val c = controller(engine)
        val answers = mapOf(
            "תנגן את שירי הדרך" to Response.NeedsInput("שיר, אמן, אלבום או תיקייה?", "which"),
            "תיקייה" to Response.Failed("צריך גישה לקובצי המוזיקה."),
        )
        for (text in answers.keys) {
            engine.next = answers.getValue(text)
            c.submitText(text)
            advanceUntilIdle()
        }
        engine.requests.clear()
        engine.nextFor = answers::getValue
        // The permission was granted: "תיקייה" alone would open the player.
        repeat(2) { c.rerun() }
        advanceUntilIdle()
        assertEquals(listOf("תנגן את שירי הדרך", "תיקייה"), engine.requests.map { it.text }.takeLast(2))
        assertEquals("תיקייה", c.state.value.heard)

        // A request that answers nothing is alone again.
        engine.requests.clear()
        engine.nextFor = null
        engine.next = Response.Failed("אין רשת.")
        c.submitText("מה מזג האוויר")
        advanceUntilIdle()
        c.onAction(ResultAction.RETRY)
        advanceUntilIdle()
        assertEquals(listOf("מה מזג האוויר", "מה מזג האוויר"), engine.requests.map { it.text })
    }

    @Test
    fun `trying again what was partly done takes that back first, or leaves it out by hand`() = runTest {
        val engine = FakeEngine()
        val c = controller(engine)
        engine.next = Response.Failed("רשמתי. הפנס לא נדלק.", done = "רשמתי.", undoable = true)
        c.submitText("תרשום חלב ותדליק את הפנס")
        advanceUntilIdle()
        assertEquals(listOf(ResultAction.UNDO, ResultAction.RETRY), c.state.value.result!!.actions)
        c.onAction(ResultAction.RETRY)
        advanceUntilIdle()
        assertEquals(1, engine.undos)
        assertEquals(2, engine.requests.size)

        engine.next = Response.Failed("שלחתי. הפנס לא נדלק.", done = "שלחתי.")
        c.submitText("תשלח לאמא שהגעתי ותדליק את הפנס")
        advanceUntilIdle()
        assertEquals(listOf(ResultAction.EDIT), c.state.value.result!!.actions)
        c.rerun()
        advanceUntilIdle()
        assertEquals("it is not sent twice", 3, engine.requests.size)
        assertEquals(AssistantPhase.TYPING, c.state.value.phase)
        assertEquals(1, engine.undos)
    }

    @Test
    fun `try again after an action that failed runs the action again, not its name as a request`() = runTest {
        val engine = FakeEngine()
        val c = controller(engine)
        val plan = Plan(steps = listOf(PlanStep(id = "s1", call = "torch.set")))
        engine.nextRun = Response.Failed("לא הצלחתי.")
        c.runPlan(plan, "פנס")
        advanceUntilIdle()

        engine.nextRun = Response.Done("הדלקתי את הפנס.")
        assertTrue(c.onAction(ResultAction.RETRY))
        advanceUntilIdle()
        assertEquals(listOf("פנס", "פנס"), engine.ran)
        assertTrue("its name is not sent as a request", engine.requests.isEmpty())

        // A request after it is tried again as a request.
        engine.next = Response.Failed("לא הצלחתי.")
        c.submitText("תדליק את הפנס")
        advanceUntilIdle()
        c.onAction(ResultAction.RETRY)
        advanceUntilIdle()
        assertEquals(2, engine.requests.size)
        assertEquals(2, engine.ran.size)
    }

    @Test
    fun `an action's plan runs through the engine, quietly when done, with its card when it asks first`() = runTest {
        val engine = FakeEngine()
        val handled = mutableListOf<Pair<Request, Response>>()
        val c = controller(engine, handled = handled)
        var after = 0
        val plan = Plan(listOf(PlanStep("s1", "torch.set")))

        c.runPlan(plan, "פנס", InputSource.WIDGET, quiet = true) { after++ }
        advanceUntilIdle()
        assertEquals(listOf("פנס"), engine.ran)
        assertEquals("a switch shows its state on its tile, not a card", AssistantPhase.IDLE, c.state.value.phase)
        assertEquals(1, after)
        assertEquals("פנס", handled.single().first.text)
        assertEquals(InputSource.WIDGET, handled.single().first.source)
        assertTrue(engine.requests.isEmpty())

        engine.nextRun = Response.NeedsConfirmation("לשלוח הודעה לדני?", null, "t1")
        c.runPlan(plan, "הודעה לדני", quiet = true)
        advanceUntilIdle()
        assertEquals(AssistantPhase.RESULT, c.state.value.phase)
        assertEquals("הודעה לדני", c.state.value.heard)
        c.onAction(ResultAction.CONFIRM)
        advanceUntilIdle()
        assertEquals(listOf("t1"), engine.confirmed)
    }

    @Test
    fun `a typed request goes through thinking to a result, and is recorded`() = runTest {
        val engine = FakeEngine()
        val handled = mutableListOf<Pair<Request, Response>>()
        val c = controller(engine, handled = handled)
        c.startTyping("פתק: ")
        assertEquals(AssistantPhase.TYPING, c.state.value.phase)
        c.onTextChange("פתק: לקנות חלב")
        c.submitTyped()
        assertEquals(AssistantPhase.THINKING, c.state.value.phase)
        advanceUntilIdle()

        val state = c.state.value
        assertEquals(AssistantPhase.RESULT, state.phase)
        assertEquals(ResultTone.SUCCESS, state.result?.tone)
        assertTrue(ResultAction.UNDO in state.result!!.actions)
        assertTrue(state.result!!.autoClose)
        assertEquals("פתק: לקנות חלב", engine.requests.single().text)
        assertEquals(InputSource.TYPED, engine.requests.single().source)
        assertEquals(1, handled.size)

        assertTrue(c.onAction(ResultAction.UNDO))
        advanceUntilIdle()
        assertEquals(1, engine.undos)
    }

    @Test
    fun `speech partials show in the bar and the final hypotheses become one voice request`() = runTest {
        val engine = FakeEngine()
        val speech = FakeSpeech()
        val c = controller(engine, speech)
        c.onMic()
        advanceUntilIdle()
        assertEquals(AssistantPhase.LISTENING, c.state.value.phase)
        assertEquals(listOf("קניות"), speech.biasing)

        speech.onEvent!!(SpeechEvent.Level(0.6f))
        speech.onEvent!!(SpeechEvent.Partial("תוסיף חלב"))
        assertEquals(0.6f, c.level.value)
        assertEquals("תוסיף חלב", c.state.value.text)

        c.onMic() // second tap: stop listening and let the engine deliver the final result
        assertEquals(1, speech.stops)
        speech.onEvent!!(SpeechEvent.Final(listOf("תוסיף חלב לקניות", "תוסיף חלה לקניות"), emptyList()))
        advanceUntilIdle()

        val request = engine.requests.single()
        assertEquals("תוסיף חלב לקניות", request.text)
        assertEquals(listOf("תוסיף חלה לקניות"), request.alternatives)
        assertEquals(InputSource.VOICE, request.source)
        assertEquals(AssistantPhase.RESULT, c.state.value.phase)
        assertEquals(0f, c.level.value)
    }

    @Test
    fun `listening for one tool sends it with what is said and with the answer to its question, and no further`() =
        runTest {
            val engine = FakeEngine()
            val speech = FakeSpeech()
            val asked = mutableListOf<String>()
            val c = controller(engine, speech, listenAfterQuestion = { false }, byName = { request ->
                asked += request.text
                null
            })

            engine.next = Response.NeedsInput("מה לנגן?", "query")
            c.startListening("music.play")
            advanceUntilIdle()
            speech.say("אממ")
            advanceUntilIdle()
            c.startListening()
            advanceUntilIdle()
            engine.next = Response.Done("ביקשתי מהנגן לנגן את נגה ברק.")
            speech.say("נגה ברק")
            advanceUntilIdle()
            c.startListening()
            advanceUntilIdle()
            speech.say("מה השעה")
            advanceUntilIdle()

            assertEquals(listOf("music.play", "music.play", null), engine.requests.map { it.tool })
            assertEquals("a song by the words of a command is still a song", listOf("מה השעה"), asked)

            c.startListening("phone.call")
            c.reset()
            c.submitText("דנה")
            advanceUntilIdle()
            assertEquals("a reset ends it", null, engine.requests.last().tool)
        }

    @Test
    fun `questions, choices and confirmations stay in the flow`() = runTest {
        val engine = FakeEngine()
        val c = controller(engine)

        engine.next = Response.NeedsInput("מתי להזכיר?", "when", listOf("בעוד שעה", "מחר בבוקר"))
        c.submitText("תזכיר לי לקנות חלב")
        advanceUntilIdle()
        val question = c.state.value.result!!
        assertEquals(ResultTone.QUESTION, question.tone)
        assertTrue(question.awaitingAnswer)
        assertEquals(listOf("בעוד שעה", "מחר בבוקר", "אחר…"), question.chips.map { it.label })

        engine.next = Response.DidYouMean(listOf(Suggestion("להציג את הרשימה", "lists.show", "מה ברשימת הקניות")))
        c.onChip(question.chips.first())
        advanceUntilIdle()
        assertEquals("בעוד שעה", engine.requests.last().text)
        val choices = c.state.value.result!!
        c.onOption(choices.options.single())
        advanceUntilIdle()
        assertEquals("מה ברשימת הקניות", engine.requests.last().text)
        assertEquals("lists.show", engine.requests.last().tool)

        engine.next = Response.NeedsConfirmation("לשלוח לאמא: אני בדרך", card = null, token = "t-1")
        c.submitText("תשלח לאמא שאני בדרך")
        advanceUntilIdle()
        assertEquals(listOf(ResultAction.CANCEL, ResultAction.CONFIRM), c.state.value.result!!.actions)
        c.onAction(ResultAction.CONFIRM)
        advanceUntilIdle()
        assertEquals(listOf("t-1"), engine.confirmed)
    }

    @Test
    fun `a picked option is sent as its words and tool, and try again sends that again, as of now and once`() =
        runTest {
            // U54: the option went as its label, which "נסו שוב", "עריכה" and history read as a new request.
            val engine = FakeEngine()
            var instant = Instant.parse("2026-12-16T10:00:00Z")
            val moving = object : Clock() {
                override fun getZone(): ZoneId = ZoneId.of("Asia/Jerusalem")

                override fun withZone(zone: ZoneId?): Clock = this

                override fun instant(): Instant = instant
            }
            val c = AssistantController(engine, this, null, moving, "אחר…", { FAILED })
            val words = "איך מגיעים מהתחנה המרכזית לטכניון"
            engine.next = Response.DidYouMean(
                listOf(Suggestion("מסלול בתחבורה ציבורית: התחנה המרכזית, הטכניון", "transit.route", words)),
            )
            c.submitText(words)
            advanceUntilIdle()
            engine.next = Response.Failed("לא הצלחתי.")
            c.onOption(c.state.value.result!!.options.single())
            advanceUntilIdle()
            val picked = engine.requests.last()
            assertEquals(words, picked.text)
            assertEquals("transit.route", picked.tool)
            assertEquals(words, c.state.value.heard)

            instant = instant.plusSeconds(600)
            assertTrue(c.onAction(ResultAction.RETRY))
            // A second tap while it runs is not another request.
            c.onAction(ResultAction.RETRY)
            advanceUntilIdle()
            assertEquals(3, engine.requests.size)
            assertEquals(picked.copy(now = picked.now!!.plusMinutes(10)), engine.requests.last())

            c.onAction(ResultAction.EDIT)
            advanceUntilIdle()
            assertEquals(words, c.state.value.text)

            c.runAgain(words, "transit.route")
            advanceUntilIdle()
            assertEquals("transit.route", engine.requests.last().tool)
        }

    @Test
    fun `edit undoes what was done and opens the request in the keyboard`() = runTest {
        // The design review (D7, D22): "עריכה" and a tap on the interpretation fix the request.
        val engine = FakeEngine()
        val c = controller(engine)
        c.submitText("תזכיר לי מחר בשמונה לקנות חלב")
        advanceUntilIdle()
        val done = c.state.value
        assertEquals("תזכיר לי מחר בשמונה לקנות חלב", done.heard)
        assertEquals(listOf(ResultAction.UNDO, ResultAction.EDIT), done.result!!.actions)

        assertTrue(c.onAction(ResultAction.EDIT))
        advanceUntilIdle()
        assertEquals(1, engine.undos)
        assertEquals(AssistantPhase.TYPING, c.state.value.phase)
        assertEquals("תזכיר לי מחר בשמונה לקנות חלב", c.state.value.text)

        // Nothing to undo: the keyboard opens with the request all the same.
        engine.next = Response.Done("השעה 12:00.")
        c.submitText("מה השעה")
        advanceUntilIdle()
        c.onAction(ResultAction.EDIT)
        advanceUntilIdle()
        assertEquals(1, engine.undos)
        assertEquals("מה השעה", c.state.value.text)
    }

    @Test
    fun `engine failures and missing speech become result cards, and the host handles open`() = runTest {
        val failing = object : AssistantEngine {
            override suspend fun handle(request: Request): Response = error("boom")
            override suspend fun confirm(token: String): Response = error("boom")
            override suspend fun undo(): Response = error("boom")
        }
        val c = controller(failing)
        c.submitText("משהו")
        advanceUntilIdle()
        assertEquals(ResultTone.PROBLEM, c.state.value.result?.tone)
        // "משהו השתבש. נסו שוב." is two parts: a title and a line.
        val failure = c.state.value.result!!
        assertEquals(FAILED, (listOf(failure.title) + failure.lines).joinToString(" "))

        c.startListening() // no speech port in this controller
        assertEquals(SpeechError.NO_ENGINE.toResultUi(), c.state.value.result)
        assertFalse(c.onAction(ResultAction.OPEN))

        c.reset()
        assertEquals(AssistantUiState(), c.state.value)
        assertNull(c.state.value.result)
    }

    @Test
    fun `plus opens its menu in any state, an answer gives way to it, and a second tap closes it`() = runTest {
        val engine = FakeEngine()
        val speech = FakeSpeech()
        val c = controller(engine, speech)

        c.onPlus()
        assertTrue(c.state.value.createOpen)
        c.onPlus()
        assertFalse(c.state.value.createOpen)

        // Over an answer (where it used to do nothing): the answer goes, the menu opens.
        c.submitText("תוסיף חלב")
        advanceUntilIdle()
        assertEquals(AssistantPhase.RESULT, c.state.value.phase)
        c.onPlus()
        assertTrue(c.state.value.createOpen)
        assertNull(c.state.value.result)
        assertEquals(AssistantPhase.IDLE, c.state.value.phase)

        // While typing, the text stays under the menu; choosing a note starts typing its request.
        c.reset()
        c.startTyping()
        c.onTextChange("תזכיר לי")
        c.onPlus()
        assertTrue(c.state.value.createOpen)
        assertEquals("תזכיר לי", c.state.value.text)
        c.onChip(createChip(ChipKeys.type("פתק: ")))
        assertFalse(c.state.value.createOpen)
        assertEquals("פתק: ", c.state.value.text)

        // Listening, or sending a request, closes it.
        c.onPlus()
        c.startListening()
        assertFalse(c.state.value.createOpen)
        c.openCreate()
        assertTrue(c.state.value.createOpen)
        c.submitText("מה השעה")
        assertFalse(c.state.value.createOpen)
    }

    private fun createChip(key: String) = ChipItem(label = "פתק", key = key)

    @Test
    fun `after a spoken question the microphone opens once it was said, and silence leaves the question`() = runTest {
        // The use review, U10: "לאיזו שעה?" was asked, and nothing listened to the answer.
        val engine = FakeEngine()
        val speech = FakeSpeech()
        val speaker = FakeSpeaker()
        val c = controller(engine, speech, speaker = speaker)
        val question = Response.NeedsInput("לאיזו שעה?", "time", listOf("07:00", "08:00"))
        engine.next = question
        c.startListening()
        advanceUntilIdle()
        speech.say("תכוון שעון מעורר")
        advanceUntilIdle()
        assertEquals(AssistantPhase.RESULT, c.state.value.phase)
        assertTrue("the question is being said", c.state.value.speaking)
        assertEquals("and the microphone waits for its end", 1, speech.starts)

        speaker.finish()
        advanceUntilIdle()
        assertEquals(AssistantPhase.LISTENING, c.state.value.phase)
        assertEquals(2, speech.starts)
        assertFalse(c.state.value.speaking)
        assertTrue("the question stays on screen", c.state.value.showsResult)

        // Nothing was said: no error, and the question is there with its chips. It does not start all over again.
        speech.onEvent!!(SpeechEvent.Error(SpeechError.NO_MATCH))
        advanceUntilIdle()
        assertEquals(AssistantPhase.RESULT, c.state.value.phase)
        assertEquals("לאיזו שעה?", c.state.value.result?.title)
        assertEquals(listOf("07:00", "08:00", "אחר…"), c.state.value.result?.chips?.map { it.label })
        assertEquals(2, speech.starts)

        // Another question, and this time its answer.
        c.startListening()
        advanceUntilIdle()
        speech.say("מחר")
        advanceUntilIdle()
        speaker.finish()
        advanceUntilIdle()
        engine.next = Response.Done("כיוונתי שעון ל-07:00.")
        speech.say("שבע")
        advanceUntilIdle()
        assertEquals("שבע", engine.requests.last().text)
        speaker.finish()
        advanceUntilIdle()
        assertEquals("an answer is not listened after", AssistantPhase.RESULT, c.state.value.phase)
    }

    @Test
    fun `a yes or no question and a choice are listened to as well`() = runTest {
        val engine = FakeEngine()
        val speech = FakeSpeech()
        val speaker = FakeSpeaker()
        val c = controller(engine, speech, speaker = speaker)
        val questions = listOf(
            Response.NeedsConfirmation("שליחת SMS: אמא, אני בדרך. לבצע?", card = null, token = "t-1"),
            Response.DidYouMean(listOf(Suggestion("פתק: חלב", "notes.create", "פתק חלב"))),
        )
        for (question in questions) {
            engine.next = question
            c.startListening()
            advanceUntilIdle()
            speech.say("משהו")
            advanceUntilIdle()
            val card = c.state.value.result
            speaker.finish()
            advanceUntilIdle()
            assertEquals(AssistantPhase.LISTENING, c.state.value.phase)
            assertEquals("its buttons stay within reach", card, c.state.value.result)
            assertTrue(c.state.value.showsResult)
        }
    }

    @Test
    fun `the microphone does not open by itself for whoever typed, turned it off or moved on`() = runTest {
        val engine = FakeEngine()
        val speech = FakeSpeech()
        val speaker = FakeSpeaker()
        var on = true
        val c = controller(engine, speech, speaker = speaker, listenAfterQuestion = { on })
        engine.next = Response.NeedsInput("מתי להזכיר?", "when", listOf("בעוד שעה"))

        c.submitText("תזכיר לי לקנות חלב")
        advanceUntilIdle()
        assertEquals("typed", 0, speech.starts)

        fun ask() {
            c.startListening()
            advanceUntilIdle()
            speech.say("תזכיר לי לקנות חלב")
            advanceUntilIdle()
        }
        ask()
        c.startTyping()
        speaker.finish()
        advanceUntilIdle()
        assertEquals("typing the answer", AssistantPhase.TYPING, c.state.value.phase)

        ask()
        c.onPlus()
        speaker.finish()
        advanceUntilIdle()
        assertEquals("something else is open", AssistantPhase.IDLE, c.state.value.phase)

        on = false
        ask()
        speaker.finish()
        advanceUntilIdle()
        assertEquals("turned off in settings", AssistantPhase.RESULT, c.state.value.phase)
        assertEquals(3, speech.starts)
    }

    @Test
    fun `nor when the question cannot be seen, or another app speaks over it`() = runTest {
        val engine = FakeEngine()
        val speech = FakeSpeech()
        val speaker = FakeSpeaker()
        val c = controller(engine, speech, speaker = speaker)
        engine.next = Response.NeedsInput("מתי להזכיר?", "when", listOf("בעוד שעה"))
        c.startListening()
        advanceUntilIdle()
        speech.say("תזכיר לי לקנות חלב")
        advanceUntilIdle()
        // The settings were opened while it was being said: the dashboard, with its card, is behind them.
        c.inSight = false
        speaker.finish()
        advanceUntilIdle()
        assertEquals(AssistantPhase.RESULT, c.state.value.phase)
        assertEquals(1, speech.starts)

        c.inSight = true
        c.startListening()
        advanceUntilIdle()
        speech.say("תזכיר לי לקנות חלב")
        advanceUntilIdle()
        // A screen reader reads the card with the same engine. The microphone would hear it as the answer.
        speaker.finish(cutOff = true)
        advanceUntilIdle()
        assertEquals(AssistantPhase.RESULT, c.state.value.phase)
        assertFalse("nothing is being said any more", c.state.value.speaking)
        assertEquals(2, speech.starts)
    }

    @Test
    fun `with the voice off the question is only read, so its answer is listened to at once`() = runTest {
        val engine = FakeEngine()
        val speech = FakeSpeech()
        val handled = mutableListOf<Pair<Request, Response>>()
        val c = controller(engine, speech, handled, FakeSpeaker(), speakReplies = { false })
        engine.next = Response.NeedsInput("מתי להזכיר?", "when")
        c.startListening()
        advanceUntilIdle()
        speech.say("תזכיר לי לקנות חלב")
        advanceUntilIdle()
        assertEquals(AssistantPhase.LISTENING, c.state.value.phase)
        assertEquals("the request is in the history all the same", 1, handled.size)
    }

    @Test
    fun `an answer that is read stays, and goes on in the app that opens`() = runTest {
        // The use review, U5: a drag up opened the app, and the answer was gone.
        val engine = FakeEngine()
        val c = controller(engine)
        assertNull("nothing on screen", c.shownAnswer())
        c.submitText("תוסיף חלב")
        advanceUntilIdle()
        assertTrue(c.state.value.result!!.autoClose)
        c.keepOpen()
        assertFalse(c.state.value.result!!.autoClose)

        val app = controller(engine)
        app.show(c.shownAnswer()!!)
        assertEquals(AssistantPhase.RESULT, app.state.value.phase)
        assertEquals(c.state.value.result, app.state.value.result)
        assertEquals("תוסיף חלב", app.state.value.heard)
        // Its buttons work there.
        app.onAction(ResultAction.EDIT)
        advanceUntilIdle()
        assertEquals(1, engine.undos)
        assertEquals("תוסיף חלב", app.state.value.text)

        // A speech error is no answer, and has no request above it.
        c.startListening()
        assertNull(c.state.value.heard)
        assertNull(c.shownAnswer())
    }

    @Test
    fun `a request that needed a permission runs again once it is granted`() = runTest {
        val engine = FakeEngine()
        val c = controller(engine)
        engine.next =
            Response.Failed("כדי לקרוא את היומן צריך גישה אליו.", "permission android.permission.READ_CALENDAR")
        c.submitText("מה יש לי מחר ביומן")
        advanceUntilIdle()
        assertEquals(listOf(ResultAction.GRANT_CALENDAR), c.state.value.result?.actions)
        // Asking for a permission needs an activity: the host does it.
        assertFalse(c.onAction(ResultAction.GRANT_CALENDAR))
        assertEquals("מה יש לי מחר ביומן", c.lastAsked?.text)

        engine.next = Response.Done("מחר יש ביומן אירוע אחד.\n10:00 פגישה עם רונית.")
        c.rerun()
        advanceUntilIdle()
        assertEquals(listOf("מה יש לי מחר ביומן", "מה יש לי מחר ביומן"), engine.requests.map { it.text })
        assertEquals("מחר יש ביומן אירוע אחד", c.state.value.result?.title?.removeSuffix("."))
    }

    @Test
    fun `a word that is always heard wrong is put right when it is spoken, and not when it is typed`() = runTest {
        val engine = FakeEngine()
        val speech = FakeSpeech()
        val c = controller(engine, speech, hearing = { listOf(HeardFix("נועה", "נועם")) })
        c.startListening()
        advanceUntilIdle()
        speech.say("תתקשרו לנועה")
        advanceUntilIdle()
        assertEquals("תתקשרו לנועם", engine.requests.last().text)
        assertEquals("what was heard is the last guess", listOf("תתקשרו לנועה"), engine.requests.last().alternatives)

        c.submitText("תתקשרו לנועה")
        advanceUntilIdle()
        assertEquals("תתקשרו לנועה", engine.requests.last().text)
    }

    @Test
    fun `a spoken request that was put right by typing offers to keep the fix`() = runTest {
        val engine = FakeEngine()
        val speech = FakeSpeech()
        val c = controller(engine, speech)
        fun offered() = c.state.value.result?.chips.orEmpty().map { it.label }

        c.startListening()
        advanceUntilIdle()
        speech.say("תתקשרו לנועה")
        advanceUntilIdle()
        c.submitText("תתקשרו לנועם")
        advanceUntilIdle()
        assertEquals(listOf("אמרתי נועם, לא נועה"), offered())

        // Only the request right after the spoken one, and one that was understood.
        c.submitText("תתקשרו לנעם")
        advanceUntilIdle()
        assertEquals(emptyList<String>(), offered())
        c.startListening()
        advanceUntilIdle()
        speech.say("תתקשרו לנועה")
        advanceUntilIdle()
        engine.next = Response.NotUnderstood("לא הבנתי")
        c.submitText("תתקשרו לנועם")
        advanceUntilIdle()
        assertFalse("אמרתי נועם, לא נועה" in offered())
    }
}

private const val FAILED = "משהו השתבש. נסו שוב."

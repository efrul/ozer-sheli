package io.github.efrul.ozersheli.engine

import io.github.efrul.ozersheli.engine.EngineFixtures.NOW
import io.github.efrul.ozersheli.engine.EngineFixtures.interpretation
import io.github.efrul.ozersheli.nlu.CompoundInterpretation
import io.github.efrul.ozersheli.nlu.CompoundKind
import io.github.efrul.ozersheli.nlu.Interpretation
import io.github.efrul.ozersheli.nlu.SlotValue
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.ZoneId

/** Commands of the user's own ("כשאני אומר לילה טוב תכבו את הפנס"): asked for in one request, saved, and run. */
class CommandsTest {
    private val zone = ZoneId.of("Asia/Jerusalem")
    private val torch = FakeBuiltin("torch.set") { args ->
        BuiltinResult(data = mapOf("state" to args["state"]), undo = {})
    }
    private val sms = FakeBuiltin("sms.send")
    private val opened = FakeBuiltin("test.new_command")
    private val said = FakeBuiltin("trigger.said") { args ->
        val phrase = "${args["phrase"]}"
        BuiltinResult(
            data = mapOf(
                "watch" to Commands.WATCH,
                Commands.PHRASES to listOf(phrase),
                "text" to "כשאומרים \"$phrase\"",
            ),
        )
    }

    private fun command(phrase: String, vararg steps: Interpretation) = CompoundInterpretation(
        kind = CompoundKind.AUTOMATION,
        trigger = interpretation("trigger.said", "phrase" to SlotValue.Text(phrase)),
        steps = steps.toList(),
        score = 0.9,
        marked = true,
    )

    private fun newCommand(text: String) =
        listOf(interpretation("action.create", "phrase" to SlotValue.Text(text.removePrefix("כשאני אומר "))))

    private val whole = "כשאני אומר לילה טוב תכבו את הפנס"
    private val lacking = "כשאני אומר חלב תזכירו לי"
    private val unread = "כשאני אומר לילה טוב תעשו קסם"
    private val arriving = "כשאני אומר שלום ומגיע הביתה תדליקו את הפנס"
    private val words = "כשאני אומר לילה טוב"
    private val home = "כשאני אומר שלום בית"
    private val guessed = "כשאני בדלת תכבו את הפנס"

    private val saved = mutableListOf<Pair<Plan, AutomationText>>()
    private val sink = object : AutomationSink {
        override suspend fun save(plan: Plan): Boolean = false

        override suspend fun save(plan: Plan, text: AutomationText): Boolean = saved.add(plan to text)
    }

    private val torchOff = interpretation("torch.set", "state" to SlotValue.Enum("off", "תכבו"))
    private val engine = DefaultAssistantEngine(
        TableRecognizer(
            single = listOf(whole, lacking, unread, arriving, words, home).associateWith(::newCommand) +
                (guessed to newCommand(guessed).map { it.copy(score = 0.78) }),
            compound = mapOf(
                whole to command("לילה טוב", torchOff),
                lacking to command(
                    "חלב",
                    Interpretation("reminders.create", emptyMap(), 0.9, missing = listOf("text", "when")),
                ),
                // "בית" by itself is the way home.
                home to command("שלום", torchOff).copy(said = listOf("בית")),
                arriving to command("שלום", torchOff).copy(
                    trigger = interpretation("trigger.location.arrive", "place" to SlotValue.Text("הביתה")),
                ),
                guessed to command("", torchOff).copy(
                    trigger = interpretation("trigger.location.arrive", "place" to SlotValue.Text("הדלת")),
                ),
                // Only the words of a command, the last of which is a little like a request.
                words to command("לילה", torchOff.copy(score = 0.67)),
            ),
        ),
        EngineFixtures.registry(),
        listOf(torch, sms, said, opened, FakeBuiltin("reminders.create"), FakeBuiltin("trigger.location.arrive")),
        RecordingLauncher(),
        AllCapabilities,
        clock = Clock.fixed(NOW.atZone(zone).toInstant(), zone),
        options = EngineOptions(automations = sink),
    )

    @Test
    fun `a clear automation wins over a guess that a new command was asked for`() = runTest {
        // Nobody said "אומר": opening a new command is only how the words look.
        val asked = engine.handle(Request(guessed))
        assertTrue(asked is Response.NeedsConfirmation && "אוטומציה" in asked.summary, "$asked")
    }

    @Test
    fun `a command said whole is offered for saving, and then tried from its answer`() = runTest {
        val asked = assertInstanceOf(Response.NeedsConfirmation::class.java, engine.handle(Request(whole)))
        assertEquals("לשמור פקודה? כשאומרים \"לילה טוב\": פנס: תכבה", asked.summary)
        assertEquals("פקודה חדשה", asked.card?.title)
        val done = assertInstanceOf(Response.Done::class.java, engine.confirm(asked.token))
        assertEquals("שמרתי את הפקודה. אפשר לנסות: \"לילה טוב\".", done.say)
        assertEquals(listOf(FollowUp("לילה טוב", "לילה טוב")), done.followUps)
        val (plan, text) = saved.single()
        assertEquals("trigger.said", plan.trigger?.call)
        assertEquals(RepeatOption.Always, plan.options.repeat)
        assertEquals("כשאומרים \"לילה טוב\"", text.trigger)
        assertEquals("trigger.said", text.triggerTool)
        assertTrue(torch.calls.isEmpty(), "saving a command does not run it")
        assertTrue(opened.calls.isEmpty())
    }

    @Test
    fun `a command that is not understood to its end opens to be written by hand`() = runTest {
        for (request in listOf(lacking, unread, arriving, words, home)) {
            val answer = assertInstanceOf(Response.Done::class.java, engine.handle(Request(request)))
            assertEquals("פתחתי פקודה חדשה: ${request.removePrefix("כשאני אומר ")}", answer.say)
        }
        assertEquals(5, opened.calls.size)
        assertTrue(saved.isEmpty())
        assertNotNull(engine.draft(whole), "a page is filled from one that is")
        assertNull(engine.draft(words))
    }

    @Test
    fun `an approved plan runs without asking, one that always asks does, and each run is reported once`() = runTest {
        val reports = mutableListOf<RunReport>()
        val message = PlanStep(
            "s1",
            "sms.send",
            mapOf("number" to JsonPrimitive("0500000000"), "text" to JsonPrimitive("בדרך")),
        )
        val approved = Plan(listOf(message), options = PlanOptions(confirm = ConfirmOption.NEVER))
        assertInstanceOf(Response.Done::class.java, engine.run(approved, "בדרך") { reports += it })
        assertEquals(1, sms.calls.size)
        assertEquals(listOf(true), reports.map { it.ok })

        val torchOn = PlanStep("s1", "torch.set", mapOf("state" to JsonPrimitive("on")))
        val asking = Plan(listOf(torchOn), options = PlanOptions(confirm = ConfirmOption.ALWAYS))
        val asked =
            assertInstanceOf(Response.NeedsConfirmation::class.java, engine.run(asking, "אור") { reports += it })
        assertTrue(torch.calls.isEmpty())
        assertEquals(1, reports.size)
        engine.confirm(asked.token)
        assertEquals(1, torch.calls.size)
        assertEquals(2, reports.size)
        // Without a word about it, the tools say: a message asks.
        assertInstanceOf(Response.NeedsConfirmation::class.java, engine.run(Plan(listOf(message)), "בדרך"))
    }
}

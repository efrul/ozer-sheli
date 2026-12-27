package io.github.efrul.ozersheli.engine

import io.github.efrul.ozersheli.engine.EngineFixtures.NOW
import io.github.efrul.ozersheli.engine.EngineFixtures.interpretation
import io.github.efrul.ozersheli.nlu.Interpretation
import io.github.efrul.ozersheli.nlu.SlotValue
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.ZoneId

/** What the editor of automations asks the engine: a step from a sentence, a dry run of a piece, and the whole of it. */
class AutomationEditingTest {
    private val zone = ZoneId.of("Asia/Jerusalem")
    private val given = mutableSetOf<String>()
    private val notes = FakeBuiltin("notes.create")
    private val timeAt = FakeBuiltin("trigger.time.at") { args ->
        if (args["time"] == "06:00") return@FakeBuiltin BuiltinResult.fail("it does not fire after 14:00")
        val text = if (args["days"] == null) "ב-07:00" else "כל יום ב-07:00"
        BuiltinResult(data = mapOf("at" to "2026-12-17T07:00+02:00", "text" to text))
    }
    private val arrive = FakeBuiltin("trigger.location.arrive") {
        BuiltinResult(data = mapOf("watch" to "place", "text" to "כשמגיעים הביתה", "permissions" to LOCATION))
    }
    private val weekday = FakeBuiltin("condition.weekday") { args ->
        BuiltinResult(data = mapOf("value" to true, "text" to if ("7" in "${args["days"]}") "בשבת" else "ביום ראשון"))
    }
    private val battery = FakeBuiltin("condition.battery.below") {
        BuiltinResult(data = mapOf("value" to true, "permissions" to listOf(LOCATION, "android.permission.BATTERY")))
    }

    private val capabilities = object : CapabilityChecker {
        override fun isInstalled(packageName: String) = true
        override fun hasPermission(permission: String) = permission in given
        override val sdkInt = 36
    }

    private val engine = DefaultAssistantEngine(
        TableRecognizer(
            mapOf(
                "תזכיר לי לקנות חלב" to listOf(
                    Interpretation("reminders.create", mapOf("text" to milk), 0.95, missing = listOf("when")),
                ),
                "תזכיר לי מחר" to listOf(
                    Interpretation("reminders.create", emptyMap(), 0.95, missing = listOf("text")),
                ),
                "אולי פתק" to listOf(interpretation("notes.create", "text" to milk, score = 0.7)),
                "תרשום פתק לקנות חלב" to listOf(interpretation("notes.create", "text" to milk)),
            ),
        ),
        EngineFixtures.registry(),
        listOf(notes, timeAt, arrive, weekday, battery),
        RecordingLauncher(),
        capabilities,
        clock = Clock.fixed(NOW.atZone(zone).toInstant(), zone),
    )

    private val note = PlanStep("s1", "notes.create", mapOf("text" to JsonPrimitive("בוקר")))
    private val seven = PlanCall("trigger.time.at", mapOf("time" to JsonPrimitive("07:00")))
    private val home = PlanCall("trigger.location.arrive", mapOf("place" to JsonPrimitive("הבית")))
    private val shabbat = ConditionNode.Call(PlanCall("condition.weekday", mapOf("days" to days(7))))
    private val sunday = ConditionNode.Call(PlanCall("condition.weekday", mapOf("days" to days(1))))
    private val low = ConditionNode.Call(PlanCall("condition.battery.below", mapOf("percent" to JsonPrimitive(20))))

    private fun days(vararg days: Int) = JsonArray(days.map { JsonPrimitive(it) })

    private fun plan(trigger: PlanCall?, conditions: ConditionNode? = null) =
        Plan(steps = listOf(note), kind = PlanKind.AUTOMATION, trigger = trigger, conditions = conditions)

    private suspend fun checked(plan: Plan) =
        assertInstanceOf(AutomationCheck.Ok::class.java, engine.check(plan, listOf("לרשום פתק", "לכבות את הפנס")))

    @Test
    fun `a reminder without a time is a step, at the time the automation runs`() = runTest {
        val step = engine.step("תזכיר לי לקנות חלב")?.step
        assertEquals("reminders.create", step?.call)
        assertEquals(JsonPrimitive("{now}"), step?.args?.get("when"))
        assertNull(engine.step("תזכיר לי מחר"), "what to remind is not known")
        val open = engine.step("תזכיר לי מחר", open = true)
        assertEquals(listOf("על מה להזכיר?"), open?.let { engine.questions(PlanCall(it.step.call, it.step.args)) })
        assertNull(engine.step("אולי פתק"), "not sure enough to run by itself")
        assertEquals("notes.create", engine.step("תרשום פתק לקנות חלב")?.step?.call)
        assertEquals(emptyList<Any>(), notes.calls, "a step of an automation does not run while it is written")
    }

    @Test
    fun `an automation says when, on what conditions and what, in the parts of its card`() = runTest {
        assertEquals(
            AutomationText("פעם אחת, ב-07:00", null, "לרשום פתק, ואז לכבות את הפנס", "trigger.time.at"),
            checked(plan(seven)).text,
        )
        val every = plan(seven).copy(options = PlanOptions(repeat = RepeatOption.Always))
        assertEquals("ב-07:00", checked(every).text.trigger)

        val conditions = ConditionNode.All(
            listOf(ConditionNode.AnyOf(listOf(sunday, low)), ConditionNode.Not(shabbat)),
        )
        // A condition that says nothing of itself is said by its tool's name.
        assertEquals("רק ביום ראשון או סוללה נמוכה, לא בשבת", checked(plan(seven, conditions)).text.conditions)
        assertEquals("לא בשבת", checked(plan(seven, ConditionNode.Not(shabbat))).text.conditions)
    }

    @Test
    fun `an event repeats, and what the phone did not allow for it is named`() = runTest {
        val arriving = checked(plan(home, low))
        assertEquals(RepeatOption.Always, arriving.plan.options.repeat)
        assertEquals("כשמגיעים הביתה", arriving.text.trigger)
        assertEquals(listOf(LOCATION, "android.permission.BATTERY"), arriving.permissions)
        given += LOCATION
        assertEquals(listOf("android.permission.BATTERY"), checked(plan(home, low)).permissions)
        assertEquals(emptyList<String>(), checked(plan(seven)).permissions)
    }

    @Test
    fun `an automation that would never run is not saved`() = runTest {
        val past = PlanCall("trigger.time.at", mapOf("time" to JsonPrimitive("06:00")))
        assertInstanceOf(AutomationCheck.Failed::class.java, engine.check(plan(past), listOf("לרשום פתק")))
        val empty = plan(seven).copy(steps = emptyList())
        for (bad in listOf(empty, plan(null))) {
            assertInstanceOf(AutomationCheck.Failed::class.java, engine.check(bad, listOf("לרשום פתק")))
        }
        // The editor shows the same on the row itself, before it is saved.
        assertEquals(false, engine.preview(past)?.ok)
        assertEquals("ב-07:00", engine.preview(seven)?.data?.get("text"))
        assertEquals(LOCATION, engine.preview(home)?.data?.get("permissions"))
    }

    private companion object {
        const val LOCATION = "android.permission.ACCESS_FINE_LOCATION"
        val milk = SlotValue.Text("לקנות חלב")
    }
}

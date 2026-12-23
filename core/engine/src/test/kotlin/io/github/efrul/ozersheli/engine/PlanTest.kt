package io.github.efrul.ozersheli.engine

import io.github.efrul.ozersheli.nlu.CompoundInterpretation
import io.github.efrul.ozersheli.nlu.CompoundKind
import io.github.efrul.ozersheli.nlu.Interpretation
import io.github.efrul.ozersheli.nlu.Repeat
import io.github.efrul.ozersheli.nlu.SlotType
import io.github.efrul.ozersheli.nlu.SlotValue
import io.github.efrul.ozersheli.skills.OnError
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path
import java.time.LocalDateTime
import java.time.LocalTime

class PlanTest {
    private val registry = EngineFixtures.registry()
    private val validator = PlanValidator(registry)

    private val automation =
        """
        { "ir": "ozer-plan/1", "kind": "automation",
          "trigger": { "call": "trigger.location.arrive", "args": { "place": { "query": "הבית" } } },
          "conditions": { "all": [
              { "call": "condition.battery.below", "args": { "percent": 20 } },
              { "not": { "any": [ { "call": "condition.battery.below", "args": { "percent": 5 } } ] } } ] },
          "steps": [
            { "id": "s1", "call": "contacts.find", "args": { "query": "אמא" }, "as": "c" },
            { "id": "s2", "call": "notes.create", "args": { "text": "הגעתי {now.time} {trigger.place}" },
              "if": "c.found", "onError": "continue" } ],
          "options": { "confirm": "always", "repeat": { "times": 3 }, "cooldown": "PT30M" },
          "source": { "utterance": "כשאני מגיע הביתה", "engine": "rules@0.1.0", "score": 0.9 } }
        """.trimIndent()

    @Test
    fun `plans round-trip through JSON`() {
        val plan = PlanJson.parse(automation)
        assertEquals(PlanKind.AUTOMATION, plan.kind)
        assertEquals("trigger.location.arrive", plan.trigger!!.call)
        assertEquals(RepeatOption.Times(3), plan.options.repeat)
        assertEquals(ConfirmOption.ALWAYS, plan.options.confirm)
        assertEquals("c", plan.steps[0].alias)
        assertEquals("c.found", plan.steps[1].condition)
        assertEquals(OnError.CONTINUE, plan.steps[1].onError)
        assertEquals(2, plan.conditions!!.calls().size)
        assertEquals(
            listOf(
                "trigger.location.arrive",
                "condition.battery.below",
                "condition.battery.below",
                "contacts.find",
                "notes.create",
            ),
            plan.toolIds,
        )
        assertEquals(plan, PlanJson.parse(PlanJson.encode(plan)))
        assertEquals(plan, PlanJson.parse(PlanJson.encode(plan, pretty = true)))
        assertEquals(emptyList<Any>(), validator.validate(plan))
    }

    @Test
    fun `the conditions of a plan are rows, and rows are a tree again`() {
        val conditions = PlanJson.parse(automation).conditions
        val rows = conditions.parts()
        assertEquals(2, rows.size)
        assertEquals(conditions, rows.together())
        // One condition is not wrapped, and "one or another" is one row.
        assertEquals(rows.first(), rows.take(1).together())
        assertEquals(listOf(rows.first()), rows.first().parts())
        val either = ConditionNode.AnyOf(rows)
        assertEquals(listOf(either), either.parts())
        assertEquals(null, emptyList<ConditionNode>().together())
        assertEquals(emptyList<ConditionNode>(), null.parts())
    }

    @Test
    fun `the plan-ir examples parse`() {
        val sequence =
            """{ "ir": "ozer-plan/1", "kind": "immediate", "steps": [
              { "id": "s1", "call": "timer.set", "args": { "duration": 600 } },
              { "id": "s2", "call": "torch.set", "args": { "on": true } } ] }"""
        val plan = PlanJson.parse(sequence)
        assertEquals(listOf("timer.set", "torch.set"), plan.steps.map { it.call })
        assertEquals(RepeatOption.Once, plan.options.repeat)
        assertEquals(JsonPrimitive(600), plan.steps[0].args["duration"])
    }

    @Test
    fun `malformed plans are rejected with a location`() {
        fun error(json: String) = assertThrows(PlanFormatException::class.java) { PlanJson.parse(json) }.path
        assertEquals("$.ir", error("""{ "ir": "ozer-plan/2", "steps": [] }"""))
        assertEquals("$.steps", error("""{ "ir": "ozer-plan/1" }"""))
        assertEquals("$.steps[0]", error("""{ "ir": "ozer-plan/1", "steps": [ { "id": "s1" } ] }"""))
        assertEquals("$.kind", error("""{ "ir": "ozer-plan/1", "kind": "later", "steps": [] }"""))
        assertEquals(
            "$.options.repeat",
            error("""{ "ir": "ozer-plan/1", "steps": [], "options": { "repeat": "twice" } }"""),
        )
        assertEquals("$.conditions", error("""{ "ir": "ozer-plan/1", "steps": [], "conditions": { "or": [] } }"""))
        assertEquals("$", error("not json"))
        // The format is closed.
        assertEquals("$.extra", error("""{ "ir": "ozer-plan/1", "steps": [], "extra": 1 }"""))
        assertEquals(
            "$.steps[0].when",
            error("""{ "ir": "ozer-plan/1", "steps": [ { "id": "s1", "call": "a.b", "when": 1 } ] }"""),
        )
        assertEquals(
            "$.conditions",
            error("""{ "ir": "ozer-plan/1", "steps": [], "conditions": { "not": {}, "call": "a.b" } }"""),
        )
        assertEquals("$.options.retry", error("""{ "ir": "ozer-plan/1", "steps": [], "options": { "retry": 2 } }"""))
    }

    @Test
    fun `builder writes slot values in plan form`() {
        val interpretation = Interpretation(
            "reminders.create",
            mapOf(
                "text" to SlotValue.Text("לקנות חלב"),
                "when" to SlotValue.DateTime(LocalDateTime.of(2026, 12, 17, 8, 0), "מחר בשמונה"),
            ),
            0.93,
        )
        val plan = PlanBuilder.single(interpretation, "תזכיר לי מחר בשמונה לקנות חלב")
        val step = plan.steps.single()
        assertEquals("s1", step.id)
        assertEquals(JsonPrimitive("2026-12-17T08:00"), step.args["when"])
        assertEquals("תזכיר לי מחר בשמונה לקנות חלב", plan.source!!.utterance)
        assertTrue(plan.source!!.engine!!.startsWith("rules@"))

        val compound = CompoundInterpretation(
            kind = CompoundKind.AUTOMATION,
            trigger = Interpretation(
                "trigger.location.arrive",
                mapOf("place" to SlotValue.Entity(SlotType.PLACE, "הבית")),
                0.9,
            ),
            steps = listOf(
                Interpretation("alarm.set", mapOf("time" to SlotValue.Time(LocalTime.of(7, 0), "בשבע")), 0.9),
                Interpretation("torch.set", mapOf("state" to SlotValue.Enum("on", "תדליק")), 0.9),
            ),
            repeat = Repeat.ALWAYS,
            score = 0.88,
        )
        val built = PlanBuilder.compound(compound, "כשאני מגיע הביתה…")
        assertEquals(PlanKind.AUTOMATION, built.kind)
        assertEquals(buildJsonObject { put("query", "הבית") }, built.trigger!!.args["place"])
        assertEquals(listOf("s1", "s2"), built.steps.map { it.id })
        assertEquals(JsonPrimitive("07:00"), built.steps[0].args["time"])
        assertEquals(RepeatOption.Always, built.options.repeat)
        assertEquals(emptyList<Any>(), validator.validate(built))
    }

    @Test
    fun `validator finds bad calls, args, references and expressions`() {
        fun rules(json: String) = validator.validate(PlanJson.parse(json)).map { it.rule to it.path }
        assertEquals(
            listOf("plan-call" to "$.steps[0].call"),
            rules("""{ "ir": "ozer-plan/1", "steps": [ { "id": "s1", "call": "no.such" } ] }"""),
        )
        assertEquals(
            listOf("plan-args" to "$.steps[0].args.color", "plan-args" to "$.steps[0].args"),
            rules(
                """{ "ir": "ozer-plan/1", "steps": [
                  { "id": "s1", "call": "notes.create", "args": { "color": "red" } } ] }""",
            ),
        )
        assertEquals(
            listOf("plan-args" to "$.steps[0].args.state"),
            rules(
                """{ "ir": "ozer-plan/1", "steps": [
                  { "id": "s1", "call": "torch.set", "args": { "state": "blink" } } ] }""",
            ),
        )
        // A time may be in words, which have to say one.
        fun reminding(said: String) = """{ "ir": "ozer-plan/1", "steps": [ { "id": "s1", "call": "reminders.create",
              "args": { "text": "חלב", "when": { "said": "$said" } } } ] }"""
        assertEquals(emptyList<Any>(), rules(reminding("בעוד שעה")))
        assertEquals(listOf("plan-args" to "$.steps[0].args.when"), rules(reminding("מתישהו")))
        assertEquals(
            listOf("plan-expression" to "$.steps[0].if", "plan-template" to "$.steps[0].args.text"),
            rules(
                """{ "ir": "ozer-plan/1", "steps": [
                  { "id": "s1", "call": "notes.create", "args": { "text": "{s2.name}" }, "if": "s2.found" },
                  { "id": "s2", "call": "contacts.find", "args": { "query": "x" } } ] }""",
            ),
        )
        assertEquals(
            listOf("plan-template" to "$.steps[0].args.text", "plan-expression" to "$.steps[1].if"),
            rules(
                """{ "ir": "ozer-plan/1", "steps": [
                  { "id": "s1", "call": "notes.create", "args": { "text": "{now|nosuch}" } },
                  { "id": "s2", "call": "notes.create", "args": { "text": "x" }, "if": "s1.ok &&" } ] }""",
            ),
        )
        assertEquals(
            listOf("plan-kind" to "$.trigger", "plan-call" to "$.steps[0].call", "plan-id" to "$.steps[1]"),
            rules(
                """{ "ir": "ozer-plan/1", "kind": "automation", "steps": [
                  { "id": "s1", "call": "condition.battery.below", "args": { "percent": 20 } },
                  { "id": "s1", "call": "torch.set" } ] }""",
            ),
        )
        assertEquals(
            listOf("plan-id" to "$.steps[0]", "plan-id" to "$.steps[1]"),
            rules(
                """{ "ir": "ozer-plan/1", "steps": [
                  { "id": "s-1", "call": "torch.set" }, { "id": "s2", "as": "now", "call": "torch.set" } ] }""",
            ),
        )
        assertEquals(
            listOf("plan-options" to "$.options.cooldown"),
            rules(
                """{ "ir": "ozer-plan/1", "steps": [ { "id": "s1", "call": "torch.set" } ],
                  "options": { "cooldown": "10m" } }""",
            ),
        )
    }

    @Test
    fun `the schema file describes the keys the engine reads and writes`() {
        val file = System.getProperty("ozer.schemas")?.let { Path.of(it, "ozer-plan.schema.json") }
        assumeTrue(file != null && Files.exists(file), "schemas folder not given")
        val schema = Json.parseToJsonElement(Files.readString(file!!)).jsonObject
        assertEquals(
            "https://github.com/efrul/ozer-sheli/schemas/ozer-plan.schema.json",
            schema["\$id"]?.jsonPrimitive?.content,
        )
        val defs = schema.getValue("\$defs").jsonObject
        fun def(name: String) = defs.getValue(name).jsonObject
        fun keys(obj: JsonObject) = obj.getValue("properties").jsonObject.keys

        val plan = PlanJson.toJson(PlanJson.parse(automation))
        assertEquals(plan.keys, keys(schema))
        val stepKeys = plan.getValue("steps").jsonArray.flatMap { it.jsonObject.keys }.toSet()
        assertEquals(stepKeys, keys(def("step")))
        assertEquals(plan.getValue("options").jsonObject.keys, keys(def("options")))
        assertEquals(plan.getValue("source").jsonObject.keys, keys(def("source")))
        assertEquals(plan.getValue("trigger").jsonObject.keys, keys(def("call")))
        for (closed in listOf(schema, def("step"), def("options"), def("source"), def("call"))) {
            assertEquals(JsonPrimitive(false), closed["additionalProperties"])
        }
        assertEquals(listOf("ir", "steps"), schema.getValue("required").jsonArray.map { it.jsonPrimitive.content })
    }
}

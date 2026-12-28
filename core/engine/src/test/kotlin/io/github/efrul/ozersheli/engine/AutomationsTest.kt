package io.github.efrul.ozersheli.engine

import io.github.efrul.ozersheli.skills.BuiltinSpec
import io.github.efrul.ozersheli.skills.InstalledPack
import io.github.efrul.ozersheli.skills.LocalizedText
import io.github.efrul.ozersheli.skills.ParamSpec
import io.github.efrul.ozersheli.skills.ParamType
import io.github.efrul.ozersheli.skills.RunSpec
import io.github.efrul.ozersheli.skills.SkillRegistry
import io.github.efrul.ozersheli.skills.Tool
import io.github.efrul.ozersheli.skills.ToolKind
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime

class AutomationsTest {
    private val israel = ZoneId.of("Asia/Jerusalem")

    /** A time trigger that answers like `trigger.time.at`: every day at `time`. Records what it was asked with. */
    private class Clock : Builtin {
        override val id: String = "trigger.time.at"
        val contexts = mutableListOf<BuiltinContext>()

        override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
            contexts += context
            val time = args["time"]?.let { Values.parseTime(Values.text(it)) } ?: return BuiltinResult.fail("no time")
            val now = context.zoned
            val today = now.with(time)
            val at = if (today.isAfter(now)) today else today.plusDays(1)
            val text = "כל יום ב-${Values.hm(time)}"
            return BuiltinResult(data = mapOf("at" to at.toOffsetDateTime().toString(), "text" to text))
        }
    }

    private val clock = Clock()
    private val notes = FakeBuiltin("notes.create")
    private var battery: Int? = 80
    private val batteryBelow = FakeBuiltin("condition.battery.below") { args ->
        val level = battery ?: return@FakeBuiltin BuiltinResult.fail("the battery did not say")
        BuiltinResult(
            data = mapOf("value" to (level < (args["percent"] as Number).toInt()), "text" to "כשהסוללה נמוכה"),
        )
    }
    private val arrive = FakeBuiltin("trigger.location.arrive") { args ->
        BuiltinResult(data = mapOf("watch" to "place", "place" to args["place"], "text" to "כשמגיעים הביתה"))
    }
    private val silent = FakeBuiltin("trigger.silent")
    private val failing = FakeBuiltin("contacts.find") { BuiltinResult.fail("no permission") }

    private val wait = FakeBuiltin("steps.wait") { args ->
        BuiltinResult(pause = Duration.ofSeconds((args["duration"] as Number).toLong()))
    }

    private val runner: AutomationRunner = run {
        val time = BuiltinSpec(
            "trigger.time.at",
            ToolKind.TRIGGER,
            params = mapOf("time" to ParamSpec(ParamType.TIME, required = true)),
        )
        val waiting = BuiltinSpec("steps.wait", params = mapOf("duration" to ParamSpec(ParamType.DURATION)))
        val registry = SkillRegistry.build(
            listOf(InstalledPack(EngineFixtures.pack)),
            builtins = EngineFixtures.specs + (time.id to time) + (waiting.id to waiting),
        )
        val builtins = listOf(clock, notes, batteryBelow, arrive, silent, failing, wait).associateBy { it.id }
        val invoker = ToolInvoker(registry, builtins, RecordingLauncher())
        AutomationRunner(invoker, PlanRunner(invoker))
    }

    /** At 07:00 make a note, with [options] and [conditions] (JSON) and these [steps]. */
    private fun automation(
        options: String = """{ "repeat": "always" }""",
        conditions: String = "null",
        steps: String = """[ { "id": "s1", "call": "notes.create", "args": { "text": "בוקר: {trigger.text}" } } ]""",
        trigger: String = """{ "call": "trigger.time.at", "args": { "time": "07:00" } }""",
    ) = Automation(
        "a1",
        PlanJson.parse(
            """
            { "ir": "ozer-plan/1", "kind": "automation", "trigger": $trigger, "conditions": $conditions,
              "steps": $steps, "options": $options }
            """.trimIndent(),
        ),
    )

    private fun at(text: String): ZonedDateTime = LocalDateTime.parse(text).atZone(israel)

    private fun waiting(seconds: Int) = automation(
        steps = """[ { "id": "s1", "call": "notes.create", "args": { "text": "קודם" } },
            { "id": "w", "call": "steps.wait", "args": { "duration": $seconds } },
            { "id": "s2", "call": "notes.create", "args": { "text": "אחרי {s1.text}: {trigger.text}" } } ]""",
    )

    @Test
    fun `a short wait is part of the run`() = runTest {
        val run = runner.fire(waiting(5), at("2026-12-16T07:00")).run
        assertEquals(FireOutcome.RAN, run.outcome)
        assertNull(run.later)
        assertEquals(2, notes.calls.size)
        assertEquals(5_000, testScheduler.currentTime)
    }

    @Test
    fun `the steps after a long wait are left for later, and read what was there before it`() = runTest {
        val run = runner.fire(waiting(300), at("2026-12-16T07:00"), mapOf("text" to "כל יום ב-07:00")).run
        assertEquals(FireOutcome.RAN, run.outcome)
        assertEquals(1, notes.calls.size)
        assertEquals(listOf(StepStatus.OK, StepStatus.OK, StepStatus.LATER), run.steps.map { it.status })
        val later = run.later!!
        assertEquals(Duration.ofMinutes(5), later.after)
        assertEquals(listOf("s2"), later.plan.steps.map { it.id })

        val rest = runner.resume("a1", later, at("2026-12-16T07:05"))
        assertEquals(FireOutcome.RAN, rest.outcome)
        assertEquals("כל יום ב-07:00", later.trigger?.get("text"))
        assertTrue(notes.calls.last()["text"].toString().endsWith(": כל יום ב-07:00"), notes.calls.last().toString())
        assertEquals(0, testScheduler.currentTime)
    }

    /** A ringer whose tool passes on only its `mode`, as `ringer.set` of the phone is. */
    private class Ringer(var mode: String = "normal") : Builtin {
        override val id = "ringer.set"

        override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
            val before = mode
            if (args["from"]?.let { it != before } == true) return BuiltinResult()
            mode = args["mode"].toString()
            return BuiltinResult(restore = Restore(id, mapOf("mode" to before, "from" to mode)), undo = {
                mode = before
            })
        }
    }

    private object PutBack : Builtin {
        override val id = "steps.restore"

        override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext) = BuiltinResult(putsBack = true)
    }

    private val ringer = Ringer()
    private val quiet = run {
        val text = mapOf("mode" to ParamSpec(ParamType.TEXT))
        val specs = listOf(
            BuiltinSpec("ringer.set", params = text),
            BuiltinSpec("steps.restore"),
            BuiltinSpec("steps.wait", params = mapOf("duration" to ParamSpec(ParamType.DURATION))),
        )
        val tool = Tool(
            id = "ringer.set",
            kind = ToolKind.ACTION,
            name = LocalizedText("צלצול"),
            params = text,
            run = RunSpec(builtin = "ringer.set", args = mapOf("mode" to JsonPrimitive("{mode}"))),
        )
        val pack = EngineFixtures.pack.copy(tools = listOf(tool))
        val registry = SkillRegistry.build(listOf(InstalledPack(pack)), builtins = specs.associateBy { it.id })
        val builtins = listOf(ringer, PutBack, wait).associateBy { it.id }
        val invoker = ToolInvoker(registry, builtins, RecordingLauncher())
        AutomationRunner(invoker, PlanRunner(invoker))
    }

    private fun quietFor(seconds: Int) = automation(
        steps = """[ { "id": "s1", "call": "ringer.set", "args": { "mode": "silent" } },
            { "id": "w", "call": "steps.wait", "args": { "duration": $seconds } },
            { "id": "s2", "call": "steps.restore" } ]""",
    )

    @Test
    fun `what the steps changed is put back after a wait, short or long`() = runTest {
        assertEquals(FireOutcome.RAN, quiet.fire(quietFor(5), at("2026-12-16T07:00")).run.outcome)
        assertEquals("normal", ringer.mode)

        val later = quiet.fire(quietFor(1200), at("2026-12-16T07:00")).run.later!!
        assertEquals("silent", ringer.mode)
        assertEquals(listOf(Restore("ringer.set", mapOf("mode" to "normal", "from" to "silent"))), later.changed)
        val rest = quiet.resume("", later, at("2026-12-16T07:20"))
        assertEquals(FireOutcome.RAN, rest.outcome)
        assertNull(rest.later)
        assertEquals("normal", ringer.mode)
    }

    @Test
    fun `what was changed by hand since stays as it is`() = runTest {
        val later = quiet.fire(quietFor(1200), at("2026-12-16T07:00")).run.later!!
        ringer.mode = "vibrate"
        assertEquals(FireOutcome.RAN, quiet.resume("", later, at("2026-12-16T07:20")).outcome)
        assertEquals("vibrate", ringer.mode)

        // Nor does the end of a trigger change it, though the tool knows nothing of what it was changed to.
        quiet.putBack("a1", later.changed, at("2026-12-16T07:20"))
        assertEquals("vibrate", ringer.mode)
    }

    @Test
    fun `with nothing changed there is nothing to put back`() = runTest {
        val run = quiet.fire(
            automation(steps = """[ { "id": "s1", "call": "steps.restore" } ]"""),
            at("2026-12-16T07:00"),
        )
        assertEquals(FireOutcome.FAILED, run.run.outcome)
    }

    @Test
    fun `a wait with nothing after it fails`() = runTest {
        val steps = """[ { "id": "s1", "call": "notes.create", "args": { "text": "קודם" } },
            { "id": "w", "call": "steps.wait", "args": { "duration": 5 } } ]"""
        val run = runner.fire(automation(steps = steps), at("2026-12-16T07:00")).run
        assertEquals(FireOutcome.FAILED, run.outcome)
        assertEquals(StepStatus.FAILED, run.steps.last().status)
    }

    @Test
    fun `next asks the trigger when it fires, as a dry run in the device's zone`() = runTest {
        val next = runner.next(automation(), at("2026-12-16T08:00"))
        assertEquals(
            NextFire.At(
                Instant.parse("2026-12-17T05:00:00Z"),
                "כל יום ב-07:00",
                mapOf("at" to "2026-12-17T07:00+02:00", "text" to "כל יום ב-07:00"),
            ),
            next,
        )
        val asked = clock.contexts.single()
        assertTrue(asked.dryRun)
        assertEquals(israel, asked.zone)
        assertEquals(ZoneOffset.ofHours(2), asked.offset)
        // In the hour that repeats when summer time ends, the offset says which of the two it is.
        val second = ZonedDateTime.ofLocal(LocalDateTime.parse("2027-10-31T01:10"), israel, ZoneOffset.ofHours(2))
        runner.next(automation(), second)
        assertEquals(second, clock.contexts.last().zoned)
    }

    @Test
    fun `a trigger without a time is an event, and some automations never fire`() = runTest {
        val place =
            automation(trigger = """{ "call": "trigger.location.arrive", "args": { "place": { "query": "הבית" } } }""")
        val event = assertInstanceOf(NextFire.Event::class.java, runner.next(place, at("2026-12-16T08:00")))
        assertEquals("place", event.watch)
        assertEquals("כשמגיעים הביתה", event.text)
        assertEquals(arrive.calls.single()["place"], event.data["place"])
        assertTrue(arrive.calls.single().isNotEmpty())
        // A trigger that answers neither a time nor what to watch cannot be armed.
        val silent = automation(trigger = """{ "call": "trigger.silent", "args": {} }""")
        assertTrue(runner.next(silent, at("2026-12-16T08:00")) is NextFire.Never)
        val now = at("2026-12-16T08:00")
        assertEquals(NextFire.Never("off"), runner.next(automation().copy(enabled = false), now))
        assertEquals(NextFire.Never("done"), runner.next(automation("null").copy(runs = 1), now))
        val failed = automation(trigger = """{ "call": "trigger.time.at", "args": { "time": "" } }""")
        assertTrue(runner.next(failed, now) is NextFire.Never)
        val noTrigger = automation().let { it.copy(plan = it.plan.copy(trigger = null)) }
        assertEquals(NextFire.Never("no trigger"), runner.next(noTrigger, now))
    }

    @Test
    fun `a run counts, gets the trigger's data and is recorded`() = runTest {
        val fired = runner.fire(automation(), at("2026-12-17T07:00"), trigger = mapOf("text" to "כל יום ב-07:00"))
        assertEquals(FireOutcome.RAN, fired.run.outcome)
        assertEquals(mapOf("text" to "בוקר: כל יום ב-07:00"), notes.calls.single())
        assertEquals(listOf(StepStatus.OK), fired.run.steps.map { it.status })
        assertEquals("רשמתי: בוקר: כל יום ב-07:00", fired.run.say)
        assertEquals(Instant.parse("2026-12-17T05:00:00Z"), fired.run.firedAt)
        assertEquals(mapOf("text" to "כל יום ב-07:00"), fired.run.trigger)
        assertEquals(1, fired.automation.runs)
        assertEquals(fired.run.firedAt, fired.automation.lastRun)
        assertTrue(fired.automation.enabled)
        // A step that fails still counts as a run.
        val steps = """[ { "id": "s1", "call": "contacts.find", "args": { "query": "אמא" } } ]"""
        val failed = runner.fire(automation(steps = steps), at("2026-12-17T07:00"))
        assertEquals(FireOutcome.FAILED, failed.run.outcome)
        assertEquals("no permission", failed.run.error)
        assertEquals(1, failed.automation.runs)
    }

    @Test
    fun `one that asks first runs nothing until it is approved, and is asked about once`() = runTest {
        val at = at("2026-12-17T07:00")
        val asked = runner.fire(automation(), at, trigger = mapOf("text" to "כל יום ב-07:00"), ask = true)
        assertEquals(FireOutcome.ASKED, asked.run.outcome)
        assertEquals(listOf(StepStatus.LATER), asked.run.steps.map { it.status })
        assertTrue(notes.calls.isEmpty())
        assertEquals(1, asked.automation.runs)
        assertEquals(FireOutcome.COOLDOWN, runner.fire(asked.automation, at, ask = true).run.outcome)

        val run = runner.resume("a1", asked.run.later!!, at("2026-12-17T07:20"))
        assertEquals(FireOutcome.RAN, run.outcome)
        assertEquals(mapOf("text" to "בוקר: כל יום ב-07:00"), notes.calls.single())
    }

    @Test
    fun `a trigger that fires again within the cooldown runs once`() = runTest {
        val first = runner.fire(automation(), at("2026-12-17T07:00")).automation
        assertEquals(FireOutcome.COOLDOWN, runner.fire(first, at("2026-12-17T07:00:59")).run.outcome)
        assertEquals(FireOutcome.RAN, runner.fire(first, at("2026-12-17T07:01")).run.outcome)
        val tenMinutes = runner.fire(
            automation("""{ "repeat": "always", "cooldown": "PT10M" }"""),
            at("2026-12-17T07:00"),
        )
        assertEquals(FireOutcome.COOLDOWN, runner.fire(tenMinutes.automation, at("2026-12-17T07:09")).run.outcome)
        assertEquals(FireOutcome.RAN, runner.fire(tenMinutes.automation, at("2026-12-17T07:10")).run.outcome)
        assertEquals(2 + 2, notes.calls.size)
        // One that does not read is as if there were none.
        val soon = runner.fire(automation("""{ "repeat": "always", "cooldown": "soon" }"""), at("2026-12-17T07:00"))
        assertEquals(FireOutcome.COOLDOWN, runner.fire(soon.automation, at("2026-12-17T07:00:59")).run.outcome)
    }

    @Test
    fun `a trigger may ask for a shorter cooldown, and the plan's own comes first`() = runTest {
        val message = mapOf("cooldown" to "PT2S")
        val first = runner.fire(automation(), at("2026-12-17T07:00"), message).automation
        assertEquals(FireOutcome.COOLDOWN, runner.fire(first, at("2026-12-17T07:00:01"), message).run.outcome)
        assertEquals(FireOutcome.RAN, runner.fire(first, at("2026-12-17T07:00:02"), message).run.outcome)
        val own = runner.fire(
            automation("""{ "repeat": "always", "cooldown": "PT10M" }"""),
            at("2026-12-17T07:00"),
            message,
        )
        assertEquals(FireOutcome.COOLDOWN, runner.fire(own.automation, at("2026-12-17T07:09"), message).run.outcome)
    }

    @Test
    fun `repeat limits the runs, and the automation turns off after the last`() = runTest {
        val once = runner.fire(automation("null"), at("2026-12-17T07:00"))
        assertEquals(FireOutcome.RAN, once.run.outcome)
        assertFalse(once.automation.enabled)
        assertEquals(NextFire.Never("off"), runner.next(once.automation, at("2026-12-17T07:00")))
        assertEquals(FireOutcome.DISABLED, runner.fire(once.automation, at("2026-12-18T07:00")).run.outcome)
        // Turned on again by hand, it has no runs left.
        assertEquals(
            FireOutcome.DONE,
            runner.fire(once.automation.copy(enabled = true), at("2026-12-18T07:00")).run.outcome,
        )

        var twice = automation("""{ "repeat": { "times": 2 } }""")
        for (day in listOf("2026-12-17", "2026-12-18")) {
            twice = runner.fire(twice, at("${day}T07:00")).automation
        }
        assertEquals(2, twice.runs)
        assertFalse(twice.enabled)

        var always = automation()
        repeat(3) { always = runner.fire(always, at("2026-12-17T07:00").plusDays(it.toLong())).automation }
        assertEquals(3, always.runs)
        assertTrue(always.enabled)
        assertEquals(1 + 2 + 3, notes.calls.size)
    }

    @Test
    fun `a condition that cannot be checked runs nothing, counts nothing and says why`() = runTest {
        val low = automation("null", """{ "not": { "call": "condition.battery.below", "args": { "percent": 20 } } }""")
        battery = null
        val failed = runner.fire(low, at("2026-12-17T07:00"))
        assertEquals(FireOutcome.CONDITIONS_FAILED, failed.run.outcome)
        assertEquals("condition condition.battery.below: the battery did not say", failed.run.error)
        assertEquals(listOf(StepStatus.NOT_RUN), failed.run.steps.map { it.status })
        assertEquals(low, failed.automation)
        assertTrue(notes.calls.isEmpty())

        battery = 80
        assertEquals(FireOutcome.RAN, runner.fire(failed.automation, at("2026-12-17T07:00:30")).run.outcome)
    }

    @Test
    fun `conditions that do not hold, a pause and a turned off automation run nothing and count nothing`() = runTest {
        val conditions = """{ "call": "condition.battery.below", "args": { "percent": 20 } }"""
        val low = automation("null", conditions)
        val blocked = runner.fire(low, at("2026-12-17T07:00"))
        assertEquals(FireOutcome.CONDITIONS_NOT_MET, blocked.run.outcome)
        // The run log says which condition stopped it (U43).
        assertEquals("לא התקיים: כשהסוללה נמוכה", blocked.run.say)
        assertEquals(listOf(StepStatus.NOT_RUN), blocked.run.steps.map { it.status })
        assertEquals(low, blocked.automation)
        // Later the battery is low: it runs, with no cooldown from the time the conditions did not hold.
        battery = 15
        assertEquals(FireOutcome.RAN, runner.fire(blocked.automation, at("2026-12-17T07:00:30")).run.outcome)

        val paused = runner.fire(automation(), at("2026-12-17T07:00"), paused = true)
        assertEquals(FireOutcome.PAUSED, paused.run.outcome)
        assertEquals(0, paused.automation.runs)
        assertNull(paused.automation.lastRun)
        val off = runner.fire(automation().copy(enabled = false), at("2026-12-17T07:00"))
        assertEquals(FireOutcome.DISABLED, off.run.outcome)
        assertEquals(1, notes.calls.size)
        assertEquals(
            setOf(
                "ran",
                "failed",
                "asked",
                "conditions_not_met",
                "conditions_failed",
                "paused",
                "disabled",
                "cooldown",
                "done",
                "manual",
                "manual_failed",
                "restored",
                "restore_failed",
            ),
            FireOutcome.entries.map { it.key }.toSet(),
        )
    }

    @Test
    fun `run now runs the steps without the trigger or the conditions, and counts nothing`() = runTest {
        battery = 80
        val conditions = """{ "call": "condition.battery.below", "args": { "percent": 20 } }"""
        val done = automation(conditions = conditions).copy(enabled = false, runs = 3, lastRun = Instant.EPOCH)
        val run = runner.runNow(done, at("2026-12-17T12:00"), trigger = mapOf("text" to "כל יום ב-07:00"))
        assertEquals(FireOutcome.MANUAL, run.outcome)
        assertEquals(mapOf("text" to "בוקר: כל יום ב-07:00"), notes.calls.single())
        assertEquals("רשמתי: בוקר: כל יום ב-07:00", run.say)
        assertEquals(Instant.parse("2026-12-17T10:00:00Z"), run.firedAt)
        assertTrue(clock.contexts.isEmpty(), "the trigger is not asked")
        // A step that fails is a manual run that failed.
        val steps = """[ { "id": "s1", "call": "contacts.find", "args": { "query": "אמא" } } ]"""
        val failed = runner.runNow(automation(steps = steps), at("2026-12-17T12:00"))
        assertEquals(FireOutcome.MANUAL_FAILED, failed.outcome)
        assertEquals("no permission", failed.error)
    }

    @Test
    fun `putting back runs the last change first, and one that fails does not stop the rest`() = runTest {
        val at = ZonedDateTime.of(LocalDateTime.parse("2026-12-16T09:00"), ZoneId.of("Asia/Jerusalem"))
        val restores = listOf(
            Restore("notes.create", mapOf("text" to "first")),
            Restore("contacts.find", mapOf("query" to "x")),
            Restore("notes.create", mapOf("text" to "last")),
        )
        val run = runner.putBack("a1", restores, at)
        assertEquals(listOf("last", "first"), notes.calls.map { it["text"] })
        assertEquals(FireOutcome.RESTORE_FAILED, run.outcome)
        assertEquals(listOf(StepStatus.OK, StepStatus.FAILED, StepStatus.OK), run.steps.map { it.status })
        assertEquals("no permission", run.error)
        assertEquals(FireOutcome.RESTORED, runner.putBack("a1", restores.take(1), at).outcome)
    }

    @Test
    fun `a trigger's answer tells its end`() {
        val end = mapOf("watch" to "headphones", "state" to "disconnected", "text" to "כשמנתקים אוזניות")
        assertEquals("כשמנתקים אוזניות" to end, AutomationRunner.endOf(mapOf("watch" to "headphones", "end" to end)))
        assertNull(AutomationRunner.endOf(mapOf("watch" to "battery_low")))
        assertNull(AutomationRunner.endOf(mapOf("end" to mapOf("watch" to "wifi"))), "an end without words")
    }
}

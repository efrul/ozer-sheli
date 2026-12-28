package io.github.efrul.ozersheli.engine

import io.github.efrul.ozersheli.nlu.SlotType
import io.github.efrul.ozersheli.skills.Requirements
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

class ExecutionTest {
    private val context = BuiltinContext(EngineFixtures.NOW)
    private val registry = EngineFixtures.registry()
    private val notes = FakeBuiltin("notes.create") { BuiltinResult(data = mapOf("id" to 7L)) }
    private val lists = FakeBuiltin("lists.add")
    private val torch = FakeBuiltin("torch.set") { BuiltinResult(undo = {}) }
    private val contacts = contactsFinder()
    private val dial = FakeBuiltin("phone.dial") { BuiltinResult(undo = {}) }

    private fun invoker(
        launcher: IntentLauncher = RecordingLauncher(),
        capabilities: CapabilityChecker = AllCapabilities,
    ) = ToolInvoker(
        registry,
        listOf(notes, lists, torch, contacts, dial).associateBy { it.id },
        launcher,
        capabilities,
    )

    private fun step(id: String, call: String, arg: Pair<String, String>) =
        PlanStep(id, call, mapOf(arg.first to JsonPrimitive(arg.second)))

    private fun encode(text: String): String = URLEncoder.encode(text, StandardCharsets.UTF_8).replace("+", "%20")

    @Test
    fun `builtin tools get rendered args, defaults and a say text`() = runTest {
        val invoker = invoker()
        val text = mapOf("text" to "לקנות חלב")
        val first = invoker.invoke("notes.create", text, context)
        assertTrue(first.ok)
        assertEquals(text, notes.calls.single())
        assertEquals("רשמתי: לקנות חלב", first.say)
        assertEquals(mapOf("id" to 7L), first.data)
        // he.variants rotate.
        assertEquals("שמרתי פתק: לקנות חלב", invoker.invoke("notes.create", text, context).say)
        assertEquals("רשמתי: לקנות חלב", invoker.invoke("notes.create", text, context).say)

        // The default of an enum param, and the params as args when `run.args` is missing.
        val torchOutcome = invoker.invoke("torch.set", emptyMap(), context)
        assertEquals(mapOf("state" to "on"), torch.calls.single())
        assertEquals("הפנס on.", torchOutcome.say)
        assertNotNull(torchOutcome.undo)

        // Entity params reach builtins as their spoken text; the default of a list param is an entity too.
        invoker.invoke("lists.add", mapOf("item" to "חלב", "list" to mapOf("query" to "סופר")), context)
        invoker.invoke("lists.add", mapOf("item" to "לחם"), context)
        assertEquals(
            listOf(mapOf("list" to "סופר", "items" to "חלב"), mapOf("list" to "קניות", "items" to "לחם")),
            lists.calls,
        )

        val missing = invoker.invoke("notes.create", emptyMap(), context)
        assertFalse(missing.ok)
        assertEquals("לא הצלחתי לשמור את הפתק.", missing.say)
        assertFalse(invoker.invoke("no.such.tool", emptyMap(), context).ok)
    }

    @Test
    fun `an optional param that was not said reaches the builtin as no value`() = runTest {
        // A whole-value placeholder without a value used to reach the builtin as its own text, "{text}": "תמחק את
        // התזכורת" then looked for a reminder with that text instead of taking the nearest one.
        val complete = FakeBuiltin("reminders.complete")
        val invoker = ToolInvoker(registry, mapOf(complete.id to complete), RecordingLauncher())
        assertTrue(invoker.invoke("reminders.cancel", emptyMap(), context).ok)
        assertEquals(mapOf("text" to null, "note" to "ביטול "), complete.calls.single())
        invoker.invoke("reminders.cancel", mapOf("text" to "לקנות חלב"), context)
        assertEquals(mapOf("text" to "לקנות חלב", "note" to "ביטול לקנות חלב"), complete.calls.last())
    }

    @Test
    fun `builtin exceptions become failed outcomes`() = runTest {
        val broken = FakeBuiltin("notes.create") { error("disk full") }
        val outcome = ToolInvoker(registry, mapOf(broken.id to broken), RecordingLauncher())
            .invoke("notes.create", mapOf("text" to "x"), context)
        assertFalse(outcome.ok)
        assertEquals("notes.create: disk full", outcome.error)
        assertEquals("לא הצלחתי לשמור את הפתק.", outcome.say)
    }

    @Test
    fun `intent tools render typed extras`() = runTest {
        val launcher = RecordingLauncher()
        val outcome = invoker(launcher).invoke("alarm.set", mapOf("time" to "06:45"), context)
        assertTrue(outcome.ok, outcome.error)
        val intent = launcher.launched.single()
        assertEquals("android.intent.action.SET_ALARM", intent.action)
        assertEquals(ExtraValue.IntV(6), intent.extras["android.intent.extra.alarm.HOUR"])
        assertEquals(ExtraValue.IntV(45), intent.extras["android.intent.extra.alarm.MINUTES"])
        assertEquals(ExtraValue.Str(""), intent.extras["android.intent.extra.alarm.MESSAGE"])
        assertEquals(ExtraValue.Bool(true), intent.extras["android.intent.extra.alarm.SKIP_UI"])
        assertEquals(listOf("NEW_TASK"), intent.flags)
        assertNull(intent.data)
        assertEquals(listOf(intent), outcome.intents)
        assertEquals("כיוונתי שעון מעורר ל-06:45", outcome.say)

        val bad = invoker(launcher).invoke("alarm.set", mapOf("time" to "בבוקר"), context)
        assertFalse(bad.ok)
        assertEquals(1, launcher.launched.size)
    }

    @Test
    fun `fallbacks run when no app handles the intent or a required app is missing`() = runTest {
        val destination = mapOf("destination" to mapOf("query" to "דיזנגוף סנטר"))
        val encoded = encode("דיזנגוף סנטר")

        val waze = RecordingLauncher()
        val direct = invoker(waze).invoke("navigate.to", destination, context)
        assertEquals("navigate.to", direct.ranToolId)
        assertEquals("מתחילים ניווט לדיזנגוף סנטר.", direct.say)
        assertEquals("https://waze.com/ul?q=$encoded&navigate=yes", waze.launched.single().data)
        assertEquals("com.waze", waze.launched.single().packageName)

        val noWaze = RecordingLauncher(missing = setOf("com.waze"))
        val maps = invoker(noWaze).invoke("navigate.to", destination, context)
        assertTrue(maps.ok)
        assertEquals("navigate.to", maps.toolId)
        assertEquals("navigate.maps", maps.ranToolId)
        assertEquals("מתחילים ניווט לדיזנגוף סנטר ב-Google Maps.", maps.say)
        assertEquals("google.navigation:q=$encoded", noWaze.launched.single().data)

        // Neither app is installed: `requires` fails, navigate.maps is skipped, navigate.geo opens any map app.
        val none = RecordingLauncher()
        val geo = invoker(none, Apps(emptySet())).invoke("navigate.to", destination, context)
        assertEquals("navigate.geo", geo.ranToolId)
        assertEquals("geo:0,0?q=$encoded", none.launched.single().data)
        assertEquals("פתחתי את דיזנגוף סנטר במפות.", geo.say)

        // Nothing handles any of them: every tool of the chain is tried once, then the first tool's he.fail is said.
        val tried = mutableListOf<String?>()
        val nothing = object : IntentLauncher {
            override suspend fun launch(intent: ResolvedIntent): LaunchResult {
                tried += intent.data?.substringBefore(':')
                return LaunchResult.NoHandler
            }
        }
        val failed = invoker(nothing).invoke("navigate.to", destination, context)
        assertFalse(failed.ok)
        assertEquals(ToolInvoker.NO_HANDLER, failed.error)
        assertEquals("לא מצאתי אפליקציית ניווט.", failed.say)
        assertEquals(listOf("https", "google.navigation", "geo"), tried)
    }

    @Test
    fun `a screen that waits for a tap is told as one, and once`() = runTest {
        val launcher = object : IntentLauncher {
            override suspend fun launch(intent: ResolvedIntent): LaunchResult = LaunchResult.Waiting
        }
        val destination = mapOf("destination" to mapOf("query" to "דיזנגוף סנטר"))
        val waze = invoker(launcher).invoke("navigate.to", destination, context)
        assertTrue(waze.ok)
        assertTrue(waze.waiting)
        assertEquals("navigate.to", waze.ranToolId, "it was handled, so no fallback is tried")
        assertEquals(ToolInvoker.WAITS, waze.say, "the tool's own words tell of a screen that is open")

        // A builtin that leaves its screen waiting, inside a tool that is made of steps.
        val dialer = FakeBuiltin("phone.dial") { BuiltinResult(waiting = true) }
        val invoker = ToolInvoker(
            registry,
            listOf(torch, contacts, dialer).associateBy { it.id },
            launcher,
            AllCapabilities,
        )
        val call = invoker.invoke("phone.call", mapOf("contact" to mapOf("query" to "אמא")), context)
        assertTrue(call.waiting)
        assertEquals(ToolInvoker.WAITS, call.say)

        // Two screens and the torch: what waits is said once, and the rest in its own words.
        val plan = Plan(
            steps = listOf(
                step("a", "navigate.to", "destination" to "חיפה"),
                step("b", "torch.set", "state" to "on"),
                step("c", "navigate.to", "destination" to "עכו"),
            ),
        )
        val report = PlanRunner(invoker).run(plan, context)
        assertEquals(listOf(true, false, true), report.steps.map { it.waiting })
        assertEquals("${ToolInvoker.WAITS} הפנס on.", report.say)
    }

    @Test
    fun `steps pass results by name and skip on a false condition`() = runTest {
        val launcher = RecordingLauncher()
        val invoker = invoker(launcher)
        val found = invoker.invoke("phone.call", mapOf("contact" to mapOf("query" to "אמא")), context)
        assertTrue(found.ok, found.error)
        assertEquals(mapOf("query" to "אמא"), contacts.calls.single())
        assertEquals(mapOf("number" to "050-123-4567"), dial.calls.single())
        assertEquals("פתחתי חיוג לאמא (אמא).", found.say)
        assertEquals(listOf(StepStatus.OK, StepStatus.OK), found.steps.map { it.status })
        assertEquals(listOf("step1", "step2"), found.steps.map { it.id })
        assertNotNull(found.undo)

        // Not found: the last step is skipped, so the tool did not do its job and says he.fail.
        val unknown = invoker.invoke("phone.call", mapOf("contact" to "דני"), context)
        assertFalse(unknown.ok)
        assertEquals(listOf(StepStatus.OK, StepStatus.SKIPPED), unknown.steps.map { it.status })
        assertEquals("לא מצאתי את דני באנשי הקשר.", unknown.say)
        assertEquals(1, dial.calls.size)

        // Nested tool calls: the internal intent tool gets the international number and the text.
        val sent = invoker.invoke("whatsapp.send", mapOf("contact" to "אמא", "text" to "אני בדרך"), context)
        assertTrue(sent.ok, sent.error)
        assertEquals("https://wa.me/972501234567?text=${encode("אני בדרך")}", launcher.launched.single().data)
        assertEquals("com.whatsapp", launcher.launched.single().packageName)
        assertEquals("פתחתי וואטסאפ לאמא: אני בדרך", sent.say)
        assertEquals(launcher.launched, sent.intents)
    }

    @Test
    fun `step conditions read the tool's params, so two steps make an if-else`() = runTest {
        val places = EntityResolver { type, query, _ ->
            if (type == SlotType.PLACE &&
                query == "הבית"
            ) {
                mapOf("saved" to true, "lat" to 31.77, "lon" to 35.21)
            } else {
                null
            }
        }
        val launcher = RecordingLauncher()
        val invoker = ToolInvoker(registry, emptyMap(), launcher, entities = places)

        val home = invoker.invoke("transit.route", mapOf("destination" to mapOf("query" to "הבית")), context)
        assertTrue(home.ok, home.error)
        assertEquals(listOf(StepStatus.OK, StepStatus.SKIPPED), home.steps.map { it.status })
        assertEquals(
            "moovit://directions?dest_lat=31.77&dest_lon=35.21&dest_name=${encode("הבית")}&auto_run=true",
            launcher.launched[0].data,
        )
        assertEquals("פתחתי מסלול להבית.", home.say)

        val other = invoker.invoke("transit.route", mapOf("destination" to "הכותל"), context)
        assertTrue(other.ok, other.error)
        assertEquals(listOf(StepStatus.SKIPPED, StepStatus.OK), other.steps.map { it.status })
        assertEquals("geo:0,0?q=${encode("הכותל")}", launcher.launched[1].data)

        // Without a resolver nothing is saved, so the "else" step runs.
        val plain = ToolInvoker(registry, emptyMap(), launcher)
        val unresolved = plain.invoke("transit.route", mapOf("destination" to "הבית"), context)
        assertEquals(listOf(StepStatus.SKIPPED, StepStatus.OK), unresolved.steps.map { it.status })

        // Fields the plan carries win over resolved ones, and a failing resolver counts as no match.
        val explicit = mapOf("destination" to mapOf("query" to "הבית", "lat" to 32.0))
        invoker.invoke("transit.route", explicit, context)
        assertTrue(launcher.launched.last().data!!.startsWith("moovit://directions?dest_lat=32&dest_lon=35.21"))
        val broken = ToolInvoker(registry, emptyMap(), launcher, entities = { _, _, _ -> error("db closed") })
        assertTrue(broken.invoke("transit.route", mapOf("destination" to "הבית"), context).ok)
    }

    @Test
    fun `a saved place is said by its name and looked for by its address`() = runTest {
        val places = EntityResolver { type, query, _ ->
            if (type == SlotType.PLACE && query == "סבתא") mapOf("where" to "הרצל 10, חיפה") else null
        }
        val launcher = RecordingLauncher()
        val invoker = ToolInvoker(registry, emptyMap(), launcher, entities = places)
        suspend fun navigate(to: String): ToolOutcome {
            val outcome = invoker.invoke("navigate.to", mapOf("destination" to to), context)
            assertTrue(outcome.ok, outcome.error)
            return outcome
        }
        assertTrue("סבתא" in navigate("סבתא").say.orEmpty())
        assertEquals("https://waze.com/ul?q=${encode("הרצל 10, חיפה")}&navigate=yes", launcher.launched.last().data)
        // Another place is looked for as it was said.
        navigate("הכותל")
        assertEquals("https://waze.com/ul?q=${encode("הכותל")}&navigate=yes", launcher.launched.last().data)
    }

    @Test
    fun `plan runner checks conditions, continues on error and reports every step`() = runTest {
        val battery = FakeBuiltin("condition.battery.below") { args ->
            BuiltinResult(data = mapOf("value" to ((args["percent"] as Number).toInt() > 30)))
        }
        val failing = FakeBuiltin("contacts.find") { BuiltinResult.fail("no permission") }
        val invoker = ToolInvoker(
            registry,
            listOf(notes, torch, battery, failing).associateBy { it.id },
            RecordingLauncher(),
        )
        val runner = PlanRunner(invoker)
        val plan = PlanJson.parse(
            """
            { "ir": "ozer-plan/1",
              "conditions": { "call": "condition.battery.below", "args": { "percent": 50 } },
              "steps": [
                { "id": "s1", "call": "contacts.find", "args": { "query": "אמא" }, "onError": "continue" },
                { "id": "s2", "call": "notes.create", "args": { "text": "{s1.error|default:-} {now.time}" },
                  "if": "not(s1.ok)" },
                { "id": "s3", "call": "torch.set", "if": "s1.ok" } ] }
            """.trimIndent(),
        )
        val report = runner.run(plan, context)
        assertTrue(report.ok, report.error)
        assertTrue(report.conditionsMet)
        assertEquals(listOf(StepStatus.FAILED, StepStatus.OK, StepStatus.SKIPPED), report.steps.map { it.status })
        assertEquals(mapOf("text" to "no permission 14:00"), notes.calls.single())
        assertEquals("רשמתי: no permission 14:00", report.say)
        assertNull(report.undo)

        val low = ConditionNode.Call(PlanCall("condition.battery.below", mapOf("percent" to JsonPrimitive(10))))
        val blocked = runner.run(plan.copy(conditions = low), context)
        assertTrue(blocked.ok)
        assertFalse(blocked.conditionsMet)
        assertTrue(blocked.steps.all { it.status == StepStatus.NOT_RUN })
        assertEquals(1, notes.calls.size)

        val stop = runner.run(
            PlanJson.parse(
                """
                { "ir": "ozer-plan/1", "steps": [
                  { "id": "s1", "call": "contacts.find", "args": { "query": "x" } },
                  { "id": "s2", "call": "torch.set" } ] }
                """.trimIndent(),
            ),
            context,
        )
        assertFalse(stop.ok)
        assertEquals("no permission", stop.error)
        assertEquals(listOf(StepStatus.FAILED, StepStatus.NOT_RUN), stop.steps.map { it.status })
        assertTrue(torch.calls.isEmpty())
    }

    @Test
    fun `what a builtin says of its failure takes the place of its tool's words`() = runTest {
        var say: String? = "אין לי איפה לשמור."
        val failing = FakeBuiltin("notes.create") { BuiltinResult.fail("no access").copy(say = say) }
        val runner = PlanRunner(ToolInvoker(registry, mapOf(failing.id to failing), RecordingLauncher()))
        val plan = PlanJson.parse(
            """{ "ir": "ozer-plan/1", "steps": [ { "id": "s1", "call": "notes.create", "args": { "text": "חלב" } } ] }""",
        )
        assertEquals("אין לי איפה לשמור.", runner.run(plan, context).steps.single().say)
        say = null
        assertEquals("לא הצלחתי לשמור את הפתק.", runner.run(plan, context).steps.single().say)
    }

    @Test
    fun `a condition that cannot be checked stops the run, and so does its negation`() = runTest {
        var wifiReadable = false
        val wifi = FakeBuiltin("condition.wifi") {
            when {
                wifiReadable -> BuiltinResult(data = mapOf("value" to false))
                else -> BuiltinResult.fail("permission LOCATION")
            }
        }
        val battery = FakeBuiltin("condition.battery.below") { args ->
            BuiltinResult(data = mapOf("value" to ((args["percent"] as Number).toInt() > 30)))
        }
        val runner = PlanRunner(
            ToolInvoker(registry, listOf(torch, wifi, battery).associateBy { it.id }, RecordingLauncher()),
        )
        val step = """{ "id": "s1", "call": "torch.set" }"""
        fun plan(conditions: String) =
            PlanJson.parse("""{ "ir": "ozer-plan/1", "conditions": $conditions, "steps": [ $step ] }""")
        val call = """{ "call": "condition.wifi", "args": { "network": "Home" } }"""
        fun battery(percent: Int) = """{ "call": "condition.battery.below", "args": { "percent": $percent } }"""

        for (conditions in listOf(call, """{ "not": $call }""", """{ "all": [ ${battery(50)}, $call ] }""")) {
            val report = runner.run(plan(conditions), context)
            assertFalse(report.ok, conditions)
            assertFalse(report.conditionsMet, conditions)
            assertEquals("condition condition.wifi: permission LOCATION", report.error, conditions)
            assertEquals(listOf(StepStatus.NOT_RUN), report.steps.map { it.status }, conditions)
        }
        assertTrue(torch.calls.isEmpty())

        // A condition that decides alone does not need the one that cannot be checked.
        val notMet = runner.run(plan("""{ "all": [ $call, ${battery(10)} ] }"""), context)
        assertTrue(notMet.ok, notMet.error)
        assertFalse(notMet.conditionsMet)
        val met = runner.run(plan("""{ "any": [ $call, ${battery(50)} ] }"""), context)
        assertTrue(met.ok, met.error)
        assertEquals(listOf(StepStatus.OK), met.steps.map { it.status })

        wifiReadable = true
        val negated = runner.run(plan("""{ "not": $call }"""), context)
        assertTrue(negated.ok, negated.error)
        assertTrue(negated.conditionsMet)
        assertEquals(2, torch.calls.size)
    }

    @Test
    fun `automations see the trigger data`() = runTest {
        val runner = PlanRunner(ToolInvoker(registry, mapOf(notes.id to notes), RecordingLauncher()))
        val plan = PlanJson.parse(
            """
            { "ir": "ozer-plan/1", "kind": "automation",
              "trigger": { "call": "trigger.location.arrive", "args": { "place": { "query": "הבית" } } },
              "steps": [ { "id": "s1", "call": "notes.create", "args": { "text": "הגעתי ל{trigger.place}" } } ] }
            """.trimIndent(),
        )
        val report = runner.run(plan, context, trigger = mapOf("place" to "הבית"))
        assertTrue(report.ok, report.error)
        assertEquals(mapOf("text" to "הגעתי להבית"), notes.calls.single())
    }

    @Test
    fun `undo of a run reverts steps last first`() = runTest {
        val order = mutableListOf<String>()
        val first = FakeBuiltin("torch.set") { BuiltinResult(undo = { order += "torch" }) }
        val second = FakeBuiltin("notes.create") { BuiltinResult(undo = { order += "note" }) }
        val runner = PlanRunner(ToolInvoker(registry, listOf(first, second).associateBy { it.id }, RecordingLauncher()))
        val report = runner.run(
            PlanJson.parse(
                """
                { "ir": "ozer-plan/1", "steps": [
                  { "id": "s1", "call": "torch.set" },
                  { "id": "s2", "call": "notes.create", "args": { "text": "x" } } ] }
                """.trimIndent(),
            ),
            context,
        )
        assertTrue(report.undoable)
        report.undo!!.invoke()
        assertEquals(listOf("note", "torch"), order)
    }

    @Test
    fun `a listener sees builtin calls and intents`() = runTest {
        val builtins = mutableListOf<String>()
        val intents = mutableListOf<String>()
        val listener = object : InvocationListener {
            override fun onBuiltin(id: String, args: Map<String, Any?>) {
                builtins += id
            }

            override fun onIntent(toolId: String, intent: ResolvedIntent) {
                intents += toolId
            }
        }
        val invoker = ToolInvoker(
            registry,
            listOf(contacts, dial).associateBy { it.id },
            RecordingLauncher(),
            listener = listener,
        )
        invoker.invoke("phone.call", mapOf("contact" to "אמא"), context)
        invoker.invoke("alarm.set", mapOf("time" to "07:00"), context)
        assertEquals(listOf("contacts.find", "phone.dial"), builtins)
        assertEquals(listOf("alarm.set"), intents)
    }

    @Test
    fun `capabilities report what is missing`() {
        val requires = Requirements(
            apps = listOf("a.b"),
            anyApp = listOf("c.d", "e.f"),
            permissions = listOf("p"),
            minSdk = 40,
            builtins = listOf("x.y"),
        )
        assertEquals(MissingCapability.Kind.APPS, Apps(emptySet()).missing(requires, emptySet())!!.kind)
        assertEquals(MissingCapability.Kind.ANY_APP, Apps(setOf("a.b")).missing(requires, emptySet())!!.kind)
        assertEquals(MissingCapability.Kind.SDK, Apps(setOf("a.b", "e.f")).missing(requires, emptySet())!!.kind)
        assertEquals(MissingCapability.Kind.BUILTINS, AllCapabilities.missing(requires, emptySet())!!.kind)
        assertNull(AllCapabilities.missing(requires, setOf("x.y")))
        assertNull(AllCapabilities.missing(null, emptySet()))
    }
}

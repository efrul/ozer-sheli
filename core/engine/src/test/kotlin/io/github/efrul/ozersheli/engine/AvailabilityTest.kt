package io.github.efrul.ozersheli.engine

import io.github.efrul.ozersheli.engine.EngineFixtures.NOW
import io.github.efrul.ozersheli.nlu.Interpretation
import io.github.efrul.ozersheli.nlu.SlotValue
import io.github.efrul.ozersheli.skills.InstalledPack
import io.github.efrul.ozersheli.skills.PackLoader
import io.github.efrul.ozersheli.skills.SkillRegistry
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** What can be done on this phone is what is offered: apps that are installed, and intents that an app takes. */
class AvailabilityTest {
    private val yaml =
        """
        format: ozer-pack/1
        id: test.apps
        version: 1.0.0
        engine: ">=0.1.0"
        name: { he: "אפליקציות" }
        category: tools
        lists:
          nav_app:
            - { id: waze, he: [בוויז, וויז] }
            - { id: gmaps, he: [בגוגל מפות, גוגל מפות] }
            - { id: osmand, he: [באוסמאנד, אוסמאנד] }
          clock_app:
            - { id: own, he: [בעוזר, העוזר] }
            - { id: phone, he: [באפליקציית השעון, אפליקציית השעון] }
          player:
            - { id: test.one, he: [בנגן אחד] }
            - { id: test.two, he: [בנגן שתיים] }
          power:
            - { id: "on", he: [תדליק] }
            - { id: "off", he: [תכבה] }
        tools:
          - id: nav.to
            name: { he: "ניווט" }
            params:
              destination: { type: text, required: true }
              app:
                type: enum
                list: nav_app
                required: false
                default: waze
                ask: { he: "באיזו אפליקציה לנווט?" }
                suggest: [waze, gmaps, osmand, "תמיד בוויז", "תמיד בגוגל מפות"]
            run:
              steps:
                - { call: contact.find, as: c }
                - { call: nav.waze, args: { q: "{destination}" }, if: "app == 'waze'" }
                - { call: nav.gmaps, args: { q: "{destination}" }, if: "c.found && app == 'gmaps'" }
                - { call: nav.osmand, args: { q: "{destination}" }, if: "app == 'osmand'" }
                - { call: nav.other, args: { q: "{destination}", app: "{app}" }, if: "not(app in ['waze', 'gmaps', 'osmand'])" }
            confirm: never
            say: { he: "פתחתי ניווט." }
          - id: nav.home
            name: { he: "הביתה" }
            params:
              app: { type: enum, list: nav_app, required: false, default: waze }
              place: { type: text }
            run:
              steps:
                - { call: nav.waze, args: { q: "בית" }, if: "app == 'waze' && place != 'סבתא'" }
                - { call: contacts.find, as: c, if: "app != 'waze' || place == 'סבתא'" }
                - { call: nav.to, args: { destination: "בית", app: "{app}" }, if: "app != 'waze'" }
          - id: contact.find
            name: { he: "חיפוש" }
            run: { builtin: contacts.find }
          - id: nav.waze
            name: { he: "וויז" }
            params: { q: { type: text, required: true } }
            run: { intent: { action: android.intent.action.VIEW, data: "waze:{q}", package: test.waze } }
            fallback: [nav.gmaps, nav.other]
          - id: nav.gmaps
            name: { he: "גוגל מפות" }
            params: { q: { type: text, required: true } }
            requires: { apps: [test.gmaps] }
            run: { intent: { action: android.intent.action.VIEW, data: "gmaps:{q}", package: test.gmaps } }
            fallback: [nav.other]
          - id: nav.osmand
            name: { he: "אוסמאנד" }
            params: { q: { type: text, required: true } }
            requires: { anyApp: [test.osmand.plus, test.osmand] }
            run: { intent: { action: android.intent.action.VIEW, data: "geo:{q}", package: test.osmand.plus } }
            fallback: [nav.osmand_free]
          - id: nav.osmand_free
            name: { he: "אוסמאנד החינמית" }
            params: { q: { type: text, required: true } }
            run: { intent: { action: android.intent.action.VIEW, data: "geo:{q}", package: test.osmand } }
          - id: nav.other
            name: { he: "מפות" }
            params: { q: { type: text, required: true }, app: { type: text, required: false } }
            run: { intent: { action: android.intent.action.VIEW, data: "geo:{q}", package: "{app|default:}" } }
          - id: timer.set
            name: { he: "טיימר" }
            params:
              app: { type: enum, list: clock_app, required: false, default: own }
            run:
              steps:
                - { call: timers.start, if: "app == 'own'" }
                - { call: timer.phone, if: "app == 'phone'" }
          - id: timer.phone
            name: { he: "טיימר בשעון" }
            run: { intent: { action: android.intent.action.SET_TIMER } }
          - id: music.play
            name: { he: "שיר" }
            params:
              player: { type: enum, list: player, required: false }
            run: { intent: { action: android.intent.action.SEARCH, package: "{player|default:}" } }
          - id: music.start
            name: { he: "שיר או אלבום" }
            params:
              name: { type: text, required: true }
              player: { type: enum, list: player, required: false }
            run:
              steps:
                - { call: contacts.find, args: { query: "{name}", app: "{player}" }, as: s }
                - { call: music.search, args: { q: "{name}", app: "{player|default:}" }, if: "s.search" }
          - id: music.search
            name: { he: "חיפוש שיר" }
            params: { q: { type: text, required: true }, app: { type: text, required: false } }
            run: { intent: { action: android.intent.action.SEARCH, data: "play:{q}", package: "{app|default:}" } }
          - id: torch.set
            name: { he: "פנס" }
            params:
              state: { type: enum, list: power, required: true, ask: { he: "להדליק או לכבות?" } }
            run: { builtin: device.torch }
        """.trimIndent()

    private val registry = PackLoader.parsePack(yaml).let { parsed ->
        check(parsed.issues.isEmpty()) { parsed.issues.joinToString("\n") { it.format() } }
        SkillRegistry.build(listOf(InstalledPack(parsed.pack!!)))
    }

    /** A phone with [apps], where [actions] of no named app are taken by one of them. */
    private class Phone(val apps: Set<String>, val actions: Set<String> = emptySet()) :
        CapabilityChecker,
        IntentLauncher {
        val launched = mutableListOf<ResolvedIntent>()

        override fun isInstalled(packageName: String): Boolean = packageName in apps

        override fun hasPermission(permission: String): Boolean = false

        override val sdkInt: Int = 33

        override fun handles(intent: ResolvedIntent): Boolean =
            intent.packageName?.let { it in apps } ?: ((intent.data?.substringBefore(':') ?: intent.action) in actions)

        override suspend fun launch(intent: ResolvedIntent): LaunchResult = if (handles(intent)) {
            launched += intent
            LaunchResult.Launched
        } else {
            LaunchResult.NoHandler
        }
    }

    private fun on(vararg apps: String, actions: Set<String> = emptySet()): Availability {
        val phone = Phone(apps.toSet(), actions)
        return Availability(registry, setOf("contacts.find", "timers.start", "device.torch"), phone, phone)
    }

    private fun Availability.ids(tool: String, param: String) = choices(tool, param).map { it.id }

    @Test
    fun `an app that is not installed is not a choice, and one with two editions needs only one of them`() {
        assertEquals(emptyList<String>(), on().ids("nav.to", "app"))
        assertEquals(listOf("gmaps"), on("test.gmaps").ids("nav.to", "app"))
        assertEquals(listOf("waze", "osmand"), on("test.waze", "test.osmand").ids("nav.to", "app"))
        assertEquals(listOf("test.two"), on("test.two").ids("music.play", "player"))
    }

    @Test
    fun `a tool that the choice is passed on to answers for it`() {
        assertEquals(emptyList<String>(), on(actions = setOf("geo")).ids("nav.home", "app"))
        assertEquals(listOf("gmaps"), on("test.gmaps").ids("nav.home", "app"))
        assertEquals("osmand", on("test.osmand").default("nav.home", "app"), "the default is not installed")
        assertEquals("waze", on("test.osmand", "test.waze").default("nav.home", "app"))
        assertTrue(on("test.maps", actions = setOf("geo")).takes("nav.home", "app", "test.maps"))
    }

    /** Music by its name: the library of the player first, and then the player itself, whichever the user chose. */
    @Test
    fun `an app that a step only passes on is a choice when the tool it goes to opens it`() {
        assertEquals(listOf("test.two"), on("test.two").ids("music.start", "player"))
        assertTrue(on("test.other").takes("music.start", "player", "test.other"))
        assertFalse(on("test.other").takes("music.start", "player", "test.gone"))
        assertFalse(on("test.other").runs("music.start"), "nobody takes a name")
        assertTrue(on("test.other", actions = setOf("play")).runs("music.start"))
    }

    @Test
    fun `what runs by itself is always a choice, and an app only when one takes its intent`() {
        assertEquals(listOf("own"), on().ids("timer.set", "app"))
        val clock = on(actions = setOf("android.intent.action.SET_TIMER"))
        assertEquals(listOf("own", "phone"), clock.ids("timer.set", "app"))
        assertEquals(listOf("on", "off"), on().ids("torch.set", "state"), "no app is chosen here")
    }

    @Test
    fun `an app outside the list is a choice where the pack takes any`() {
        val here = on("test.maps", "test.one", actions = setOf("geo"))
        assertTrue(here.takes("nav.to", "app", "test.maps"))
        assertFalse(here.takes("nav.to", "app", "test.gone"))
        assertFalse(here.takes("timer.set", "app", "test.maps"), "no step takes a package")
        assertEquals(setOf("test.waze"), here.packages("nav.to", "app", "waze"))
        assertEquals(setOf("test.osmand.plus", "test.osmand"), here.packages("nav.to", "app", "osmand"))
        assertEquals(setOf("test.one"), here.packages("music.play", "player", "test.one"))
    }

    @Test
    fun `a tool runs here when it, or one of its fallbacks, has what it needs`() {
        assertFalse(on().runs("nav.to"))
        assertTrue(on("test.gmaps").runs("nav.to"), "waze falls back to it")
        assertTrue(on(actions = setOf("geo")).runs("nav.to"))
        assertFalse(on().runs("timer.phone"))
        assertTrue(on().runs("timer.set"))
        assertTrue(on().runs("torch.set"))
        assertFalse(on().runs("no.such.tool"))
    }

    @Test
    fun `the builtins a tool surely calls are those of the app that is chosen, or of the default one`() {
        fun Availability.names(tool: String, chosen: Map<String, String> = emptyMap()) =
            calls(tool, chosen).map { it.builtin }
        val both = on("test.waze", "test.gmaps")
        assertEquals(emptyList<String>(), both.names("nav.home"), "Waze knows where home is")
        assertEquals(listOf("contacts.find"), both.names("nav.home", mapOf("test.apps/nav_app" to "gmaps")))
        assertEquals(emptyList<String>(), both.names("nav.home", mapOf("test.apps/nav_app" to ChoiceStore.ASK)))
        assertEquals(listOf("contacts.find"), on("test.gmaps").names("nav.home"))
        assertEquals(emptyList<String>(), both.names("nav.home", mapOf("test.apps/nav_app" to "osmand")), "it is gone")
        assertEquals(listOf("timers.start"), on().names("timer.set"))
        // Without `args` a builtin gets the params as they are.
        assertEquals(
            listOf(BuiltinCall("device.torch", mapOf("state" to JsonPrimitive("{state}")))),
            on().calls("torch.set"),
        )
        assertEquals(emptyList<BuiltinCall>(), on().calls("no.such.tool"))
        val said = both.calls("nav.home", params = mapOf("place" to JsonPrimitive("סבתא")))
        assertEquals(listOf("contacts.find"), said.map { it.builtin }, "what the request says")
    }

    @Test
    fun `a tool opens a screen when its intent, its builtin or a step that surely runs does`() {
        val both = on("test.waze", "test.gmaps")
        assertTrue(both.opensScreen("nav.to"), "its step opens Waze")
        assertTrue(both.opensScreen("timer.phone"), "an intent")
        assertFalse(both.opensScreen("timer.set"), "the assistant's own timer")
        assertTrue(both.opensScreen("timer.set", params = mapOf("app" to JsonPrimitive("phone"))), "the clock app")
        assertFalse(both.opensScreen("torch.set"))
        assertFalse(both.opensScreen("no.such.tool"))
    }

    @Test
    fun `a condition on what a step will answer is open, unless it is false anyway`() {
        val scope = Scope(mapOf("app" to "waze"))
        fun test(text: String) = Expression.parse(text).test(scope, setOf("c", "result"))
        assertNull(test("c.found"))
        assertNull(test("c.found && app == 'waze'"))
        assertEquals(false, test("c.found && app == 'gmaps'"))
        assertEquals(true, test("c.found || app == 'waze'"))
        assertNull(test("not(c.found) || app == 'gmaps'"))
        assertEquals(true, test("not(app in ['gmaps', 'osmand'])"))
        assertNull(test("c.count > 2"))
    }

    private fun engine(phone: Phone, choices: ChoiceStore) = DefaultAssistantEngine(
        TableRecognizer(
            mapOf(
                "נווט לים" to listOf(Interpretation("nav.to", mapOf("destination" to SlotValue.Text("ים")), 1.0)),
            ),
        ),
        registry,
        listOf(
            object : Builtin {
                override val id = "contacts.find"

                override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext) =
                    BuiltinResult(data = mapOf("found" to true))
            },
        ),
        phone,
        phone,
        options = EngineOptions(choices = choices),
    )

    @Test
    fun `the question about an app offers those that are installed, and is not asked about the only one`() = runTest {
        val choices = MemoryChoiceStore()
        choices.set("test.apps/nav_app", ChoiceStore.ASK)
        val two = Phone(setOf("test.gmaps", "test.osmand"))
        val asked = assertInstanceOf(
            Response.NeedsInput::class.java,
            engine(two, choices).handle(Request("נווט לים", now = NOW)),
        )
        assertEquals(listOf("בגוגל מפות", "באוסמאנד", "תמיד בגוגל מפות"), asked.suggestions)

        val one = Phone(setOf("test.gmaps"))
        assertInstanceOf(Response.Done::class.java, engine(one, choices).handle(Request("נווט לים", now = NOW)))
        assertEquals("gmaps:ים", one.launched.single().data)
    }
}

package io.github.efrul.ozersheli.engine

import io.github.efrul.ozersheli.engine.EngineFixtures.NOW
import io.github.efrul.ozersheli.nlu.Interpretation
import io.github.efrul.ozersheli.nlu.SlotValue
import io.github.efrul.ozersheli.skills.InstalledPack
import io.github.efrul.ozersheli.skills.PackLoader
import io.github.efrul.ozersheli.skills.SkillRegistry
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Test

/**
 * "ברירות מחדל" (U28): a kept answer wins over the default of an enum param, or fills an optional one, and
 * [ChoiceStore.ASK] asks the param's question instead.
 */
class DefaultAppsTest {
    private val yaml =
        """
        format: ozer-pack/1
        id: test.maps
        version: 1.0.0
        engine: ">=0.1.0"
        name: { he: "ניווט" }
        category: tools
        lists:
          nav_app:
            - { id: waze, he: [בוויז, וויז] }
            - { id: gmaps, he: [בגוגל מפות, גוגל מפות] }
          player:
            - { id: test.one, he: [בנגן אחד] }
            - { id: test.two, he: [בנגן שתיים] }
        tools:
          - id: nav.to
            name: { he: "ניווט" }
            params:
              destination: { type: text, required: true }
              app: { type: enum, list: nav_app, required: false, default: waze, ask: { he: "בוויז או בגוגל מפות?" } }
            run:
              steps:
                - { call: nav.waze, args: { q: "{destination}" }, if: "app == 'waze'" }
                - { call: nav.gmaps, args: { q: "{destination}" }, if: "app == 'gmaps'" }
            confirm: never
            say: { he: "פתחתי ניווט." }
          - id: nav.waze
            name: { he: "וויז" }
            params: { q: { type: text, required: true } }
            run: { intent: { action: android.intent.action.VIEW, data: "waze:{q}", package: test.waze } }
          - id: nav.gmaps
            name: { he: "גוגל מפות" }
            params: { q: { type: text, required: true } }
            run: { intent: { action: android.intent.action.VIEW, data: "gmaps:{q}", package: test.gmaps } }
          - id: music.play
            name: { he: "שיר" }
            params:
              query: { type: text, required: true }
              player: { type: enum, list: player, required: false }
            run: { intent: { action: android.intent.action.SEARCH, data: "play:{query}", package: "{player|default:}" } }
            confirm: never
            say: { he: "מנגן." }
        """.trimIndent()

    private val registry = PackLoader.parsePack(yaml).let { parsed ->
        check(parsed.issues.isEmpty()) { parsed.issues.joinToString("\n") { it.format() } }
        SkillRegistry.build(listOf(InstalledPack(parsed.pack!!)))
    }

    private val recognizer = TableRecognizer(
        mapOf(
            "נווט לים" to listOf(Interpretation("nav.to", mapOf("destination" to SlotValue.Text("ים")), 1.0)),
            "נווט לים בוויז" to listOf(
                Interpretation(
                    "nav.to",
                    mapOf("destination" to SlotValue.Text("ים"), "app" to SlotValue.Enum("waze", "בוויז")),
                    1.0,
                ),
            ),
            "תנגן שיר" to listOf(Interpretation("music.play", mapOf("query" to SlotValue.Text("שיר")), 1.0)),
        ),
    )

    private val choices = MemoryChoiceStore()
    private val launcher = RecordingLauncher()
    private val engine =
        DefaultAssistantEngine(recognizer, registry, emptyList(), launcher, options = EngineOptions(choices = choices))

    private suspend fun say(text: String) = engine.handle(Request(text, now = NOW))

    private fun opened() = launcher.launched.last().data

    @Test
    fun `the default until an app is kept, and a request that names one wins`() = runTest {
        assertInstanceOf(Response.Done::class.java, say("נווט לים"))
        assertEquals("waze:ים", opened())

        choices.set("test.maps/nav_app", "gmaps")
        say("נווט לים")
        assertEquals("gmaps:ים", opened())
        say("נווט לים בוויז")
        assertEquals("waze:ים", opened())

        // An app a pack update dropped: the default again.
        choices.set("test.maps/nav_app", "osm")
        say("נווט לים")
        assertEquals("waze:ים", opened())
    }

    @Test
    fun `ask asks each time, and the answer can be kept`() = runTest {
        choices.set("test.maps/nav_app", ChoiceStore.ASK)
        val question = assertInstanceOf(Response.NeedsInput::class.java, say("נווט לים"))
        assertEquals("בוויז או בגוגל מפות?", question.question)
        assertInstanceOf(Response.Done::class.java, say("תמיד בגוגל מפות"))
        assertEquals("gmaps:ים", opened())
        assertEquals("gmaps", choices.get("test.maps/nav_app"))

        // "תשאלו אותי בכל פעם" about a param with a default keeps asking, rather than going back to the default.
        assertEquals(Texts.ASKING_EACH_TIME, assertInstanceOf(Response.Done::class.java, say("תשאלו אותי בכל פעם")).say)
        assertEquals(ChoiceStore.ASK, choices.get("test.maps/nav_app"))
        assertInstanceOf(Response.NeedsInput::class.java, say("נווט לים"))
    }

    @Test
    fun `an optional param with no question takes the kept answer, and ask leaves it empty`() = runTest {
        say("תנגן שיר")
        assertEquals(null, launcher.launched.last().packageName)
        choices.set("test.maps/player", "test.two")
        say("תנגן שיר")
        assertEquals("test.two", launcher.launched.last().packageName)
        choices.set("test.maps/player", ChoiceStore.ASK)
        assertInstanceOf(Response.Done::class.java, say("תנגן שיר"))
        assertEquals(null, launcher.launched.last().packageName)
    }

    @Test
    fun `a name heard for the song widget plays in the kept player`() = runTest {
        choices.set("test.maps/player", "test.one")
        val heard = engine.handle(Request("נגה ברק", now = NOW, tool = "music.play"))
        assertInstanceOf(Response.Done::class.java, heard)
        assertEquals("play:נגה ברק", opened())
        assertEquals("test.one", launcher.launched.last().packageName)
    }
}

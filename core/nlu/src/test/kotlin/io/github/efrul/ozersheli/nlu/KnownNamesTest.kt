package io.github.efrul.ozersheli.nlu

import io.github.efrul.ozersheli.nlu.Fixtures.NOW
import io.github.efrul.ozersheli.nlu.Fixtures.global
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * "תפעילו את …" with the names the device knows (U64, docs/nlu/stage1-rules.md §2.3): an installed app or a saved
 * automation by its name ranks first, and a name that is neither leaves music first, asking.
 */
class KnownNamesTest {
    private val config = NluConfig()

    private val intents = listOf(
        IntentSpec(
            "apps.open",
            sentences = listOf("(תפעיל|תפעילו) את {app}"),
            slots = mapOf("app" to SlotSpec(SlotType.APP, required = true)),
        ),
        IntentSpec(
            "automations.run",
            sentences = listOf("(תפעיל|תפעילו) את {name}", "(תפעיל|תפעילו) את האוטומציה {name}"),
            slots = mapOf("name" to SlotSpec(SlotType.TEXT, required = true, known = Known.AUTOMATIONS)),
        ),
        IntentSpec(
            "music.play",
            sentences = listOf("(תפעיל|תפעילו) את {query}"),
            slots = mapOf("query" to SlotSpec(SlotType.TEXT, required = true)),
        ),
    )

    private val recognizer = RuleRecognizer(intents, global, config)

    private val context = RecognitionContext(
        NOW,
        apps = InstalledApps(listOf("וייז", "מחשבון")),
        known = mapOf(Known.AUTOMATIONS to InstalledApps(listOf("בוקר טוב", "מצב לילה"))),
    )

    private fun read(text: String, ctx: RecognitionContext = context) = recognizer.recognize(text, ctx)

    @Test
    fun `an installed app and a saved automation rank first by their names`() {
        assertEquals("apps.open", read("תפעיל את וייז").first().toolId)
        val automation = read("תפעילו את מצב לילה")
        assertEquals("automations.run", automation.first().toolId)
        assertEquals("מצב לילה", (automation.first().params.getValue("name") as SlotValue.Text).value)
    }

    @Test
    fun `a name that is no app and no automation leaves music first, and asks`() {
        val readings = read("תפעיל את עידן רייכל")
        assertEquals("music.play", readings.first().toolId)
        assertFalse(config.isClearWinner(readings[0], readings[1]), "$readings")
    }

    @Test
    fun `a word of the tool's own keeps an unknown name`() {
        assertEquals("automations.run", read("תפעילו את האוטומציה ניקיון").first().toolId)
    }

    @Test
    fun `without the device's names nothing changes`() {
        val bare = RecognitionContext(NOW)
        val readings = read("תפעיל את עידן רייכל", bare)
        assertTrue(readings.map { it.toolId }.containsAll(listOf("apps.open", "automations.run", "music.play")))
    }

    @Test
    fun `no automation saved is known too, and leaves music first`() {
        val none = context.copy(known = mapOf(Known.AUTOMATIONS to InstalledApps(emptyList())))
        val readings = read("תפעיל את עידן רייכל", none)
        assertEquals("music.play", readings.first().toolId)
    }
}

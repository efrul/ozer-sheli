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
            slots = mapOf("query" to SlotSpec(SlotType.TEXT, required = true, known = Known.MUSIC)),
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

    /** From the owner's use (2026-12-24): "תפתח ב…" with a tractate as speech recognition wrote it opened no page. */
    @Test
    fun `an app that is not installed does not compete with a reading that knows every word`() {
        val books = RuleRecognizer(
            intents + IntentSpec(
                "book.open",
                sentences = listOf("(תפעיל|תפתח) ב{book} [{page}]"),
                slots = mapOf(
                    "book" to SlotSpec(SlotType.ENUM, required = true, list = "book"),
                    "page" to SlotSpec(SlotType.INTEGER),
                ),
                lexicon = Lexicon(lists = mapOf("book" to listOf(ListEntry("bava_metzia", listOf("בבא מציעא"))))),
            ) + IntentSpec(
                "apps.any",
                sentences = listOf("תפתח ב{app}"),
                slots = mapOf("app" to SlotSpec(SlotType.APP, required = true)),
            ),
            global,
            config,
        )
        val readings = books.recognize("תפתח בבבא מציאה 66", context)
        assertEquals("book.open", readings.first().toolId, "$readings")
        assertTrue(config.isClearWinner(readings[0], readings.getOrNull(1)), "$readings")
        // An app by that name is the one that was meant.
        val installed = context.copy(apps = InstalledApps(listOf("בבא מציאה 66")))
        assertFalse(config.isClearWinner(books.recognize("תפתח בבבא מציאה 66", installed)[0], readings[0]))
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
    fun `an artist of the phone's player is music without asking, and another is asked about as before`() {
        val music = context.copy(known = context.known + (Known.MUSIC to InstalledApps(listOf("נגה ברק"))))
        val readings = read("תפעילו את נגה ברק", music)
        assertEquals("music.play", readings.first().toolId)
        assertTrue(config.isClearWinner(readings[0], readings[1]), "$readings")
        val other = read("תפעיל את עידן רייכל", music)
        assertEquals(read("תפעיל את עידן רייכל").map { it.score }, other.map { it.score }, "not every name is known")
        assertEquals("apps.open", read("תפעילו את וייז", music).first().toolId)
        // A sentence is no name.
        val tells = read("תפעילו את מה היה אתמול", music)
        assertTrue(tells.first { it.toolId == "music.play" }.score < config.executeThreshold, "$tells")
    }

    @Test
    fun `no automation saved is known too, and leaves music first`() {
        val none = context.copy(known = mapOf(Known.AUTOMATIONS to InstalledApps(emptyList())))
        val readings = read("תפעיל את עידן רייכל", none)
        assertEquals("music.play", readings.first().toolId)
    }

    @Test
    fun `a list or a note is only one that there is, and then stands next to a free text`() {
        val lists = RuleRecognizer(
            listOf(
                IntentSpec(
                    "lists.add",
                    sentences = listOf("(תוסיף|תוסיפו) ל{to!} {item}"),
                    slots = mapOf(
                        "to" to SlotSpec(SlotType.TEXT, known = Known.LISTS),
                        "item" to SlotSpec(SlotType.TEXT, required = true),
                    ),
                ),
            ),
            global,
            config,
        )
        val named = RecognitionContext(NOW, known = mapOf(Known.LISTS to InstalledApps(listOf("סידורים", "ציוד לטיול"))))
        fun values(text: String) = lists.recognize(text, named).firstOrNull()?.params?.mapValues { (_, v) ->
            (v as SlotValue.Text).value
        }
        assertEquals(mapOf("to" to "סידורים", "item" to "לקנות מתנה"), values("תוסיפו לסידורים לקנות מתנה"))
        assertEquals(mapOf("to" to "ציוד לטיול", "item" to "פנס ומפה"), values("תוסיף לציוד לטיול: פנס ומפה"))
        assertEquals(null, values("תוסיפו למתנות ספר"))
        // Names that are not known are no list, and not any words.
        assertEquals(emptyList<Interpretation>(), lists.recognize("תוסיפו לסידורים לקנות מתנה", RecognitionContext(NOW)))
    }
}

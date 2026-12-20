package io.github.efrul.ozersheli.nlu

import io.github.efrul.ozersheli.nlu.Fixtures.NOW
import io.github.efrul.ozersheli.nlu.Fixtures.global
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** A request that is only an installed app's name opens the app (docs/nlu/stage1-rules.md §2.3). */
class InstalledAppsTest {
    private val config = NluConfig()

    private val intents = listOf(
        IntentSpec(
            "apps.open",
            sentences = listOf("~open [את] [האפליקציה] {app}", "{app}"),
            slots = mapOf("app" to SlotSpec(SlotType.APP, required = true)),
        ),
        IntentSpec(
            "alarm.set",
            sentences = listOf("~set [לי] (שעון מעורר|שעון|השכמה) [ל|ב]{time}"),
            slots = mapOf("time" to SlotSpec(SlotType.TIME, required = true)),
        ),
        IntentSpec("zmanim.day", kind = IntentKind.QUERY, sentences = listOf("זמני היום")),
        IntentSpec(
            "notes.create",
            sentences = listOf("(פתק|תרשום פתק) {text}"),
            slots = mapOf("text" to SlotSpec(SlotType.TEXT, required = true)),
        ),
    )

    private val recognizer = RuleRecognizer(intents, global, config)

    private val apps = InstalledApps(
        listOf("מחשבון", "WhatsApp", "וואטסאפ", "מצלמה", "ספוטיפיי", "שעון", "זמני היום", "גוגל מפות", "2048"),
    )

    private fun read(text: String, installed: InstalledApps = apps) =
        recognizer.recognize(text, RecognitionContext(NOW, apps = installed))

    private fun opens(text: String, app: String, installed: InstalledApps = apps): Interpretation {
        val readings = read(text, installed)
        val top = readings.first()
        assertEquals("apps.open", top.toolId, "$text → $readings")
        assertEquals(app, (top.params.getValue("app") as SlotValue.Entity).query, text)
        assertTrue(config.isClearWinner(top, readings.getOrNull(1)), "$text → $readings")
        return top
    }

    private fun bareApp(text: String, installed: InstalledApps = apps): Interpretation? =
        read(text, installed).firstOrNull { it.toolId == "apps.open" && it.matchedSentence == "{app}" }

    @Test
    fun `a request that is only an installed app's name opens it`() {
        assertEquals(1.0, opens("מחשבון", "מחשבון").score, 1e-9)
        opens("וואטסאפ", "וואטסאפ")
        opens("whatsapp", "whatsapp")
        opens("גוגל מפות", "גוגל מפות")
        // The verb templates still read the app as before.
        assertEquals("~open [את] [האפליקציה] {app}", opens("תפתח את המחשבון", "המחשבון").matchedSentence)
    }

    @Test
    fun `fillers and punctuation around the name are fine, other words are not`() {
        opens("וואטסאפ בבקשה", "וואטסאפ")
        opens("מחשבון!", "מחשבון")
        opens("יאללה, ספוטיפיי", "ספוטיפיי")
        assertNull(bareApp("וואטסאפ לאמא"))
        assertNull(bareApp("מחשבון של המדעים"))
        assertNull(bareApp("את המחשבון"))
    }

    @Test
    fun `an article and a spelling variant are the same app`() {
        assertEquals(1.0, opens("המצלמה", "המצלמה").score, 1e-9)
        // ktiv haser for "ספוטיפיי": the skeleton matches, a little lower.
        val variant = opens("ספוטיפי", "ספוטיפי")
        assertEquals(1.0 - InstalledApps.SKELETON_PENALTY, variant.score, 1e-9)
    }

    @Test
    fun `a name that is no installed app is no app`() {
        assertNull(bareApp("עומר אדם"))
        assertNull(bareApp("טלגרם"))
        assertTrue(read("עומר אדם").none { it.toolId == "apps.open" })
        // A number is not an app, even when an app is called that.
        assertNull(bareApp("2048"))
    }

    @Test
    fun `without the device's apps the template reads nothing`() {
        assertNull(bareApp("מחשבון", InstalledApps.NONE))
        assertTrue(read("מחשבון", InstalledApps.NONE).isEmpty())
    }

    @Test
    fun `an app named like a tool's word opens unless the tool says those words itself`() {
        // "שעון" alone: the alarm still needs a time, so the clock app opens.
        opens("שעון", "שעון")
        // "זמני היום" is the zmanim tool's whole template: it stays the zmanim, the app is the runner-up.
        val readings = read("זמני היום")
        assertEquals("zmanim.day", readings.first().toolId, readings.toString())
        assertEquals("apps.open", readings[1].toolId, readings.toString())
        assertTrue(config.isClearWinner(readings[0], readings[1]))
    }

    @Test
    fun `a free text template does not lose its request to an app`() {
        val top = read("פתק מחשבון").first()
        assertEquals("notes.create", top.toolId)
        assertNotEquals("apps.open", read("תרשום פתק וואטסאפ").first().toolId)
    }

    @Test
    fun `distance compares normalized words`() {
        val installed = InstalledApps(listOf("וייז", "Google Maps", "יומן", "ג׳ימייל", "טיק טוק", "גוגל מפות"))
        assertEquals(0.0, installed.distance(listOf("וייז")))
        assertEquals(0.0, installed.distance(listOf("google", "maps")))
        assertEquals(0.0, installed.distance(listOf("היומן")))
        assertEquals(0.0, installed.distance(listOf("גימייל")), "the geresh is folded")
        assertNull(installed.distance(listOf("ויז")), "short names are compared exactly")
        assertNull(installed.distance(listOf("ימין")), "\"יומן\" is too short for its skeleton")
        assertEquals(InstalledApps.SKELETON_PENALTY, installed.distance(listOf("ג׳ימיל")))
        assertNull(installed.distance(listOf("טוק", "טוק")), "a name with a short word is compared exactly")
        assertEquals(InstalledApps.SKELETON_PENALTY, installed.distance(listOf("גוגל", "מפוות")))
        assertNull(installed.distance(listOf("google", "maps", "now")), "longer than any name")
        assertNull(installed.distance(emptyList()))
        assertEquals(2, installed.maxWords)
        assertTrue(InstalledApps.NONE.isEmpty)
    }
}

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
            slots = mapOf("query" to SlotSpec(SlotType.TEXT, required = true, known = Known.ARTISTS)),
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
        val music = context.copy(known = context.known + (Known.ARTISTS to InstalledApps(listOf("נגה ברק"))))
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
                        "to" to SlotSpec(SlotType.TEXT, known = Known.LISTS, knownOnly = true),
                        "item" to SlotSpec(SlotType.TEXT, required = true),
                    ),
                ),
            ),
            global,
            config,
        )
        val named =
            RecognitionContext(NOW, known = mapOf(Known.LISTS to InstalledApps(listOf("סידורים", "ציוד לטיול"))))
        fun values(text: String) = lists.recognize(text, named).firstOrNull()?.params?.mapValues { (_, v) ->
            (v as SlotValue.Text).value
        }
        assertEquals(mapOf("to" to "סידורים", "item" to "לקנות מתנה"), values("תוסיפו לסידורים לקנות מתנה"))
        assertEquals(mapOf("to" to "ציוד לטיול", "item" to "פנס ומפה"), values("תוסיף לציוד לטיול: פנס ומפה"))
        assertEquals(null, values("תוסיפו למתנות ספר"))
        // One word of the name was heard as another: it is still that list, and is asked about.
        assertEquals(mapOf("to" to "ציוד לטיול", "item" to "פנס"), values("תוסיף לצמוד לטיול פנס"))
        assertFalse(lists.recognize("תוסיף לצמוד לטיול פנס", named).first().score >= config.executeThreshold)
        assertEquals(null, values("תוסיף לכרטיס לטיול פנס"))
        val any = RuleRecognizer(
            listOf(
                IntentSpec(
                    "lists.add",
                    sentences = listOf("תוסיף לרשימת {list} {item}", "תוסיף לרשימת {to!} {item}"),
                    slots = mapOf(
                        "list" to SlotSpec(SlotType.LIST),
                        "to" to SlotSpec(SlotType.TEXT, known = Known.LISTS, knownOnly = true),
                        "item" to SlotSpec(SlotType.TEXT, required = true),
                    ),
                ),
            ),
            global,
            config,
        )
        val torch = any.recognize("תוסיף לרשימת צמוד לטיול פנס", named).first()
        assertEquals("ציוד לטיול", (torch.params["to"] as SlotValue.Text).value, "a part of its name is no list")
        for (text in listOf("תוסיף לרשימת מתנות ספר", "תוסיף לרשימת ציוד ללמוד קשרים")) {
            assertEquals(setOf("list", "item"), any.recognize(text, named).first().params.keys, text)
        }
        // Names that are not known are no list, and not any words.
        assertEquals(
            emptyList<Interpretation>(),
            lists.recognize("תוסיפו לסידורים לקנות מתנה", RecognitionContext(NOW)),
        )
    }

    @Test
    fun `before a colon the name of a list may be new`() {
        val lists = RuleRecognizer(
            listOf(
                IntentSpec(
                    "lists.add",
                    sentences = listOf(
                        "(תוסיף|תוסיפו) (לרשימה|לרשימת) {to!} [שלי] {item}",
                        "(תוסיף|תוסיפו) (לרשימה|לרשימת הקניות) {item}",
                        "(תוסיף|תוסיפו) ל{to!} {item}",
                    ),
                    slots = mapOf(
                        "to" to SlotSpec(SlotType.TEXT, known = Known.LISTS, knownOnly = true),
                        "item" to SlotSpec(SlotType.TEXT, required = true),
                    ),
                ),
            ),
            global,
            config,
        )
        val named = RecognitionContext(NOW, known = mapOf(Known.LISTS to InstalledApps(listOf("קניות", "סידורים"))))
        fun values(text: String, context: RecognitionContext = named) =
            lists.recognize(text, context).firstOrNull()?.params?.mapValues { (_, v) -> (v as SlotValue.Text).value }
        val bulb = mapOf("to" to "גינה", "item" to "לקנות נורה")
        assertEquals(bulb, values("תוסיפו לרשימה גינה: לקנות נורה"))
        assertEquals(bulb, values("תוסיפו לרשימה גינה: לקנות נורה", RecognitionContext(NOW)), "no list is known")
        assertEquals(
            mapOf("to" to "ציוד לים", "item" to "מגבת, כובע"),
            values("תוסיפו לרשימת ציוד לים: מגבת, כובע"),
        )
        assertEquals("סידורים", values("תוסיפו לרשימה סידורים: לקנות נורה")?.get("to"))
        // With no name before the colon, or no colon, or another word than "לרשימה", no list is opened.
        assertEquals(mapOf("item" to "חלב"), values("תוסיפו לרשימה: חלב"))
        for (text in listOf(
            "תוסיפו לרשימה גינה לקנות נורה",
            "תוסיפו לרשימה את הדברים הבאים: חלב, ביצים",
            "תוסיפו לרשימה חלב, ביצים: שישה",
            "תוסיפו לרשימה חלב:",
            "תוסיפו למקרר: חלב",
        )) {
            assertEquals(null, values(text)?.get("to"), text)
        }
    }

    private val bus = RuleRecognizer(
        listOf(
            IntentSpec(
                "bus.stop",
                sentences = listOf("תחנה {stop}", "{stop}"),
                slots = mapOf("stop" to SlotSpec(SlotType.PLACE, required = true, known = Known.STOPS)),
            ),
            IntentSpec(
                "bus.code",
                sentences = listOf("תחנה {code}", "{code:4-6!}"),
                slots = mapOf("code" to SlotSpec(SlotType.INTEGER, required = true)),
            ),
            IntentSpec(
                "bus.line",
                sentences = listOf("{line:1-3!} [ב]{stop!}", "{line:1-3!} [ב]{code:3-6!}"),
                slots = mapOf(
                    "line" to SlotSpec(SlotType.INTEGER, required = true),
                    "stop" to SlotSpec(SlotType.PLACE, known = Known.STOPS),
                    "code" to SlotSpec(SlotType.INTEGER),
                ),
            ),
        ),
        global,
        config,
    )

    private val stops =
        RecognitionContext(NOW, known = mapOf(Known.STOPS to InstalledApps(listOf("הדקל", "כיכר השעון"))))

    @Test
    fun `a known name alone is a request, and another one is not`() {
        val stop = bus.recognize("כיכר השעון", stops).first()
        assertEquals("bus.stop", stop.toolId)
        assertEquals(1.0, stop.score)
        assertEquals(SlotType.PLACE, (stop.params.getValue("stop") as SlotValue.Entity).type)
        for (text in listOf("כיכר הפרחים", "כיכר השעון מחר", "ליד כיכר השעון")) {
            assertTrue(bus.recognize(text, stops).none { it.toolId == "bus.stop" && it.score >= 0.6 }, text)
        }
        assertTrue(bus.recognize("כיכר השעון", RecognitionContext(NOW)).isEmpty())
    }

    @Test
    fun `without a word of the template a name that is not known is a guess after a letter only`() {
        assertTrue(bus.recognize("5 כיכר השעון", stops).first().score >= config.executeThreshold)
        assertTrue(bus.recognize("5 בהדקל", stops).first().score >= config.executeThreshold)
        val guess = bus.recognize("5 בגן הוורדים", stops).first()
        assertEquals("bus.line", guess.toolId)
        assertTrue(guess.score < config.executeThreshold && guess.score >= config.suggestThreshold, "$guess")
        assertTrue(bus.recognize("5 תפוחים", stops).isEmpty())
    }

    @Test
    fun `how many digits a number has tells a line from a stop`() {
        fun values(text: String) = bus.recognize(text, stops).firstOrNull()?.let { reading ->
            reading.toolId to reading.params.mapValues { (it.value as SlotValue.Number).value.toInt() }
        }
        assertEquals("bus.line" to mapOf("line" to 5, "code" to 1234), values("5 1234"))
        assertEquals("bus.line" to mapOf("line" to 71, "code" to 640), values("71 640"))
        assertEquals("bus.code" to mapOf("code" to 1234), values("1234"))
        assertEquals("bus.code" to mapOf("code" to 1234), values("תחנה 1 234"))
        assertEquals("bus.code" to mapOf("code" to 3507), values("תחנה 35 07"))
        assertEquals("bus.code" to mapOf("code" to 40), values("תחנה 40"))
        assertEquals(null, values("40"))
    }

    @Test
    fun `a slot of known names only takes no other name`() {
        val player = RuleRecognizer(
            listOf(
                IntentSpec(
                    "music.artist",
                    sentences = listOf("{artist}", "תפעיל {artist}"),
                    slots = mapOf(
                        "artist" to SlotSpec(SlotType.TEXT, required = true, known = Known.ARTISTS, knownOnly = true),
                    ),
                ),
            ),
            global,
            config,
        )
        val artists = RecognitionContext(NOW, known = mapOf(Known.ARTISTS to InstalledApps(listOf("שלמה ארצי"))))
        for (text in listOf("שלמה ארצי", "תפעיל שלמה ארצי")) {
            assertTrue(player.recognize(text, artists).first().score >= config.executeThreshold, text)
        }
        assertTrue(player.recognize("תפעיל חיסכון בסוללה", artists).isEmpty())
        assertTrue(player.recognize("תפעיל שלמה ארצי", RecognitionContext(NOW)).isEmpty())
    }

    @Test
    fun `a known name may be a thing for a contact, and have a day for a list`() {
        fun one(id: String, type: SlotType, kind: String) =
            IntentSpec(id, sentences = listOf("{name}"), slots = mapOf("name" to SlotSpec(type, true, known = kind)))
        val names = RuleRecognizer(
            listOf(
                one("contact", SlotType.CONTACT, Known.CONTACTS),
                one("list", SlotType.LIST, Known.LISTS),
                one("note", SlotType.TEXT, Known.NOTES),
            ),
            global,
            config,
        )
        val known = mapOf(Known.CONTACTS to "דוד", Known.LISTS to "מטלות לשבת", Known.NOTES to "מתכון לשבת")
        val here = RecognitionContext(NOW, known = known.mapValues { InstalledApps(listOf(it.value)) })
        assertEquals(listOf("contact"), names.recognize("דוד", here).map { it.toolId })
        assertEquals(listOf("list"), names.recognize("מטלות לשבת", here).map { it.toolId })
        assertEquals(listOf("note"), names.recognize("מתכון לשבת", here).map { it.toolId })
    }
}

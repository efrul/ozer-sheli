package io.github.efrul.ozersheli.nlu.lexicon

import io.github.efrul.ozersheli.nlu.Fixtures
import io.github.efrul.ozersheli.nlu.Lexicon
import io.github.efrul.ozersheli.nlu.ListEntry
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.nio.file.Path
import kotlin.io.path.readText

class LexiconYamlTest {
    @Test
    fun `loads the real global lexicon`() {
        val lex = Fixtures.global
        assertTrue(lex.verbs.size >= 60, "verbs: ${lex.verbs.size}")
        for (verb in listOf("remind", "set", "open", "call", "put", "remember", "count", "turn_on", "turn_off")) {
            val forms = lex.verbs[verb]
            assertNotNull(forms, verb)
            assertTrue(forms!!.fut.isNotEmpty() || forms.imp.isNotEmpty(), verb)
        }
        assertTrue("לשים" in lex.verbs.getValue("put").inf)
        assertTrue("תזכרי" in lex.verbs.getValue("remember").fut || "תזכרי" in lex.verbs.getValue("remember").all)
        assertTrue("תספור" in lex.verbs.getValue("count").fut)
        assertTrue("בבקשה" in lex.fillers && "אפשר" in lex.fillers && "אני רוצה ש" in lex.fillers)
        assertTrue("ואז" in lex.sequenceConnectors)
        assertTrue("כש" in lex.triggerMarkers && "ברגע ש" in lex.triggerMarkers)
        assertTrue("אם" in lex.conditionMarkers)
        assertTrue("תמיד" in lex.repeatMarkers)
        assertTrue("כל" in lex.recurringWords && "בימי" in lex.recurringWords)
        assertTrue("בית" in lex.traps && "מספר" in lex.traps)
        assertEquals(0.3, lex.confusions.getValue("כח"), 1e-9)
        assertTrue("part_of_day" in lex.rules && "me" in lex.rules)
    }

    @Test
    fun `parses a pack with a lexicon section and top-level lists`() {
        val lex = LexiconYaml.parse(
            """
            format: ozer-pack/1
            id: test.pack
            lexicon:
              he:
                verbs:
                  make_light:
                    fut: [תעשה, תעשי]
                    imp: [עשה]
                rules:
                  torch_word: "(פנס|פלאש)"
                fillers: [נו כבר]
            lists:
              power:
                - id: "on"
                  he: [תדליק, הדלק]
                - id: "off"
                  he: [תכבה]
                  en: [off]
              colors: [אדום, כחול]
            tools: []
            """.trimIndent(),
        )
        assertEquals(listOf("תעשה", "תעשי"), lex.verbs.getValue("make_light").fut)
        assertEquals(listOf("עשה"), lex.verbs.getValue("make_light").imp)
        assertEquals("(פנס|פלאש)", lex.rules["torch_word"])
        assertEquals(setOf("נו כבר"), lex.fillers)
        val power = lex.lists.getValue("power")
        assertEquals(listOf("on", "off"), power.map { it.id })
        assertEquals(listOf("תדליק", "הדלק"), power[0].synonyms)
        assertTrue("off" in power[1].synonyms)
        assertEquals(listOf(ListEntry("אדום", listOf("אדום")), ListEntry("כחול", listOf("כחול"))), lex.lists["colors"])
    }

    @Test
    fun `parses bare keys and nested confusions`() {
        val lex = LexiconYaml.parse(
            """
            sequence: [ואז]
            trigger: [כש]
            condition: [אם]
            repeat: [תמיד]
            traps: [בית]
            confusions:
              כח: 0.3
              ו: 0.25
            """.trimIndent(),
        )
        assertEquals(listOf("ואז"), lex.sequenceConnectors)
        assertEquals(listOf("כש"), lex.triggerMarkers)
        assertEquals(listOf("אם"), lex.conditionMarkers)
        assertEquals(listOf("תמיד"), lex.repeatMarkers)
        assertEquals(setOf("בית"), lex.traps)
        assertEquals(mapOf("כח" to 0.3, "ו" to 0.25), lex.confusions)
    }

    @Test
    fun `reads words that people say, written one after the other`() {
        val lex = LexiconYaml.parse("words: >-\n  קניון חתונה\n  מסמך\n")
        assertEquals(setOf("קניון", "חתונה", "מסמך"), lex.words)
        assertEquals(setOf("קניון"), LexiconYaml.parse("words: [קניון]").words)
        assertTrue("קניון" in Fixtures.global.words && Fixtures.global.words.size > 3_000)
    }

    @Test
    fun `reads the names of places, with commas between them`() {
        val lex = LexiconYaml.parse("places:\n  - >-\n    תל אביב, גילה,\n    חוף הכרמל\n  - יבנה\n")
        assertEquals(setOf("תל אביב", "גילה", "חוף הכרמל", "יבנה"), lex.places)
        val merged = Lexicon(places = setOf("יבנה")).merge(Lexicon(places = setOf("גילה")))
        assertEquals(setOf("יבנה", "גילה"), merged.places)
    }

    @Test
    fun `the names of places are written once each, as they are said`() {
        val places = Fixtures.global.places
        assertTrue(places.size > 1_000 && listOf("יבנה", "תל אביב", "קריית מלאכי").all { it in places })
        val name = Regex("[א-ת׳״]+([ -][א-ת׳״]+)*( \\d+)?")
        assertEquals(emptyList<String>(), places.filterNot { name.matches(it) })
        val groups = Path.of("../../nlu-data/he/places.yaml").readText().replace(Regex("(?m)^ *#.*$"), "").split("- >-")
        val written = groups.drop(1).flatMap { it.split(',') }.map { it.trim() }
        assertEquals(emptyMap<String, Int>(), written.groupingBy { it }.eachCount().filterValues { it > 1 })
        assertEquals(places, written.toSet())
    }

    @Test
    fun `reports malformed yaml`() {
        assertThrows<IllegalArgumentException> { LexiconYaml.parse("verbs: [unclosed") }
    }

    @Test
    fun `reads JSON as it reads YAML`() {
        val json = """{"he":{"verbs":{"make":{"fut":["תעשה"],"imp":[]}},"fillers":["נו"],"confusions":{"ו":0.25}}}"""
        val lex = LexiconYaml.parse(json)
        assertEquals(listOf("תעשה"), lex.verbs.getValue("make").fut)
        assertEquals(setOf("נו"), lex.fillers)
        assertEquals(mapOf("ו" to 0.25), lex.confusions)
        // A YAML document may start with a brace too.
        assertEquals(setOf("נו"), LexiconYaml.parse("{ he: { fillers: [נו] } }").fillers)
    }

    @Test
    fun `reports where malformed JSON is wrong`() {
        val error = assertThrows<IllegalArgumentException> { LexiconYaml.parse("""{"he":{"verbs":["תעשה"]}}""") }
        assertTrue("he.verbs" in error.message!!, error.message)
    }

    @Test
    fun `loads app aliases`() {
        val apps = AppAliases.load(Path.of("../../nlu-data/he/apps.yaml"))
        assertTrue(apps.size >= 40, "apps: ${apps.size}")
        assertEquals("waze", AppAliases.find(apps, "וויז")?.id)
        assertEquals("waze", AppAliases.find(apps, "Waze")?.id)
        assertEquals("whatsapp", AppAliases.find(apps, "הוואטסאפ")?.id)
        assertEquals("com.waze", AppAliases.find(apps, "וייז")?.packages?.first())
        assertNull(AppAliases.find(apps, "השער של החניה"))
    }
}

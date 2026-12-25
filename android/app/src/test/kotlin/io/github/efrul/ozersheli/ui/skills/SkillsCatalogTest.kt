package io.github.efrul.ozersheli.ui.skills

import io.github.efrul.ozersheli.builtins.PureBuiltins
import io.github.efrul.ozersheli.nlu.Lexicon
import io.github.efrul.ozersheli.nlu.NluConfig
import io.github.efrul.ozersheli.nlu.RuleRecognizer
import io.github.efrul.ozersheli.nlu.VerbForms
import io.github.efrul.ozersheli.nlu.lexicon.LexiconYaml
import io.github.efrul.ozersheli.skills.CategoriesLoader
import io.github.efrul.ozersheli.skills.InstalledPack
import io.github.efrul.ozersheli.skills.PackLoader
import io.github.efrul.ozersheli.skills.PackSource
import io.github.efrul.ozersheli.skills.PackTester
import io.github.efrul.ozersheli.skills.SkillRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which sentences a skill shows (docs/design/screens.md §8): only examples that pass, as `ozer test` runs them. */
class SkillsCatalogTest {
    private val categories = CategoriesLoader.parse(
        """
        format: ozer-categories/1
        categories:
          - { id: time, he: "זמן", icon: schedule }
          - { id: time/alarms, he: "שעונים", icon: alarm }
          - { id: info, he: "מידע", icon: lightbulb }
        """.trimIndent(),
    ).tree!!

    private val pack = PackLoader.parsePack(
        """
        format: ozer-pack/1
        id: test.clock
        version: 1.0.0
        engine: ">=0.5.0"
        name: { he: "שעון" }
        summary: { he: "לשאול מה השעה, ולכוון שעון" }
        description: { he: "תיאור ארוך יותר, שהמסך לא מציג כשיש שורה אחת." }
        category: time/alarms
        tools:
          - id: test.clock.now
            kind: query
            name: { he: "השעה" }
            run: { builtin: time.now }
            sentences:
              he: ["מה השעה", "כמה השעה"]
            examples:
              - "בננה ירוקה"
              - "מה השעה"
              - "כמה השעה"
          - id: test.clock.set
            name: { he: "שעון חדש" }
            run: { builtin: time.now }
            sentences:
              he: ["~set שעון"]
            examples: ["תכוון שעון"]
          - id: test.clock.order
            name: { he: "מונית" }
            run: { builtin: time.now }
            sentences:
              he: ["תזמין מונית"]
            examples: ["תזמין מונית"]
          - id: test.clock.when
            kind: trigger
            name: { he: "בשעה" }
            run: { builtin: time.now }
            sentences:
              he: ["בשעה עגולה"]
            examples: ["בשעה עגולה"]
          - id: test.clock.never
            kind: query
            name: { he: "אף פעם" }
            run: { builtin: time.now }
            sentences:
              he: ["משהו שלא נאמר"]
            examples: ["דבר אחר לגמרי", "ועוד אחד", "ועוד", "זה כבר הרביעי"]
        """.trimIndent(),
        "pack.yaml",
    ).pack!!

    private val lexicon = Lexicon(
        verbs = mapOf(
            "set" to VerbForms(fut = listOf("תכוון", "תכווני", "תכוונו")),
            // A "plural" that the pack does not know, as if the lexicon had a form its templates never say.
            "order" to VerbForms(fut = listOf("תזמין", "תזמיני", "אבטיח צהוב וגדול")),
        ),
    )

    private val registry = SkillRegistry.build(
        packs = listOf(InstalledPack(pack, PackSource.IMPORTED)),
        categories = categories,
        globalLexicon = lexicon,
        builtins = PureBuiltins.catalog,
        lexiconParser = LexiconYaml::parse,
    )

    private val catalog: SkillsCatalog = run {
        val recognizer = RuleRecognizer(registry.intentSpecs(), registry.globalLexicon, NluConfig(), strict = false)
        SkillsCatalog.build(
            registry.packs,
            registry.categories,
            PackTester(recognizer),
            PluralSentences(listOf(lexicon)),
        )
    }

    @Test
    fun `a tool's sentence is its first example that passes, in the plural when that passes too`() {
        val skill = catalog.skill("test.clock")!!
        // "בננה ירוקה" does not pass, and a tool none of whose first examples pass has no sentence. The plural of
        // "תזמין מונית" does not pass, so the example stays as written. A trigger's example is part of an automation,
        // and not a request.
        assertEquals(listOf("מה השעה", "תכוונו שעון", "תזמין מונית"), skill.sentences.map { it.text })
        assertEquals(SentenceEffect.ANSWER, skill.sentences.first().effect)
        assertTrue(skill.sentences.drop(1).all { it.effect == SentenceEffect.CHANGE })
    }

    @Test
    fun `the plural of a request`() {
        val plural = PluralSentences(listOf(lexicon))
        assertEquals("תכוונו שעון לשבע", plural.of("תכוון שעון לשבע"))
        assertEquals("מה אתם יודעים לעשות?", plural.of("מה אתה יודע לעשות?"))
        assertEquals("מה אתם יכולים לעשות", plural.of("מה את יכולה לעשות"))
        assertEquals("תכוונו?", plural.of("תכוון?"))
        assertEquals("תכוונו שעון לשבע", plural.of("תכווני שעון לשבע"))
        // Only the first word, whole, and what is already plural or neutral stays.
        assertEquals("מה השעה, ומי תכוון", plural.of("מה השעה, ומי תכוון"))
        assertEquals("תכוונו", plural.of("תכוונו"))
        assertEquals("אתמול", plural.of("אתמול"))
        assertEquals("תכוונון", plural.of("תכוונון"))
    }

    @Test
    fun `a skill shows its line, its topic's icon, and where it comes from`() {
        val skill = catalog.skill("test.clock")!!
        assertEquals("לשאול מה השעה, ולכוון שעון", skill.summary)
        assertEquals("time", skill.topic)
        assertEquals("alarm", skill.icon)
        assertEquals(SkillOrigin.IMPORTED, skill.origin)
        assertEquals(listOf(SkillTopic("time", "זמן", "schedule", listOf("test.clock"))), catalog.topics)
    }

    @Test
    fun `an imported pack has no sentences until they are tested, and one that came with the app has them at once`() {
        val own = listOf(InstalledPack(pack, PackSource.BUNDLED))
        val sentences = SkillsCatalog.build(own, categories, tester = null, PluralSentences(listOf(lexicon)))
            .skill("test.clock")!!.sentences
        // The first example of each tool as it is written, even one that would not pass here: the tests of the app answer
        // for them ([SkillsIndexTest]).
        assertEquals("בננה ירוקה", sentences.first().text)
        assertTrue("a trigger is no request", "בשעה עגולה" !in sentences.map { it.text })

        val outline = SkillsCatalog.build(
            registry.packs,
            registry.categories,
            tester = null,
            PluralSentences(listOf(lexicon)),
        )
        val skill = outline.skill("test.clock")!!
        assertEquals("לשאול מה השעה, ולכוון שעון", skill.summary)
        assertEquals(emptyList<SkillSentence>(), skill.sentences)
        assertEquals(catalog.topics, outline.topics)
    }

    @Test
    fun `search looks in names, lines and sentences`() {
        assertEquals(listOf("test.clock"), catalog.search("תכוון").map { it.id })
        assertEquals(listOf("test.clock"), catalog.search("  השעה ").map { it.id })
        assertEquals(emptyList<String>(), catalog.search("מזג אוויר").map { it.id })
    }

    @Test
    fun `a tool past the sentences a skill shows still has its sentence for also-say`() {
        // Seven tools, each with words of its own: the skill shows six sentences, and the seventh is still found.
        val words = listOf("פרח אדום", "ספר כחול", "כוס ירוקה", "שולחן לבן", "חלון שחור", "דלת צהובה", "מנורה סגולה")
        val tools = words.mapIndexed { i, w ->
            """
              - id: test.many.t$i
                kind: query
                name: { he: "כלי $i" }
                run: { builtin: time.now }
                sentences:
                  he: ["$w"]
                examples: ["$w"]
            """.trimIndent().prependIndent("  ")
        }.joinToString("\n")
        val many = PackLoader.parsePack(
            "format: ozer-pack/1\nid: test.many\nversion: 1.0.0\nengine: \">=0.5.0\"\nname: { he: \"הרבה\" }\n" +
                "category: info\ntools:\n" + tools,
            "pack.yaml",
        ).pack!!
        val registry = SkillRegistry.build(
            packs = listOf(InstalledPack(many, PackSource.IMPORTED)),
            categories = categories,
            globalLexicon = lexicon,
            builtins = PureBuiltins.catalog,
            lexiconParser = LexiconYaml::parse,
        )
        val recognizer = RuleRecognizer(registry.intentSpecs(), registry.globalLexicon, NluConfig(), strict = false)
        val built =
            SkillsCatalog.build(
                registry.packs,
                registry.categories,
                PackTester(recognizer),
                PluralSentences(listOf(lexicon)),
            )

        assertEquals(SkillsCatalog.SENTENCES_PER_SKILL, built.skill("test.many")!!.sentences.size)
        assertEquals("מנורה סגולה", built.sentenceFor("test.many.t6")?.text)
    }
}

package io.github.efrul.ozersheli.ui.skills

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.PlainApp
import io.github.efrul.ozersheli.assist.EngineFactory
import io.github.efrul.ozersheli.assist.Thing
import io.github.efrul.ozersheli.assist.ThingsHere
import io.github.efrul.ozersheli.data.db.OzerDatabase
import io.github.efrul.ozersheli.data.model.Shul
import io.github.efrul.ozersheli.nlu.NluConfig
import io.github.efrul.ozersheli.nlu.RecognitionContext
import io.github.efrul.ozersheli.nlu.RuleRecognizer
import io.github.efrul.ozersheli.platform.ContactChoices
import io.github.efrul.ozersheli.platform.ContactPhone
import io.github.efrul.ozersheli.platform.ContactSource
import io.github.efrul.ozersheli.platform.ContactsDirectory
import io.github.efrul.ozersheli.skills.PackTester
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.Clock
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/** The skills screen's catalog, from the packs the APK carries (docs/design/screens.md §8). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = PlainApp::class)
class SkillsIndexTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val clock = Clock.fixed(Instant.parse("2026-12-16T06:00:00Z"), ZoneId.of("Asia/Jerusalem"))
    private val graph = AppGraph(app, clock, OzerDatabase::inMemory)

    @Test
    fun `every pack is a skill with its line, a topic and sentences`() = runTest {
        val catalog = graph.skills.catalog()
        val ids = catalog.skills.map { it.id }
        assertTrue(ids.toString(), "core.hebcal" in ids && "core.reminders" in ids && ids.size >= 20)
        for (skill in catalog.skills) {
            assertTrue("${skill.id} has no line", skill.summary.isNotBlank())
            assertTrue("${skill.id}: \"${skill.summary}\" is longer than a line", skill.summary.length <= 80)
            assertNotNull("${skill.id} has no topic", skill.topic)
        }
        // Most packs have a sentence for every tool that has sentences: their first examples pass.
        val withSentences = catalog.skills.count { it.sentences.isNotEmpty() }
        assertTrue("$withSentences of ${catalog.skills.size}", withSentences >= catalog.skills.size - 2)
        // Every skill is in its topic, and every topic is a top-level category.
        assertEquals(ids.toSet(), catalog.topics.flatMap { it.skills }.toSet())
        assertTrue(catalog.topics.none { '/' in it.id })
    }

    @Test
    fun `a sentence that only reads has its answer`() = runTest {
        val catalog = graph.skills.catalog()
        val hebcal = graph.skills.withAnswers(catalog.skill("core.hebcal")!!)
        val answered = hebcal.sentences.filter { it.answer != null }
        assertTrue(hebcal.sentences.toString(), answered.isNotEmpty())
        // What changes something has no answer: it is worked out only by running it.
        val reminders = graph.skills.withAnswers(catalog.skill("core.reminders")!!)
        val create = reminders.sentences.first { it.toolId == "reminders.create" }
        assertEquals(SentenceEffect.CHANGE, create.effect)
        assertEquals(null, create.answer)
    }

    /**
     * A phone takes most of a minute to test them all, so the sentences of the packs in the app are shown without that:
     * this is where they are tested. When one fails here, another example has to be the first of its tool.
     */
    @Test
    fun `the first example of every tool in the app passes, in the plural`() = runTest {
        val registry = EngineFactory(app.assets, graph.packStore, NluConfig()) { KnownInExamples.things() }
            .loadRegistry().registry
        val recognizer = RuleRecognizer(registry.intentSpecs(), registry.globalLexicon, NluConfig(), strict = false)
        val tester = PackTester(
            recognizer,
            toolLookup = { registry.tool(it)?.tool },
            apps = KnownInExamples.apps,
            known = KnownInExamples.known(),
        )
        val plural = PluralSentences(registry)
        val shown = graph.skills.outline()
        for (pack in registry.packs.map { it.pack }) {
            val sentences = shown.skill(pack.id)?.allSentences.orEmpty().associate { it.toolId to it.text }
            assertEquals(pack.id, SkillsCatalog.verified(pack, tester, plural), sentences)
        }
    }

    @Test
    fun `a synagogue, a note and an artist are offered by a name that is here`() = runTest {
        val tools = listOf("minyan.next", "minyan.remind", "notes.append")
        suspend fun shown() = graph.skills.here().toList().last().let { all ->
            tools.map { tool -> all.sentenceFor(tool)?.text }
        }
        val things = ThingsHere(graph)
        assertEquals("a new phone has none of them", listOf(null, null, null), shown())
        assertEquals(null, things.one(Thing.ARTIST))
        graph.minyanim.save(Shul(name = "בית הכנסת אהבת חסד", createdAt = 0, updatedAt = 0), emptyList())
        graph.notes.create(title = "מתכונים", body = "עוגה לפי רעיונות של סבתא")
        graph.musicNames.saw(listOf("כוורת"))
        assertEquals(
            listOf("מתי המניין הקרוב", "תזכירו לי לפני המניין הקרוב", "תוסיפו לפתק מתכונים טיול לכנרת"),
            shown(),
        )
        assertEquals("אהבת חסד", things.one(Thing.SHUL))
        assertTrue(things.has(Thing.SHUL, "אהבת חסד") && !things.has(Thing.SHUL, "אוהל משה"))
        assertEquals("כוורת", things.one(Thing.ARTIST))
        assertTrue(things.has(Thing.ARTIST, "כוורת") && !things.has(Thing.ARTIST, "שלמה ארצי"))
    }

    /** From the trial of 2026-12-25: with many contacts the screen took long, for each sentence read all of them. */
    @Test
    fun `the contacts are read once for all the sentences, and the last list is there at once`() = runTest {
        var reads = 0
        val source = object : ContactSource {
            override fun canRead() = true

            override fun phones(): List<ContactPhone> {
                reads++
                return listOf(ContactPhone(1, "רינה", "0521112222", primary = true))
            }

            override fun nicknames(): Map<Long, List<String>> = emptyMap()
        }
        val choices = object : ContactChoices {
            override fun picked(key: String): Long? = null

            override fun pick(key: String, contactId: Long) = Unit
        }
        val skills = SkillsIndex(graph, things = ThingsHere(graph, ContactsDirectory(source, choices)))
        val first = skills.here().toList().single()
        assertTrue(first.skills.isNotEmpty())
        assertEquals(1, reads)
        // Opened again: what it was, and then what it is now.
        val again = skills.here().toList()
        assertSame(first, again.first())
        assertEquals(first.skills.map { it.allSentences }, again.last().skills.map { it.allSentences })
        assertEquals(2, again.size)
        assertEquals(2, reads)
    }

    /** The rows of "מה אתם יודעים לעשות" are written in the pack, and every one of them has to be a request that runs. */
    @Test
    fun `the examples that help gives are understood`() = runTest {
        val registry = EngineFactory(app.assets, graph.packStore, NluConfig()) { KnownInExamples.things() }
            .loadRegistry().registry
        val recognizer = RuleRecognizer(registry.intentSpecs(), registry.globalLexicon, NluConfig(), strict = false)
        for (tool in listOf("assistant.help", "assistant.hello", "assistant.thanks")) {
            val examples = registry.tool(tool)?.tool?.run?.args?.get("examples")?.jsonArray.orEmpty()
            assertEquals(tool, 5, examples.size)
            for (example in examples) {
                val text = example.jsonObject.getValue("text").jsonPrimitive.content
                val best = recognizer.recognize(text, RecognitionContext(LocalDateTime.now(graph.clock))).first()
                assertTrue("$text: $best", best.score >= NluConfig().executeThreshold && best.missing.isEmpty())
            }
        }
    }

    /**
     * "אפשר גם לומר" in settings and on the skills screen: every tool named there has a sentence that passes. Whether it
     * can be asked on this phone is another matter (SentencesHereTest).
     */
    @Test
    fun `every screen's also-say tool has a sentence`() = runTest {
        for (tool in AlsoSayTools.SETTINGS.values + AlsoSayTools.SKILLS) {
            val sentence = graph.skills.catalog().sentenceFor(tool)
            assertNotNull("no sentence of $tool passes", sentence)
        }
    }
}

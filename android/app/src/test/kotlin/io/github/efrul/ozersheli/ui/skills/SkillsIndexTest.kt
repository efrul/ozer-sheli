package io.github.efrul.ozersheli.ui.skills

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.data.db.OzerDatabase
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.Clock
import java.time.Instant
import java.time.ZoneId

/** The skills screen's catalog, from the packs the APK carries (docs/design/screens.md §8). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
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
    fun `a sentence that only reads is offered to try, and has its answer`() = runTest {
        val catalog = graph.skills.catalog()
        val featured = catalog.featured
        assertTrue(featured.isNotEmpty())
        assertTrue(featured.all { it.sentence.effect == SentenceEffect.ANSWER })
        val hebcal = graph.skills.withAnswers(catalog.skill("core.hebcal")!!)
        val answered = hebcal.sentences.filter { it.answer != null }
        assertTrue(hebcal.sentences.toString(), answered.isNotEmpty())
        // What changes something has no answer: it is worked out only by running it.
        val reminders = graph.skills.withAnswers(catalog.skill("core.reminders")!!)
        val create = reminders.sentences.first { it.toolId == "reminders.create" }
        assertEquals(SentenceEffect.CHANGE, create.effect)
        assertEquals(null, create.answer)
    }

    @Test
    fun `a skill that history used is no longer untried`() = runTest {
        assertTrue(graph.skills.catalog().untried.any { it.id == "core.calc" })
        graph.history.record("כמה זה 2 ועוד 2", "typed", "done", toolId = "calc.evaluate")
        val catalog = graph.skills.catalog()
        assertTrue(catalog.skill("core.calc")!!.tried)
        assertFalse(catalog.untried.any { it.id == "core.calc" })
        // Those not tried come first among the sentences to try.
        assertTrue(catalog.featured.first().skill.id != "core.calc")
    }

    /** "אפשר גם לומר" in settings and on the skills screen: every tool named there has a sentence that passes. */
    @Test
    fun `every screen's also-say tool has a sentence`() = runTest {
        for (tool in AlsoSayTools.SETTINGS.values + AlsoSayTools.SKILLS) {
            val sentence = graph.skills.sentenceFor(tool)
            assertNotNull("no sentence of $tool passes", sentence)
        }
    }
}

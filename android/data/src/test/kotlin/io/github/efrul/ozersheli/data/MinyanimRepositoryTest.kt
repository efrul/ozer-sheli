package io.github.efrul.ozersheli.data

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.data.db.OzerDatabase
import io.github.efrul.ozersheli.data.model.Minyan
import io.github.efrul.ozersheli.data.model.Shul
import io.github.efrul.ozersheli.data.repo.MinyanimRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class MinyanimRepositoryTest {
    private val clock = Clock.fixed(Instant.parse("2026-12-16T10:00:00Z"), ZoneOffset.UTC)
    private lateinit var db: OzerDatabase
    private lateinit var repo: MinyanimRepository

    @Before
    fun setUp() {
        db = OzerDatabase.inMemory(ApplicationProvider.getApplicationContext())
        repo = MinyanimRepository(db.minyanim(), clock)
    }

    @After
    fun tearDown() = db.close()

    private fun shul(name: String) = Shul(name = name, createdAt = 0, updatedAt = 0)
    private fun mincha(minute: Int) = Minyan(shulId = 0, prayer = "mincha", minute = minute)

    @Test
    fun synagoguesKeepTheirOrderAndTheirPrayers() = runTest {
        val first = repo.save(shul("אוהל משה"), listOf(mincha(795)))
        repo.save(shul("היכל שלמה"), emptyList())
        assertEquals(listOf("אוהל משה", "היכל שלמה"), repo.shuls.first().map { it.shul.name })
        assertEquals(clock.millis(), first.shul.createdAt)

        val kept = first.minyanim.single()
        val changed = repo.save(
            first.shul.copy(name = "אוהל משה ואהרן"),
            listOf(kept.copy(remindBefore = 10), mincha(800)),
        )
        assertEquals("a prayer that was there keeps its id", kept.id, changed.minyanim.first { it.minute == 795 }.id)
        assertEquals(10, changed.minyanim.first { it.minute == 795 }.remindBefore)
        assertEquals(listOf("אוהל משה ואהרן", "היכל שלמה"), repo.all().map { it.shul.name })
    }

    @Test
    fun aSynagogueDeletedWhileItWasEditedIsSavedAgain() = runTest {
        val open = repo.save(shul("אוהל משה"), listOf(mincha(795)))
        repo.delete(open.shul.id)
        repo.save(open.shul.copy(area = "גבעת הזית"), open.minyanim)
        assertEquals("גבעת הזית", repo.all().single().shul.area)
        assertEquals(open.minyanim, repo.all().single().minyanim)
    }

    @Test
    fun aDeletedSynagogueComesBackAsItWas() = runTest {
        val saved = repo.save(shul("אוהל משה"), listOf(mincha(795).copy(days = "1,3")))
        val added = repo.add(saved.shul.id, Minyan(shulId = 0, prayer = "arvit", zman = "tzeit", offset = 5))
        val before = repo.get(saved.shul.id)!!
        assertEquals(setOf(1, 3), before.minyanim.first().weekdays)
        repo.delete(saved.shul.id)
        assertNull(repo.get(saved.shul.id))
        repo.restore(before)
        assertEquals(before, repo.get(saved.shul.id))
        repo.deleteMinyan(added)
        assertTrue(repo.get(saved.shul.id)!!.minyanim.none { it.prayer == "arvit" })
    }
}

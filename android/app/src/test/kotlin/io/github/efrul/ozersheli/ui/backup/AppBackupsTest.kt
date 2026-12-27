package io.github.efrul.ozersheli.ui.backup

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.automations.AutomationQueue
import io.github.efrul.ozersheli.data.backup.Backup
import io.github.efrul.ozersheli.data.db.OzerDatabase
import io.github.efrul.ozersheli.data.model.Minyan
import io.github.efrul.ozersheli.data.model.Shul
import io.github.efrul.ozersheli.data.prefs.ReminderRings
import io.github.efrul.ozersheli.data.prefs.reminderRingsDataStore
import io.github.efrul.ozersheli.screenshots.WidgetShots
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.Duration
import java.time.Instant

/** A restore in the app, and taking it back (docs/platform/backup.md). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class AppBackupsTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private var armed = 0
    private val graph = object : AppGraph(context, WidgetShots.clock, OzerDatabase::inMemory) {
        override val automationQueue = object : AutomationQueue {
            override suspend fun fire(id: String, armedAt: Instant?, event: Map<String, Any?>?) = Unit

            override suspend fun rearmAll() {
                armed++
            }

            override suspend fun runNow(id: String) = Unit
        }
    }

    @Before
    fun setUp() {
        assertFalse("nothing to take back yet", graph.backups.canUndo.value)
    }

    @After
    fun close() = graph.appScope.cancel()

    private suspend fun titles() = graph.notes.search("").map { it.title }

    @Test
    fun `what was here before a restore comes back, once`() = runBlocking {
        graph.notes.create("בגיבוי", "")
        val backup = (Backup.read(graph.backups.make().text()) as Backup.Read.Ok).backup
        graph.notes.delete(graph.notes.search("").single().id)
        graph.notes.create("אחרי הגיבוי", "")

        graph.backups.restore(backup)
        assertEquals(listOf("בגיבוי"), titles())
        assertEquals("the automations are armed anew", 1, armed)
        assertTrue(graph.backups.canUndo.value)

        graph.backups.undo()
        assertEquals(listOf("אחרי הגיבוי"), titles())
        assertFalse(graph.backups.canUndo.value)
    }

    @Test
    fun `the synagogues come back with their prayers`() = runBlocking {
        val minyan = Minyan(shulId = 0, prayer = "mincha", minute = 795)
        graph.minyanim.save(Shul(name = "אוהל משה", createdAt = 1, updatedAt = 1), listOf(minyan))
        val before = graph.minyanim.all()
        val backup = graph.backups.make()
        graph.minyanim.delete(before.single().shul.id)
        graph.backups.restore(backup)
        assertEquals(before, graph.minyanim.all())
    }

    @Test
    fun `reminders whose time passed do not all ring after a restore`() = runBlocking {
        val passed = graph.reminders.create("עבר", graph.clock.instant() - Duration.ofDays(2))
        val ahead = graph.reminders.create("עוד יבוא", graph.clock.instant() + Duration.ofDays(2))
        graph.backups.restore(graph.backups.make())
        val rings = ReminderRings(context.reminderRingsDataStore)
        assertTrue(rings.rang(passed))
        assertFalse(rings.rang(ahead))
        assertEquals("both are open still", 2, graph.reminders.pendingNow().size)
    }
}

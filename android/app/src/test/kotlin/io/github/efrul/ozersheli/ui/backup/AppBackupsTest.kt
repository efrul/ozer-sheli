package io.github.efrul.ozersheli.ui.backup

import android.Manifest
import android.app.AlarmManager
import android.app.Application
import android.app.NotificationManager
import android.content.Context
import androidx.core.content.edit
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.PlainApp
import io.github.efrul.ozersheli.alerts.Alerts
import io.github.efrul.ozersheli.automations.AutomationQueue
import io.github.efrul.ozersheli.data.backup.Backup
import io.github.efrul.ozersheli.data.db.OzerDatabase
import io.github.efrul.ozersheli.data.model.AlertStyle
import io.github.efrul.ozersheli.data.model.Minyan
import io.github.efrul.ozersheli.data.model.Shul
import io.github.efrul.ozersheli.data.prefs.ReminderRings
import io.github.efrul.ozersheli.data.prefs.reminderRingsDataStore
import io.github.efrul.ozersheli.events.PrefsEventAlertStore
import io.github.efrul.ozersheli.events.PutOff
import io.github.efrul.ozersheli.reminders.Notifications
import io.github.efrul.ozersheli.screenshots.WidgetShots
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlarmManager
import java.time.Duration
import java.time.Instant
import java.time.LocalDate

/** A restore in the app, and taking it back (docs/platform/backup.md). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = PlainApp::class)
class AppBackupsTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val notifications = context.getSystemService(NotificationManager::class.java)
    private val alarms = context.getSystemService(AlarmManager::class.java)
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

    /** Ids start from 1 on every phone: "בוצע" on an alert of before would be of another reminder. */
    @Test
    fun `the alerts and the alarms of what was here go with it`() = runBlocking {
        shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        Alerts.createChannels(context)
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        val empty = graph.backups.make()
        val rang = graph.reminders.create("לקנות חלב", graph.clock.instant())
        Notifications.showReminder(context, rang, AlertStyle.SOUND)
        val wake = graph.clock.instant() + Duration.ofDays(1)
        graph.reminderScheduler.schedule(graph.reminders.create("שעון מעורר", wake, alertStyle = AlertStyle.FULL))
        assertEquals(1, notifications.activeNotifications.size)
        assertEquals(wake.toEpochMilli(), alarms.nextAlarmClock.triggerTime)

        graph.backups.restore(empty)
        assertEquals(0, notifications.activeNotifications.size)
        assertNull(alarms.nextAlarmClock)
    }

    /** Which tag is which is known only from the tap that gave it a name: without it the next tap would guess. */
    @Test
    fun `the NFC tags come back with their automations, and with the undo`() = runBlocking {
        val kept = context.getSharedPreferences("nfc_tags", Context.MODE_PRIVATE)
        fun waitsFor(tag: String) = """{"ir":"ozer-plan/1","kind":"automation",""" +
            """"trigger":{"call":"trigger.nfc","args":{"tag":"$tag"}},"steps":[{"id":"s1","call":"torch.set"}]}"""
        val kitchen = graph.automations.add(waitsFor("המטבח"), "המטבח")
        kept.edit {
            putString("04010203", "המטבח")
            putString("04050607", "אוטו")
        }
        val text = graph.backups.make().text()
        assertTrue("a name that no automation calls any more is not in the file", "אוטו" !in text)
        val backup = (Backup.read(text) as Backup.Read.Ok).backup

        graph.automations.delete(kitchen.id)
        graph.automations.add(waitsFor("מיטה"), "מיטה")
        kept.edit {
            clear()
            putString("04010203", "מיטה")
        }
        graph.backups.restore(backup)
        assertEquals(mapOf("04010203" to "המטבח"), kept.all)
        graph.backups.undo()
        assertEquals(mapOf("04010203" to "מיטה"), kept.all)
    }

    @Test
    fun `an event's alert that was put off does not come for another event`() = runBlocking {
        val store = PrefsEventAlertStore(context)
        store.putOff = listOf(PutOff(1, LocalDate.of(2026, 12, 20), graph.clock.instant() + Duration.ofMinutes(10)))
        graph.backups.restore(graph.backups.make())
        assertEquals(emptyList<PutOff>(), store.putOff)
    }
}

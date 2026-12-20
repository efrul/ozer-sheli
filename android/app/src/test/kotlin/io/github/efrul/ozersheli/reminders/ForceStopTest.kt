package io.github.efrul.ozersheli.reminders

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.OzerApp
import io.github.efrul.ozersheli.automations.AutomationReceiver
import io.github.efrul.ozersheli.data.model.Arming
import io.github.efrul.ozersheli.data.model.Reminder
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Instant

/**
 * Some phones force-stop an app when its window closes: its alarms and notifications are gone, and the process that
 * comes back has to set them again (docs/design/review-2026-12-use.md, U1). With the real application, on the real
 * clock: [forceStop] clears what Android clears and ends the process's work, and `onCreate` is the next process.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = OzerApp::class)
class ForceStopTest {
    private val app = ApplicationProvider.getApplicationContext<OzerApp>()
    private val alarmManager = app.getSystemService(AlarmManager::class.java)
    private val notifications = app.getSystemService(NotificationManager::class.java)

    @Before
    fun setUp() = shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)

    @After
    fun tearDown() = endProcess()

    @Test
    fun `a new process sets every reminder again, once, and does not ring one that already rang`() {
        val now = System.currentTimeMillis()
        val rang = reminder("צלצלה", now - 10 * MINUTE)
        ring(rang)
        val missed = reminder("לא צלצלה", now - 5 * MINUTE)
        val tomorrow = reminder("מחר", now + 24 * 60 * MINUTE)

        forceStop()
        app.onCreate()

        // The last one to be set is the latest: the ones before it are settled by then.
        await("the reminder of tomorrow is set again") { tomorrow.id in armed().map { it.first } }
        assertEquals(listOf(missed.id, tomorrow.id), armed().map { it.first })
        assertEquals(tomorrow.triggerAt, armed().last().second)
        assertTrue("the one that never rang rings now", armed().first().second < now + MINUTE)
        ring(missed)

        // And again: now both rang.
        forceStop()
        app.onCreate()
        await("the reminder of tomorrow is set again") { tomorrow.id in armed().map { it.first } }
        assertEquals(listOf(tomorrow.id), armed().map { it.first })
    }

    @Test
    fun `a new process sets the automations' alarms again and shows a running stopwatch`() {
        val at = Instant.ofEpochMilli(System.currentTimeMillis() + 60 * MINUTE)
        runBlocking {
            app.graph.automations.add(plan = "{}", title = "כל יום ב-07:00: פנס: תדליק", id = "torch")
            app.graph.automations.armed("torch", Arming(at.toEpochMilli(), "כל יום ב-07:00", "{}"))
        }
        app.graph.stopwatch.start()
        val startedAt = app.graph.stopwatch.startedAt
        assertEquals(listOf("סטופר"), shown().map { it.title })

        forceStop()
        app.onCreate()

        await("the automation's alarm is set again") { automationAlarms() == listOf(at.toEpochMilli()) }
        await("the stopwatch is shown again") { shown().map { it.title } == listOf("סטופר") }
        assertEquals("and it runs from its first start", startedAt, shown().single().`when`)
    }

    private fun reminder(text: String, at: Long): Reminder =
        runBlocking { app.graph.reminders.create(text, Instant.ofEpochMilli(at)) }

    /** The alarm of [reminder] goes off, and its notification is shown. */
    private fun ring(reminder: Reminder) {
        app.graph.reminderScheduler.schedule(reminder)
        val alarm = reminderAlarms().single { it.first == reminder.id }.second
        shadowOf(alarmManager).fireAlarm(alarm)
        await("„${reminder.text}” is shown") { reminder.text in shown().map { it.title } }
    }

    /** What a force stop does: no alarms, no notifications, and no process. */
    private fun forceStop() {
        shadowOf(alarmManager).scheduledAlarms.toList().mapNotNull { it.operation }.forEach(alarmManager::cancel)
        notifications.cancelAll()
        endProcess()
        assertTrue(armed().isEmpty() && automationAlarms().isEmpty() && shown().isEmpty())
    }

    private fun endProcess() {
        app.graph.appScope.cancel()
        app.graph.database.close()
    }

    /** Every alarm set for a reminder: its id and when it rings, the soonest first. */
    private fun armed(): List<Pair<Long, Long>> =
        reminderAlarms().map { (id, alarm) -> id to alarm.triggerAtMs }.sortedBy { it.second }

    private fun reminderAlarms() = shadowOf(alarmManager).scheduledAlarms.toList().mapNotNull { alarm ->
        val intent = alarm.operation?.let { shadowOf(it).savedIntent } ?: return@mapNotNull null
        if (intent.action != ReminderReceiver.ACTION_FIRE) return@mapNotNull null
        intent.getLongExtra(ReminderReceiver.EXTRA_ID, -1) to alarm
    }

    private fun automationAlarms(): List<Long> = shadowOf(alarmManager).scheduledAlarms.toList()
        .filter { alarm -> alarm.operation?.let { shadowOf(it).savedIntent.action } == AutomationReceiver.ACTION_FIRE }
        .map { it.triggerAtMs }

    private fun shown(): List<Notification> = shadowOf(notifications).allNotifications

    private val Notification.title: String? get() = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()

    /** Waits for the work the application does in the background. */
    private fun await(what: String, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 20_000
        while (!condition()) {
            assertTrue("waited in vain: $what", System.currentTimeMillis() < deadline)
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(20)
        }
    }

    private companion object {
        const val MINUTE = 60_000L
    }
}

package io.github.efrul.ozersheli.reminders

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.os.Looper
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.OzerApp
import io.github.efrul.ozersheli.automations.AutomationReceiver
import io.github.efrul.ozersheli.data.model.Arming
import io.github.efrul.ozersheli.data.model.Reminder
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlarmManager.ScheduledAlarm
import java.time.Instant

/**
 * Some phones force-stop an app when its window closes: its alarms and notifications are gone, and the process that
 * comes back has to set them again (docs/design/review-2026-12-use.md, U1). With the real application on the real
 * clock: [forceStop] ends the work of one process and clears what Android clears, and `onCreate` is the next process.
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
        // The latest one is set last: once it is set, all of them are.
        val tomorrow = reminder("מחר", now + 24 * 60 * MINUTE)
        forceStop()
        startProcess(last = tomorrow)
        val rang = reminder("צלצלה", now - 10 * MINUTE)
        ring(rang)
        val missed = reminder("לא צלצלה", now - 5 * MINUTE)

        forceStop()
        startProcess(last = tomorrow)
        assertEquals(listOf(missed.id, tomorrow.id), armed().map { it.first })
        assertEquals(tomorrow.triggerAt, armed().last().second)
        assertTrue("the one that never rang rings now", armed().first().second < System.currentTimeMillis() + MINUTE)
        ring(missed)

        // Now both rang.
        forceStop()
        startProcess(last = tomorrow)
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
        val startedAt = app.graph.stopwatch.state.value.runningSince
        assertEquals(listOf("הסטופר פועל"), shown().map { it.title })

        forceStop()
        app.onCreate()
        await("the automation's alarm") { automationAlarms() == listOf(at.toEpochMilli()) }
        await("the stopwatch's notification") { shown().map { it.title } == listOf("הסטופר פועל") }
        assertEquals("it runs from its first start", startedAt, shown().single().`when`)
    }

    @Test
    fun `from Android 15 a force stop also ends with a boot broadcast, which is no start of the phone`() {
        fun boots(count: Int) = Settings.Global.putInt(app.contentResolver, Settings.Global.BOOT_COUNT, count)
        boots(5)
        assertTrue(SystemEventReceiver.isNewBoot(app))
        assertFalse(SystemEventReceiver.isNewBoot(app))
        boots(6)
        assertTrue(SystemEventReceiver.isNewBoot(app))
    }

    @Test
    fun `the first force stop after an update is no start of the phone either`() {
        fun boots(count: Int) = Settings.Global.putInt(app.contentResolver, Settings.Global.BOOT_COUNT, count)
        boots(5)
        app.getSharedPreferences("boot", Context.MODE_PRIVATE).edit().clear().commit()
        SystemEventReceiver.rememberBoot(app)
        assertFalse(SystemEventReceiver.isNewBoot(app))
        boots(6)
        SystemEventReceiver.rememberBoot(app)
        assertTrue("another process does not hide a start", SystemEventReceiver.isNewBoot(app))
    }

    private fun reminder(text: String, at: Long): Reminder =
        runBlocking { app.graph.reminders.create(text, Instant.ofEpochMilli(at)) }

    /** The alarm of [reminder] goes off, and its notification is shown. */
    private fun ring(reminder: Reminder) {
        app.graph.reminderScheduler.schedule(reminder)
        shadowOf(alarmManager).fireAlarm(reminderAlarms().single { it.first == reminder.id }.second)
        await("the notification of ${reminder.id}") { reminder.text in shown().map { it.title } }
    }

    private fun startProcess(last: Reminder) {
        app.onCreate()
        await("the alarm of ${last.id}") { last.id in armed().map { it.first } }
    }

    /** What a force stop does: no process, no alarms and no notifications. */
    private fun forceStop() {
        endProcess()
        shadowOf(alarmManager).scheduledAlarms.toList().mapNotNull { it.operation }.forEach(alarmManager::cancel)
        notifications.cancelAll()
        assertTrue(armed().isEmpty() && automationAlarms().isEmpty() && shown().isEmpty())
    }

    private fun endProcess() {
        val work = app.graph.appScope.coroutineContext.job
        work.cancel()
        await("the end of the process's work") { work.isCompleted }
        app.graph.database.close()
    }

    /** Every alarm set for a reminder: its id and when it rings, the soonest first. */
    private fun armed(): List<Pair<Long, Long>> =
        reminderAlarms().map { (id, alarm) -> id to alarm.triggerAtMs }.sortedBy { it.second }

    private fun reminderAlarms(): List<Pair<Long, ScheduledAlarm>> = alarms(ReminderReceiver.ACTION_FIRE)
        .map { shadowOf(it.operation).savedIntent.getLongExtra(ReminderReceiver.EXTRA_ID, -1) to it }

    private fun automationAlarms(): List<Long> = alarms(AutomationReceiver.ACTION_FIRE).map { it.triggerAtMs }

    private fun alarms(action: String): List<ScheduledAlarm> = shadowOf(alarmManager).scheduledAlarms.toList()
        .filter { alarm -> alarm.operation?.let { shadowOf(it).savedIntent.action } == action }

    private fun shown(): List<Notification> = shadowOf(notifications).allNotifications

    private val Notification.title: String? get() = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()

    /** Waits for [what] the application does in the background. */
    private fun await(what: String, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 20_000
        while (!condition()) {
            assertTrue("waited in vain for $what", System.currentTimeMillis() < deadline)
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(20)
        }
    }

    private companion object {
        const val MINUTE = 60_000L
    }
}

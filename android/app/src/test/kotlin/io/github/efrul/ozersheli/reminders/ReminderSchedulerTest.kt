package io.github.efrul.ozersheli.reminders

import android.Manifest
import android.app.AlarmManager
import android.app.Application
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.alerts.Alerts
import io.github.efrul.ozersheli.data.db.OzerDatabase
import io.github.efrul.ozersheli.data.model.AlertStyle
import io.github.efrul.ozersheli.data.model.Reminder
import io.github.efrul.ozersheli.data.model.ReminderRepeat
import io.github.efrul.ozersheli.data.prefs.ReminderRings
import io.github.efrul.ozersheli.data.repo.RemindersRepository
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlarmManager
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

/** Arming reminders again, as each start of the process does, and what rings: each one once for each of its times. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class ReminderSchedulerTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val alarmManager = context.getSystemService(AlarmManager::class.java)

    // Sunday 2026-12-20 10:00 in Israel.
    private val ten = Instant.parse("2026-12-20T08:00:00Z")
    private val clock = TestClock(ten)

    private lateinit var db: OzerDatabase
    private lateinit var reminders: RemindersRepository
    private val rung = mutableListOf<String>()
    private var canShow = true

    @Before
    fun setUp() {
        db = OzerDatabase.inMemory(context)
        reminders = RemindersRepository(db.reminders(), clock)
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun `one that comes over the whole screen is an alarm clock to Android too`() = runTest {
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        val scheduler = scheduler()
        scheduler.schedule(reminders.create("כביסה", ten + Duration.ofHours(1)))
        assertNull(alarmManager.nextAlarmClock)

        val wake = reminders.create("שעון מעורר", ten + Duration.ofHours(2), alertStyle = AlertStyle.FULL)
        scheduler.schedule(wake)
        assertEquals(wake.triggerAt, alarmManager.nextAlarmClock.triggerTime)
        assertEquals(context.packageName, alarmManager.nextAlarmClock.showIntent.creatorPackage)
        scheduler.cancel(wake.id)
        assertNull(alarmManager.nextAlarmClock)
    }

    @Test
    fun `the reminder whose alert is on the phone is known until it closes`() = runTest {
        shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        Alerts.createChannels(context)
        val scheduler = scheduler()
        assertNull(scheduler.shown())
        val pill = reminders.create("לקחת כדור", ten, ReminderRepeat.DAILY)
        Notifications.showReminder(context, pill, AlertStyle.SOUND)
        assertEquals(pill.id, scheduler.shown()?.first)
        scheduler.close(pill.id)
        assertNull(scheduler.shown())
    }

    @Test
    fun `what was missed rings once, late, and what already rang is left alone`() = runTest {
        val scheduler = scheduler()
        val missed = reminders.create("תרופה", ten - Duration.ofHours(1))
        val later = reminders.create("כביסה", ten + Duration.ofHours(1))
        scheduler.rescheduleAll(reminders)
        assertEquals(mapOf(missed.id to ten.plusSeconds(1), later.id to ten + Duration.ofHours(1)), armed())

        clearAlarms()
        scheduler.alarm(missed)
        assertEquals(listOf("תרופה"), rung)

        // It is still open, at any later start of the process.
        clock.now = ten + Duration.ofMinutes(30)
        scheduler.rescheduleAll(reminders)
        assertEquals(setOf(later.id), armed().keys)
    }

    /** The usual way a reminder rings: its alarm starts the process, and the process arms every reminder. */
    @Test
    fun `an alarm that starts the process rings once, whichever of the two comes first`() = runTest {
        val scheduler = scheduler()
        val first = reminders.create("ראשונה", ten)
        scheduler.rescheduleAll(reminders)
        scheduler.alarm(first)
        assertTrue("no second alarm is left", armed().isEmpty())

        val second = reminders.create("שנייה", ten)
        scheduler.alarm(second)
        scheduler.rescheduleAll(reminders)
        assertTrue(armed().isEmpty())

        // And if an alarm of one that rang comes all the same, it does not ring.
        scheduler.alarm(first)
        scheduler.alarm(second)
        assertEquals(listOf("ראשונה", "שנייה"), rung)
    }

    @Test
    fun `a repeating reminder goes on to its next time, and is not rung early for it`() = runTest {
        val scheduler = scheduler()
        val daily = reminders.create("ויטמין", ten, ReminderRepeat.DAILY)
        scheduler.alarm(daily)
        val tomorrow = ten + Duration.ofDays(1)
        assertEquals(mapOf(daily.id to tomorrow), armed())

        // The process that the alarm started read the reminder before it moved on, and armed its old time.
        scheduler.schedule(daily)
        scheduler.alarm(daily)
        assertEquals(listOf("ויטמין"), rung)
        assertEquals(mapOf(daily.id to tomorrow), armed())
        assertEquals(tomorrow.toEpochMilli(), reminders.get(daily.id)?.triggerAt)
    }

    @Test
    fun `a repeating reminder that rang just before the process ended moves on without ringing again`() = runTest {
        val rings = rings()
        val daily = reminders.create("ויטמין", ten, ReminderRepeat.DAILY)
        rings.record(daily)

        clock.now = ten.plusSeconds(20)
        scheduler(rings).rescheduleAll(reminders)
        assertEquals(mapOf(daily.id to ten + Duration.ofDays(1)), armed())
    }

    @Test
    fun `what came due after the backup was made did not ring elsewhere`() = runTest {
        val scheduler = scheduler()
        val old = reminders.create("ישנה", ten - Duration.ofHours(3))
        val missed = reminders.create("תרופה", ten - Duration.ofMinutes(5))
        scheduler.passedElsewhere(reminders, until = ten - Duration.ofHours(1))
        scheduler.rescheduleAll(reminders)
        assertEquals("only the old one rang", setOf(missed.id), armed().keys)
        assertTrue(old.id !in armed())
    }

    @Test
    fun `a snoozed reminder rings again at its new time`() = runTest {
        val scheduler = scheduler()
        val reminder = reminders.create("תנור", ten)
        scheduler.alarm(reminder)
        val snoozed = reminders.snooze(reminder.id, minutes = 10).single()
        scheduler.schedule(snoozed)

        clock.now = ten + Duration.ofMinutes(10)
        scheduler.alarm(snoozed)
        assertEquals(listOf("תנור", "תנור"), rung)
    }

    @Test
    fun `what rang while the clock was ahead rings again when its time comes`() = runTest {
        val scheduler = scheduler()
        val evening = ten + Duration.ofHours(8)
        val reminder = reminders.create("להוציא כביסה", evening)
        clock.now = ten + Duration.ofDays(30)
        scheduler.alarm(reminder)

        clock.now = ten
        scheduler.rescheduleAll(reminders)
        assertEquals(mapOf(reminder.id to evening), armed())
        clock.now = evening
        scheduler.alarm(reminder)
        assertEquals(2, rung.size)

        // A correction of a few seconds is the same time.
        clock.now = evening.minusSeconds(3)
        scheduler.rescheduleAll(reminders)
        assertTrue(armed().isEmpty())
    }

    @Test
    fun `a reminder that could not be shown did not ring, and is tried at the next start`() = runTest {
        val scheduler = scheduler()
        val reminder = reminders.create("תרופה", ten)
        canShow = false
        scheduler.alarm(reminder)
        assertTrue(armed().isEmpty())

        canShow = true
        clock.now = ten + Duration.ofHours(2)
        scheduler.rescheduleAll(reminders)
        assertEquals(setOf(reminder.id), armed().keys)
        scheduler.alarm(reminder)
        assertEquals(listOf("תרופה"), rung)
    }

    private fun TestScope.rings() = ReminderRings(
        PreferenceDataStoreFactory.create(scope = backgroundScope) { folder.newFile("rings.preferences_pb") },
    )

    private fun TestScope.scheduler(rings: ReminderRings = rings()) = ReminderScheduler(context, clock, rings)

    /** The alarm of [reminder] goes off. */
    private suspend fun ReminderScheduler.alarm(reminder: Reminder) = ring(reminder.id, reminders) {
        if (canShow) rung += it.text
        canShow
    }

    /** When each reminder is armed for. A reminder armed twice fails here. */
    private fun armed(): Map<Long, Instant> {
        val alarms = shadowOf(alarmManager).scheduledAlarms.map { alarm ->
            val intent = shadowOf(alarm.operation).savedIntent
            intent.getLongExtra(ReminderReceiver.EXTRA_ID, -1) to Instant.ofEpochMilli(alarm.triggerAtMs)
        }
        assertEquals("one alarm for each reminder", alarms.size, alarms.toMap().size)
        return alarms.toMap()
    }

    private fun clearAlarms() =
        shadowOf(alarmManager).scheduledAlarms.toList().mapNotNull { it.operation }.forEach(alarmManager::cancel)

    private class TestClock(var now: Instant) : Clock() {
        override fun getZone(): ZoneId = ZoneId.of("Asia/Jerusalem")

        override fun withZone(zone: ZoneId): Clock = this

        override fun instant(): Instant = now
    }
}

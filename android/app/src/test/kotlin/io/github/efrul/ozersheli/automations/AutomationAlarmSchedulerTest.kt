package io.github.efrul.ozersheli.automations

import android.app.AlarmManager
import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Instant

/** One exact alarm per automation, for its receiver, and cancelling it by the automation's id alone. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class AutomationAlarmSchedulerTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val alarms = shadowOf(context.getSystemService(AlarmManager::class.java))
    private val scheduler = AutomationAlarmScheduler(context)

    @Test
    fun `arms an exact alarm for each automation and cancels it by id`() {
        val at = Instant.parse("2026-12-17T05:00:00Z")
        scheduler.set("a", at)
        scheduler.set("b", at.plusSeconds(60))
        scheduler.set("a", at.plusSeconds(120))
        assertEquals(2, alarms.scheduledAlarms.size)

        val alarm = alarms.scheduledAlarms.single { shadowOf(it.operation).savedIntent.data?.lastPathSegment == "a" }
        assertEquals(at.plusSeconds(120).toEpochMilli(), alarm.triggerAtMs)
        assertEquals(AlarmManager.RTC_WAKEUP, alarm.type)
        val intent = shadowOf(alarm.operation).savedIntent
        assertEquals(AutomationReceiver.ACTION_FIRE, intent.action)
        assertEquals(at.plusSeconds(120).toEpochMilli(), intent.getLongExtra(AutomationReceiver.EXTRA_AT, -1))
        assertEquals(AutomationReceiver::class.java.name, intent.component?.className)

        scheduler.cancel("a")
        val left = alarms.scheduledAlarms.map { shadowOf(it.operation).savedIntent.data?.lastPathSegment }
        assertEquals(listOf("b"), left)
        scheduler.cancel("b")
        assertTrue(alarms.scheduledAlarms.isEmpty())
    }
}

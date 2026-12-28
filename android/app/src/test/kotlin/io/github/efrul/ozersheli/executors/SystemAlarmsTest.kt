package io.github.efrul.ozersheli.executors

import android.app.AlarmManager
import android.app.Application
import android.app.PendingIntent
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/** The next alarm clock that Android tells of. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class SystemAlarmsTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val alarms = app.getSystemService(AlarmManager::class.java)
    private val at = Instant.parse("2027-01-05T06:30:00Z").toEpochMilli()

    private fun set(packageName: String) {
        shadowOf(app).grantPermissions(android.Manifest.permission.SCHEDULE_EXACT_ALARM)
        val shown = PendingIntent.getActivity(app, 1, Intent("open"), PendingIntent.FLAG_IMMUTABLE)
        shadowOf(shown).setCreatorPackage(packageName)
        val rings = PendingIntent.getBroadcast(app, 1, Intent("ring"), PendingIntent.FLAG_IMMUTABLE)
        alarms.setAlarmClock(AlarmManager.AlarmClockInfo(at, shown), rings)
    }

    @Test
    fun `the alarm of a clock app is one, and a reminder over the whole screen is not`() {
        set("com.google.android.deskclock")
        val next = SystemAlarms(app).next()
        assertEquals(LocalDateTime.ofInstant(Instant.ofEpochMilli(at), ZoneId.systemDefault()), next?.at)
        assertEquals("com.google.android.deskclock", next?.packageName)

        set(app.packageName)
        assertNull(SystemAlarms(app).next())
    }
}

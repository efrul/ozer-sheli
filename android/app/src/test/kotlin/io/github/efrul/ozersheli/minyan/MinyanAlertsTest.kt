package io.github.efrul.ozersheli.minyan

import android.Manifest
import android.app.AlarmManager
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.alerts.Alerts
import io.github.efrul.ozersheli.builtins.ZmanimPlaces
import io.github.efrul.ozersheli.data.db.OzerDatabase
import io.github.efrul.ozersheli.data.model.AlertStyle
import io.github.efrul.ozersheli.data.model.Minyan
import io.github.efrul.ozersheli.data.model.Shul
import io.github.efrul.ozersheli.data.repo.MinyanimRepository
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Clock
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/** The reminders before the prayers: one alarm for the next of all, and none on Shabbat (ADR-0024). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class MinyanAlertsTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val zone = ZoneId.of("Asia/Jerusalem")
    private val manager = context.getSystemService(NotificationManager::class.java)

    private class MovingClock(var now: Instant, private val zone: ZoneId) : Clock() {
        override fun getZone() = zone

        override fun withZone(zone: ZoneId) = MovingClock(now, zone)

        override fun instant() = now
    }

    // A Thursday.
    private val clock = MovingClock(at("2026-12-24T12:00"), zone)
    private lateinit var db: OzerDatabase
    private lateinit var minyanim: MinyanimRepository
    private lateinit var alerts: MinyanAlerts

    @Before
    fun setUp() {
        shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        Alerts.createChannels(context)
        db = Room.inMemoryDatabaseBuilder(context, OzerDatabase::class.java).allowMainThreadQueries().build()
        minyanim = MinyanimRepository(db.minyanim(), clock)
        alerts = MinyanAlerts(context, clock, minyanim, { ZmanimPlaces.JERUSALEM }, { AlertStyle.SOUND })
    }

    @After
    fun tearDown() = db.close()

    private fun at(text: String): Instant = LocalDateTime.parse(text).atZone(zone).toInstant()

    private suspend fun save(address: String? = null, vararg prayers: Minyan) = minyanim.save(
        Shul(name = "אוהל משה", address = address, createdAt = 0, updatedAt = 0),
        prayers.toList(),
    )

    private fun alarms() = shadowOf(context.getSystemService(AlarmManager::class.java)).scheduledAlarms
        .map { Instant.ofEpochMilli(it.triggerAtMs).atZone(zone).toLocalDateTime().toString() }

    private fun shown() = manager.activeNotifications.map { it.notification }

    private suspend fun goTo(time: String) {
        clock.now = at(time)
        alerts.reschedule()
    }

    @Test
    fun `the reminder comes before the prayer, with the way there, and the next one waits`() = runTest {
        save(
            "רחוב הדוגמה 5",
            Minyan(shulId = 0, prayer = "mincha", days = "1,2,3,4,5", minute = 13 * 60 + 15, remindBefore = 15),
            Minyan(shulId = 0, prayer = "arvit", days = "1,2,3,4,5", minute = 20 * 60),
        )
        alerts.reschedule()
        assertEquals(listOf("2026-12-24T13:00"), alarms())
        goTo("2026-12-24T13:00")
        val alert = shown().single()
        assertEquals("מנחה ב-13:15", alert.extras.getString(Notification.EXTRA_TITLE))
        assertEquals("אוהל משה", alert.extras.getString(Notification.EXTRA_TEXT))
        assertTrue(alert.actions.map { it.title.toString() }.contains("ניווט"))
        // After Friday and Shabbat, which it is not on.
        assertEquals(listOf("2026-12-27T13:00"), alarms())
    }

    @Test
    fun `on Shabbat nothing rings, and a phone that was off does not remind of a prayer that is over`() = runTest {
        save(null, Minyan(shulId = 0, prayer = "mincha", minute = 13 * 60 + 15, remindBefore = 15))
        goTo("2026-12-25T13:00")
        assertEquals(listOf("2026-12-27T13:00"), alarms())
        manager.cancelAll()
        goTo("2026-12-27T14:00")
        assertTrue(shown().isEmpty())
        assertEquals(listOf("2026-12-28T13:00"), alarms())
    }

    @Test
    fun `without reminders there is no alarm`() = runTest {
        save(null, Minyan(shulId = 0, prayer = "mincha", minute = 13 * 60 + 15, remindBefore = 15))
        alerts.reschedule()
        assertEquals(1, alarms().size)
        minyanim.remind(minyanim.all().single().minyanim.associate { it.id to null })
        alerts.reschedule()
        assertTrue(alarms().isEmpty())
    }
}

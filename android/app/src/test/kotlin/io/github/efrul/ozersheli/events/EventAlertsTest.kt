package io.github.efrul.ozersheli.events

import android.Manifest
import android.app.AlarmManager
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.alerts.Alerts
import io.github.efrul.ozersheli.data.db.OzerDatabase
import io.github.efrul.ozersheli.data.model.AlertStyle
import io.github.efrul.ozersheli.data.model.CalendarEvent
import io.github.efrul.ozersheli.data.repo.EventsRepository
import io.github.efrul.ozersheli.ui.calendar.EventDraft
import io.github.efrul.ozersheli.ui.calendar.eventOf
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
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/** The alerts of the assistant's own events: one alarm for the next of all, and a notification for what came due. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class EventAlertsTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val zone = ZoneId.of("Asia/Jerusalem")
    private val today = LocalDate.of(2026, 12, 22)
    private val manager = context.getSystemService(NotificationManager::class.java)

    private class MovingClock(var now: Instant, private val zone: ZoneId) : Clock() {
        override fun getZone() = zone

        override fun withZone(zone: ZoneId) = MovingClock(now, zone)

        override fun instant() = now
    }

    private val clock = MovingClock(at("2026-12-22T08:00"), zone)
    private var style = AlertStyle.SOUND
    private lateinit var db: OzerDatabase
    private lateinit var events: EventsRepository
    private lateinit var alerts: EventAlerts

    @Before
    fun setUp() {
        shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        Alerts.createChannels(context)
        db = Room.inMemoryDatabaseBuilder(context, OzerDatabase::class.java).allowMainThreadQueries().build()
        events = EventsRepository(db.events(), clock)
        alerts = EventAlerts(context, clock, events, { style })
    }

    @After
    fun tearDown() = db.close()

    private fun at(text: String): Instant = LocalDateTime.parse(text).atZone(zone).toInstant()

    private suspend fun event(
        title: String,
        date: LocalDate = today,
        time: LocalTime? = LocalTime.of(10, 0),
        alerts: List<Int> = listOf(30),
        change: (EventDraft) -> EventDraft = { it },
    ): CalendarEvent {
        val draft = EventDraft(
            title = title,
            hebrew = false,
            date = date,
            allDay = time == null,
            start = time ?: LocalTime.of(19, 0),
            alerts = alerts,
        )
        return events.save(eventOf(change(draft), stored = null, zone = zone))
    }

    private fun alarms() = shadowOf(context.getSystemService(AlarmManager::class.java)).scheduledAlarms
        .map { Instant.ofEpochMilli(it.triggerAtMs).atZone(zone).toLocalDateTime().toString() }

    private fun shown() = manager.activeNotifications.map { it.notification }
        .map { "${it.extras.getString(Notification.EXTRA_TITLE)}: ${it.extras.getString(Notification.EXTRA_TEXT)}" }

    private suspend fun goTo(time: String) {
        clock.now = at(time)
        alerts.reschedule()
    }

    @Test
    fun `one alarm waits for the next alert of all, and moves when it came`() = runTest {
        event("פגישה עם רונית", alerts = listOf(30)) { it.copy(place = "קפה ג'ו") }
        event("רופא שיניים", date = today.plusDays(1), alerts = listOf(1440))
        alerts.reschedule()
        assertEquals(listOf("2026-12-22T09:30"), alarms())
        assertTrue(shown().isEmpty())

        goTo("2026-12-22T09:30")
        assertEquals(listOf("פגישה עם רונית: היום ב-10:00 · קפה ג'ו"), shown())
        assertEquals(listOf("2026-12-22T10:00"), alarms())

        goTo("2026-12-22T10:00")
        assertEquals("the first is not shown again", 2, shown().size)
        assertTrue("רופא שיניים: מחר ב-10:00" in shown())
        assertTrue("nothing left to wait for", alarms().isEmpty())
    }

    @Test
    fun `an event that was deleted or lost its alert does not alert`() = runTest {
        val deleted = event("בוטל")
        val silent = event("שקט")
        alerts.reschedule()
        events.delete(deleted.id)
        events.save(silent.copy(reminders = null))
        alerts.reschedule()
        assertTrue(alarms().isEmpty())
        goTo("2026-12-22T09:45")
        assertTrue(shown().isEmpty())
    }

    @Test
    fun `what came due while the phone was off is shown when it starts, unless it is over`() = runTest {
        event("נגמר", time = LocalTime.of(9, 0)) { it.copy(end = LocalTime.of(9, 30)) }
        event("עוד לא נגמר", time = LocalTime.of(9, 30)) { it.copy(end = LocalTime.of(12, 0)) }
        alerts.reschedule()
        goTo("2026-12-22T11:00")
        assertEquals(listOf("עוד לא נגמר: היום ב-09:30"), shown())
    }

    @Test
    fun `what came due while the events were put aside by a restore is shown when they are back`() = runTest {
        // The process started again in the meantime, without them.
        goTo("2026-12-22T09:45")
        event("פגישה")
        alerts.forgetPutOff()
        alerts.reschedule()
        assertTrue("a restore is of events that alerted already", shown().isEmpty())

        alerts.forgetPutOff(until = at("2026-12-22T08:00"))
        alerts.reschedule()
        assertEquals(listOf("פגישה: היום ב-10:00"), shown())
    }

    @Test
    fun `an alert that was put off comes again`() = runTest {
        val event = event("פגישה")
        alerts.reschedule()
        goTo("2026-12-22T09:30")
        manager.cancelAll()

        alerts.putOff(event.id, today)
        assertEquals(listOf("2026-12-22T09:40"), alarms())
        assertTrue(shown().isEmpty())
        // The next process knows of it too.
        alerts = EventAlerts(context, clock, events, { style })
        goTo("2026-12-22T09:40")
        assertEquals(listOf("פגישה: היום ב-10:00"), shown())
        assertTrue(alarms().isEmpty())
    }

    @Test
    fun `the whole day, a Hebrew date, and the way it was chosen to alert`() = runTest {
        val summer = LocalDate.of(2027, 7, 22)
        clock.now = at("2027-07-21T12:00")
        event("יום הולדת לאמא", date = summer, time = null, alerts = listOf(240)) { it.copy(hebrew = true) }
        event("אזעקה", date = summer, time = LocalTime.MIDNIGHT, alerts = listOf(240)) {
            it.copy(alertStyle = AlertStyle.RING)
        }
        style = AlertStyle.QUIET
        alerts.reschedule()
        goTo("2027-07-21T20:00")
        assertEquals(setOf("יום הולדת לאמא: מחר, י״ז בתמוז", "אזעקה: מחר ב-00:00"), shown().toSet())
        val channels = manager.activeNotifications.associate {
            it.notification.extras.getString(Notification.EXTRA_TITLE) to it.notification.channelId
        }
        assertEquals(
            mapOf("יום הולדת לאמא" to Alerts.CHANNEL_QUIET, "אזעקה" to Alerts.CHANNEL_RING),
            channels,
        )
    }
}

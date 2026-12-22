package io.github.efrul.ozersheli.stopwatch

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.alerts.AlertReceiver
import io.github.efrul.ozersheli.alerts.Alerts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

/** A timer in the shade: a countdown while it runs, and an alert over the whole screen when it ends. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class TimerNotifierTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val now = 10_000_000L
    private val notifier = TimerNotifier(context, Clock.fixed(Instant.ofEpochMilli(now), ZoneOffset.UTC))
    private val running = AppTimer("pasta", "פסטה", 600_000L, now + 60_000L, 600_000L, createdAt = now)

    @Before
    fun setUp() {
        shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        Alerts.createChannels(context)
        StopwatchNotifier.createChannel(context)
    }

    private fun shown(): Notification = manager.activeNotifications.single().notification

    private fun Notification.title() = extras.getString(Notification.EXTRA_TITLE)

    @Test
    fun `it counts down quietly, and rings over a phone that is not in use when it ends`() {
        notifier.show(running)
        assertEquals("פסטה, מתוך 10 דקות", shown().title())
        assertEquals(StopwatchNotifier.CHANNEL, shown().channelId)

        notifier.show(running.copy(ringing = true, endsAt = now))
        val ended = shown()
        assertEquals("פסטה: הזמן נגמר", ended.title())
        assertEquals("10 דקות", ended.extras.getString(Notification.EXTRA_TEXT))
        assertEquals(TimerNotifier.CHANNEL_RINGING, ended.channelId)
        assertTrue(ended.flags and Notification.FLAG_INSISTENT != 0)
        assertEquals(listOf("עצירה", "עוד דקה"), ended.actions.map { it.title.toString() })
        assertNotNull(ended.fullScreenIntent)
        assertNull("over a phone in use it is a banner", shadowOf(context).nextStartedActivity)

        // "עוד דקה": it counts again, and the alert is gone.
        notifier.show(running)
        assertEquals("פסטה, מתוך 10 דקות", shown().title())
        notifier.hide(running.id)
        assertTrue(manager.activeNotifications.isEmpty())
    }

    @Test
    fun `one that rang its time out stays quiet when the process starts again`() {
        notifier.show(running.copy(ringing = true, endsAt = now - Alerts.RING_FOR_MS))
        assertEquals(Alerts.CHANNEL_QUIET, shown().channelId)
        assertEquals("פסטה: הזמן נגמר", shown().title())
    }

    @Test
    fun `swiping its alert away stops it`() {
        notifier.show(running.copy(ringing = true, endsAt = now))
        val swiped = shadowOf(shown().deleteIntent).savedIntent
        AlertReceiver().onReceive(context, Intent(swiped))
        val sent = shadowOf(context).broadcastIntents.last()
        assertEquals(StopwatchReceiver.ACTION_TIMER_CANCEL, sent.action)
        assertEquals("pasta", sent.getStringExtra(StopwatchReceiver.EXTRA_TIMER))
    }
}

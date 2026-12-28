package io.github.efrul.ozersheli.alerts

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.os.Bundle
import androidx.core.os.BundleCompat
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.OzerApp
import io.github.efrul.ozersheli.data.model.AlertStyle
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config

/** The four ways an alert comes: quietly, with a sound, ringing, and ringing with a screen of its own. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class AlertsTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val manager = context.getSystemService(NotificationManager::class.java)

    @Before
    fun setUp() {
        shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        Alerts.createChannels(context)
    }

    private fun action(name: String): PendingIntent =
        PendingIntent.getBroadcast(context, name.hashCode(), Intent(name), PendingIntent.FLAG_IMMUTABLE)

    private fun alert(style: AlertStyle, key: String = "event-1") = Alert(
        key = key,
        kind = AlertKind.EVENT,
        title = "פגישה עם רונית",
        text = "היום ב-10:00",
        style = style,
        open = action("open"),
        buttons = listOf(AlertButton("סגירה", action("close")), AlertButton("עוד 10 דקות", action("later"))),
    )

    private fun shown(): Notification = manager.activeNotifications.single().notification

    private fun Notification.insistent() = flags and Notification.FLAG_INSISTENT != 0

    /** One symbol for each thing, also in the shade and on the full screen (docs/design/README.md). */
    @Test
    fun `a reminder is a bell and a timer an hourglass`() {
        assertEquals(OzerIcons.Reminder, AlertKind.REMINDER.icon)
        assertEquals(OzerIcons.Timer, AlertKind.TIMER.icon)
        assertEquals(OzerIcons.Event, AlertKind.EVENT.icon)
        val kinds = AlertKind.entries.associateWith { kind ->
            Alerts.show(context, alert(AlertStyle.SOUND, key = kind.name).copy(kind = kind))
            manager.activeNotifications.single { it.tag == kind.name }.notification
        }
        for ((kind, notification) in kinds) assertEquals(kind.name, kind.icon, notification.smallIcon.resId)
    }

    @Test
    fun `each way has its channel, and only a ring goes on until it is stopped`() {
        val channels = AlertStyle.entries.associateWith { style ->
            Alerts.show(context, alert(style))
            val notification = shown()
            assertEquals(style.name, alert(style).rings, notification.insistent())
            assertEquals(style.name, if (alert(style).rings) Alerts.RING_FOR_MS else 0L, notification.timeoutAfter)
            assertEquals(listOf("סגירה", "עוד 10 דקות"), notification.actions.map { it.title.toString() })
            notification.channelId
        }
        assertEquals(
            mapOf(
                AlertStyle.QUIET to Alerts.CHANNEL_QUIET,
                AlertStyle.SOUND to Alerts.CHANNEL_EVENTS,
                AlertStyle.RING to Alerts.CHANNEL_RING,
                AlertStyle.FULL to Alerts.CHANNEL_RING,
            ),
            channels,
        )
        assertEquals(
            NotificationManager.IMPORTANCE_LOW,
            manager.getNotificationChannel(Alerts.CHANNEL_QUIET).importance,
        )
        val ring = manager.getNotificationChannel(Alerts.CHANNEL_RING)
        assertEquals(android.media.AudioAttributes.USAGE_ALARM, ring.audioAttributes.usage)
    }

    @Test
    fun `only the full screen opens one, from the notification and at once`() {
        Alerts.show(context, alert(AlertStyle.RING))
        assertNull(shown().fullScreenIntent)
        assertNull(shadowOf(context).nextStartedActivity)

        Alerts.show(context, alert(AlertStyle.FULL))
        assertNotNull(shown().fullScreenIntent)
        val opened = shadowOf(context).nextStartedActivity
        assertEquals(AlertActivity::class.java.name, opened.component!!.className)
        assertTrue(opened.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
        assertEquals("the screen reads what the notification said", alert(AlertStyle.FULL), alertOf(opened))
    }

    private fun alertOf(intent: Intent): Alert? =
        Alert.of(intent.getBundleExtra("io.github.efrul.ozersheli.extra.ALERT"))

    /** The alerts that the screen of [controller] shows, as it keeps them for the one made in its place. */
    private fun waiting(controller: ActivityController<AlertActivity>): Pair<Bundle, List<Alert?>> {
        val kept = Bundle()
        controller.saveInstanceState(kept)
        val alerts = BundleCompat.getParcelableArrayList(kept, "waiting", Bundle::class.java).orEmpty()
        return kept to alerts.map { Alert.of(it) }
    }

    @Test
    @Config(application = OzerApp::class)
    fun `the screen has all of its alerts after the phone was turned`() {
        val first = alert(AlertStyle.FULL)
        val second = alert(AlertStyle.FULL, key = "event-2")
        val intent = AlertActivity.intent(context, first)
        val screen = Robolectric.buildActivity(AlertActivity::class.java, intent).create()
        screen.newIntent(AlertActivity.intent(context, second))
        val (kept, before) = waiting(screen)
        assertEquals(listOf(first, second), before)

        val turned = Robolectric.buildActivity(AlertActivity::class.java, intent).create(kept)
        assertEquals("the last that came is still the one that is seen", before, waiting(turned).second)
    }

    @Test
    fun `a ring that ran out comes back quietly, and one swiped away does not`() {
        val gone = shadowOf(AlertReceiver.gone(context, alert(AlertStyle.RING))).savedIntent
        AlertReceiver().onReceive(context, Intent(gone))
        assertTrue("swiped away right after it came", manager.activeNotifications.isEmpty())

        val old = System.currentTimeMillis() - Alerts.RING_FOR_MS
        AlertReceiver().onReceive(context, Intent(gone).putExtra("io.github.efrul.ozersheli.extra.SHOWN", old))
        assertEquals(Alerts.CHANNEL_QUIET, shown().channelId)
        assertFalse(shown().insistent())
        assertEquals("פגישה עם רונית", shown().extras.getString(Notification.EXTRA_TITLE))
    }

    @Test
    fun `an alert that was handled takes its notification away, and not another's`() {
        Alerts.show(context, alert(AlertStyle.SOUND))
        Alerts.show(context, alert(AlertStyle.SOUND, key = "event-2"))
        Alerts.close(context, "event-1")
        assertEquals("event-2", manager.activeNotifications.single().tag)
    }
}

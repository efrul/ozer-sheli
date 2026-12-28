package io.github.efrul.ozersheli.alerts

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.data.model.AlertStyle
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * Shows what its time came, the way it was chosen for it (docs/design/screens.md §5, `AlertStyle`): a quiet line in the
 * notification shade, a banner with the notification sound, a ring on the alarm stream until it is stopped, or a ring
 * with a screen of its own ([AlertActivity]), over a locked phone too.
 *
 * Every way is a notification, so an alert is never lost: where the screen cannot open, the banner rings with the same
 * buttons, and a ring that nobody stopped for [RING_FOR_MS] goes quiet and stays in the shade.
 */
object Alerts {
    const val CHANNEL_REMINDERS = "reminders"
    const val CHANNEL_EVENTS = "events"
    const val CHANNEL_QUIET = "alerts_quiet"
    const val CHANNEL_RING = "alerts_ring"

    /** How long an alert rings when nobody stops it. */
    const val RING_FOR_MS = 5 * 60_000L

    private const val ID = 1
    private const val TAG = "Alerts"

    private val closing = MutableSharedFlow<String>(extraBufferCapacity = 16)

    /** The keys of alerts that were handled or went quiet, for the screen that shows them to close. */
    val closed: SharedFlow<String> = closing.asSharedFlow()

    fun createChannels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        fun channel(id: String, name: Int, about: Int, importance: Int) =
            NotificationChannel(id, context.getString(name), importance).apply {
                description = context.getString(about)
            }
        val high = NotificationManager.IMPORTANCE_HIGH
        val ring = channel(CHANNEL_RING, R.string.channel_ring, R.string.channel_ring_description, high).apply {
            setSound(
                RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM),
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build(),
            )
            enableVibration(true)
        }
        manager.createNotificationChannels(
            listOf(
                channel(CHANNEL_REMINDERS, R.string.channel_reminders, R.string.channel_reminders_description, high),
                channel(CHANNEL_EVENTS, R.string.channel_events, R.string.channel_events_description, high),
                ring,
                channel(
                    CHANNEL_QUIET,
                    R.string.channel_quiet,
                    R.string.channel_quiet_description,
                    NotificationManager.IMPORTANCE_LOW,
                ),
            ),
        )
    }

    /** Shows [alert]; false when the app may not show notifications, and nothing came. */
    fun show(context: Context, alert: Alert): Boolean {
        // The check is here, next to notify(), where lint's MissingPermission sees it.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        val manager = NotificationManagerCompat.from(context)
        manager.notify(alert.key, ID, notification(context, alert))
        // While the phone is in use Android turns the full screen into a banner. The screen opens from here where an
        // app may open one from the background: the default assistant, and an app that is in front. A timer stays a
        // banner over what the user is doing, as in every clock app.
        if (alert.style == AlertStyle.FULL && alert.kind != AlertKind.TIMER) {
            runCatching { context.startActivity(AlertActivity.intent(context, alert)) }
                .onFailure { Log.w(TAG, "The alert's screen could not open", it) }
        }
        return manager.areNotificationsEnabled()
    }

    private fun notification(context: Context, alert: Alert): Notification {
        val channel = when (alert.style) {
            AlertStyle.QUIET -> CHANNEL_QUIET
            AlertStyle.SOUND -> alert.kind.channel
            AlertStyle.RING, AlertStyle.FULL -> alert.kind.ringing
        }
        val quiet = alert.style == AlertStyle.QUIET
        val builder = NotificationCompat.Builder(context, channel)
            .setSmallIcon(alert.kind.icon)
            .setContentTitle(alert.title)
            .setContentText(alert.text)
            .setCategory(if (alert.rings) NotificationCompat.CATEGORY_ALARM else NotificationCompat.CATEGORY_REMINDER)
            .setPriority(if (quiet) NotificationCompat.PRIORITY_LOW else NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(alert.open)
            .setDeleteIntent(AlertReceiver.gone(context, alert))
        alert.buttons.forEach { builder.addAction(0, it.label, it.action) }
        if (alert.rings) builder.setTimeoutAfter(RING_FOR_MS)
        if (alert.style == AlertStyle.FULL) {
            builder.setFullScreenIntent(
                PendingIntent.getActivity(
                    context,
                    alert.key.hashCode(),
                    AlertActivity.intent(context, alert),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                ),
                true,
            )
        }
        val notification = builder.build()
        // Insistent: the ring starts over until the notification is gone.
        if (alert.rings) notification.flags = notification.flags or Notification.FLAG_INSISTENT
        return notification
    }

    /** Stops [alert]'s ring and leaves it in the shade, with its buttons. */
    fun hush(context: Context, alert: Alert) {
        closing.tryEmit(alert.key)
        // The ringing one goes first: an update of it would keep its channel's sound.
        NotificationManagerCompat.from(context).cancel(alert.key, ID)
        show(context, alert.copy(style = AlertStyle.QUIET))
    }

    /** The alert [key] was handled: its notification and its screen close. */
    fun close(context: Context, key: String) {
        closing.tryEmit(key)
        NotificationManagerCompat.from(context).cancel(key, ID)
    }

    /** Closes the alerts whose key starts with one of [kinds]: after a restore, the ids in them are of other rows. */
    fun closeOf(context: Context, vararg kinds: String) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.activeNotifications.mapNotNull { it.tag }.filter { key -> kinds.any(key::startsWith) }
            .forEach { close(context, it) }
    }

    /** The alert [key]'s notification is gone already: its screen closes too. */
    internal fun gone(key: String) {
        closing.tryEmit(key)
    }
}

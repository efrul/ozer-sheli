package io.github.efrul.ozersheli.stopwatch

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import io.github.efrul.ozersheli.MainActivity
import io.github.efrul.ozersheli.OzerApp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.designsystem.R as DsR

/**
 * The stopwatch's notification: while it runs, a quiet ongoing one with a running chronometer and [עצירה]; once it
 * stops, the time it ran, which goes away by itself. Without the notifications permission nothing shows, and the
 * stopwatch still answers by voice.
 */
class StopwatchNotifier(private val context: Context) : StopwatchDisplay {
    override fun showRunning(startedAt: Long) {
        val stop = PendingIntent.getBroadcast(
            context,
            0,
            Intent(context, StopwatchReceiver::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        notify(
            base()
                .setContentTitle(context.getString(R.string.stopwatch_running))
                .setUsesChronometer(true)
                .setWhen(startedAt)
                .setShowWhen(true)
                .setOngoing(true)
                .addAction(0, context.getString(R.string.stopwatch_stop), stop)
                .build(),
        )
    }

    override fun showStopped(elapsedMillis: Long) {
        notify(
            base()
                .setContentTitle(context.getString(R.string.stopwatch_stopped, Stopwatch.clockText(elapsedMillis)))
                .setShowWhen(false)
                .setAutoCancel(true)
                .setTimeoutAfter(STOPPED_SHOWN_MS)
                .build(),
        )
    }

    override fun hide() {
        NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
    }

    private fun base(): NotificationCompat.Builder {
        val open = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(DsR.drawable.ic_timer)
            .setCategory(NotificationCompat.CATEGORY_STOPWATCH)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(open)
    }

    private fun notify(notification: android.app.Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
    }

    companion object {
        const val CHANNEL = "stopwatch"
        const val ACTION_STOP = "io.github.efrul.ozersheli.action.STOP_STOPWATCH"
        private const val NOTIFICATION_ID = 0x5707
        private const val STOPPED_SHOWN_MS = 10 * 60 * 1000L

        /** A quiet channel: a running stopwatch should not ring or buzz. */
        fun createChannel(context: Context) {
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL,
                    context.getString(R.string.channel_stopwatch),
                    NotificationManager.IMPORTANCE_LOW,
                ).apply { description = context.getString(R.string.channel_stopwatch_description) },
            )
        }
    }
}

/** [עצירה] in the stopwatch's notification. Not exported: only the app's own notification sends it. */
class StopwatchReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != StopwatchNotifier.ACTION_STOP) return
        (context.applicationContext as? OzerApp)?.graph?.stopwatch?.stop()
    }
}

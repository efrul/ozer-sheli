package io.github.efrul.ozersheli.stopwatch

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import io.github.efrul.ozersheli.MainActivity
import io.github.efrul.ozersheli.OzerApp
import io.github.efrul.ozersheli.R
import java.time.Clock
import io.github.efrul.ozersheli.designsystem.R as DsR

/** Opens the stopwatch screen on [tab] (0 the stopwatch, 1 the timers). */
internal fun openStopwatchScreen(context: Context, tab: Int, requestCode: Int): PendingIntent =
    PendingIntent.getActivity(
        context,
        requestCode,
        Intent(context, MainActivity::class.java)
            .setAction(MainActivity.ACTION_OPEN_STOPWATCH)
            .putExtra(MainActivity.EXTRA_TAB, tab)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

/** A button of the stopwatch's or a timer's notification, handled by [StopwatchReceiver]. */
private fun Context.actionIntent(action: String, timerId: String? = null): PendingIntent = PendingIntent.getBroadcast(
    this,
    (action + timerId.orEmpty()).hashCode(),
    Intent(this, StopwatchReceiver::class.java).setAction(action).apply {
        timerId?.let { putExtra(StopwatchReceiver.EXTRA_TIMER, it) }
    },
    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
)

/** Shows [notification], unless the app may not post notifications (Android 13 and up without the permission). */
private fun Context.post(id: Int, notification: Notification) {
    // The check is here, next to notify(), where lint's MissingPermission sees it.
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
        PackageManager.PERMISSION_GRANTED
    ) {
        return
    }
    NotificationManagerCompat.from(this).notify(id, notification)
}

/**
 * The stopwatch's notification (docs/design/screens.md §16): while it runs, a quiet ongoing one with the system's
 * running chronometer, so the app is not woken every second, the current lap, and [השהיה] [הקפה] [עצירה]; while paused,
 * the time and [המשך] [איפוס]; once stopped, the time it ran, which goes away by itself. Without the notifications
 * permission nothing shows, and the stopwatch still answers by voice and on its screen.
 */
class StopwatchNotifier(private val context: Context, private val clock: Clock) : StopwatchDisplay {
    override fun show(state: StopwatchState) {
        val now = clock.millis()
        val elapsed = state.elapsed(now)
        val lap = state.laps.size.takeIf { it > 0 }?.let {
            context.getString(R.string.stopwatch_lap_now, it + 1, Stopwatch.clockText(state.currentLap(now)))
        }
        val builder = base()
            .setOngoing(true)
            .setSubText(context.getString(R.string.stopwatch_title))
            .setContentText(lap)
        if (state.running) {
            builder
                .setContentTitle(context.getString(R.string.stopwatch_running))
                .setUsesChronometer(true)
                .setWhen(now - elapsed)
                .setShowWhen(true)
                .addAction(0, context.getString(R.string.stopwatch_pause), context.actionIntent(ACTION_PAUSE))
                .addAction(0, context.getString(R.string.stopwatch_lap), context.actionIntent(ACTION_LAP))
                .addAction(0, context.getString(R.string.stopwatch_stop), context.actionIntent(ACTION_STOP))
        } else {
            builder
                .setContentTitle(context.getString(R.string.stopwatch_paused, Stopwatch.clockText(elapsed)))
                .setShowWhen(false)
                .addAction(0, context.getString(R.string.stopwatch_resume), context.actionIntent(ACTION_RESUME))
                .addAction(0, context.getString(R.string.stopwatch_reset), context.actionIntent(ACTION_RESET))
        }
        context.post(NOTIFICATION_ID, builder.build())
    }

    override fun showStopped(elapsedMillis: Long) {
        context.post(
            NOTIFICATION_ID,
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

    private fun base(): NotificationCompat.Builder = NotificationCompat.Builder(context, CHANNEL)
        .setSmallIcon(DsR.drawable.ic_timer)
        .setCategory(NotificationCompat.CATEGORY_STOPWATCH)
        .setOnlyAlertOnce(true)
        .setSilent(true)
        .setContentIntent(openStopwatchScreen(context, tab = 0, requestCode = NOTIFICATION_ID))

    companion object {
        const val CHANNEL = "stopwatch"
        const val ACTION_STOP = "io.github.efrul.ozersheli.action.STOP_STOPWATCH"
        const val ACTION_PAUSE = "io.github.efrul.ozersheli.action.PAUSE_STOPWATCH"
        const val ACTION_RESUME = "io.github.efrul.ozersheli.action.RESUME_STOPWATCH"
        const val ACTION_LAP = "io.github.efrul.ozersheli.action.LAP_STOPWATCH"
        const val ACTION_RESET = "io.github.efrul.ozersheli.action.RESET_STOPWATCH"
        private const val NOTIFICATION_ID = 0x5707
        private const val STOPPED_SHOWN_MS = 10 * 60 * 1000L

        /** A quiet channel for the stopwatch and running timers, and one that rings for a timer that ended. */
        fun createChannel(context: Context) {
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL,
                    context.getString(R.string.channel_stopwatch),
                    NotificationManager.IMPORTANCE_LOW,
                ).apply { description = context.getString(R.string.channel_stopwatch_description) },
            )
            manager.createNotificationChannel(
                NotificationChannel(
                    TimerNotifier.CHANNEL_RINGING,
                    context.getString(R.string.channel_timer_done),
                    NotificationManager.IMPORTANCE_HIGH,
                ).apply {
                    description = context.getString(R.string.channel_timer_done_description)
                    val alarm: Uri? = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                    setSound(
                        alarm,
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ALARM)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build(),
                    )
                    enableVibration(true)
                },
            )
        }
    }
}

/**
 * A timer's notification: while it runs, the system's chronometer counting down, a progress bar, and [עוד דקה] [השהיה]
 * [ביטול]; paused, what is left and [המשך] [ביטול]; once it ends, a notification that rings on the alarm stream until
 * [עצירה] or [עוד דקה].
 */
class TimerNotifier(private val context: Context, private val clock: Clock) : TimerDisplay {
    override fun show(timer: AppTimer) {
        val now = clock.millis()
        val name = timer.label ?: context.getString(R.string.timer_title)
        val minutes = (timer.totalMillis / Timers.MINUTE).coerceAtLeast(1)
        val of = context.resources.getQuantityString(R.plurals.timer_of_minutes, minutes.toInt(), minutes)
        val builder = NotificationCompat.Builder(
            context,
            if (timer.ringing) CHANNEL_RINGING else StopwatchNotifier.CHANNEL,
        )
            .setSmallIcon(DsR.drawable.ic_timer)
            .setSubText(context.getString(R.string.timer_title))
            .setContentIntent(openStopwatchScreen(context, tab = 1, requestCode = timer.id.hashCode()))
            .setOngoing(true)
            .setOnlyAlertOnce(!timer.ringing)
        val minute = context.actionIntent(StopwatchReceiver.ACTION_TIMER_MINUTE, timer.id)
        val cancel = context.actionIntent(StopwatchReceiver.ACTION_TIMER_CANCEL, timer.id)
        when {
            timer.ringing ->
                builder
                    .setCategory(NotificationCompat.CATEGORY_ALARM)
                    .setPriority(NotificationCompat.PRIORITY_MAX)
                    .setContentTitle(context.getString(R.string.timer_done, name))
                    .setShowWhen(false)
                    .addAction(0, context.getString(R.string.timer_stop), cancel)
                    .addAction(0, context.getString(R.string.timer_add_minute), minute)

            timer.running ->
                builder
                    .setCategory(NotificationCompat.CATEGORY_STOPWATCH)
                    .setSilent(true)
                    .setContentTitle(context.getString(R.string.timer_running, name, of))
                    .setUsesChronometer(true)
                    .setChronometerCountDown(true)
                    .setWhen(timer.endsAt!!)
                    .setShowWhen(true)
                    .setProgress(PROGRESS_MAX, (timer.progress(now) * PROGRESS_MAX).toInt(), false)
                    .addAction(0, context.getString(R.string.timer_add_minute), minute)
                    .addAction(
                        0,
                        context.getString(R.string.stopwatch_pause),
                        context.actionIntent(StopwatchReceiver.ACTION_TIMER_PAUSE, timer.id),
                    )
                    .addAction(0, context.getString(R.string.timer_cancel), cancel)

            else ->
                builder
                    .setCategory(NotificationCompat.CATEGORY_STOPWATCH)
                    .setSilent(true)
                    .setContentTitle(
                        context.getString(R.string.timer_paused, name, Stopwatch.clockText(timer.left(now))),
                    )
                    .setShowWhen(false)
                    .setProgress(PROGRESS_MAX, (timer.progress(now) * PROGRESS_MAX).toInt(), false)
                    .addAction(
                        0,
                        context.getString(R.string.stopwatch_resume),
                        context.actionIntent(StopwatchReceiver.ACTION_TIMER_RESUME, timer.id),
                    )
                    .addAction(0, context.getString(R.string.timer_cancel), cancel)
        }
        val notification = builder.build()
        // Rings again and again until it is stopped, like a clock app's timer.
        if (timer.ringing) notification.flags = notification.flags or Notification.FLAG_INSISTENT
        context.post(notificationId(timer.id), notification)
    }

    override fun hide(id: String) {
        NotificationManagerCompat.from(context).cancel(notificationId(id))
    }

    companion object {
        const val CHANNEL_RINGING = "timer_done"
        private const val PROGRESS_MAX = 1000

        /** Apart from the stopwatch's (0x5707) and from each other's. */
        fun notificationId(id: String): Int = 0x71A0_0000 or (id.hashCode() and 0xFFFF)
    }
}

/** Each timer's end as an exact alarm, which wakes the phone; without exact alarms, as near as the system allows. */
class AndroidTimerAlarms(private val context: Context) : TimerAlarms {
    private val alarms: AlarmManager get() = context.getSystemService(AlarmManager::class.java)

    override fun arm(id: String, at: Long) {
        val operation = operation(id)
        try {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarms.canScheduleExactAlarms()) {
                alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, operation)
            } else {
                alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, operation)
            }
        } catch (e: SecurityException) {
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, operation)
        }
    }

    override fun cancel(id: String) {
        alarms.cancel(operation(id))
    }

    private fun operation(id: String): PendingIntent = PendingIntent.getBroadcast(
        context,
        id.hashCode(),
        Intent(context, StopwatchReceiver::class.java)
            .setAction(StopwatchReceiver.ACTION_TIMER_RING)
            .setData(Uri.parse("ozer://timer/$id"))
            .putExtra(StopwatchReceiver.EXTRA_TIMER, id),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
}

/** The buttons of the stopwatch's and the timers' notifications, and a timer's alarm. Not exported. */
class StopwatchReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val graph = (context.applicationContext as? OzerApp)?.graph ?: return
        val timer = intent.getStringExtra(EXTRA_TIMER)
        when (intent.action) {
            StopwatchNotifier.ACTION_STOP -> graph.stopwatch.stop()
            StopwatchNotifier.ACTION_PAUSE -> graph.stopwatch.pause()
            StopwatchNotifier.ACTION_RESUME -> graph.stopwatch.start()
            StopwatchNotifier.ACTION_LAP -> graph.stopwatch.lap()
            StopwatchNotifier.ACTION_RESET -> graph.stopwatch.reset()
            ACTION_TIMER_RING -> timer?.let(graph.timers::ring)
            ACTION_TIMER_MINUTE -> timer?.let(graph.timers::addMinute)
            ACTION_TIMER_PAUSE -> timer?.let(graph.timers::pause)
            ACTION_TIMER_RESUME -> timer?.let(graph.timers::resume)
            ACTION_TIMER_CANCEL -> timer?.let(graph.timers::cancel)
        }
    }

    companion object {
        const val EXTRA_TIMER = "io.github.efrul.ozersheli.extra.TIMER"
        const val ACTION_TIMER_RING = "io.github.efrul.ozersheli.action.RING_TIMER"
        const val ACTION_TIMER_MINUTE = "io.github.efrul.ozersheli.action.TIMER_ADD_MINUTE"
        const val ACTION_TIMER_PAUSE = "io.github.efrul.ozersheli.action.PAUSE_TIMER"
        const val ACTION_TIMER_RESUME = "io.github.efrul.ozersheli.action.RESUME_TIMER"
        const val ACTION_TIMER_CANCEL = "io.github.efrul.ozersheli.action.CANCEL_TIMER"
    }
}

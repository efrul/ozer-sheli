package io.github.efrul.ozersheli.automations

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import io.github.efrul.ozersheli.MainActivity
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.builtins.DeviceEvents
import io.github.efrul.ozersheli.builtins.PhoneEvents
import io.github.efrul.ozersheli.widgets.WidgetIntents.toScreen

/**
 * Keeps the process alive, and with it [PhoneEventWatcher]'s listeners, while an automation waits for an event that
 * only a running process hears and the app is not the default assistant (docs/platform/automation.md §2). It does no
 * work of its own: a foreground service of type specialUse, whose quiet notification says what it listens for.
 * [BackgroundListening] starts and stops it.
 */
class ListeningService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // When Android restarts it after killing the process the intent is null; the watches come with the next start.
        val watches = intent?.getStringArrayListExtra(EXTRA_WATCHES).orEmpty()
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
            0
        }
        try {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification(this, watches), type)
        } catch (_: IllegalStateException) {
            // Android 12 and later refuse it from the background; the next start, from the front, tries again.
            stopSelf(startId)
            return START_NOT_STICKY
        } catch (_: SecurityException) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        inForeground = true
        // Turned off while it was on its way here: BackgroundListening left the stopping to it.
        if (wanted?.isEmpty() == true) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onDestroy() {
        inForeground = false
        super.onDestroy()
    }

    companion object {
        const val CHANNEL = "automations_listening"
        const val EXTRA_WATCHES = "io.github.efrul.ozersheli.extra.WATCHES"
        private const val NOTIFICATION_ID = 0x0A08

        /**
         * What [BackgroundListening] last wanted it to listen for, or null until it works that out after the process
         * starts. Read and written on different threads; with [inForeground] it decides who stops a service that was
         * turned off on its way to the foreground.
         */
        @Volatile
        internal var wanted: Set<String>? = null

        /** Whether the running service has reached the foreground, from which it may be stopped from outside. */
        @Volatile
        internal var inForeground = false

        /** What each watch is called in the notification, in the order it lists them. */
        private val WATCH_NAMES = linkedMapOf(
            DeviceEvents.BATTERY_LOW to R.string.listening_battery,
            DeviceEvents.BATTERY_HIGH to R.string.listening_battery,
            DeviceEvents.POWER to R.string.listening_power,
            DeviceEvents.HEADPHONES to R.string.listening_headphones,
            DeviceEvents.WIFI to R.string.listening_wifi,
            DeviceEvents.INTERNET to R.string.listening_internet,
            PhoneEvents.SCREEN to R.string.listening_screen,
            PhoneEvents.MODE to R.string.listening_mode,
            PhoneEvents.MUSIC to R.string.listening_music,
            PhoneEvents.INSTALLS to R.string.listening_installs,
            PhoneEvents.APP to R.string.listening_app,
        )

        /** Starts the service listening for [watches] (`watch` of [DeviceEvents]). */
        fun intent(context: Context, watches: Collection<String>): Intent =
            Intent(context, ListeningService::class.java)
                .putStringArrayListExtra(EXTRA_WATCHES, ArrayList(watches.sorted()))

        /** The service's notification: what it listens for ("סוללה · וויפי"); a tap opens the app. */
        fun notification(context: Context, watches: Collection<String>): Notification {
            val names = WATCH_NAMES.filterKeys { it in watches }.values.distinct().map(context::getString)
            val text = names.joinToString(" · ").ifEmpty { context.getString(R.string.listening_any) }
            val open = PendingIntent.getActivity(
                context,
                0,
                Intent(context, MainActivity::class.java)
                    .toScreen(),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            return NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_automation)
                .setContentTitle(context.getString(R.string.listening_title))
                .setContentText(text)
                .setCategory(NotificationCompat.CATEGORY_SERVICE)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setOngoing(true)
                .setSilent(true)
                .setShowWhen(false)
                .setContentIntent(open)
                .build()
        }

        fun createChannel(context: Context) {
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            val channel = NotificationChannel(
                CHANNEL,
                context.getString(R.string.channel_listening),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = context.getString(R.string.channel_listening_description)
                setShowBadge(false)
            }
            manager.createNotificationChannel(channel)
        }
    }
}

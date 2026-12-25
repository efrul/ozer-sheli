package io.github.efrul.ozersheli.updates

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import io.github.efrul.ozersheli.MainActivity
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.platform.HebrewLocale.ltr
import io.github.efrul.ozersheli.widgets.WidgetIntents.toScreen

/**
 * The updater's notifications, on their own channel ("עדכונים"). They carry the tag [TAG], so their ids never clash
 * with the reminders', which use the reminder's row id.
 */
class AndroidUpdateNotifier(private val context: Context) : UpdateNotifier {
    override fun appAvailable(version: String) = post(
        APP,
        context.getString(R.string.update_notification_available, ltr(version)),
        context.getString(R.string.update_notification_available_text),
        open(MainActivity.ACTION_OPEN_UPDATES),
    )

    override fun appReadyToInstall(version: String) = post(
        APP,
        context.getString(R.string.update_notification_ready, ltr(version)),
        context.getString(R.string.update_notification_tap_to_install),
        open(MainActivity.ACTION_INSTALL_UPDATE),
    )

    override fun appRejected(version: String) = post(
        APP,
        context.getString(R.string.update_notification_rejected, ltr(version)),
        context.getString(R.string.update_notification_rejected_text),
        open(MainActivity.ACTION_OPEN_UPDATES),
    )

    override fun appInstallFailed(version: String) = post(
        APP,
        context.getString(R.string.update_notification_failed, ltr(version)),
        context.getString(R.string.update_notification_failed_text),
        open(MainActivity.ACTION_OPEN_UPDATES),
    )

    override fun packsAvailable(count: Int) = post(
        PACKS,
        context.resources.getQuantityString(R.plurals.update_notification_packs, count, count),
        context.getString(R.string.update_notification_packs_text),
        open(MainActivity.ACTION_OPEN_UPDATES),
    )

    override fun packsUpdated(names: List<String>) = post(
        PACKS_UPDATED,
        context.resources.getQuantityString(R.plurals.update_notification_packs_updated, names.size, names.size),
        names.joinToString(", "),
        open(MainActivity.ACTION_OPEN_UPDATES),
    )

    override fun cancelApp() {
        NotificationManagerCompat.from(context).cancel(TAG, APP)
    }

    /**
     * The system wants the user to confirm an install that started in the background: the notification opens the
     * system's confirmation ([confirm], from the session's status) when tapped.
     */
    fun confirmInstall(version: String, confirm: Intent) = post(
        APP,
        context.getString(R.string.update_notification_ready, ltr(version)),
        context.getString(R.string.update_notification_tap_to_install),
        PendingIntent.getActivity(
            context,
            APP,
            confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        ),
    )

    private fun open(action: String): PendingIntent = PendingIntent.getActivity(
        context,
        action.hashCode(),
        Intent(context, MainActivity::class.java)
            .setAction(action)
            .toScreen(),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun post(id: Int, title: String, text: String, intent: PendingIntent) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return // The updates screen shows the same state.
        }
        createChannel(context)
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_update)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setCategory(NotificationCompat.CATEGORY_RECOMMENDATION)
            .setAutoCancel(true)
            .setContentIntent(intent)
            .build()
        NotificationManagerCompat.from(context).notify(TAG, id, notification)
    }

    companion object {
        const val CHANNEL = "updates"
        const val TAG = "updates"
        private const val APP = 1
        private const val PACKS = 2
        private const val PACKS_UPDATED = 3

        fun createChannel(context: Context) {
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            val channel = NotificationChannel(
                CHANNEL,
                context.getString(R.string.channel_updates),
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply { description = context.getString(R.string.channel_updates_description) }
            manager.createNotificationChannel(channel)
        }
    }
}

package io.github.efrul.ozersheli.reminders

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
import io.github.efrul.ozersheli.data.model.Reminder

/** Notification channels and the reminder notification ([בוצע] [נודניק 10′] [מחר], docs/design/screens.md §5). */
object Notifications {
    const val CHANNEL_REMINDERS = "reminders"

    fun createChannels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val reminders = NotificationChannel(
            CHANNEL_REMINDERS,
            context.getString(R.string.channel_reminders),
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = context.getString(R.string.channel_reminders_description)
        }
        manager.createNotificationChannel(reminders)
    }

    /** Shows [reminder]; false when the app may not show notifications, and nothing came. */
    fun showReminder(context: Context, reminder: Reminder): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        val id = reminder.id
        val open = PendingIntent.getActivity(
            context,
            id.toInt(),
            Intent(context, MainActivity::class.java)
                .setAction(MainActivity.ACTION_OPEN_REMINDERS)
                .setData(ReminderScheduler.reminderUri(id))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_REMINDERS)
            .setSmallIcon(R.drawable.ic_stat_reminder)
            .setContentTitle(reminder.text)
            .setContentText(context.getString(R.string.reminder_notification_text))
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(open)
            .addAction(
                0,
                context.getString(R.string.reminder_action_done),
                action(context, ReminderReceiver.ACTION_DONE, id),
            )
            .addAction(
                0,
                context.getString(R.string.reminder_action_snooze),
                action(context, ReminderReceiver.ACTION_SNOOZE, id),
            )
            .addAction(
                0,
                context.getString(R.string.reminder_action_tomorrow),
                action(context, ReminderReceiver.ACTION_TOMORROW, id),
            )
            .build()
        val manager = NotificationManagerCompat.from(context)
        manager.notify(notificationId(id), notification)
        return manager.areNotificationsEnabled()
    }

    fun cancelReminder(context: Context, id: Long) {
        NotificationManagerCompat.from(context).cancel(notificationId(id))
    }

    private fun notificationId(id: Long): Int = (id % Int.MAX_VALUE).toInt()

    private fun action(context: Context, action: String, id: Long): PendingIntent = PendingIntent.getBroadcast(
        context,
        id.toInt(),
        ReminderReceiver.intent(context, action, id),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
}

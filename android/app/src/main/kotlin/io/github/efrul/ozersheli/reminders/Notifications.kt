package io.github.efrul.ozersheli.reminders

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.alerts.Alert
import io.github.efrul.ozersheli.alerts.AlertButton
import io.github.efrul.ozersheli.alerts.AlertKind
import io.github.efrul.ozersheli.alerts.Alerts
import io.github.efrul.ozersheli.data.model.AlertStyle
import io.github.efrul.ozersheli.data.model.Reminder
import java.time.Instant

/** The alert of a reminder ([בוצע] [נודניק 10′] [מחר], docs/design/screens.md §5). */
object Notifications {
    private const val KEY = "reminder-"

    /**
     * Shows [reminder] the way it was chosen for it, or else [usual], the way of the settings; false when the app may
     * not show notifications, and nothing came.
     */
    fun showReminder(context: Context, reminder: Reminder, usual: AlertStyle): Boolean {
        val id = reminder.id
        fun button(label: Int, action: String) = AlertButton(context.getString(label), action(context, action, id))
        val alert = Alert(
            key = key(id),
            kind = AlertKind.REMINDER,
            title = reminder.text,
            text = context.getString(R.string.reminder_notification_text),
            style = reminder.alertStyle ?: usual,
            open = ReminderScheduler.openReminders(context, id),
            buttons = listOf(
                button(R.string.reminder_action_done, ReminderReceiver.ACTION_DONE),
                button(R.string.reminder_action_snooze, ReminderReceiver.ACTION_SNOOZE),
                button(R.string.reminder_action_tomorrow, ReminderReceiver.ACTION_TOMORROW),
            ),
        )
        return Alerts.show(context, alert)
    }

    fun cancelReminder(context: Context, id: Long) = Alerts.close(context, key(id))

    /** The reminder whose alert came last, of those that are still on the phone, and when it came. */
    fun lastReminder(context: Context): Pair<Long, Instant>? =
        context.getSystemService(NotificationManager::class.java).activeNotifications
            .mapNotNull { shown -> idOf(shown.tag)?.let { it to Instant.ofEpochMilli(shown.postTime) } }
            .maxByOrNull { (_, came) -> came }

    private fun key(id: Long): String = KEY + id

    private fun idOf(key: String?): Long? = key?.takeIf { it.startsWith(KEY) }?.removePrefix(KEY)?.toLongOrNull()

    private fun action(context: Context, action: String, id: Long): PendingIntent = PendingIntent.getBroadcast(
        context,
        id.toInt(),
        ReminderReceiver.intent(context, action, id),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
}

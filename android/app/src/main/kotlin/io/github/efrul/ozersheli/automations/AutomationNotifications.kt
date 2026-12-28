package io.github.efrul.ozersheli.automations

import android.Manifest
import android.app.Notification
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
import io.github.efrul.ozersheli.assist.Failures
import io.github.efrul.ozersheli.data.model.SavedAutomation
import io.github.efrul.ozersheli.engine.AutomationRun
import io.github.efrul.ozersheli.engine.FireOutcome
import io.github.efrul.ozersheli.engine.Values
import io.github.efrul.ozersheli.widgets.WidgetIntents.toScreen
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

/**
 * A quiet notification after an automation's steps ran (docs/platform/automation.md §1): what they said ("הדלקתי את
 * הפנס"), or that one failed or a condition could not be checked, with the automation as it was confirmed. It is on its
 * own channel, so it can be turned off without turning off reminders.
 */
class AutomationNotifications(private val context: Context) : AutomationNotifier {
    override fun ran(automation: SavedAutomation, run: AutomationRun) {
        val failed = run.outcome in FAILED
        val title = when {
            failed -> context.getString(R.string.automation_failed)
            else -> run.say.ifBlank { context.getString(R.string.automation_ran) }
        }
        val about = automation.title.ifBlank { automation.nextText.orEmpty() }
        val text = if (failed) listOf(why(run), about).filter { it.isNotBlank() }.joinToString("\n") else about
        // A tap opens the automation that ran, with its runs; one request code for each, so each keeps its own id.
        val open = PendingIntent.getActivity(
            context,
            automation.id.hashCode(),
            Intent(context, MainActivity::class.java)
                .setAction(MainActivity.ACTION_OPEN_AUTOMATIONS)
                .putExtra(MainActivity.EXTRA_AUTOMATION_ID, automation.id)
                .toScreen(),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_automation)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setAutoCancel(true)
            .setContentIntent(open)
            .build()
        post(automation.id.hashCode(), notification)
    }

    /** "ממשיך ב-20:25", with what waits and "ביטול", until the steps run. */
    override fun waiting(later: LaterRun) {
        val at = Instant.ofEpochMilli(later.at).atZone(ZoneId.systemDefault()).toLocalTime()
        val cancel = toReceiver(cancelling(later.id))
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_automation)
            .setContentTitle(context.getString(R.string.automation_waiting, Values.hm(at)))
            .setContentText(later.title)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(open(later.id, later.automationId))
            .addAction(0, context.getString(R.string.action_cancel), cancel)
            .build()
        post(later.id.hashCode(), notification)
    }

    /**
     * "להפעיל אוטומציה?", with the automation as it was confirmed, "הפעלה" and "לא הפעם". It is heard, on the channel of
     * what the user asked to be told, since it waits for an answer; swiping it away is "לא הפעם". On a locked phone the
     * phone is opened first, so that only its owner says yes.
     */
    override fun asks(later: LaterRun, automation: SavedAutomation, within: Duration) {
        val name = automation.name
        val run = NotificationCompat.Action
            .Builder(
                0,
                context.getString(R.string.automation_asks_yes),
                toReceiver(AutomationReceiver.intent(context, later.id, at = null)),
            )
            .setAuthenticationRequired(true)
            .build()
        val no = toReceiver(cancelling(later.id))
        val notification = NotificationCompat.Builder(context, MESSAGES)
            .setSmallIcon(R.drawable.ic_stat_automation)
            .setContentTitle(
                if (name == null) {
                    context.getString(R.string.automation_asks)
                } else {
                    context.getString(R.string.automation_asks_named, name)
                },
            )
            .setContentText(automation.title)
            .setStyle(NotificationCompat.BigTextStyle().bigText(automation.title))
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setOnlyAlertOnce(true)
            .setTimeoutAfter(within.toMillis())
            .setContentIntent(open(later.id, automation.id))
            .setDeleteIntent(no)
            .addAction(run)
            .addAction(0, context.getString(R.string.automation_asks_no), no)
            .build()
        post(later.id.hashCode(), notification)
    }

    private fun cancelling(id: String): Intent = Intent(context, AutomationReceiver::class.java)
        .setAction(AutomationReceiver.ACTION_CANCEL)
        .setData(AutomationAlarmScheduler.automationUri(id))

    private fun toReceiver(intent: Intent): PendingIntent = PendingIntent.getBroadcast(
        context,
        0,
        intent,
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    override fun waited(id: String) = NotificationManagerCompat.from(context).cancel(TAG, id.hashCode())

    override fun ran(later: LaterRun, run: AutomationRun) {
        val failed = run.outcome in FAILED
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_automation)
            .setContentTitle(
                if (failed) context.getString(R.string.later_failed) else run.say.ifBlank { later.title },
            )
            .setContentText(if (failed) why(run).ifBlank { later.title } else later.title)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setAutoCancel(true)
            .setContentIntent(open(later.id, null))
            .build()
        post(later.id.hashCode(), notification)
    }

    /** Why [run] failed: the reason that something can be done about, or else what its steps said. */
    private fun why(run: AutomationRun): String = Failures.text(run.error)?.let(context::getString) ?: run.say

    /** Shows [notification], unless the user lets the app show none (Android 13 and later). */
    private fun post(id: Int, notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        NotificationManagerCompat.from(context).notify(TAG, id, notification)
    }

    /** Opens automation [automationId]'s page, or the app without one. */
    private fun open(id: String, automationId: String?): PendingIntent {
        val intent = Intent(context, MainActivity::class.java)
        if (automationId != null) {
            intent.setAction(MainActivity.ACTION_OPEN_AUTOMATIONS)
                .putExtra(MainActivity.EXTRA_AUTOMATION_ID, automationId)
        }
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        return PendingIntent.getActivity(context, id.hashCode(), intent.toScreen(), flags)
    }

    companion object {
        const val CHANNEL = "automations"

        /** Notifications that a step was asked to show (`notify.show`): heard, as those of any app. */
        const val MESSAGES = "automation_messages"

        /** The outcomes told as "לא הצלחתי להפעיל אוטומציה": a step failed (also in a run by hand), or a condition. */
        private val FAILED = setOf(FireOutcome.FAILED, FireOutcome.CONDITIONS_FAILED, FireOutcome.MANUAL_FAILED)
        private const val TAG = "automation"

        /** The id of [working]'s notification, apart from the ones after runs, which have a tag. */
        const val WORKING_ID = 0x0A07

        /**
         * The notification shown while an automation runs ([rearm]: while they are all armed again) in WorkManager's
         * foreground service, before Android 12 ([AutomationWorker]). It goes away when the work ends.
         */
        fun working(context: Context, rearm: Boolean): Notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_automation)
            .setContentTitle(
                context.getString(if (rearm) R.string.automations_arming else R.string.automation_working),
            )
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .setSilent(true)
            .build()

        fun createChannel(context: Context) {
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            val channel = NotificationChannel(
                CHANNEL,
                context.getString(R.string.channel_automations),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = context.getString(R.string.channel_automations_description)
            }
            manager.createNotificationChannel(channel)
            val messages = NotificationChannel(
                MESSAGES,
                context.getString(R.string.channel_messages),
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = context.getString(R.string.channel_messages_description)
            }
            manager.createNotificationChannel(messages)
        }
    }
}

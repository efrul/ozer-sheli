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
import io.github.efrul.ozersheli.data.model.SavedAutomation
import io.github.efrul.ozersheli.engine.AutomationRun
import io.github.efrul.ozersheli.engine.FireOutcome
import io.github.efrul.ozersheli.widgets.WidgetIntents.toScreen

/**
 * A quiet notification after an automation's steps ran (docs/platform/automation.md §1): what they said ("הדלקתי את
 * הפנס"), or that one failed or a condition could not be checked, with the automation as it was confirmed. It is on its
 * own channel, so it can be turned off without turning off reminders.
 */
class AutomationNotifications(private val context: Context) : AutomationNotifier {
    override fun ran(automation: SavedAutomation, run: AutomationRun) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val failed = run.outcome in FAILED
        val title = when {
            failed -> context.getString(R.string.automation_failed)
            else -> run.say.ifBlank { context.getString(R.string.automation_ran) }
        }
        val about = automation.title.ifBlank { automation.nextText.orEmpty() }
        val text = if (failed) listOf(run.say, about).filter { it.isNotBlank() }.joinToString("\n") else about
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
        NotificationManagerCompat.from(context).notify(TAG, automation.id.hashCode(), notification)
    }

    companion object {
        const val CHANNEL = "automations"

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
        }
    }
}

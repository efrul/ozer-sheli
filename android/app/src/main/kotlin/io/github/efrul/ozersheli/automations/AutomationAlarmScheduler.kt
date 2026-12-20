package io.github.efrul.ozersheli.automations

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.core.net.toUri
import java.time.Instant

/**
 * Arms automations with AlarmManager (docs/platform/automation.md §2), as reminders are: exact alarms that fire in Doze
 * when allowed (`USE_EXACT_ALARM`), inexact ones otherwise. One alarm per automation, told apart by its URI.
 */
class AutomationAlarmScheduler(private val context: Context) : AutomationAlarms {
    private val alarms: AlarmManager get() = context.getSystemService(AlarmManager::class.java)

    private fun canScheduleExact(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarms.canScheduleExactAlarms()

    override fun set(id: String, at: Instant) {
        val operation = pendingIntent(id, at)
        val time = at.toEpochMilli()
        try {
            if (canScheduleExact()) {
                alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, time, operation)
            } else {
                alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, time, operation)
            }
        } catch (_: SecurityException) {
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, time, operation)
        }
    }

    override fun cancel(id: String) {
        // An alarm is found by its intent without the extras: the action, the URI and the receiver.
        alarms.cancel(pendingIntent(id, null))
    }

    private fun pendingIntent(id: String, at: Instant?): PendingIntent = PendingIntent.getBroadcast(
        context,
        0,
        AutomationReceiver.intent(context, id, at),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    companion object {
        fun automationUri(id: String): Uri = "ozer://automation/${Uri.encode(id)}".toUri()
    }
}

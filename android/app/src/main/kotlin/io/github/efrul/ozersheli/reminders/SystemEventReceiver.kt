package io.github.efrul.ozersheli.reminders

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import io.github.efrul.ozersheli.OzerApp
import io.github.efrul.ozersheli.automations.AutomationQueue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Re-arms reminders and automations after boot, an app update, or a time / time-zone change (alarms do not survive
 * a reboot, and an automation's next time depends on the clock and the zone). The automations' stored alarms are set
 * again right here; arming each one anew needs the engine, and is left to WorkManager ([AutomationQueue.rearmAll]).
 */
class SystemEventReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action !in HANDLED) return
        val graph = (context.applicationContext as OzerApp).graph
        val pending = goAsync()
        scope.launch {
            try {
                graph.reminderScheduler.rescheduleAll(graph.reminders)
                graph.automationManager.restoreAlarms()
                graph.automationQueue.rearmAll()
            } finally {
                pending.finish()
            }
        }
    }

    private companion object {
        val HANDLED = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            "android.intent.action.LOCKED_BOOT_COMPLETED",
        )
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }
}

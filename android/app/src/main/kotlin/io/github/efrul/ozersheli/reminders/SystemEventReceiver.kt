package io.github.efrul.ozersheli.reminders

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import io.github.efrul.ozersheli.OzerApp
import io.github.efrul.ozersheli.automations.AutomationQueue
import io.github.efrul.ozersheli.builtins.PhoneEvents
import io.github.efrul.ozersheli.surfaces.PhoneIcon
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Re-arms reminders and automations after boot, an app update, or a time / time-zone change (alarms do not survive
 * a reboot, and an automation's next time depends on the clock and the zone). What is stored is set again right here
 * ([AlarmRestorer]), also when the process was running already; arming each automation anew needs the engine, and is
 * left to WorkManager ([AutomationQueue.rearmAll]). An automation that waits for
 * the phone to start up runs after boot. After an update the icons on the phone's home screen are updated too.
 */
class SystemEventReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action !in HANDLED) return
        val graph = (context.applicationContext as OzerApp).graph
        val pending = goAsync()
        scope.launch {
            try {
                graph.alarmRestorer.restore()
                graph.automationQueue.rearmAll()
                if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
                    graph.automationEvents.dispatch(mapOf("watch" to PhoneEvents.BOOT))
                }
                if (intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) PhoneIcon.update(context)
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

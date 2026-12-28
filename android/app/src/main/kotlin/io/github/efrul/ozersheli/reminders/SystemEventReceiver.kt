package io.github.efrul.ozersheli.reminders

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.core.content.edit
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
                if (intent.action == Intent.ACTION_BOOT_COMPLETED && isNewBoot(context)) {
                    graph.automationEvents.dispatch(mapOf("watch" to PhoneEvents.BOOT))
                }
                if (intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) PhoneIcon.update(context)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        private val HANDLED = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            "android.intent.action.LOCKED_BOOT_COMPLETED",
        )
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

        /**
         * Whether the phone started up since this was last asked. From Android 15 an app that was force stopped gets
         * `BOOT_COMPLETED` when it runs again, though the phone was never off.
         */
        internal fun isNewBoot(context: Context): Boolean {
            val count = bootCount(context)
            val seen = context.getSharedPreferences("boot", Context.MODE_PRIVATE)
            if (count >= 0 && seen.getInt("count", -1) == count) return false
            seen.edit { putInt("count", count) }
            return true
        }

        /**
         * What [isNewBoot] starts from when nothing was seen yet: the boot in which the app first runs, after it was
         * installed or updated to a version that asks. Without it the first force stop in that boot is a new one.
         */
        internal fun rememberBoot(context: Context) {
            val seen = context.getSharedPreferences("boot", Context.MODE_PRIVATE)
            if (!seen.contains("count")) seen.edit { putInt("count", bootCount(context)) }
        }

        private fun bootCount(context: Context): Int =
            Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1)
    }
}

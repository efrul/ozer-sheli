package io.github.efrul.ozersheli.automations

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import io.github.efrul.ozersheli.OzerApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.time.Instant

/**
 * An automation's alarm went off: runs it ([AutomationManager.fire]) off the main thread with `goAsync`, which records
 * the run and arms the next time.
 */
class AutomationReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_FIRE) return
        val id = intent.data?.lastPathSegment ?: return
        val armedAt = intent.getLongExtra(EXTRA_AT, -1).takeIf { it >= 0 }?.let(Instant::ofEpochMilli)
        val graph = (context.applicationContext as OzerApp).graph
        val pending = goAsync()
        scope.launch {
            try {
                graph.automationManager.fire(id, armedAt)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_FIRE = "io.github.efrul.ozersheli.automation.FIRE"
        const val EXTRA_AT = "io.github.efrul.ozersheli.extra.AUTOMATION_AT"

        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

        /** The alarm's intent for automation [id], armed for [at]. */
        fun intent(context: Context, id: String, at: Instant?): Intent = Intent(context, AutomationReceiver::class.java)
            .setAction(ACTION_FIRE)
            .setData(AutomationAlarmScheduler.automationUri(id))
            .apply { if (at != null) putExtra(EXTRA_AT, at.toEpochMilli()) }
    }
}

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
 * An automation's alarm went off: hands the run to WorkManager ([AutomationQueue.fire]), since it waits for the engine,
 * which may take longer to build than a broadcast is allowed to last. The run records itself and arms the next time.
 * It also gets the button that cancels steps that wait ([LaterRun]), and the answer to one that asks first.
 */
class AutomationReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.data?.lastPathSegment ?: return
        if (intent.action == ACTION_CANCEL) {
            (context.applicationContext as OzerApp).graph.automationManager.cancelLater(id)
            return
        }
        if (intent.action != ACTION_FIRE) return
        val armedAt = intent.getLongExtra(EXTRA_AT, -1).takeIf { it >= 0 }?.let(Instant::ofEpochMilli)
        val graph = (context.applicationContext as OzerApp).graph
        val pending = goAsync()
        scope.launch {
            try {
                graph.automationQueue.fire(id, armedAt)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_FIRE = "io.github.efrul.ozersheli.automation.FIRE"
        const val ACTION_CANCEL = "io.github.efrul.ozersheli.automation.CANCEL"
        const val EXTRA_AT = "io.github.efrul.ozersheli.extra.AUTOMATION_AT"

        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

        /** The alarm's intent for automation [id], armed for [at]. */
        fun intent(context: Context, id: String, at: Instant?): Intent = Intent(context, AutomationReceiver::class.java)
            .setAction(ACTION_FIRE)
            .setData(AutomationAlarmScheduler.automationUri(id))
            .apply { if (at != null) putExtra(EXTRA_AT, at.toEpochMilli()) }
    }
}

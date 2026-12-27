package io.github.efrul.ozersheli.automations

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutManager
import android.os.Bundle
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import io.github.efrul.ozersheli.OzerApp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.data.model.SavedAutomation
import io.github.efrul.ozersheli.designsystem.icon.ShortcutIcon
import io.github.efrul.ozersheli.executors.AutomationNames
import io.github.efrul.ozersheli.surfaces.pinShortcut
import kotlinx.coroutines.launch

/**
 * Shortcuts on the home screen that run an automation, the manual trigger of docs/platform/automation.md §3: "הוספה
 * למסך הבית" on the automation's page pins one, a tap runs its steps without opening the app ([RunAutomationActivity]),
 * and what they said comes as the notification of a run. A renamed automation renames its shortcut; a deleted one
 * leaves it disabled, saying so.
 */
object AutomationShortcuts {
    /** Whether the launcher takes pinned shortcuts; without it the page does not offer one. */
    fun canPin(context: Context): Boolean = ShortcutManagerCompat.isRequestPinShortcutSupported(context)

    /** Asks the launcher to pin [automation]'s shortcut with [icon]; false when it would not ask. */
    fun pin(context: Context, automation: SavedAutomation, icon: ShortcutIcon): Boolean =
        context.pinShortcut(shortcut(context, automation, icon))

    /**
     * Gives [automation]'s shortcut, when it has one, its name as it is now. The icon that was chosen for it stays:
     * Android changes only what an update has. (`ShortcutManagerCompat` drops one with no icon before Android 11.)
     */
    fun update(context: Context, automation: SavedAutomation) {
        val renamed = info(context, automation).build().toShortcutInfo()
        context.getSystemService(ShortcutManager::class.java)?.updateShortcuts(listOf(renamed))
    }

    /** Disables the shortcut of deleted automation [id]: a tap says it was deleted. */
    fun disable(context: Context, id: String) {
        ShortcutManagerCompat.disableShortcuts(
            context,
            listOf(shortcutId(id)),
            context.getString(R.string.automation_gone),
        )
    }

    /** Lets a pinned shortcut of [id] run again, after [disable]: the automation was put back. */
    fun enable(context: Context, id: String) {
        val key = shortcutId(id)
        val pinned = ShortcutManagerCompat.getShortcuts(context, ShortcutManagerCompat.FLAG_MATCH_PINNED)
        ShortcutManagerCompat.enableShortcuts(context, pinned.filter { it.id == key })
    }

    internal fun shortcutId(id: String) = "automation:$id"

    /** The shortcut that runs [automation], with its name and [icon]. */
    fun shortcut(context: Context, automation: SavedAutomation, icon: ShortcutIcon): ShortcutInfoCompat =
        info(context, automation).setIcon(IconCompat.createWithResource(context, icon.icon)).build()

    private fun info(context: Context, automation: SavedAutomation): ShortcutInfoCompat.Builder {
        val label = AutomationNames.label(automation)
        return ShortcutInfoCompat.Builder(context, shortcutId(automation.id))
            .setShortLabel(label)
            .setLongLabel(label)
            .setIntent(RunAutomationActivity.intent(context, automation.id))
    }
}

/**
 * The target of an automation's shortcut ([AutomationShortcuts]): hands the run to WorkManager, which keeps the process
 * while the steps run, and closes without showing anything. Not exported: the launcher starts a pinned shortcut as
 * this app, so no other app can run an automation through it.
 */
class RunAutomationActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent?.takeIf { it.action == ACTION_RUN }?.getStringExtra(EXTRA_ID)
        val graph = (applicationContext as? OzerApp)?.graph
        if (id != null && graph != null) graph.appScope.launch { graph.automationQueue.runNow(id) }
        finish()
    }

    companion object {
        const val ACTION_RUN = "io.github.efrul.ozersheli.action.RUN_AUTOMATION"
        const val EXTRA_ID = "automation_id"

        fun intent(context: Context, id: String): Intent =
            Intent(context, RunAutomationActivity::class.java).setAction(ACTION_RUN).putExtra(EXTRA_ID, id)
    }
}

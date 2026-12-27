package io.github.efrul.ozersheli.actions

import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.os.Build
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.data.action.Action
import io.github.efrul.ozersheli.data.action.ActionDoes
import io.github.efrul.ozersheli.data.prefs.SettingsRepository
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.surfaces.ActionTile1Service
import io.github.efrul.ozersheli.surfaces.ActionTile2Service
import io.github.efrul.ozersheli.surfaces.ActionTile3Service
import io.github.efrul.ozersheli.surfaces.IconGuess
import io.github.efrul.ozersheli.surfaces.pinShortcut
import io.github.efrul.ozersheli.widgets.WidgetIntents
import kotlinx.coroutines.flow.first

/**
 * Where a personal action is shown besides the dashboard (U45, ADR-0019): one of up to three tiles in Quick Settings,
 * and a shortcut on the home screen. A tile is in the system's list of tiles only while an action is chosen for it.
 * Both open it through the assistant window with only its id ([WidgetIntents.runAction]), as the widget does, and a
 * shortcut to a screen opens the screen.
 */
object ActionPlaces {
    /** The tile services, by slot ([SettingsRepository.actionTiles]). */
    val TILES = listOf(ActionTile1Service::class.java, ActionTile2Service::class.java, ActionTile3Service::class.java)

    /** A screen does not open from a tile (docs/research/direct-actions.md §4): anything else can be one. */
    fun canTile(action: Action): Boolean = action.does !is ActionDoes.OpenScreen

    /** Whether the launcher takes pinned shortcuts; without it the editor does not offer one. */
    fun canPin(context: Context): Boolean = ShortcutManagerCompat.isRequestPinShortcutSupported(context)

    /**
     * Puts action [id] on a tile, in the first free slot, or takes it off. Returns the slot it is on, or null when it is
     * off or every tile is taken. The tile is in the system's list from then on.
     */
    suspend fun AppGraph.setTile(context: Context, id: String, on: Boolean): Int? {
        val tiles = settings.actionTiles.first().toMutableList()
        val now = tiles.indexOf(id).takeIf { it >= 0 }
        val slot = when {
            !on -> {
                if (now != null) tiles[now] = null
                null
            }

            now != null -> now

            else -> tiles.indexOf(null).takeIf { it >= 0 }?.also { tiles[it] = id }
        }
        settings.setActionTiles(tiles)
        sync(context, tiles)
        return slot
    }

    /** The slot of action [id]'s tile, or null. */
    suspend fun AppGraph.tileOf(id: String): Int? = settings.actionTiles.first().indexOf(id).takeIf { it >= 0 }

    /** Whether every tile has an action other than [id]. */
    suspend fun AppGraph.tilesFull(id: String?): Boolean = settings.actionTiles.first().none { it == null || it == id }

    /** Each tile is in the system's list only while an action is chosen for it. */
    fun sync(context: Context, tiles: List<String?>) {
        TILES.forEachIndexed { slot, service ->
            val state = if (tiles.getOrNull(slot) != null) {
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            } else {
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            }
            context.packageManager.setComponentEnabledSetting(
                ComponentName(context, service),
                state,
                PackageManager.DONT_KILL_APP,
            )
        }
    }

    /**
     * Asks the system to add the tile in [slot] to Quick Settings now (Android 13 and later), with [action]'s name and
     * icon. Earlier, the user adds it from the list of tiles, where it now is.
     */
    fun requestAdd(context: Context, slot: Int, action: Action) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val bar = context.getSystemService(StatusBarManager::class.java) ?: return
        runCatching {
            bar.requestAddTileService(
                ComponentName(context, TILES[slot]),
                action.label,
                Icon.createWithResource(context, OzerIcons.byName(action.icon)),
                context.mainExecutor,
            ) {}
        }
    }

    /** Asks the launcher to pin [action]'s shortcut; false when it would not ask. */
    fun pin(context: Context, action: Action): Boolean = context.pinShortcut(shortcut(context, action))

    /** Gives [action]'s shortcut, when it has one, its name and its icon as they are now. */
    fun update(context: Context, action: Action) {
        runCatching { ShortcutManagerCompat.updateShortcuts(context, listOf(shortcut(context, action))) }
    }

    /** Disables the shortcut of deleted action [id]: a tap says it was deleted. */
    fun disable(context: Context, id: String) {
        runCatching {
            ShortcutManagerCompat.disableShortcuts(
                context,
                listOf(shortcutId(id)),
                context.getString(R.string.action_gone),
            )
        }
    }

    /** Whether action [id] already has a shortcut on the home screen. */
    fun isPinned(context: Context, id: String): Boolean = runCatching {
        ShortcutManagerCompat.getShortcuts(context, ShortcutManagerCompat.FLAG_MATCH_PINNED)
            .any { it.id == shortcutId(id) }
    }.getOrDefault(false)

    internal fun shortcutId(id: String) = "action:$id"

    /** The shortcut that runs [action], with its name and its icon. */
    fun shortcut(context: Context, action: Action): ShortcutInfoCompat =
        ShortcutInfoCompat.Builder(context, shortcutId(action.id))
            .setShortLabel(action.label)
            .setLongLabel(action.label)
            .setIcon(IconCompat.createWithResource(context, IconGuess.of(action).icon))
            .setIntent(WidgetIntents.runAction(context, action, WidgetIntents.SOURCE_SHORTCUT))
            .build()
}

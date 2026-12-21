package io.github.efrul.ozersheli.surfaces

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.OzerApp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.actions.runWidgetActionInPlace
import io.github.efrul.ozersheli.data.action.Action
import io.github.efrul.ozersheli.data.action.ActionDoes
import io.github.efrul.ozersheli.data.action.Switch
import io.github.efrul.ozersheli.data.action.SwitchState
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.widgets.WidgetIntents
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * A personal tile in Quick Settings (U45, ADR-0019): the action chosen for slot [slot] in its editor ("הגדרות
 * מהירות"). A switch says its state in a word and turns over in place, as on the widget; anything else, or a switch
 * that only opens its settings, opens the assistant window with the action's id. On a locked phone only the torch
 * runs at once; the rest asks to unlock first.
 */
abstract class ActionTileService(private val slot: Int) : TileService() {
    private var listening: Job? = null
    private var shown: Action? = null

    private val graph: AppGraph? get() = (applicationContext as? OzerApp)?.graph

    override fun onStartListening() {
        super.onStartListening()
        val graph = graph ?: return
        listening?.cancel()
        listening = graph.appScope.launch(Dispatchers.Main.immediate) {
            combine(graph.actions, graph.settings.actionTiles, graph.switchStates()) { actions, tiles, states ->
                val id = tiles.getOrNull(slot)
                actions.firstOrNull { it.id == id } to states
            }.catch { emit(null to emptyMap()) }
                .collect { (action, states) -> show(action, states) }
        }
    }

    override fun onStopListening() {
        listening?.cancel()
        listening = null
        super.onStopListening()
    }

    override fun onClick() {
        super.onClick()
        val action = shown ?: return
        val torch = (action.does as? ActionDoes.Toggle)?.switch == Switch.TORCH
        if (isLocked && !torch) unlockAndRun { run(action) } else run(action)
    }

    private fun run(action: Action) {
        val graph = graph ?: return
        graph.appScope.launch {
            val done = action.does is ActionDoes.Toggle && graph.runWidgetActionInPlace(action.id)
            if (!done) withContext(Dispatchers.Main) { open(action) }
        }
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    private fun open(action: Action) {
        val intent = WidgetIntents.runAction(this, action.id, WidgetIntents.SOURCE_TILE)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val pending = PendingIntent.getActivity(
                this,
                slot,
                intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            startActivityAndCollapse(pending)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }

    private fun show(action: Action?, states: Map<Switch, SwitchState>) {
        shown = action
        val tile = qsTile ?: return
        if (action == null) {
            tile.state = Tile.STATE_UNAVAILABLE
            tile.label = getString(R.string.tile_action_label)
            tile.updateTile()
            return
        }
        val switch = (action.does as? ActionDoes.Toggle)?.switch
        val state = switch?.let { states[it] }
        val word = when {
            state == null -> null
            state.opensSettings -> getString(R.string.action_opens_settings)
            state.on == true -> getString(R.string.action_state_on)
            state.on == false -> getString(R.string.action_state_off)
            else -> null
        }
        tile.label = action.label
        tile.icon = Icon.createWithResource(this, OzerIcons.byName(action.icon))
        tile.state = if (state?.on == true) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) tile.subtitle = word
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) tile.stateDescription = word
        tile.updateTile()
    }
}

/** The first personal tile. */
class ActionTile1Service : ActionTileService(0)

/** The second personal tile. */
class ActionTile2Service : ActionTileService(1)

/** The third personal tile. */
class ActionTile3Service : ActionTileService(2)

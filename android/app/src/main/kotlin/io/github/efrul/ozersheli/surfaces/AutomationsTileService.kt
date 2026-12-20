package io.github.efrul.ozersheli.surfaces

import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.annotation.VisibleForTesting
import io.github.efrul.ozersheli.OzerApp
import io.github.efrul.ozersheli.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

/**
 * Quick-settings tile "אוטומציות": on while the saved automations run, off while they are paused, and a tap pauses all
 * of them or resumes them, as "השהיית כל האוטומציות" on the automations screen and in settings does
 * (docs/platform/automation.md §6). Pausing works on a locked phone; resuming asks to unlock first, since it lets
 * the automations act again.
 */
class AutomationsTileService : TileService() {
    private var listening: Job? = null

    /** What the tile shows: the switch as last read, or as the tap just set it. */
    private var paused = false

    private val switch: PauseSwitch?
        get() = switchForTest ?: (applicationContext as? OzerApp)?.graph?.let { graph ->
            PauseSwitch(graph.settings.automationsPaused, graph.settings::setAutomationsPaused, graph.appScope)
        }

    override fun onStartListening() {
        super.onStartListening()
        val switch = switch ?: return
        listening?.cancel()
        listening = switch.scope.launch(Dispatchers.Main.immediate) { switch.paused.collect(::show) }
    }

    override fun onStopListening() {
        listening?.cancel()
        listening = null
        super.onStopListening()
    }

    override fun onClick() {
        super.onClick()
        val pause = !paused
        if (!pause && isLocked) unlockAndRun { set(pause) } else set(pause)
    }

    private fun set(pause: Boolean) {
        val switch = switch ?: return
        show(pause)
        switch.scope.launch { switch.set(pause) }
    }

    private fun show(paused: Boolean) {
        this.paused = paused
        val tile = qsTile ?: return
        val state = getString(if (paused) R.string.tile_automations_paused else R.string.tile_automations_on)
        tile.state = if (paused) Tile.STATE_INACTIVE else Tile.STATE_ACTIVE
        tile.label = getString(R.string.automations_title)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) tile.subtitle = state
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) tile.stateDescription = state
        tile.updateTile()
    }

    /** The "pause all automations" switch: its value, how to set it, and where setting it runs. */
    class PauseSwitch(val paused: Flow<Boolean>, val set: suspend (Boolean) -> Unit, val scope: CoroutineScope)

    companion object {
        /** The switch tests give the tile in place of the app's. */
        @VisibleForTesting
        var switchForTest: PauseSwitch? = null
    }
}

package io.github.efrul.ozersheli.actions

import io.github.efrul.ozersheli.data.action.Switch
import io.github.efrul.ozersheli.data.action.SwitchState
import io.github.efrul.ozersheli.platform.SwitchStates
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

/**
 * The live state of the switches that actions turn over (ADR-0019, "מצב חי לכל מתג"): on, off, or unknown, and whether
 * a tap can switch it at all or opens its settings. Read on demand; [observe] reads again on every tick, when the
 * torch changes, and after a run ([changed]).
 *
 * [torchOn] is null when the phone has no flash. [direct] says whether the device switches can be switched from the
 * app: with root actions turned on and `su` there (ADR-0017); without, Android lets the app only open their panel.
 */
class ActionStates(
    private val switches: SwitchStates,
    private val torchOn: () -> Boolean?,
    private val torchChanges: Flow<Boolean>,
    private val direct: suspend () -> Boolean,
) {
    private val runs = MutableStateFlow(0)

    /** A switch may have changed: an action ran. */
    fun changed() = runs.update { it + 1 }

    suspend fun read(switch: Switch): SwitchState = when (switch) {
        Switch.TORCH -> SwitchState(torchOn())

        else -> {
            val setting = switch.setting ?: return SwitchState(null)
            SwitchState(switches.isOn(setting), opensSettings = !direct())
        }
    }

    suspend fun readAll(): Map<Switch, SwitchState> = Switch.entries.associateWith { read(it) }

    /** Every switch's state, again on each of [ticks], when the torch changes and after a run. */
    fun observe(ticks: Flow<Unit>): Flow<Map<Switch, SwitchState>> =
        combine(ticks, torchChanges, runs) { _, _, _ -> }.map { readAll() }.distinctUntilChanged()
}

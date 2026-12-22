package io.github.efrul.ozersheli.ui.updates

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.data.prefs.UpdateChannel
import io.github.efrul.ozersheli.data.prefs.UpdateMode
import io.github.efrul.ozersheli.ui.packs.PackInstaller
import io.github.efrul.ozersheli.updates.AppUpdateStatus
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** The "עדכונים" screen: checks once each time it opens (docs/platform/updates.md §4). */
class UpdatesViewModel(private val graph: AppGraph) : ViewModel() {
    private val manager = graph.updates

    /** Updates the packs; one that needs the user's review is in its `ui`, as a file is. */
    val installer = PackInstaller(graph, viewModelScope)

    val state: StateFlow<UpdatesUiState> = combine(graph.settings.updates, manager.state) { settings, updates ->
        UpdatesUiState(version = manager.currentVersion, settings = settings, updates = updates)
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        UpdatesUiState(version = manager.currentVersion, updates = manager.state.value),
    )

    init {
        // A ViewModel lives as long as the screen, so a rotation does not check again. "Off" requests nothing.
        manager.checkInBackground()
    }

    fun checkNow() {
        manager.checkInBackground()
    }

    fun download(force: Boolean) {
        viewModelScope.launch { manager.downloadApp(force) }
    }

    /**
     * Installs with the system's confirmation (the user is looking, and the system's dialog says when it is done),
     * downloading first when needed. Also what "הקישו להתקנה" opens.
     */
    fun installApp() {
        viewModelScope.launch {
            if (manager.downloadApp(force = true) == AppUpdateStatus.Ready) {
                manager.installApp(interactive = true, allowSilent = false)
            }
        }
    }

    fun updatePack(id: String) = installer.update(listOf(id))

    fun setMode(mode: UpdateMode) {
        viewModelScope.launch {
            graph.settings.setUpdateMode(mode)
            if (mode != UpdateMode.OFF) manager.check()
        }
    }

    fun setChannel(channel: UpdateChannel) {
        viewModelScope.launch {
            graph.settings.setUpdateChannel(channel)
            manager.check()
        }
    }

    fun setWifiOnly(wifiOnly: Boolean) {
        viewModelScope.launch { graph.settings.setUpdateWifiOnly(wifiOnly) }
    }

    fun setSource(url: String?) {
        viewModelScope.launch {
            val before = graph.settings.updates.first().sourceUrl
            graph.settings.setUpdateSource(url)
            if (graph.settings.updates.first().sourceUrl != before) manager.check()
        }
    }
}

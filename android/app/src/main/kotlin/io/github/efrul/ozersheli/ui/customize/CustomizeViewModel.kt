package io.github.efrul.ozersheli.ui.customize

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.efrul.ozersheli.data.prefs.DarkMode
import io.github.efrul.ozersheli.data.prefs.SettingsRepository
import io.github.efrul.ozersheli.designsystem.theme.PresetId
import io.github.efrul.ozersheli.designsystem.theme.ShapeFamily
import kotlinx.coroutines.launch

/** Saves appearance choices; the app theme follows the saved settings, so every change shows at once. */
class CustomizeViewModel(private val settings: SettingsRepository) : ViewModel() {
    /** A preset is a bundle, so picking one also drops a shape family chosen for the previous preset. */
    fun setPreset(id: PresetId) {
        viewModelScope.launch {
            settings.setPreset(id.name)
            settings.setShapeFamily(null)
        }
    }

    fun setShapes(family: ShapeFamily) {
        viewModelScope.launch { settings.setShapeFamily(family.name) }
    }

    fun setDarkMode(mode: DarkMode) {
        viewModelScope.launch { settings.setDarkMode(mode) }
    }
}

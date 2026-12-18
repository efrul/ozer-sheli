package io.github.efrul.ozersheli.ui.customize

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.efrul.ozersheli.data.prefs.AddressForm
import io.github.efrul.ozersheli.data.prefs.DarkMode
import io.github.efrul.ozersheli.data.prefs.HomeSection
import io.github.efrul.ozersheli.data.prefs.SettingsRepository
import io.github.efrul.ozersheli.designsystem.theme.ColorSource
import io.github.efrul.ozersheli.designsystem.theme.ContrastLevel
import io.github.efrul.ozersheli.designsystem.theme.FontChoice
import io.github.efrul.ozersheli.designsystem.theme.PresetId
import io.github.efrul.ozersheli.designsystem.theme.ShapeFamily
import io.github.efrul.ozersheli.designsystem.theme.SpacingDensity
import kotlinx.coroutines.launch

/** Saves appearance choices; the app theme follows the saved settings, so every change shows at once. */
class CustomizeViewModel(private val settings: SettingsRepository) : ViewModel() {
    /** A preset is a bundle, so picking one also drops what was changed on top of the previous preset. */
    fun setPreset(id: PresetId) {
        viewModelScope.launch { settings.setPreset(id.name) }
    }

    /** The wallpaper, or the color chosen before (the preset's until one is chosen). */
    fun setColorSource(source: ColorSource) {
        viewModelScope.launch { settings.setColor(source.name) }
    }

    /** A swatch or the hue picker: the color, and the colors switched to it from the wallpaper. */
    fun setSeed(argb: Int) {
        viewModelScope.launch { settings.setColor(ColorSource.SEED.name, argb) }
    }

    fun setContrast(level: ContrastLevel) {
        viewModelScope.launch { settings.setContrast(level.name) }
    }

    fun setFont(font: FontChoice) {
        viewModelScope.launch { settings.setFont(font.name) }
    }

    fun setDensity(density: SpacingDensity) {
        viewModelScope.launch { settings.setDensity(density.name) }
    }

    fun setReducedMotion(reduced: Boolean) {
        viewModelScope.launch { settings.setReducedMotion(reduced) }
    }

    fun setHomeOrder(order: List<HomeSection>) {
        viewModelScope.launch { settings.setHomeOrder(order) }
    }

    fun setHomeSectionShown(section: HomeSection, shown: Boolean) {
        viewModelScope.launch { settings.setHomeSectionShown(section, shown) }
    }

    fun setAddressForm(form: AddressForm) {
        viewModelScope.launch { settings.setAddressForm(form) }
    }

    fun setShapes(family: ShapeFamily) {
        viewModelScope.launch { settings.setShapeFamily(family.name) }
    }

    fun setDarkMode(mode: DarkMode) {
        viewModelScope.launch { settings.setDarkMode(mode) }
    }
}

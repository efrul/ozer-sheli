package io.github.efrul.ozersheli.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import io.github.efrul.ozersheli.data.prefs.AppearanceSettings
import io.github.efrul.ozersheli.data.prefs.DarkMode
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.designsystem.theme.StylePreset
import io.github.efrul.ozersheli.designsystem.theme.StylePresets

/**
 * The saved appearance (a preset, what was changed on top of it, and light or dark) applied to [OzerTheme], and the
 * form of address for [addressedString].
 */
@Composable
fun OzerAppTheme(appearance: AppearanceSettings, content: @Composable () -> Unit) {
    val dark = when (appearance.darkMode) {
        DarkMode.SYSTEM -> isSystemInDarkTheme()
        DarkMode.LIGHT -> false
        DarkMode.DARK -> true
    }
    OzerTheme(preset = appearance.toPreset(), darkTheme = dark) {
        CompositionLocalProvider(LocalAddressForm provides appearance.addressForm, content = content)
    }
}

/** The chosen preset with the user's changes on top of it ([StylePresets.customized]). */
fun AppearanceSettings.toPreset(): StylePreset =
    StylePresets.customized(presetId, shapeFamily, colorSource, seedColor, contrast, font, density, reducedMotion)

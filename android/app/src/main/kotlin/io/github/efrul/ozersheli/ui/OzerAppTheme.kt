package io.github.efrul.ozersheli.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import io.github.efrul.ozersheli.data.prefs.AppearanceSettings
import io.github.efrul.ozersheli.data.prefs.DarkMode
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.designsystem.theme.ShapeFamily
import io.github.efrul.ozersheli.designsystem.theme.StylePreset
import io.github.efrul.ozersheli.designsystem.theme.StylePresets

/** The saved appearance (preset, shape override, dark mode) applied to [OzerTheme]. Changes apply live. */
@Composable
fun OzerAppTheme(appearance: AppearanceSettings, content: @Composable () -> Unit) {
    val preset = StylePresets.byName(appearance.presetId)
    val dark = when (appearance.darkMode) {
        DarkMode.SYSTEM -> isSystemInDarkTheme()
        DarkMode.LIGHT -> false
        DarkMode.DARK -> true
    }
    OzerTheme(
        preset = preset,
        shapeFamily = appearance.shapeFamilyOr(preset),
        darkTheme = dark,
        seedColor = appearance.seedColor,
        content = content,
    )
}

fun AppearanceSettings.shapeFamilyOr(preset: StylePreset): ShapeFamily =
    shapeFamily?.let { name -> ShapeFamily.entries.firstOrNull { it.name == name } } ?: preset.shapes

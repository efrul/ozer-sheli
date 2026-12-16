package io.github.efrul.ozersheli.widgets

import android.os.Build
import androidx.compose.runtime.Composable
import androidx.glance.GlanceTheme
import androidx.glance.material3.ColorProviders
import io.github.efrul.ozersheli.designsystem.theme.OzerColors
import io.github.efrul.ozersheli.designsystem.theme.StylePresets

/**
 * Widget colors: the wallpaper (dynamic) scheme on Android 12+, otherwise the "dynamic" preset's seed, so widgets
 * match the app (docs/design/widgets.md).
 */
@Composable
internal fun OzerGlanceTheme(content: @Composable () -> Unit) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        GlanceTheme(content = content)
    } else {
        GlanceTheme(colors = fallbackColors, content = content)
    }
}

private val fallbackColors by lazy {
    val preset = StylePresets.Dynamic
    ColorProviders(
        light = OzerColors.colorScheme(preset.seed, preset.variant, dark = false),
        dark = OzerColors.colorScheme(preset.seed, preset.variant, dark = true),
    )
}

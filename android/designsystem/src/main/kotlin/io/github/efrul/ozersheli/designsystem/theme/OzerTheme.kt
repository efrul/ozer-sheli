package io.github.efrul.ozersheli.designsystem.theme

import android.app.UiModeManager
import android.content.Context
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.content.getSystemService

/** Spacing tokens for the preset's density (4dp grid, 16dp screen margins on phones). */
@Immutable
data class OzerSpacing(val screen: Dp, val section: Dp, val item: Dp, val listItemMinHeight: Dp)

fun ozerSpacing(density: SpacingDensity): OzerSpacing = when (density) {
    SpacingDensity.COMPACT -> OzerSpacing(screen = 16.dp, section = 16.dp, item = 6.dp, listItemMinHeight = 48.dp)
    SpacingDensity.DEFAULT -> OzerSpacing(screen = 16.dp, section = 24.dp, item = 8.dp, listItemMinHeight = 56.dp)
    SpacingDensity.SPACIOUS -> OzerSpacing(screen = 20.dp, section = 28.dp, item = 12.dp, listItemMinHeight = 64.dp)
}

val LocalOzerShapes = staticCompositionLocalOf { ozerShapes(ShapeFamily.ROUNDED) }
val LocalOzerSpacing = staticCompositionLocalOf { ozerSpacing(SpacingDensity.DEFAULT) }
val LocalNoteTints = staticCompositionLocalOf<List<NoteTint>> { emptyList() }
val LocalStylePreset = staticCompositionLocalOf { StylePresets.Dynamic }

/** The contrast level the color scheme was built with: the preset's, the system's or the user's. */
val LocalOzerContrast = staticCompositionLocalOf { 0.0 }

/** True when looping animations (wave, glow, loading morph) must be replaced by short fades. */
val LocalReducedMotion = staticCompositionLocalOf { false }

/** Accessors for the Ozer-specific theme values, next to [MaterialTheme]. */
object OzerTheme {
    val shapes: OzerShapes
        @Composable @ReadOnlyComposable
        get() = LocalOzerShapes.current
    val spacing: OzerSpacing
        @Composable @ReadOnlyComposable
        get() = LocalOzerSpacing.current
    val noteTints: List<NoteTint>
        @Composable @ReadOnlyComposable
        get() = LocalNoteTints.current
    val preset: StylePreset
        @Composable @ReadOnlyComposable
        get() = LocalStylePreset.current
    val reducedMotion: Boolean
        @Composable @ReadOnlyComposable
        get() = LocalReducedMotion.current
    val contrast: Double
        @Composable @ReadOnlyComposable
        get() = LocalOzerContrast.current

    /** The tint stored with a note, or the neutral one. */
    @Composable
    @ReadOnlyComposable
    fun noteTint(id: String?): NoteTint {
        val tints = LocalNoteTints.current
        return tints.firstOrNull { it.id == id } ?: tints.last()
    }
}

/**
 * The app theme: M3 Expressive ([MaterialExpressiveTheme]) with one of the style presets.
 *
 * @param preset the style preset (colors, font, shapes, density, motion), with the user's changes on top of it
 *   ([StylePresets.customized]).
 * @param shapeFamily user override of the preset's shape family.
 * @param darkTheme dark mode; presets with [StylePreset.forceDark] are always dark.
 * @param dynamicColor use wallpaper colors on Android 12+ for wallpaper-based presets. Screenshot tests pass
 *   `false`, so the preset's seed is used and results are deterministic.
 * @param layoutDirection the app is Hebrew-first, so layouts are RTL by default (docs/design/README.md §1).
 */
@Composable
fun OzerTheme(
    preset: StylePreset = StylePresets.Dynamic,
    shapeFamily: ShapeFamily = preset.shapes,
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = preset.source == ColorSource.WALLPAPER,
    layoutDirection: LayoutDirection = LayoutDirection.Rtl,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val inPreview = LocalInspectionMode.current
    val dark = darkTheme || preset.forceDark
    val useWallpaper = dynamicColor && !inPreview && preset.source == ColorSource.WALLPAPER &&
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val contrast = if (preset.systemContrast && !inPreview) {
        maxOf(preset.contrast, systemContrast(context))
    } else {
        preset.contrast
    }

    val seed = if (useWallpaper) wallpaperSeed(context) ?: preset.seed else preset.seed
    val colorScheme: ColorScheme = remember(preset, dark, useWallpaper, seed, contrast) {
        if (useWallpaper && preset.id == PresetId.DYNAMIC) {
            // The system scheme matches the launcher and system UI exactly.
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        } else {
            OzerColors.colorScheme(seed, preset.variant, dark, contrast, preset.oled)
        }
    }
    val noteTints = remember(colorScheme, seed, preset, dark, contrast) {
        OzerColors.noteTints(colorScheme, seed, preset.variant, dark, contrast, preset.oled)
    }
    val reducedMotion = preset.motion == MotionStyle.REDUCED || (!inPreview && animationsDisabled(context))
    val motionScheme = when (preset.motion) {
        MotionStyle.EXPRESSIVE -> MotionScheme.expressive()
        MotionStyle.STANDARD, MotionStyle.REDUCED -> MotionScheme.standard()
    }
    val typography = remember(preset.font, preset.minWeight) { ozerTypography(preset.font, preset.minWeight) }
    val shapes = remember(shapeFamily) { ozerShapes(shapeFamily) }
    val m3Shapes = remember(shapeFamily) { materialShapes(shapeFamily) }

    CompositionLocalProvider(
        LocalLayoutDirection provides layoutDirection,
        LocalOzerShapes provides shapes,
        LocalOzerSpacing provides ozerSpacing(preset.spacing),
        LocalNoteTints provides noteTints,
        LocalStylePreset provides preset,
        LocalReducedMotion provides reducedMotion,
        LocalOzerContrast provides contrast,
    ) {
        MaterialExpressiveTheme(
            colorScheme = colorScheme,
            motionScheme = motionScheme,
            shapes = m3Shapes,
            typography = typography,
            content = content,
        )
    }
}

/**
 * The wallpaper-derived key color on Android 12+: tone 50 of the system accent palette. Presets other than
 * "dynamic" feed it into their own variant (expressive, neutral…), so they still follow the wallpaper.
 */
private fun wallpaperSeed(context: Context): Int? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
    runCatching { context.getColor(android.R.color.system_accent1_500) }.getOrNull()
} else {
    null
}

/** System contrast setting (Android 14+), -1..1. */
private fun systemContrast(context: Context): Double = if (Build.VERSION.SDK_INT >=
    Build.VERSION_CODES.UPSIDE_DOWN_CAKE
) {
    runCatching { context.getSystemService<UiModeManager>()?.contrast?.toDouble() ?: 0.0 }.getOrDefault(0.0)
} else {
    0.0
}

private fun animationsDisabled(context: Context): Boolean = runCatching {
    Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
}.getOrDefault(false)

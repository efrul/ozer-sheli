package io.github.efrul.ozersheli.widgets.style

import android.app.WallpaperColors
import android.app.WallpaperManager
import android.content.Context
import android.os.Build
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.glance.GlanceTheme
import androidx.glance.LocalContext
import androidx.glance.color.ColorProviders
import androidx.glance.unit.ColorProvider
import io.github.efrul.ozersheli.data.prefs.AppearanceSettings
import io.github.efrul.ozersheli.data.prefs.DarkMode
import io.github.efrul.ozersheli.designsystem.theme.ColorSource
import io.github.efrul.ozersheli.designsystem.theme.NoteTint
import io.github.efrul.ozersheli.designsystem.theme.OzerColors
import io.github.efrul.ozersheli.designsystem.theme.PresetId
import io.github.efrul.ozersheli.designsystem.theme.StylePreset
import io.github.efrul.ozersheli.designsystem.theme.StylePresets
import io.github.efrul.ozersheli.widgets.config.WidgetSettings
import io.github.efrul.ozersheli.widgets.config.WidgetStyle
import androidx.glance.color.ColorProvider as dayNight
import androidx.glance.material3.ColorProviders as m3ColorProviders

/** A color role and the alpha it is drawn at. Widgets tint white drawables with [color] (docs/design/widgets.md). */
@Immutable
internal data class Tone(val color: ColorProvider, val alpha: Float = 1f)

/** A fill and what is written on it. */
@Immutable
internal data class Fill(val tone: Tone, val content: ColorProvider)

/** The marks of a day, as on the calendar: our events, the phone's, and reminders. */
@Immutable
internal data class MarkColors(val event: ColorProvider, val device: ColorProvider, val reminder: ColorProvider)

/**
 * The colors of one widget instance, resolved from its [WidgetStyle]. Providers keep their day and night values,
 * so a widget follows the system's dark mode without being redrawn.
 *
 * @property background the widget's fill, or its outline in [WidgetStyle.OUTLINE].
 * @property accent what stands out most (the mic, today, a switch that is on); [onAccent] is what is written on it.
 * @property item rows and buttons inside the widget; [onItem] is their text, [onItemAccent] what stands out in them (a
 *   checked box, a time) and [urgent] a time that has passed.
 * @property highlight the row that matters now (the next time, the next thing to do), and "+", as in the app.
 * @property quiet an area that only gathers what is in it: the title of a month, the column of Shabbat.
 * @property holiday a holiday in the month.
 * @property dynamicColors the colors are the system's resource colors (Android 12+), which some Glance parts
 *   (check boxes) only accept through their defaults.
 */
@Immutable
internal class WidgetPalette(
    val style: WidgetStyle,
    val colors: ColorProviders,
    val background: Tone,
    val content: ColorProvider,
    val contentVariant: ColorProvider,
    val accent: ColorProvider,
    val onAccent: ColorProvider,
    val item: Tone,
    val onItem: ColorProvider,
    val onItemVariant: ColorProvider,
    val urgent: ColorProvider,
    val highlight: Fill,
    val quiet: Tone,
    val holiday: Fill,
    val marks: MarkColors,
    val onItemAccent: ColorProvider,
    private val containers: List<Fill>,
    val dynamicColors: Boolean = false,
) {
    val outline: Boolean get() = style == WidgetStyle.OUTLINE

    /** The [index]-th container of an icon or of a row that stands out; they cycle. */
    fun container(index: Int): Fill = containers[Math.floorMod(index, containers.size)]

    companion object {
        /**
         * The palette of [style] over [colors]. [transparentAlpha] is the transparent style's opacity, already raised
         * to the contrast floor; [outlineText] is the outline style's text color, chosen by the wallpaper.
         */
        fun of(
            style: WidgetStyle,
            colors: ColorProviders,
            transparentAlpha: Float,
            outlineText: Color,
            dynamicColors: Boolean = false,
        ): WidgetPalette {
            val roles = listOf(
                Fill(Tone(colors.primaryContainer), colors.onPrimaryContainer),
                Fill(Tone(colors.tertiaryContainer), colors.onTertiaryContainer),
                Fill(Tone(colors.secondaryContainer), colors.onSecondaryContainer),
            )
            val marks = MarkColors(event = colors.primary, device = colors.secondary, reminder = colors.tertiary)
            return when (style) {
                WidgetStyle.SYSTEM, WidgetStyle.APP -> WidgetPalette(
                    style = style,
                    colors = colors,
                    background = Tone(colors.widgetBackground),
                    content = colors.onSurface,
                    contentVariant = colors.onSurfaceVariant,
                    accent = colors.primary,
                    onAccent = colors.onPrimary,
                    item = Tone(colors.surface, ITEM_ALPHA),
                    onItem = colors.onSurface,
                    onItemVariant = colors.onSurfaceVariant,
                    urgent = colors.error,
                    highlight = roles[0],
                    quiet = Tone(colors.surface, ITEM_ALPHA),
                    holiday = roles[1],
                    marks = marks,
                    onItemAccent = colors.primary,
                    containers = roles,
                    dynamicColors = dynamicColors,
                )

                WidgetStyle.TONAL -> WidgetPalette(
                    style = style,
                    colors = colors,
                    background = Tone(colors.primaryContainer),
                    content = colors.onPrimaryContainer,
                    contentVariant = colors.onPrimaryContainer,
                    accent = colors.primary,
                    onAccent = colors.onPrimary,
                    item = Tone(colors.surface),
                    onItem = colors.onSurface,
                    onItemVariant = colors.onSurfaceVariant,
                    urgent = colors.error,
                    highlight = Fill(Tone(colors.primary), colors.onPrimary),
                    quiet = Tone(colors.surface, TONAL_QUIET_ALPHA),
                    holiday = roles[1],
                    marks = marks,
                    onItemAccent = colors.primary,
                    containers = listOf(Fill(Tone(colors.surface), colors.primary)),
                    dynamicColors = dynamicColors,
                )

                WidgetStyle.VIVID -> WidgetPalette(
                    style = style,
                    colors = colors,
                    background = Tone(colors.primary),
                    content = colors.onPrimary,
                    contentVariant = colors.onPrimary,
                    accent = colors.onPrimary,
                    onAccent = colors.primary,
                    item = Tone(colors.primaryContainer),
                    onItem = colors.onPrimaryContainer,
                    onItemVariant = colors.onPrimaryContainer,
                    urgent = colors.error,
                    highlight = Fill(Tone(colors.onPrimary), colors.primary),
                    quiet = Tone(colors.onPrimary, VIVID_QUIET_ALPHA),
                    holiday = Fill(Tone(colors.primaryContainer), colors.onPrimaryContainer),
                    marks = MarkColors(colors.onPrimary, colors.onPrimary, colors.onPrimary),
                    onItemAccent = colors.onPrimaryContainer,
                    containers = listOf(Fill(Tone(colors.primaryContainer), colors.onPrimaryContainer)),
                    dynamicColors = dynamicColors,
                )

                // Secondary text keeps onSurface: the contrast floor is computed for it.
                WidgetStyle.TRANSPARENT -> WidgetPalette(
                    style = style,
                    colors = colors,
                    background = Tone(colors.surface, transparentAlpha),
                    content = colors.onSurface,
                    contentVariant = colors.onSurface,
                    accent = colors.primary,
                    onAccent = colors.onPrimary,
                    item = Tone(colors.surface, TRANSPARENT_ITEM_ALPHA),
                    onItem = colors.onSurface,
                    onItemVariant = colors.onSurface,
                    urgent = colors.error,
                    highlight = roles[0],
                    quiet = Tone(colors.surface, TRANSPARENT_ITEM_ALPHA),
                    holiday = roles[1],
                    marks = marks,
                    onItemAccent = colors.primary,
                    containers = roles,
                    dynamicColors = dynamicColors,
                )

                WidgetStyle.OUTLINE -> {
                    val text = ColorProvider(outlineText)
                    val onText = ColorProvider(if (outlineText.isLight()) OUTLINE_DARK_TEXT else Color.White)
                    WidgetPalette(
                        style = style,
                        colors = colors,
                        background = Tone(text, OUTLINE_STROKE_ALPHA),
                        content = text,
                        contentVariant = text,
                        accent = text,
                        onAccent = onText,
                        item = Tone(text, OUTLINE_ITEM_ALPHA),
                        onItem = text,
                        onItemVariant = text,
                        urgent = text,
                        highlight = Fill(Tone(text), onText),
                        quiet = Tone(text, OUTLINE_ITEM_ALPHA),
                        holiday = Fill(Tone(text, OUTLINE_HOLIDAY_ALPHA), text),
                        marks = MarkColors(text, text, text),
                        onItemAccent = text,
                        containers = listOf(Fill(Tone(text, OUTLINE_CONTAINER_ALPHA), text)),
                    )
                }
            }
        }

        private const val ITEM_ALPHA = 0.85f
        private const val TONAL_QUIET_ALPHA = 0.55f
        private const val VIVID_QUIET_ALPHA = 0.14f
        private const val TRANSPARENT_ITEM_ALPHA = 0.6f
        private const val OUTLINE_STROKE_ALPHA = 0.85f
        private const val OUTLINE_ITEM_ALPHA = 0.14f
        private const val OUTLINE_CONTAINER_ALPHA = 0.18f
        private const val OUTLINE_HOLIDAY_ALPHA = 0.26f
    }
}

/** Near-black text of the outline style on light wallpapers. */
internal val OUTLINE_DARK_TEXT = Color(0xFF1B1B1F)

private fun Color.isLight(): Boolean = OzerColors.luminance(toArgb()) > 0.5

internal val LocalWidgetPalette = staticCompositionLocalOf<WidgetPalette?> { null }

/** The palette of the enclosing [WidgetTheme]. */
internal val widgetPalette: WidgetPalette
    @Composable get() = checkNotNull(LocalWidgetPalette.current) { "Widget content must be inside WidgetTheme" }

/**
 * Applies an instance's style: [GlanceTheme] colors (the wallpaper's, or the app's for [WidgetStyle.APP]) and the
 * [WidgetPalette] the widget parts read.
 */
@Composable
internal fun WidgetTheme(settings: WidgetSettings, appearance: AppearanceSettings, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val colors = if (settings.style == WidgetStyle.APP) {
        remember(appearance) { appColorProviders(context, appearance) }
    } else {
        systemColorProviders()
    }
    val palette = remember(settings.style, settings.opacity, colors) {
        val wallpaper = when (settings.style) {
            WidgetStyle.TRANSPARENT, WidgetStyle.OUTLINE -> WallpaperTone.read(context)
            else -> WallpaperTone.Unknown
        }
        val floor = if (settings.style == WidgetStyle.TRANSPARENT) transparentFloor(context, wallpaper) else 0
        WidgetPalette.of(
            style = settings.style,
            colors = colors,
            transparentAlpha = maxOf(settings.opacity, floor) / 100f,
            outlineText = wallpaper.outlineText,
            dynamicColors = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && settings.style != WidgetStyle.APP,
        )
    }
    GlanceTheme(colors = colors) {
        CompositionLocalProvider(LocalWidgetPalette provides palette, content = content)
    }
}

/**
 * The wallpaper's colors on Android 12+ (resource colors, so they follow wallpaper changes without a redraw);
 * before that, the "dynamic" preset's seed, so widgets still match the app.
 */
@Composable
internal fun systemColorProviders(): ColorProviders =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) GlanceTheme.colors else fallbackColors

private val fallbackSchemes by lazy {
    val preset = StylePresets.Dynamic
    OzerColors.colorScheme(preset.seed, preset.variant, dark = false) to
        OzerColors.colorScheme(preset.seed, preset.variant, dark = true)
}

private val fallbackColors by lazy { m3ColorProviders(light = fallbackSchemes.first, dark = fallbackSchemes.second) }

/** The light and dark schemes behind [systemColorProviders], as concrete colors (for contrast math). */
internal fun systemSchemes(context: Context): Pair<ColorScheme, ColorScheme> =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        dynamicLightColorScheme(context) to dynamicDarkColorScheme(context)
    } else {
        fallbackSchemes
    }

/** The app's preset with what the user changed on top of it (colors, contrast, shapes), as the app applies it. */
internal fun AppearanceSettings.stylePreset(): StylePreset =
    StylePresets.customized(presetId, shapeFamily, colorSource, seedColor, contrast, font, density, reducedMotion)

/** The light and dark color schemes of the style chosen in the app, as `OzerTheme` builds them. */
internal fun appSchemes(context: Context, appearance: AppearanceSettings): Pair<ColorScheme, ColorScheme> {
    val preset = appearance.stylePreset()
    val dynamic = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && preset.source == ColorSource.WALLPAPER
    val seed = wallpaperSeed(context).takeIf { dynamic } ?: preset.seed
    fun scheme(dark: Boolean): ColorScheme = if (dynamic && preset.id == PresetId.DYNAMIC) {
        if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    } else {
        OzerColors.colorScheme(seed, preset.variant, dark, preset.contrast, preset.oled)
    }
    val alwaysDark = preset.forceDark || appearance.darkMode == DarkMode.DARK
    val alwaysLight = !preset.forceDark && appearance.darkMode == DarkMode.LIGHT
    return scheme(dark = alwaysDark) to scheme(dark = !alwaysLight)
}

/** The app style's colors. They are fixed values, so a widget in this style follows a new wallpaper on redraw. */
internal fun appColorProviders(context: Context, appearance: AppearanceSettings): ColorProviders {
    val (light, dark) = appSchemes(context, appearance)
    return m3ColorProviders(light = light, dark = dark)
}

/** The note tints of the app's style, light and dark, so a note looks the same on the home screen as in the app. */
internal fun appNoteTints(context: Context, appearance: AppearanceSettings): Pair<List<NoteTint>, List<NoteTint>> {
    val preset = appearance.stylePreset()
    val dynamic = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && preset.source == ColorSource.WALLPAPER
    val seed = wallpaperSeed(context).takeIf { dynamic } ?: preset.seed
    val (light, dark) = appSchemes(context, appearance)
    fun tints(scheme: ColorScheme, isDark: Boolean) =
        OzerColors.noteTints(scheme, seed, preset.variant, isDark, preset.contrast, preset.oled)
    return tints(light, isDark = light.isDark()) to tints(dark, isDark = dark.isDark())
}

/** A note tint as a day/night provider pair (container, content); unknown ids get the neutral tint. */
internal fun noteTone(tints: Pair<List<NoteTint>, List<NoteTint>>, id: String?): Pair<ColorProvider, ColorProvider> {
    val day = tints.first.firstOrNull { it.id == id } ?: tints.first.last()
    val night = tints.second.firstOrNull { it.id == id } ?: tints.second.last()
    return dayNight(day.container, night.container) to dayNight(day.content, night.content)
}

private fun ColorScheme.isDark(): Boolean = OzerColors.luminance(surface.toArgb()) < 0.5

/** Tone 50 of the system accent palette on Android 12+, as the app's theme uses it. */
private fun wallpaperSeed(context: Context): Int? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
    runCatching { context.getColor(android.R.color.system_accent1_500) }.getOrNull()
} else {
    null
}

/**
 * What is known about the wallpaper behind the widgets: its main colors and whether dark text reads well on it
 * (Android 8.1+, no permission needed).
 */
internal data class WallpaperTone(val colors: List<Int>, val darkText: Boolean?) {
    /** The outline style's text: dark on light wallpapers, otherwise (and when nothing is known) white. */
    val outlineText: Color get() = if (darkText == true) OUTLINE_DARK_TEXT else Color.White

    companion object {
        val Unknown = WallpaperTone(emptyList(), null)

        fun read(context: Context): WallpaperTone {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O_MR1) return Unknown
            val colors = runCatching {
                WallpaperManager.getInstance(context).getWallpaperColors(WallpaperManager.FLAG_SYSTEM)
            }.getOrNull() ?: return Unknown
            val main = listOfNotNull(colors.primaryColor, colors.secondaryColor, colors.tertiaryColor).map {
                it.toArgb()
            }
            val darkText = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                colors.colorHints and WallpaperColors.HINT_SUPPORTS_DARK_TEXT != 0
            } else {
                OzerColors.luminance(main.first()) > LIGHT_WALLPAPER
            }
            return WallpaperTone(main, darkText)
        }

        private const val LIGHT_WALLPAPER = 0.4
    }
}

/**
 * The transparent style's lowest opacity (0..100): the surface must keep `onSurface` text at 4.5:1 over the
 * wallpaper, in light and in dark mode. Without the wallpaper's colors it assumes black and white behind; with them
 * it adds a margin, because a photo has more colors than its three main ones.
 */
internal fun transparentFloor(context: Context, wallpaper: WallpaperTone): Int {
    val behind = wallpaper.colors.ifEmpty { listOf(BLACK, WHITE) }
    val margin = if (wallpaper.colors.isEmpty()) 0 else WALLPAPER_MARGIN
    val (light, dark) = systemSchemes(context)
    val floor = listOf(light, dark).maxOf { scheme ->
        Contrast.opacityFloor(surface = scheme.surface.toArgb(), text = scheme.onSurface.toArgb(), behind = behind)
    }
    return (floor + margin).coerceAtMost(100)
}

private const val BLACK = 0xFF000000.toInt()
private const val WHITE = 0xFFFFFFFF.toInt()
private const val WALLPAPER_MARGIN = 10

/** Contrast math for the transparent style, kept pure so it is unit-tested. */
internal object Contrast {
    const val MIN_RATIO = 4.5

    /** [top] drawn at [alpha] over [bottom], per sRGB channel, as the launcher composites it. */
    fun blend(top: Int, bottom: Int, alpha: Double): Int {
        fun channel(shift: Int): Int {
            val t = (top shr shift) and 0xFF
            val b = (bottom shr shift) and 0xFF
            return Math.round(t * alpha + b * (1 - alpha)).toInt().coerceIn(0, 255)
        }
        return (0xFF shl 24) or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
    }

    /** The lowest opacity (0..100) of [surface] at which [text] keeps [minRatio] over every color in [behind]. */
    fun opacityFloor(surface: Int, text: Int, behind: List<Int>, minRatio: Double = MIN_RATIO): Int =
        (0..100).firstOrNull { percent ->
            behind.all { OzerColors.contrastRatio(text, blend(surface, it, percent / 100.0)) >= minRatio }
        } ?: 100
}

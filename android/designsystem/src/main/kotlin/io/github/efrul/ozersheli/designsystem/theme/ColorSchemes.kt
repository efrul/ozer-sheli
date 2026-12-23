package io.github.efrul.ozersheli.designsystem.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.materialkolor.blend.Blend
import com.materialkolor.dynamiccolor.DynamicScheme
import com.materialkolor.hct.Hct
import com.materialkolor.palettes.TonalPalette
import com.materialkolor.scheme.SchemeExpressive
import com.materialkolor.scheme.SchemeFidelity
import com.materialkolor.scheme.SchemeMonochrome
import com.materialkolor.scheme.SchemeNeutral
import com.materialkolor.scheme.SchemeTonalSpot
import com.materialkolor.scheme.SchemeVibrant
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Offline color schemes from a seed color (material-color-utilities, spec 2025), the same math the HTML sketches
 * use. No colors are hard-coded except the preset seeds (docs/design/README.md §2).
 */
object OzerColors {
    fun dynamicScheme(seed: Int, variant: ColorVariant, dark: Boolean, contrast: Double): DynamicScheme {
        val hct = Hct.fromInt(seed)
        val level = contrast.coerceIn(-1.0, 1.0)
        return when (variant) {
            ColorVariant.TONAL_SPOT -> SchemeTonalSpot(hct, dark, level)
            ColorVariant.VIBRANT -> SchemeVibrant(hct, dark, level)
            ColorVariant.EXPRESSIVE -> SchemeExpressive(hct, dark, level)
            ColorVariant.NEUTRAL -> SchemeNeutral(hct, dark, level)
            ColorVariant.FIDELITY -> SchemeFidelity(hct, dark, level)
            ColorVariant.MONOCHROME -> SchemeMonochrome(hct, dark, level)
        }
    }

    /** A seed with [hue] (0..360), for the custom color picker: vivid enough for every variant, mid tone. */
    fun seedFromHue(hue: Double): Int = Hct.from(hue, CUSTOM_CHROMA, CUSTOM_TONE).toInt()

    /** The HCT hue of [argb], 0..360. */
    fun hue(argb: Int): Double = Hct.fromInt(argb).hue

    /** The HCT chroma of [argb]: 0 for grays. */
    fun chroma(argb: Int): Double = Hct.fromInt(argb).chroma

    /** A complete Compose [ColorScheme] for [seed]. [oled] makes dark surfaces true black. */
    fun colorScheme(
        seed: Int,
        variant: ColorVariant,
        dark: Boolean,
        contrast: Double = 0.0,
        oled: Boolean = false,
    ): ColorScheme {
        val s = dynamicScheme(seed, variant, dark, contrast)
        val scheme = ColorScheme(
            primary = Color(s.primary),
            onPrimary = Color(s.onPrimary),
            primaryContainer = Color(s.primaryContainer),
            onPrimaryContainer = Color(s.onPrimaryContainer),
            inversePrimary = Color(s.inversePrimary),
            secondary = Color(s.secondary),
            onSecondary = Color(s.onSecondary),
            secondaryContainer = Color(s.secondaryContainer),
            onSecondaryContainer = Color(s.onSecondaryContainer),
            tertiary = Color(s.tertiary),
            onTertiary = Color(s.onTertiary),
            // In the dark the 2025 spec makes it as light as what is selected, and a week of holidays would outshine the
            // chosen day. It is dim there like the other containers, as in wallpaper colors.
            tertiaryContainer = Color(if (dark) s.tertiaryPalette.tone(30) else s.tertiaryContainer),
            onTertiaryContainer = Color(if (dark) s.tertiaryPalette.tone(90) else s.onTertiaryContainer),
            background = Color(s.background),
            onBackground = Color(s.onBackground),
            surface = Color(s.surface),
            onSurface = Color(s.onSurface),
            surfaceVariant = Color(s.surfaceVariant),
            onSurfaceVariant = Color(s.onSurfaceVariant),
            surfaceTint = Color(s.surfaceTint),
            inverseSurface = Color(s.inverseSurface),
            inverseOnSurface = Color(s.inverseOnSurface),
            error = Color(s.error),
            onError = Color(s.onError),
            // The 2025 spec's error container is a loud salmon. What a row says with it ("חסרה הרשאה") is no alarm, so
            // it keeps the light one of the spec before, which wallpaper colors have too (docs/design/README.md §2).
            errorContainer = Color(s.errorPalette.tone(if (dark) 30 else 90)),
            onErrorContainer = Color(s.errorPalette.tone(if (dark) 90 else 20)),
            outline = Color(s.outline),
            outlineVariant = Color(s.outlineVariant),
            scrim = Color(s.scrim),
            surfaceBright = Color(s.surfaceBright),
            surfaceDim = Color(s.surfaceDim),
            surfaceContainer = Color(s.surfaceContainer),
            surfaceContainerHigh = Color(s.surfaceContainerHigh),
            surfaceContainerHighest = Color(s.surfaceContainerHighest),
            surfaceContainerLow = Color(s.surfaceContainerLow),
            surfaceContainerLowest = Color(s.surfaceContainerLowest),
            primaryFixed = Color(s.primaryFixed),
            primaryFixedDim = Color(s.primaryFixedDim),
            onPrimaryFixed = Color(s.onPrimaryFixed),
            onPrimaryFixedVariant = Color(s.onPrimaryFixedVariant),
            secondaryFixed = Color(s.secondaryFixed),
            secondaryFixedDim = Color(s.secondaryFixedDim),
            onSecondaryFixed = Color(s.onSecondaryFixed),
            onSecondaryFixedVariant = Color(s.onSecondaryFixedVariant),
            tertiaryFixed = Color(s.tertiaryFixed),
            tertiaryFixedDim = Color(s.tertiaryFixedDim),
            onTertiaryFixed = Color(s.onTertiaryFixed),
            onTertiaryFixedVariant = Color(s.onTertiaryFixedVariant),
        )
        return if (oled && dark) scheme.toOled(s.neutralPalette) else scheme
    }

    /** Night (OLED): true-black surfaces with slightly lifted containers, as in the sketches. */
    private fun ColorScheme.toOled(neutral: TonalPalette): ColorScheme = copy(
        background = Color.Black,
        surface = Color.Black,
        surfaceDim = Color.Black,
        surfaceContainerLowest = Color.Black,
        surfaceContainerLow = Color(neutral.tone(4)),
        surfaceContainer = Color(neutral.tone(7)),
        surfaceContainerHigh = Color(neutral.tone(11)),
        surfaceContainerHighest = Color(neutral.tone(15)),
        surfaceBright = Color(neutral.tone(19)),
    )

    /** Fixed hues for note tints, harmonized to the seed so they fit every preset. */
    private val noteHues = listOf(
        "red" to 0xFFE46962.toInt(),
        "orange" to 0xFFF29A4A.toInt(),
        "yellow" to 0xFFE9C24A.toInt(),
        "green" to 0xFF62AE6E.toInt(),
        "teal" to 0xFF3CB0A2.toInt(),
        "blue" to 0xFF4D8FE0.toInt(),
        "purple" to 0xFF9A6FD6.toInt(),
        "pink" to 0xFFE06BA6.toInt(),
    )

    /** Maximum chroma of note tints per variant, so notes follow the preset's colorfulness. */
    private fun noteChroma(variant: ColorVariant): Double = when (variant) {
        ColorVariant.TONAL_SPOT -> 36.0
        ColorVariant.VIBRANT -> 48.0
        ColorVariant.EXPRESSIVE -> 40.0
        ColorVariant.NEUTRAL -> 14.0
        ColorVariant.FIDELITY -> 40.0
        ColorVariant.MONOCHROME -> 0.0
    }

    /**
     * The 12 note tints: three role containers, eight harmonized hues and a neutral one. Text tones are pushed until
     * they clear 4.5:1 (7:1 at high contrast).
     */
    fun noteTints(
        scheme: ColorScheme,
        seed: Int,
        variant: ColorVariant,
        dark: Boolean,
        contrast: Double,
        oled: Boolean,
    ): List<NoteTint> {
        val minRatio = if (contrast >= 0.5) 7.0 else 4.5
        val tints = mutableListOf(
            NoteTint("primary", scheme.primaryContainer, scheme.onPrimaryContainer),
            NoteTint("secondary", scheme.secondaryContainer, scheme.onSecondaryContainer),
            NoteTint("tertiary", scheme.tertiaryContainer, scheme.onTertiaryContainer),
        )
        val bgTone = if (dark) (if (oled) 22 else 28) else 90
        for ((id, hex) in noteHues) {
            val harmonized = Hct.fromInt(Blend.harmonize(hex, seed))
            val palette = TonalPalette.fromHueAndChroma(harmonized.hue, min(harmonized.chroma, noteChroma(variant)))
            val bg = palette.tone(bgTone)
            var fgTone = if (dark) 90 else 20
            while (contrastRatio(palette.tone(fgTone), bg) < minRatio && fgTone in 1..99) {
                fgTone += if (dark) 2 else -2
            }
            tints += NoteTint(id, Color(bg), Color(palette.tone(fgTone)))
        }
        // As light as the other cards and rows.
        tints += NoteTint("neutral", scheme.surfaceContainer, scheme.onSurface)
        return tints
    }

    /**
     * The colors of what floats over a [paper] with a color of its own: the same hue, so that it belongs to the paper,
     * and a step lighter, so that it stands out from it; a step deeper over a paper that is almost white. What is chosen
     * in it is deeper than the paper, or lighter still in dark colors. Of each, the first step on which the icons can be
     * seen (WCAG 1.4.11): 3:1, or 4.5:1 where the paper itself has high contrast.
     */
    fun floatingOver(paper: NoteTint): FloatingColors {
        val hct = Hct.fromInt(paper.container.toArgb())
        val palette = TonalPalette.fromHueAndChroma(hct.hue, hct.chroma)
        val tone = hct.tone.roundToInt()
        val needed = if (contrastRatio(paper.content, paper.container) >= 7) 4.5 else 3.0
        fun step(vararg steps: Int): Color {
            val colors = steps.map { Color(palette.tone((tone + it).coerceIn(0, 100))) }
            return colors.firstOrNull { contrastRatio(paper.content, it) >= needed } ?: colors.last()
        }
        val lightText = Hct.fromInt(paper.content.toArgb()).tone > hct.tone
        return FloatingColors(
            container = if (tone > 93 || (lightText && tone >= 40)) step(-4) else step(if (lightText) 6 else 4, -4),
            content = paper.content,
            chosen = if (lightText && tone < 40) step(16, 12, -8) else step(if (tone > 93) -12 else -8, -10),
            onChosen = paper.content,
        )
    }

    /**
     * The color of a [paper] that is chosen among others: a fill deeper than its own, in its hue and with more color, or
     * lighter in dark colors. The first step on which its text can be read (4.5:1).
     */
    fun chosen(paper: NoteTint): Color {
        val hct = Hct.fromInt(paper.container.toArgb())
        val palette = TonalPalette.fromHueAndChroma(hct.hue, hct.chroma.coerceAtLeast(CHOSEN_CHROMA))
        val tone = hct.tone.roundToInt()
        val steps = when {
            Hct.fromInt(paper.content.toArgb()).tone <= hct.tone -> listOf(-13, -10, -7, 6)
            tone < 40 -> listOf(14, 11, 8, -8)
            else -> listOf(-10, -7)
        }
        val colors = steps.map { Color(palette.tone((tone + it).coerceIn(0, 100))) }
        return colors.firstOrNull { contrastRatio(paper.content, it) >= 4.5 } ?: colors.last()
    }

    /** WCAG relative luminance of an ARGB color. */
    fun luminance(argb: Int): Double {
        fun channel(v: Int): Double {
            val c = v / 255.0
            return if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * channel((argb shr 16) and 0xFF) +
            0.7152 * channel((argb shr 8) and 0xFF) +
            0.0722 * channel(argb and 0xFF)
    }

    /** WCAG contrast ratio of two ARGB colors. */
    fun contrastRatio(a: Int, b: Int): Double {
        val la = luminance(a)
        val lb = luminance(b)
        return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)
    }

    fun contrastRatio(a: Color, b: Color): Double = contrastRatio(a.toArgb(), b.toArgb())

    private const val CUSTOM_CHROMA = 48.0
    private const val CUSTOM_TONE = 50.0

    /** Enough for the hue of a pale note to be seen when it is chosen. */
    private const val CHOSEN_CHROMA = 30.0
}

/** What floats over a surface: its [container] and [content], and the same of what is chosen in it. */
@Immutable
data class FloatingColors(val container: Color, val content: Color, val chosen: Color, val onChosen: Color)

/** A note color pair. [id] is stored with the note, so tints follow the active preset. */
@Immutable
data class NoteTint(val id: String, val container: Color, val content: Color)

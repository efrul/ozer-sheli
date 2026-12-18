package io.github.efrul.ozersheli.designsystem.theme

import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import io.github.efrul.ozersheli.designsystem.R
import kotlin.math.abs

/** Where the color scheme comes from (docs/design/README.md §2). */
enum class ColorSource { WALLPAPER, SEED }

/** material-color-utilities scheme variants used by the presets. */
enum class ColorVariant { TONAL_SPOT, VIBRANT, EXPRESSIVE, NEUTRAL, FIDELITY, MONOCHROME }

/**
 * Bundled UI fonts (docs/design/README.md §3). [SYSTEM] uses the platform font (Noto Sans Hebrew, 400 and 700 only).
 * [label] is the font's name and [note] a word about it, as the appearance screen shows them.
 */
enum class FontChoice(@StringRes val label: Int, @StringRes val note: Int) {
    HEEBO(R.string.ds_font_heebo, R.string.ds_font_heebo_note),
    RUBIK(R.string.ds_font_rubik, R.string.ds_font_rubik_note),
    ASSISTANT(R.string.ds_font_assistant, R.string.ds_font_assistant_note),
    SYSTEM(R.string.ds_font_system, R.string.ds_font_system_note),
}

/** Shape families (docs/design/README.md §4). */
enum class ShapeFamily(@StringRes val label: Int) {
    ROUNDED(R.string.ds_shape_rounded),
    EXPRESSIVE(R.string.ds_shape_expressive),
    SOFT(R.string.ds_shape_soft),
    SHARP(R.string.ds_shape_sharp),
}

/** Spacing density: compact, default, spacious. */
enum class SpacingDensity(@StringRes val label: Int) {
    COMPACT(R.string.ds_density_compact),
    DEFAULT(R.string.ds_density_default),
    SPACIOUS(R.string.ds_density_spacious),
}

/** Motion: M3 expressive springs, standard springs, or reduced (short fades, no looping animation). */
enum class MotionStyle { EXPRESSIVE, STANDARD, REDUCED }

/** The contrast levels the user can pick (docs/design/README.md §2), as material-color-utilities contrast, 0..1. */
enum class ContrastLevel(@StringRes val label: Int, val value: Double) {
    STANDARD(R.string.ds_contrast_standard, 0.0),
    MEDIUM(R.string.ds_contrast_medium, 0.5),
    HIGH(R.string.ds_contrast_high, 1.0),
    ;

    companion object {
        /** The level closest to [contrast], to show the contrast in use (a preset's, or the system's) as a choice. */
        fun nearest(contrast: Double): ContrastLevel = entries.minBy { abs(it.value - contrast) }
    }
}

enum class PresetId(@StringRes val label: Int) {
    DYNAMIC(R.string.ds_preset_dynamic),
    EXPRESSIVE(R.string.ds_preset_expressive),
    CALM(R.string.ds_preset_calm),
    CLASSIC(R.string.ds_preset_classic),
    HIGH_CONTRAST(R.string.ds_preset_high_contrast),
    OLED(R.string.ds_preset_oled),
}

/**
 * A style preset as data, not code (docs/design/README.md §7). The user picks a preset and may then override
 * single parameters (shape family, light/dark) on top of it.
 *
 * @property seed ARGB seed. For [ColorSource.WALLPAPER] presets it is only the fallback used when dynamic color
 *   is unavailable (Android < 12) or disabled (screenshot tests), so results stay deterministic.
 * @property contrast material-color-utilities contrast level, -1..1 (1 = high contrast).
 * @property minWeight lowest font weight used by any text style (high contrast uses 500+).
 * @property systemContrast whether the system contrast setting (Android 14+) may raise [contrast]. False once the user
 *   picked a level on the appearance screen: then that level is used as it is.
 */
@Immutable
data class StylePreset(
    val id: PresetId,
    val source: ColorSource,
    val seed: Int,
    val variant: ColorVariant,
    val contrast: Double = 0.0,
    val font: FontChoice = FontChoice.HEEBO,
    val minWeight: Int = 0,
    val shapes: ShapeFamily = ShapeFamily.ROUNDED,
    val spacing: SpacingDensity = SpacingDensity.DEFAULT,
    val motion: MotionStyle = MotionStyle.EXPRESSIVE,
    /** True-black surfaces in dark mode (night / OLED). */
    val oled: Boolean = false,
    /** Always dark, whatever the light/dark setting says. */
    val forceDark: Boolean = false,
    val systemContrast: Boolean = true,
)

/** The six ready-made presets. Seeds match the HTML sketches (design/sketches, theme-engine.js). */
object StylePresets {
    const val SEED_BLUE: Int = 0xFF2F6FDE.toInt()
    const val SEED_PURPLE: Int = 0xFF8E4FC9.toInt()
    const val SEED_SAGE: Int = 0xFF7D8F84.toInt()
    const val SEED_CLASSIC_BLUE: Int = 0xFF1E5BC6.toInt()
    const val SEED_INDIGO: Int = 0xFF4F5BD5.toInt()

    val Dynamic = StylePreset(
        id = PresetId.DYNAMIC,
        source = ColorSource.WALLPAPER,
        seed = SEED_BLUE,
        variant = ColorVariant.TONAL_SPOT,
    )
    val Expressive = StylePreset(
        id = PresetId.EXPRESSIVE,
        source = ColorSource.WALLPAPER,
        seed = SEED_PURPLE,
        variant = ColorVariant.EXPRESSIVE,
        font = FontChoice.RUBIK,
        shapes = ShapeFamily.EXPRESSIVE,
    )
    val Calm = StylePreset(
        id = PresetId.CALM,
        source = ColorSource.SEED,
        seed = SEED_SAGE,
        variant = ColorVariant.NEUTRAL,
        font = FontChoice.ASSISTANT,
        shapes = ShapeFamily.SOFT,
        spacing = SpacingDensity.SPACIOUS,
        motion = MotionStyle.STANDARD,
    )
    val Classic = StylePreset(
        id = PresetId.CLASSIC,
        source = ColorSource.SEED,
        seed = SEED_CLASSIC_BLUE,
        variant = ColorVariant.FIDELITY,
        shapes = ShapeFamily.SHARP,
        spacing = SpacingDensity.COMPACT,
        motion = MotionStyle.STANDARD,
    )
    val HighContrast = StylePreset(
        id = PresetId.HIGH_CONTRAST,
        source = ColorSource.WALLPAPER,
        seed = SEED_BLUE,
        variant = ColorVariant.TONAL_SPOT,
        contrast = 1.0,
        minWeight = 500,
        spacing = SpacingDensity.SPACIOUS,
        motion = MotionStyle.REDUCED,
    )
    val Oled = StylePreset(
        id = PresetId.OLED,
        source = ColorSource.WALLPAPER,
        seed = SEED_INDIGO,
        variant = ColorVariant.NEUTRAL,
        motion = MotionStyle.STANDARD,
        oled = true,
        forceDark = true,
    )

    val all: List<StylePreset> = listOf(Dynamic, Expressive, Calm, Classic, HighContrast, Oled)

    fun byId(id: PresetId): StylePreset = all.first { it.id == id }

    /** Parses a stored id; unknown or null values fall back to [Dynamic]. */
    fun byName(name: String?): StylePreset = all.firstOrNull { it.id.name == name } ?: Dynamic

    /**
     * The preset [presetId] with the parameters the user changed on top of it on the appearance screen
     * (docs/design/screens.md §10). The arguments are the stored values, enum names as the data module keeps them;
     * null or unknown values keep the preset's own.
     *
     * @param seed the chosen seed. With the wallpaper as the source it is only the fallback for Android < 12.
     * @param reducedMotion true for reduced motion; false turns it off, and a preset whose own motion is reduced then
     *   gets standard springs.
     */
    fun customized(
        presetId: String?,
        shapes: String? = null,
        colorSource: String? = null,
        seed: Int? = null,
        contrast: String? = null,
        font: String? = null,
        density: String? = null,
        reducedMotion: Boolean? = null,
    ): StylePreset {
        val preset = byName(presetId)
        val level = ContrastLevel.entries.firstOrNull { it.name == contrast }
        val motion = when (reducedMotion) {
            null -> preset.motion
            true -> MotionStyle.REDUCED
            false -> preset.motion.takeIf { it != MotionStyle.REDUCED } ?: MotionStyle.STANDARD
        }
        return preset.copy(
            source = ColorSource.entries.firstOrNull { it.name == colorSource } ?: preset.source,
            seed = seed ?: preset.seed,
            shapes = ShapeFamily.entries.firstOrNull { it.name == shapes } ?: preset.shapes,
            contrast = level?.value ?: preset.contrast,
            systemContrast = level == null && preset.systemContrast,
            font = FontChoice.entries.firstOrNull { it.name == font } ?: preset.font,
            spacing = SpacingDensity.entries.firstOrNull { it.name == density } ?: preset.spacing,
            motion = motion,
        )
    }
}

/** A ready-made seed color of the appearance screen, with its Hebrew name (TalkBack reads it). */
@Immutable
data class SeedColor(val id: String, @StringRes val label: Int, val argb: Int)

/** The 12 ready-made seed colors (docs/design/README.md §7), the same as the HTML sketches' (theme-engine.js). */
object SeedColors {
    val all: List<SeedColor> = listOf(
        SeedColor("blue", R.string.ds_color_blue, 0xFF2F6FDE.toInt()),
        SeedColor("sky", R.string.ds_color_sky, 0xFF1694B8.toInt()),
        SeedColor("teal", R.string.ds_color_teal, 0xFF138D80.toInt()),
        SeedColor("green", R.string.ds_color_green, 0xFF3C8C3F.toInt()),
        SeedColor("olive", R.string.ds_color_olive, 0xFF7C8B2E.toInt()),
        SeedColor("mustard", R.string.ds_color_mustard, 0xFFC49A1A.toInt()),
        SeedColor("orange", R.string.ds_color_orange, 0xFFE0782A.toInt()),
        SeedColor("red", R.string.ds_color_red, 0xFFD9443A.toInt()),
        SeedColor("pink", R.string.ds_color_pink, 0xFFD6457E.toInt()),
        SeedColor("purple", R.string.ds_color_purple, 0xFF8E4FC9.toInt()),
        SeedColor("indigo", R.string.ds_color_indigo, 0xFF4F5BD5.toInt()),
        SeedColor("stone", R.string.ds_color_stone, 0xFF8D7B68.toInt()),
    )

    /** The ready-made color whose hue is closest to [argb]'s, to name a custom color. Grayish ones are left out. */
    fun nearest(argb: Int): SeedColor {
        val hue = OzerColors.hue(argb)
        return all.filter { OzerColors.chroma(it.argb) >= MIN_NAMED_CHROMA }
            .minBy {
                val d = abs(OzerColors.hue(it.argb) - hue)
                minOf(d, 360 - d)
            }
    }

    private const val MIN_NAMED_CHROMA = 30.0
}

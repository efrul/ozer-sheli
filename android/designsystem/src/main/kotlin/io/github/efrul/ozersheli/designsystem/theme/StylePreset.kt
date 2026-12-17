package io.github.efrul.ozersheli.designsystem.theme

import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import io.github.efrul.ozersheli.designsystem.R

/** Where the color scheme comes from (docs/design/README.md §2). */
enum class ColorSource { WALLPAPER, SEED }

/** material-color-utilities scheme variants used by the presets. */
enum class ColorVariant { TONAL_SPOT, VIBRANT, EXPRESSIVE, NEUTRAL, FIDELITY, MONOCHROME }

/** Bundled UI fonts (docs/design/README.md §3). [SYSTEM] uses the platform font (Noto Sans Hebrew). */
enum class FontChoice { HEEBO, RUBIK, ASSISTANT, SYSTEM }

/** Shape families (docs/design/README.md §4). */
enum class ShapeFamily(@StringRes val label: Int) {
    ROUNDED(R.string.ds_shape_rounded),
    EXPRESSIVE(R.string.ds_shape_expressive),
    SOFT(R.string.ds_shape_soft),
    SHARP(R.string.ds_shape_sharp),
}

/** Spacing density: compact, default, spacious. */
enum class SpacingDensity { COMPACT, DEFAULT, SPACIOUS }

/** Motion: M3 expressive springs, standard springs, or reduced (short fades, no looping animation). */
enum class MotionStyle { EXPRESSIVE, STANDARD, REDUCED }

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
}

package io.github.efrul.ozersheli.designsystem.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The preset with the user's changes on top of it (docs/design/screens.md §10). */
class StylePresetsTest {
    @Test
    fun nothingChangedIsThePresetItself() {
        assertEquals(StylePresets.Calm, StylePresets.customized("CALM"))
        assertEquals("an unknown preset is the dynamic one", StylePresets.Dynamic, StylePresets.customized("NOPE"))
    }

    @Test
    fun aChosenColorReplacesTheWallpaper() {
        val red = 0xFFD9443A.toInt()
        val look = StylePresets.customized("DYNAMIC", colorSource = "SEED", seed = red)
        assertEquals(ColorSource.SEED, look.source)
        assertEquals(red, look.seed)
        assertEquals("the rest of the preset stays", StylePresets.Dynamic.variant, look.variant)
    }

    @Test
    fun theWallpaperCanReplaceAPresetsSeed() {
        val look = StylePresets.customized("CALM", colorSource = "WALLPAPER")
        assertEquals(ColorSource.WALLPAPER, look.source)
        assertEquals("the seed stays as the fallback before Android 12", StylePresets.SEED_SAGE, look.seed)
    }

    @Test
    fun aChosenContrastIsUsedAsItIs() {
        assertTrue("presets follow the system contrast", StylePresets.Dynamic.systemContrast)
        val standard = StylePresets.customized("HIGH_CONTRAST", contrast = "STANDARD")
        assertEquals(0.0, standard.contrast, 0.0)
        assertFalse("a chosen level is not raised by the system's", standard.systemContrast)
        assertEquals(1.0, StylePresets.customized("DYNAMIC", contrast = "HIGH").contrast, 0.0)
        assertTrue(
            "an unknown level keeps the preset's",
            StylePresets.customized("DYNAMIC", contrast = "?").systemContrast,
        )
    }

    @Test
    fun shapesAndUnknownValues() {
        assertEquals(ShapeFamily.SHARP, StylePresets.customized("EXPRESSIVE", shapes = "SHARP").shapes)
        assertEquals(StylePresets.Expressive, StylePresets.customized("EXPRESSIVE", shapes = "?", colorSource = "?"))
    }

    @Test
    fun fontDensityAndMotion() {
        val look = StylePresets.customized("DYNAMIC", font = "RUBIK", density = "SPACIOUS", reducedMotion = true)
        assertEquals(FontChoice.RUBIK, look.font)
        assertEquals(SpacingDensity.SPACIOUS, look.spacing)
        assertEquals(MotionStyle.REDUCED, look.motion)
        assertEquals(
            "turning reduced motion off keeps a preset's own springs",
            MotionStyle.EXPRESSIVE,
            StylePresets.customized("DYNAMIC", reducedMotion = false).motion,
        )
        assertEquals(
            "and gives standard springs to a preset whose motion is reduced",
            MotionStyle.STANDARD,
            StylePresets.customized("HIGH_CONTRAST", reducedMotion = false).motion,
        )
        assertEquals(StylePresets.Classic, StylePresets.customized("CLASSIC", font = "?", density = "?"))
    }

    @Test
    fun contrastLevelsAndColorNames() {
        assertEquals(ContrastLevel.STANDARD, ContrastLevel.nearest(0.1))
        assertEquals(ContrastLevel.MEDIUM, ContrastLevel.nearest(0.45))
        assertEquals(ContrastLevel.HIGH, ContrastLevel.nearest(1.0))

        assertEquals(12, SeedColors.all.size)
        assertEquals(12, SeedColors.all.map { it.argb }.toSet().size)
        for (color in SeedColors.all.filter { it.id != "stone" }) {
            assertEquals("a ready-made color is its own closest", color.id, SeedColors.nearest(color.argb).id)
        }
        val reddish = OzerColors.seedFromHue(OzerColors.hue(0xFFD9443A.toInt()) + 3)
        assertEquals("red", SeedColors.nearest(reddish).id)
    }

    @Test
    fun aHueMakesASeedOfThatHue() {
        for (hue in listOf(10.0, 120.0, 250.0, 330.0)) {
            val seed = OzerColors.seedFromHue(hue)
            val back = OzerColors.hue(seed)
            assertTrue(
                "$hue came back as $back",
                minOf(kotlin.math.abs(back - hue), 360 - kotlin.math.abs(back - hue)) < 2.0,
            )
            assertTrue("vivid enough to tell the hue", OzerColors.chroma(seed) > 30)
        }
    }
}

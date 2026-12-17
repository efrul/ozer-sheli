package io.github.efrul.ozersheli.widgets

import io.github.efrul.ozersheli.widgets.style.Contrast
import org.junit.Assert.assertEquals
import org.junit.Test

/** The transparent style's contrast floor (docs/design/widgets.md: "onSurface עם ניגודיות מובטחת"). */
class ContrastTest {
    private val lightSurface = 0xFFF9F9FF.toInt()
    private val lightText = 0xFF1A1B20.toInt()
    private val darkSurface = 0xFF111318.toInt()
    private val darkText = 0xFFE2E2E9.toInt()
    private val black = 0xFF000000.toInt()
    private val white = 0xFFFFFFFF.toInt()

    @Test
    fun blendMixesEachChannel() {
        assertEquals(0xFF808080.toInt(), Contrast.blend(white, black, 0.5))
        assertEquals(0xFF081018.toInt(), Contrast.blend(0xFF204060.toInt(), black, 0.25))
        assertEquals(white, Contrast.blend(white, black, 1.0))
    }

    @Test
    fun aLightSurfaceOverBlackNeedsAboutHalfOpacity() {
        assertEquals(53, Contrast.opacityFloor(lightSurface, lightText, listOf(black)))
    }

    @Test
    fun aDarkSurfaceOverWhiteNeedsMore() {
        assertEquals(66, Contrast.opacityFloor(darkSurface, darkText, listOf(white)))
    }

    @Test
    fun aWallpaperThatAlreadyContrastsNeedsNoSurface() {
        assertEquals(0, Contrast.opacityFloor(lightSurface, lightText, listOf(white)))
    }

    @Test
    fun theFloorCoversEveryColorBehind() {
        assertEquals(53, Contrast.opacityFloor(lightSurface, lightText, listOf(white, black)))
    }

    @Test
    fun textThatNeverContrastsMeansFullyOpaque() {
        assertEquals(100, Contrast.opacityFloor(lightSurface, lightSurface, listOf(white)))
    }
}

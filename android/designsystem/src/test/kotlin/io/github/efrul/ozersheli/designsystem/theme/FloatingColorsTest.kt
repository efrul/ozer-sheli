package io.github.efrul.ozersheli.designsystem.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.materialkolor.hct.Hct
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** What floats over a colored note belongs to it: its hue, near it in tone, and its icons can be seen. */
class FloatingColorsTest {
    private fun tone(color: Color) = Hct.fromInt(color.toArgb()).tone

    @Test
    fun aStepFromThePaperInItsOwnHue() {
        for (preset in StylePresets.all) {
            // Only icons float there, and high contrast asks for more.
            val needed = if (preset.contrast >= 0.5) 4.5 else 3.0
            for (dark in listOf(false, true)) {
                val scheme = OzerColors.colorScheme(preset.seed, preset.variant, dark, preset.contrast, preset.oled)
                val tints = OzerColors.noteTints(
                    scheme,
                    preset.seed,
                    preset.variant,
                    dark,
                    preset.contrast,
                    preset.oled,
                )
                for (tint in tints.dropLast(1)) {
                    val colors = OzerColors.floatingOver(tint)
                    val name = "${preset.id} dark=$dark ${tint.id}"
                    val step = tone(colors.container) - tone(tint.container)
                    assertTrue("$name: a step away, not white ($step)", abs(step) in 2.0..8.0)
                    val apart = abs(tone(colors.chosen) - tone(colors.container))
                    assertTrue("$name: what is chosen stands out ($apart)", apart >= 3.5)
                    val paper = Hct.fromInt(tint.container.toArgb())
                    if (paper.chroma > 8) {
                        val turn = abs(Hct.fromInt(colors.container.toArgb()).hue - paper.hue)
                        assertTrue("$name: its hue ($turn)", minOf(turn, 360 - turn) < 12)
                    }
                    val onBar = OzerColors.contrastRatio(colors.content, colors.container)
                    assertTrue("$name: an icon on the bar ($onBar)", onBar >= needed)
                    val onChosen = OzerColors.contrastRatio(colors.onChosen, colors.chosen)
                    assertTrue("$name: an icon on what is chosen ($onChosen)", onChosen >= needed)
                }
            }
        }
    }
}

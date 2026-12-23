package io.github.efrul.ozersheli.designsystem.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.materialkolor.hct.Hct
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** What floats over a colored note, and a note that is chosen, belong to its color, and can be read. */
class FloatingColorsTest {
    private fun tone(color: Color) = Hct.fromInt(color.toArgb()).tone

    /** The note tints of every style, light and dark, by a name for messages. */
    private fun tints(): List<Triple<String, StylePreset, NoteTint>> = StylePresets.all.flatMap { preset ->
        listOf(false, true).flatMap { dark ->
            val scheme = OzerColors.colorScheme(preset.seed, preset.variant, dark, preset.contrast, preset.oled)
            OzerColors.noteTints(scheme, preset.seed, preset.variant, dark, preset.contrast, preset.oled)
                .map { Triple("${preset.id} dark=$dark ${it.id}", preset, it) }
        }
    }

    private fun assertItsHue(name: String, paper: Color, color: Color) {
        val from = Hct.fromInt(paper.toArgb())
        if (from.chroma <= 8) return
        val turn = abs(Hct.fromInt(color.toArgb()).hue - from.hue)
        assertTrue("$name: its hue ($turn)", minOf(turn, 360 - turn) < 12)
    }

    @Test
    fun aStepFromThePaperInItsOwnHue() {
        for ((name, preset, tint) in tints()) {
            if (tint.id == "neutral") continue
            // Only icons float there, and high contrast asks for more.
            val needed = if (preset.contrast >= 0.5) 4.5 else 3.0
            val colors = OzerColors.floatingOver(tint)
            val step = tone(colors.container) - tone(tint.container)
            assertTrue("$name: a step away, not white ($step)", abs(step) in 2.0..8.0)
            val apart = abs(tone(colors.chosen) - tone(colors.container))
            assertTrue("$name: what is chosen stands out ($apart)", apart >= 3.5)
            assertItsHue(name, tint.container, colors.container)
            val onBar = OzerColors.contrastRatio(colors.content, colors.container)
            assertTrue("$name: an icon on the bar ($onBar)", onBar >= needed)
            val onChosen = OzerColors.contrastRatio(colors.onChosen, colors.chosen)
            assertTrue("$name: an icon on what is chosen ($onChosen)", onChosen >= needed)
        }
    }

    @Test
    fun aChosenNoteStandsOutInItsOwnHue() {
        for ((name, _, tint) in tints()) {
            val chosen = OzerColors.chosen(tint)
            val step = abs(tone(chosen) - tone(tint.container))
            assertTrue("$name: a step that is seen ($step)", step >= 5.5)
            assertItsHue(name, tint.container, chosen)
            val text = OzerColors.contrastRatio(tint.content, chosen)
            assertTrue("$name: its text ($text)", text >= 4.5)
        }
    }
}

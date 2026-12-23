package io.github.efrul.ozersheli.widgets.hebrewdate

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import androidx.glance.text.FontWeight
import io.github.efrul.ozersheli.widgets.config.WidgetShape
import io.github.efrul.ozersheli.widgets.style.TextRoom
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max

/** A line of a calendar page, whose text is [size] sp where the page is at its usual scale. */
internal data class PageLine(val text: String, val size: Int, val strong: Boolean = false)

/** The [lines] of a calendar page and how much larger or smaller they are than usual, so that they fill their shape. */
internal data class PageFit(val lines: List<PageLine>, val scale: Float) {
    fun size(line: PageLine): TextUnit = (line.size * scale).sp

    companion object {
        /**
         * The first of [choices] whose lines, in the middle of a [shape] of [side], can be at least as large as the scale
         * that comes with it; the last of them when none can.
         */
        fun of(choices: List<Pair<List<PageLine>, Float>>, shape: WidgetShape, side: Dp, room: TextRoom): PageFit {
            val fits = choices.map { (lines, least) -> PageFit(lines, scale(lines, shape, side, room)) to least }
            return (fits.firstOrNull { (fit, least) -> fit.scale >= least } ?: fits.last()).first
        }

        private fun scale(lines: List<PageLine>, shape: WidgetShape, side: Dp, room: TextRoom): Float {
            for (step in LARGEST downTo SMALLEST) {
                val fit = PageFit(lines, step / 20f)
                if (fit.isInside(shape, side, room)) return fit.scale
            }
            return SMALLEST / 20f
        }

        private const val SMALLEST = 14
        private const val LARGEST = 80
    }

    /** Whether every line is whole inside the shape: the corners of its letters are not past the edge. */
    private fun isInside(shape: WidgetShape, side: Dp, room: TextRoom): Boolean {
        val measured = lines.map { line ->
            val weight = if (line.strong) FontWeight.Bold else FontWeight.Medium
            room.width(line.text, size(line), weight).value to room.line(size(line), weight).value
        }
        var top = -measured.sumOf { it.second.toDouble() }.toFloat() / 2
        return measured.all { (width, height) ->
            // The letters do not reach the edges of their line.
            val far = max(abs(top + height * EMPTY), abs(top + height * (1 - EMPTY)))
            top += height
            when (shape) {
                WidgetShape.ROUNDED -> max(width / 2, far) <= side.value / 2 * SQUARE
                WidgetShape.CIRCLE, WidgetShape.ARCH -> hypot(width / 2, far) <= side.value / 2 * CIRCLE
                WidgetShape.COOKIE -> hypot(width / 2, far) <= side.value / 2 * COOKIE
            }
        }
    }
}

private const val EMPTY = 0.18f
private const val SQUARE = 0.9f
private const val CIRCLE = 0.92f
private const val COOKIE = 0.84f

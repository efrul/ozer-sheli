package io.github.efrul.ozersheli.widgets.zmanim

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * What a zman takes at one size of text: its name, its time and a line of either; and [over] and [under], the two lines of
 * it when it is stacked, when they are not just the name and the time.
 */
internal data class ZmanRoom(val name: Dp, val time: Dp, val line: Dp, val over: Dp = name, val under: Dp = time)

/**
 * How the day's zmanim are set out in the room there is for them: as many as fit, a line for each with the time beside
 * the name, and then as large as fits.
 *
 * @property columns of zmanim, which go down each column before the next.
 * @property rows in each column.
 * @property stacked the time is under the name, where they have no room side by side.
 * @property text the size of the names and the times, in sp.
 */
internal data class ZmanimPlan(val columns: Int, val rows: Int, val stacked: Boolean, val text: Int) {
    val cells: Int get() = columns * rows

    companion object {
        /** The plan for [count] zmanim in [width] by [height], when each takes what [room] says at a size of text. */
        fun of(count: Int, width: Dp, height: Dp, room: (Int) -> ZmanRoom): ZmanimPlan {
            fun plans(stacked: Boolean) = (1..MOST_COLUMNS).mapNotNull { columns ->
                val column = (width - COLUMN_GAP * (columns - 1)) / columns
                fun fits(text: Int, rows: Int): Boolean {
                    val zman = room(text)
                    val across = if (stacked) maxOf(zman.over, zman.under) else zman.name + zman.time + BETWEEN
                    val down = if (stacked) zman.line * 2 else zman.line
                    // Larger text only where the lines still breathe.
                    val gap = if (text > ROOMY) ROOMY_GAP else GAP
                    return across + SIDES <= column && maxOf(down + gap, LOWEST_ROW) * rows <= height
                }
                val rows = ((count + columns - 1) / columns downTo 1).firstOrNull { fits(SMALLEST, it) }
                rows?.let {
                    ZmanimPlan(columns, it, stacked, (LARGEST downTo SMALLEST).first { text -> fits(text, it) })
                }
            }
            val best = compareBy<ZmanimPlan>({ it.cells.coerceAtMost(count) }, { it.text }, { -it.columns })
            return plans(stacked = false).maxWithOrNull(best)
                ?: plans(stacked = true).maxWithOrNull(best)
                ?: ZmanimPlan(columns = 1, rows = 1, stacked = true, text = SMALLEST)
        }

        /** The smallest text, in sp. */
        const val SMALLEST = 12

        /** Between two columns. */
        val COLUMN_GAP = 8.dp

        /** At the two sides of a row, inside its highlight. */
        val SIDES = 14.dp
        private val BETWEEN = 8.dp
        private val GAP = 2.dp
        private val ROOMY_GAP = 9.dp
        private val LOWEST_ROW = 22.dp
        private const val MOST_COLUMNS = 3
        private const val ROOMY = 13
        private const val LARGEST = 20
    }
}

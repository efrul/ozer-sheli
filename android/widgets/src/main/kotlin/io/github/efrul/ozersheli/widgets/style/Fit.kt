package io.github.efrul.ozersheli.widgets.style

import android.content.Context
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Build
import android.text.StaticLayout
import android.text.TextPaint
import android.util.TypedValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.LocalContext
import androidx.glance.text.FontWeight
import kotlin.math.ceil

/**
 * How much room text takes in a widget on this phone. The launcher lets a widget be stretched to any size, and its cells
 * do not grow with the system font, so each layout is worked out from the size it was given and from what its texts take,
 * before anything is drawn (docs/design/widgets.md, "גדלים"). A text is measured as the launcher's TextView draws it:
 * in the phone's own font, which a widget cannot replace.
 */
internal class TextRoom(context: Context) {
    private val metrics = context.resources.displayMetrics
    private val paint = TextPaint(Paint.ANTI_ALIAS_FLAG)

    /** The width of [text] on one line. */
    fun width(text: String, size: TextUnit, weight: FontWeight = FontWeight.Normal): Dp =
        dp(ceil(paint(size, weight).measureText(text)).toInt())

    /** How wide [text] is for each unit of the size it is written in. */
    fun aspect(text: String, weight: FontWeight = FontWeight.Normal): Float =
        paint(100.sp, weight).run { measureText(text) / textSize }

    /** The width that no word of [text] is broken in. */
    fun wordWidth(text: String, size: TextUnit, weight: FontWeight = FontWeight.Normal): Dp =
        text.split(' ', '\n').maxOf { width(it, size, weight) }

    /** The height of one line. */
    fun line(size: TextUnit, weight: FontWeight = FontWeight.Normal): Dp = height(LINE, size, weight, 1_000.dp)

    /** The height of [text] in lines of [width]. */
    fun height(text: String, size: TextUnit, weight: FontWeight = FontWeight.Normal, width: Dp): Dp =
        dp(layout(text, size, weight, width).height)

    /** How many lines of [width] the text takes. */
    fun lines(text: String, size: TextUnit, weight: FontWeight = FontWeight.Normal, width: Dp): Int =
        layout(text, size, weight, width).lineCount

    private fun layout(text: String, size: TextUnit, weight: FontWeight, width: Dp): StaticLayout {
        val pixels = (width.value * metrics.density).toInt().coerceAtLeast(1)
        return StaticLayout.Builder.obtain(text, 0, text.length, paint(size, weight), pixels)
            .apply { if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) setUseLineSpacingFromFallbacks(true) }
            .build()
    }

    private fun paint(size: TextUnit, weight: FontWeight): TextPaint = paint.apply {
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, size.value, metrics)
        typeface = when (weight) {
            FontWeight.Bold -> Typeface.DEFAULT_BOLD
            FontWeight.Medium -> MEDIUM
            else -> Typeface.DEFAULT
        }
    }

    private fun dp(pixels: Int): Dp = (pixels / metrics.density).dp

    private companion object {
        /** Hebrew letters and digits, whose fonts differ in height. */
        const val LINE = "שעה 12:30"
        val MEDIUM: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
}

@Composable
internal fun rememberTextRoom(): TextRoom {
    val context = LocalContext.current
    return remember(context) { TextRoom(context) }
}

/** The largest size of text from [most] down to [least] that [fits], or [least] when none does. */
internal inline fun largestText(least: Int, most: Int, fits: (TextUnit) -> Boolean): TextUnit {
    for (size in most downTo least) if (fits(size.sp)) return size.sp
    return least.sp
}

/** Whether a widget has one cell of the home screen, where it is a single icon in a shape. */
internal val DpSize.isOneCell: Boolean get() = width < 110.dp && height < 150.dp

/** Whether a tile of this size is large enough to touch. */
internal val DpSize.canTouch: Boolean get() = width >= 42.dp && height >= 40.dp

/** Equal cells, [columns] by [rows], each of [cell], for the tiles of a widget. */
internal data class CellGrid(val columns: Int, val rows: Int, val cell: DpSize) {
    val cells: Int get() = columns * rows

    /** How roomy a cell is, when the best one is [aspect] times as wide as it is high. */
    fun roomy(aspect: Float = 1f): Float = minOf(cell.width.value / aspect, cell.height.value)

    companion object {
        /** The grids for up to [count] things in [room] with a [gap] between the cells, none with an empty row. */
        fun choices(count: Int, room: DpSize, gap: Dp): List<CellGrid> =
            (1..count.coerceAtMost(MOST)).flatMap { columns ->
                (1..((count + columns - 1) / columns).coerceAtMost(MOST)).map { rows ->
                    CellGrid(
                        columns = columns,
                        rows = rows,
                        cell = DpSize(
                            width = ((room.width - gap * (columns - 1)) / columns).coerceAtLeast(0.dp),
                            height = ((room.height - gap * (rows - 1)) / rows).coerceAtLeast(0.dp),
                        ),
                    )
                }
            }

        /** The one of [choices] that shows the most things in cells that [fits], and then the roomiest; null if none. */
        fun most(count: Int, room: DpSize, gap: Dp, fits: (CellGrid) -> Boolean): CellGrid? = choices(count, room, gap)
            .filter(fits)
            .maxWithOrNull(compareBy({ it.cells.coerceAtMost(count) }, { it.roomy() }))

        /** A Row or a Column of Glance takes ten children, and the gaps between the cells are children too. */
        private const val MOST = 5
    }
}

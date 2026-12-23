package io.github.efrul.ozersheli.widgets.style

import androidx.annotation.DrawableRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.unit.ColorProvider

/** What a tile says: its name and, under it, a word of [detail] (a switch's state). */
internal data class TileWords(val label: String, val detail: String? = null)

/**
 * How the icon and the words stand in the tiles of one widget, alike in all of them: the icon over the words or [beside]
 * them, both as large as every tile takes them whole.
 *
 * @property icon its size, or null where the words need all the room.
 * @property text the size of the name; the detail is a step smaller.
 * @property lines of the name, or 0 where there is only room for the icon.
 */
internal data class TileFit(val beside: Boolean, val icon: Dp?, val text: TextUnit, val lines: Int) {
    /** Whether both the icon and the words have room. */
    val whole: Boolean get() = icon != null && lines > 0

    val detail: TextUnit get() = (text.value - 1).sp
}

/**
 * The fit of tiles that say [words] in a [cell]. The icon makes room for the words first; where even the words alone do
 * not fit, or [iconFirst], the words go and the icon stays.
 */
internal fun TextRoom.tiles(words: List<TileWords>, cell: DpSize, iconFirst: Boolean = false): TileFit {
    val width = cell.width - TILE_SIDES * 2
    val height = cell.height - TILE_SIDES * 2

    fun fits(text: Int, width: Dp, height: Dp, lines: Int): Boolean = words.all { tile ->
        val name = text.sp
        val detail = (text - 1).sp
        wordWidth(tile.label, name, FontWeight.Medium) <= width &&
            lines(tile.label, name, FontWeight.Medium, width) <= lines &&
            (tile.detail == null || width(tile.detail, detail) <= width) &&
            height(tile.label, name, FontWeight.Medium, width) + (tile.detail?.let { line(detail) } ?: 0.dp) <= height
    }

    // In a low and wide cell the words stand better beside the icon.
    val forms = if (cell.width > cell.height * LOW) listOf(true, false) else listOf(false, true)
    for (text in LARGEST downTo SMALLEST) {
        val icon = (text * ICON_TO_TEXT).dp.coerceAtLeast(SMALLEST_ICON)
        for (beside in forms) {
            val fits = if (beside) {
                icon <= height && fits(text, width - icon - BESIDE - TILE_START * 2, height, lines = 1)
            } else {
                fits(text, width, height - icon - OVER, lines = 2)
            }
            if (fits) return TileFit(beside, icon, text.sp, lines = if (beside) 1 else 2)
        }
    }
    if (fits(SMALLEST, width, height - SMALLEST_ICON - OVER, lines = 2)) {
        return TileFit(false, SMALLEST_ICON, SMALLEST.sp, lines = 2)
    }
    if (!iconFirst && fits(SMALLEST, width, height, lines = 2)) return TileFit(false, null, SMALLEST.sp, lines = 2)
    return TileFit(false, minOf(cell.width, cell.height, LARGEST_ICON * 2) / 2, SMALLEST.sp, lines = 0)
}

/** What stands in a tile, as [fit] says. */
@Composable
internal fun TileContent(@DrawableRes icon: Int, words: TileWords, fit: TileFit, color: ColorProvider) {
    val align = if (fit.beside) TextAlign.Start else TextAlign.Center
    val picture = @Composable { size: Dp ->
        Image(
            provider = ImageProvider(icon),
            contentDescription = null,
            modifier = GlanceModifier.size(size),
            colorFilter = ColorFilter.tint(color),
        )
    }
    val texts = @Composable {
        Text(
            text = words.label,
            style = WidgetText.label(color, fit.text).copy(textAlign = align),
            maxLines = fit.lines,
        )
        words.detail?.let {
            Text(text = it, style = WidgetText.body(color, fit.detail).copy(textAlign = align), maxLines = 1)
        }
    }
    if (fit.beside) {
        Row(
            modifier = GlanceModifier.fillMaxSize().padding(horizontal = TILE_SIDES + TILE_START),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            fit.icon?.let { picture(it) }
            Spacer(GlanceModifier.width(BESIDE))
            Column { texts() }
        }
    } else {
        Column(
            modifier = GlanceModifier.fillMaxSize().padding(TILE_SIDES),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            fit.icon?.let { picture(it) }
            if (fit.lines > 0) {
                if (fit.icon != null) Spacer(GlanceModifier.height(OVER))
                texts()
            }
        }
    }
}

/**
 * [tiles] in the rows and columns of [grid], with a [gap] between them. When the last row is short its tiles share the
 * row, or, with [aligned], keep the columns of the others.
 */
@Composable
internal fun <T> Tiles(
    tiles: List<T>,
    grid: CellGrid,
    gap: Dp,
    aligned: Boolean = false,
    tile: @Composable (index: Int, tile: T, modifier: GlanceModifier) -> Unit,
) {
    Column(GlanceModifier.fillMaxSize()) {
        tiles.take(grid.cells).chunked(grid.columns).forEachIndexed { row, line ->
            if (row > 0) Spacer(GlanceModifier.height(gap))
            Row(GlanceModifier.fillMaxWidth().defaultWeight()) {
                line.forEachIndexed { column, it ->
                    if (column > 0) Spacer(GlanceModifier.width(gap))
                    tile(row * grid.columns + column, it, GlanceModifier.defaultWeight().fillMaxHeight())
                }
                if (aligned) {
                    repeat(grid.columns - line.size) {
                        Spacer(GlanceModifier.width(gap))
                        Spacer(GlanceModifier.defaultWeight())
                    }
                }
            }
        }
    }
}

private val TILE_SIDES = 2.dp

/** Before the icon and after the words that stand beside it. */
private val TILE_START = 10.dp
private val BESIDE = 8.dp
private val OVER = 3.dp
private val SMALLEST_ICON = 20.dp
private val LARGEST_ICON = 32.dp
private const val ICON_TO_TEXT = 1.8f
private const val LOW = 1.7f

/** The smallest label of the M3 type scale. */
private const val SMALLEST = 11
private const val LARGEST = 18

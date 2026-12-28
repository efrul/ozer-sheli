package io.github.efrul.ozersheli.designsystem.component

import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp

/** Whether the system font is so large that the usual layout has no room for it (docs/design/README.md §8). */
val isLargeFont: Boolean
    @Composable get() = LocalDensity.current.fontScale > LARGE_FONT

/** Whether two tiles with text fit side by side: with a very large font on a narrow phone they are one under another. */
@Composable
fun twoTilesFit(): Boolean = LocalConfiguration.current.screenWidthDp / LocalDensity.current.fontScale >= ROOM_FOR_TWO

/**
 * For a text on one line that has to be read whole, of [style]: with a large font it shrinks to its room, down to
 * [least]. Null with a usual font, where every such text fits: a size that is measured by steps is a part of a pixel off.
 */
@Composable
fun shrinkWhenLarge(style: TextStyle, least: TextUnit = 11.sp): TextAutoSize? =
    if (isLargeFont) shrinkToFit(style, least) else null

/** For a text of [style] that has little room with any font: it shrinks to fit it, down to [least]. */
fun shrinkToFit(style: TextStyle, least: TextUnit = 11.sp): TextAutoSize =
    TextAutoSize.StepBased(minFontSize = least, maxFontSize = style.fontSize, stepSize = 0.5.sp)

private const val LARGE_FONT = 1.4f

/** The width of the screen in dp over the scale of the font. */
private const val ROOM_FOR_TWO = 200f

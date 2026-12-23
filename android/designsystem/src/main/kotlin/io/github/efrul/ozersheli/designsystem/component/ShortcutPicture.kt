package io.github.efrul.ozersheli.designsystem.component

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.efrul.ozersheli.designsystem.icon.ShortcutIcon

/** [icon] in a circle of [size], as a launcher draws it. It says nothing to a screen reader: what is beside it does. */
@Composable
fun ShortcutPicture(icon: ShortcutIcon, modifier: Modifier = Modifier, size: Dp = 56.dp) {
    val ground = listOf(colorResource(icon.hue.light), colorResource(icon.hue.deep))
    val picture = painterResource(icon.picture)
    Spacer(
        modifier
            .size(size)
            .drawBehind {
                drawCircle(
                    Brush.linearGradient(ground, start = Offset.Zero, end = Offset(this.size.width, this.size.height)),
                )
                // Of the 108 that an adaptive icon is drawn in, the middle 72 are seen.
                val edge = this.size.minDimension / 4
                translate(-edge, -edge) { with(picture) { draw(this@drawBehind.size * 1.5f) } }
            },
    )
}

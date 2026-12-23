package io.github.efrul.ozersheli.ui.calendar

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateIntSize
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize

/**
 * A week of the month, [height] high, that opens and closes with it: as `AnimatedVisibility` with `expandVertically` and
 * `fadeIn` does, but a week that was seen stays composed while it is closed. Composing the closed weeks again took one
 * frame of the unfolding 100 to 150 ms on a phone of 2016.
 */
@Composable
fun FoldingWeek(open: Boolean, height: Dp, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val transition = updateTransition(open, label = "week")
    var seen by remember { mutableStateOf(open) }
    if (open) seen = true
    if (!seen) return
    val full = with(LocalDensity.current) { height.roundToPx() }
    val size = transition.animateIntSize(
        { spring(stiffness = Spring.StiffnessMediumLow, visibilityThreshold = IntSize.VisibilityThreshold) },
        label = "height",
    ) { IntSize(0, if (it) full else 0) }
    val alpha = transition.animateFloat({ spring(stiffness = Spring.StiffnessMediumLow) }, label = "alpha") {
        if (it) 1f else 0f
    }
    val closed = !transition.currentState && !transition.targetState
    Box(
        modifier
            .then(if (closed) Modifier.clearAndSetSemantics { } else Modifier)
            .graphicsLayer { clip = size.value.height < full }
            // Read here and not above: a frame of the fold only moves the weeks, with nothing in them measured again.
            .layout { measurable, constraints ->
                val week = measurable.measure(constraints)
                layout(week.width, size.value.height) {
                    if (!closed) week.placeWithLayer(0, size.value.height - week.height) { this.alpha = alpha.value }
                }
            }
            .height(height),
        propagateMinConstraints = true,
    ) { content() }
}

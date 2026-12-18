package io.github.efrul.ozersheli.designsystem.component

import androidx.compose.animation.core.animate
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.efrul.ozersheli.designsystem.R
import kotlinx.coroutines.delay

/**
 * A sheet that closes when dragged down (docs/design/screens.md §3, the design review, D25): it follows the finger and
 * fades, and past a third of its height or on a fling down it calls [onDismiss] and slides out; otherwise it springs
 * back. It returns to its place a moment later, for a window that is hidden and shown again rather than rebuilt.
 * Without [onDismiss] it does not move.
 */
@Composable
fun DragToDismiss(onDismiss: (() -> Unit)?, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    // One structure whether or not it can be dragged, so the content keeps its state when that changes.
    val dismiss by rememberUpdatedState(onDismiss)
    // Moved in the drag callback itself, so a short gesture of few touch events is measured in full when it ends.
    var dragged by remember { mutableFloatStateOf(0f) }
    var height by remember { mutableIntStateOf(0) }
    val fling = with(LocalDensity.current) { FLING_DP_PER_SECOND.dp.toPx() }
    val drag = rememberDraggableState { delta -> dragged = (dragged + delta).coerceAtLeast(0f) }
    Box(
        modifier
            .onSizeChanged { height = it.height }
            .graphicsLayer {
                translationY = dragged
                alpha = 1f - (dragged / height.coerceAtLeast(1)).coerceIn(0f, 1f)
            }
            .draggable(
                state = drag,
                orientation = Orientation.Vertical,
                enabled = onDismiss != null,
                onDragStopped = { velocity ->
                    val close = dismiss
                    if (close != null && (dragged > height / 3f || velocity > fling)) {
                        // Closed at once; the sheet slides out while its host takes it away.
                        close()
                        animate(dragged, height.toFloat()) { value, _ -> dragged = value }
                        delay(SETTLE_MS)
                        dragged = 0f
                    } else {
                        animate(dragged, 0f) { value, _ -> dragged = value }
                    }
                },
            ),
    ) { content() }
}

/**
 * The small bar on top of a sheet that shows it can be dragged. TalkBack reads it as a handle whose action closes the
 * sheet, since a drag is not available there.
 */
@Composable
fun DragHandle(onDismiss: (() -> Unit)?, modifier: Modifier = Modifier) {
    val description = stringResource(R.string.ds_sheet_handle)
    val close = stringResource(R.string.ds_sheet_close)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .semantics {
                contentDescription = description
                if (onDismiss != null) {
                    onClick(label = close) {
                        onDismiss()
                        true
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .padding(vertical = 4.dp)
                .size(width = 32.dp, height = 4.dp)
                .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f), CircleShape),
        )
    }
}

private const val FLING_DP_PER_SECOND = 1000

/** Longer than the exit animation of what closes, so the sheet is gone before it returns. */
private const val SETTLE_MS = 600L

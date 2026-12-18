package io.github.efrul.ozersheli.designsystem.component

import androidx.compose.animation.core.animate
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.efrul.ozersheli.designsystem.R
import kotlinx.coroutines.delay

/**
 * A sheet that closes when dragged down (docs/design/screens.md §3, the design review, D25): it follows the finger and
 * fades, and past a third of its height or on a fling down it calls [onDismiss] and slides out; otherwise it springs
 * back. It returns to its place a moment later, for a window that is hidden and shown again rather than rebuilt.
 * With [onExpand], a drag up past [EXPAND_DP] or a fling up calls it: the assistant window opens the app. The sheet
 * follows an upward drag at half the distance, as a hint, and springs back. Without either it does not move.
 */
@Composable
fun DragToDismiss(
    onDismiss: (() -> Unit)?,
    modifier: Modifier = Modifier,
    onExpand: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    // One structure whether or not it can be dragged, so the content keeps its state when that changes.
    val dismiss by rememberUpdatedState(onDismiss)
    val expand by rememberUpdatedState(onExpand)
    // Moved in the drag callback itself, so a short gesture of few touch events is measured in full when it ends.
    var dragged by remember { mutableFloatStateOf(0f) }
    var height by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    val fling = with(density) { FLING_DP_PER_SECOND.dp.toPx() }
    val up = with(density) { EXPAND_DP.dp.toPx() }
    val drag = rememberDraggableState { delta ->
        val floor = if (expand != null) -up * 2 else 0f
        dragged = (dragged + delta).coerceIn(floor, if (dismiss != null) Float.MAX_VALUE else 0f)
    }
    Box(
        modifier
            .onSizeChanged { height = it.height }
            .graphicsLayer {
                translationY = if (dragged < 0f) dragged / 2 else dragged
                alpha = 1f - (dragged / height.coerceAtLeast(1)).coerceIn(0f, 1f)
            }
            .draggable(
                state = drag,
                orientation = Orientation.Vertical,
                enabled = onDismiss != null || onExpand != null,
                onDragStopped = { velocity ->
                    val close = dismiss
                    val open = expand
                    when {
                        close != null && (dragged > height / 3f || velocity > fling) -> {
                            // Closed at once; the sheet slides out while its host takes it away.
                            close()
                            animate(dragged, height.toFloat()) { value, _ -> dragged = value }
                            delay(SETTLE_MS)
                            dragged = 0f
                        }

                        open != null && dragged < 0f && (dragged <= -up || velocity < -fling) -> {
                            open()
                            animate(dragged, 0f) { value, _ -> dragged = value }
                        }

                        else -> animate(dragged, 0f) { value, _ -> dragged = value }
                    }
                },
            ),
    ) { content() }
}

/**
 * The small bar on top of a sheet that shows it can be dragged. With [onExpand] a tap on it opens the app, as a drag up
 * does ([DragToDismiss]); TalkBack reads it as a handle whose action does the same, with "סגירה" as a second action.
 * Without it, its action closes the sheet, since a drag is not available in TalkBack.
 */
@Composable
fun DragHandle(onDismiss: (() -> Unit)?, modifier: Modifier = Modifier, onExpand: (() -> Unit)? = null) {
    val description = stringResource(R.string.ds_sheet_handle)
    val close = stringResource(R.string.ds_sheet_close)
    val open = stringResource(R.string.ds_sheet_open_app)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (onExpand != null) {
                    Modifier
                        .heightIn(min = 24.dp)
                        .clickable(
                            interactionSource = null,
                            indication = null,
                            onClickLabel = open,
                            role = Role.Button,
                            onClick = onExpand,
                        )
                } else {
                    Modifier
                },
            )
            .semantics {
                contentDescription = description
                when {
                    onExpand != null -> {
                        onClick(label = open) {
                            onExpand()
                            true
                        }
                        if (onDismiss != null) {
                            customActions = listOf(
                                CustomAccessibilityAction(close) {
                                    onDismiss()
                                    true
                                },
                            )
                        }
                    }

                    onDismiss != null -> onClick(label = close) {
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

/** How far up a sheet is dragged to open the app ([DragToDismiss] with onExpand). */
private const val EXPAND_DP = 48

/** Longer than the exit animation of what closes, so the sheet is gone before it returns. */
private const val SETTLE_MS = 600L

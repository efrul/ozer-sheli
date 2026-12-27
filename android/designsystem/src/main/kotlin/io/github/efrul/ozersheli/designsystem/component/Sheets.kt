package io.github.efrul.ozersheli.designsystem.component

import androidx.compose.animation.core.animate
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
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
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import io.github.efrul.ozersheli.designsystem.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * A sheet that closes when dragged down (docs/design/screens.md §3, the design review, D25): it follows the finger and
 * fades, and past a third of its height or on a fling down it calls [onDismiss] and slides out; otherwise it springs
 * back. It returns to its place a moment later, for a window that is hidden and shown again rather than rebuilt.
 * With [onExpand], a drag up past [EXPAND_DP] or a fling up calls it: the assistant window opens the app. The sheet
 * follows an upward drag at half the distance, as a hint, and springs back. Without either it does not move.
 *
 * Content that scrolls keeps the drags that start on it, and the sheet gets one only when the content was already at
 * that edge as it began (the use review, U5). So reading on to the end of a long answer does not open the app, and
 * going back to its top does not close the window.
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
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val sheet = remember(density, scope) {
        SheetDrag(
            dismiss = { dismiss },
            expand = { expand },
            up = with(density) { EXPAND_DP.dp.toPx() },
            fling = with(density) { FLING_DP_PER_SECOND.dp.toPx() },
            scope = scope,
        )
    }
    Box(
        modifier
            .onSizeChanged { sheet.height = it.height }
            .pointerInput(sheet) { awaitEachGesture { with(sheet) { follow() } } }
            .graphicsLayer {
                translationY = if (sheet.offset < 0f) sheet.offset / 2 else sheet.offset
                alpha = 1f - (sheet.offset / sheet.height.coerceAtLeast(1)).coerceIn(0f, 1f)
            }
            .nestedScroll(sheet)
            .draggable(
                state = rememberDraggableState { sheet.move(it) },
                orientation = Orientation.Vertical,
                enabled = onDismiss != null || onExpand != null,
                onDragStopped = { velocity -> sheet.release(velocity) },
            ),
    ) { content() }
}

/**
 * How far a finger moved a sheet, and what follows when it lets go. Drags on the sheet itself come straight to [move]
 * and [release]; the ones on content that scrolls come as nested scrolls, what the content left of them.
 */
@Stable
private class SheetDrag(
    private val dismiss: () -> (() -> Unit)?,
    private val expand: () -> (() -> Unit)?,
    private val up: Float,
    private val fling: Float,
    private val scope: CoroutineScope,
) : NestedScrollConnection {
    var height by mutableIntStateOf(0)

    /** Moved in the drag callback itself, so a short gesture of few touch events is measured in full when it ends. */
    var offset by mutableFloatStateOf(0f)
        private set

    /**
     * A finger drags, and has not scrolled the content: what the content leaves of the drag moves the sheet. Scrolls
     * without a finger (TalkBack, a mouse wheel) never do.
     */
    private var touched = false

    /** One touch, from the finger's first contact until it leaves. It is only watched, and consumes nothing. */
    suspend fun AwaitPointerEventScope.follow() {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        touched = true
        var farthest = 0f
        do {
            val event = awaitPointerEvent(PointerEventPass.Final)
            farthest = maxOf(farthest, event.changes.maxOf { (it.position - down.position).getDistance() })
        } while (event.changes.any { it.pressed })
        // A tap is over. The content hands over the last of a drag only now, and then its fling ([onPreFling]).
        if (farthest < viewConfiguration.touchSlop) touched = false
    }

    /** Moves the sheet by [delta] as far as it goes, and returns how far it went. */
    fun move(delta: Float): Float {
        val before = offset
        val floor = if (expand() != null) -up * 2 else 0f
        offset = (before + delta).coerceIn(floor, if (dismiss() != null) Float.MAX_VALUE else 0f)
        return offset - before
    }

    suspend fun release(velocity: Float) {
        val close = dismiss()
        val open = expand()
        when {
            close != null && (offset > height / 3f || velocity > fling) -> {
                // Closed at once; the sheet slides out while its host takes it away.
                close()
                animate(offset, height.toFloat()) { value, _ -> offset = value }
                delay(SETTLE_MS)
                offset = 0f
            }

            open != null && offset < 0f && (offset <= -up || velocity < -fling) -> {
                open()
                animate(offset, 0f) { value, _ -> offset = value }
            }

            else -> animate(offset, 0f) { value, _ -> offset = value }
        }
    }

    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        // A sheet that moved comes back with the finger before its content scrolls on.
        if (!touched || offset == 0f) return Offset.Zero
        val back = if (offset > 0f) available.y.coerceIn(-offset, 0f) else available.y.coerceIn(0f, -offset)
        return Offset(0f, move(back))
    }

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (source != NestedScrollSource.UserInput) return Offset.Zero
        if (consumed.y != 0f) touched = false
        return if (touched) Offset(0f, move(available.y)) else Offset.Zero
    }

    override suspend fun onPreFling(available: Velocity): Velocity {
        // The end of a drag on the content, also of one without a fling.
        touched = false
        if (offset == 0f) return Velocity.Zero
        // In the sheet's own scope: the content may leave the screen before the sheet has settled.
        scope.launch { release(available.y) }
        return available
    }
}

/**
 * The place around what is open, where a tap closes it ([onClose]). TalkBack reads it as "סגירה", after everything else,
 * as it does the dim behind Material's own sheet.
 */
@Composable
fun Modifier.closesOnTap(onClose: () -> Unit): Modifier {
    val name = stringResource(R.string.ds_sheet_close)
    return clickable(interactionSource = null, indication = null, onClick = onClose).semantics {
        contentDescription = name
        traversalIndex = 1f
    }
}

/**
 * The small bar on top of a sheet that shows it can be dragged. With [onExpand] a tap on it opens the app, as a drag up
 * does ([DragToDismiss]); TalkBack reads it as a handle whose action does the same, with "סגירה" as a second action.
 * Without it, its action closes the sheet, since a drag is not available in TalkBack. A [floating] handle
 * is not on a sheet's own surface but over another app, whatever its colors: white, with a shadow.
 */
@Composable
fun DragHandle(
    onDismiss: (() -> Unit)?,
    modifier: Modifier = Modifier,
    onExpand: (() -> Unit)? = null,
    floating: Boolean = false,
) {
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
        val color = if (floating) Color.White else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
        Box(
            Modifier
                .padding(vertical = 4.dp)
                .size(width = 34.dp, height = 4.dp)
                .then(if (floating) Modifier.shadow(3.dp, CircleShape) else Modifier)
                .background(color, CircleShape),
        )
    }
}

private const val FLING_DP_PER_SECOND = 1000

/** How far up a sheet is dragged to open the app ([DragToDismiss] with onExpand). */
private const val EXPAND_DP = 48

/** Longer than the exit animation of what closes, so the sheet is gone before it returns. */
private const val SETTLE_MS = 600L

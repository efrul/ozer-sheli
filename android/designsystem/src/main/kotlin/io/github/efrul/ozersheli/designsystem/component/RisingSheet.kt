package io.github.efrul.ozersheli.designsystem.component

import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.dp
import io.github.efrul.ozersheli.designsystem.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * A sheet that rises from the bottom of the window, as wide as it is (docs/design/README.md, "גיליונות"): as tall as its
 * [content] at first, up to the whole window when dragged or scrolled up, and closed when dragged down. It is part of the
 * screen and not a window of its own, so it works in the assistant's window too, and what stands over it, like the
 * command bar, stays in its place while the sheet comes and goes behind it: [below] is the height it takes, and the
 * content scrolls clear of it. It is read as the sheet is laid out and drawn, so a bar that goes up with the keyboard
 * does not compose the sheet again on every frame.
 *
 * With [onExpand] there is more above the sheet than its own content, such as the app over the assistant's window: a
 * pull up past [EXPAND], a fling up or a tap on the handle goes on to it. Content that does not all fit keeps the drags
 * that start on it, to grow and be read to its end (the use review, U5); the handle still opens what is above.
 *
 * [content] is kept while the sheet goes down, so it has to show what it showed when [open] was still true. With [dim]
 * the screen behind it is darker, and a tap there closes it. Another [contentKey] is other content, which starts at its
 * top and at its own height, also when the sheet was pulled up for what was there before. [onTouch] is called when the
 * sheet is dragged or scrolled, and [onBounds] with the part of the window it takes.
 */
@Composable
fun RisingSheet(
    open: Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    below: () -> Int = { 0 },
    dim: Boolean = true,
    title: String? = null,
    contentKey: Any? = null,
    onExpand: (() -> Unit)? = null,
    onTouch: () -> Unit = {},
    onBounds: (Rect?) -> Unit = {},
    content: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val dismiss by rememberUpdatedState(onDismiss)
    val expand by rememberUpdatedState(onExpand)
    val touch by rememberUpdatedState(onTouch)
    val bounds by rememberUpdatedState(onBounds)
    val scroll = remember(contentKey) { ScrollState(0) }
    val scrolls by rememberUpdatedState(scroll)
    val window = LocalWindowInfo.current.containerSize.height
    val statusBar = WindowInsets.statusBars.getTop(density)
    val state = remember(density, scope) {
        RisingSheetState(
            scope = scope,
            fling = with(density) { FLING.dp.toPx() },
            far = with(density) { EXPAND.toPx() },
            onDismiss = { dismiss() },
            expand = { expand },
            onTouch = { touch() },
        )
    }
    state.most = (window * FITTED_MOST).roundToInt()
    state.top = statusBar
    LaunchedEffect(open) { if (open) state.rise() else state.sink() }
    LaunchedEffect(contentKey) { state.rest() }
    val shown by remember(state) { derivedStateOf { state.position > CLOSED } }
    // Without this the bounds of a sheet that is gone would stay the last ones it had.
    LaunchedEffect(shown) { if (!shown) bounds(null) }
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        if (dim && (open || shown)) {
            Box(
                Modifier
                    .fillMaxSize()
                    .drawBehind { drawRect(Color.Black, alpha = DIM * (state.position + 1f).coerceIn(0f, 1f)) }
                    .pointerInput(open) { if (open) detectTapGestures { dismiss() } },
            )
        }
        if (!open && !shown) return@Box
        Box(
            Modifier
                .widthIn(max = MAX_WIDTH)
                .fillMaxWidth()
                .graphicsLayer {
                    shadowElevation = SHADOW.toPx()
                    shape = SheetShape(CORNER.toPx() * (1f - state.reachesTop))
                    clip = true
                }
                .background(MaterialTheme.colorScheme.surface)
                .onGloballyPositioned { bounds(it.boundsInWindow()) }
                .pointerInput(state) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        state.touched(contentFits = scrolls.maxValue == 0)
                    }
                }
                .nestedScroll(state)
                .draggable(
                    state = rememberDraggableState { state.move(it) },
                    orientation = Orientation.Vertical,
                    onDragStopped = { state.release(it) },
                )
                .semantics {
                    isTraversalGroup = true
                    if (title != null) paneTitle = title
                }
                .risingHeight(state),
        ) {
            Column(Modifier.fillMaxWidth()) {
                Handle(state, onExpand)
                val surface = MaterialTheme.colorScheme.surface
                Column(
                    Modifier
                        .weight(1f, fill = false)
                        .clipToBounds()
                        .drawWithContent {
                            drawContent()
                            // What scrolls under the bar fades out behind it.
                            val bar = below()
                            if (bar > 0) {
                                val top = size.height - bar
                                val fade = Brush.verticalGradient(
                                    0f to surface.copy(alpha = 0f),
                                    0.3f to surface,
                                    startY = top,
                                    endY = size.height,
                                )
                                drawRect(fade, Offset(0f, top), Size(size.width, bar.toFloat()))
                            }
                        }
                        .verticalScroll(scroll),
                ) {
                    // No Surface around it, which would say what color is written on it.
                    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
                        content()
                    }
                    Spacer(
                        Modifier.layout { measurable, constraints ->
                            val height = constraints.constrainHeight(below())
                            val placeable = measurable.measure(constraints.copy(minHeight = height, maxHeight = height))
                            layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                        },
                    )
                }
            }
        }
    }
}

/**
 * The bar on top of the sheet. A tap makes the sheet as tall as the window, and back, or opens what is above it
 * ([onExpand]); TalkBack can also close it.
 */
@Composable
private fun Handle(state: RisingSheetState, onExpand: (() -> Unit)?) {
    val description = stringResource(R.string.ds_sheet_handle)
    val label = stringResource(
        when {
            onExpand != null -> R.string.ds_sheet_open_app
            state.isFull -> R.string.ds_sheet_shrink
            else -> R.string.ds_sheet_grow
        },
    )
    val close = stringResource(R.string.ds_sheet_close)
    Box(
        Modifier
            .fillMaxWidth()
            .height(HANDLE_HEIGHT)
            .pointerInput(state) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    state.handleTouched()
                }
            }
            .clickable(interactionSource = null, indication = null, onClickLabel = label, role = Role.Button) {
                when {
                    onExpand != null -> state.open(onExpand)
                    state.isFull -> state.fit()
                    else -> state.fill()
                }
            }
            .semantics {
                contentDescription = description
                customActions = listOf(
                    CustomAccessibilityAction(close) {
                        state.close()
                        true
                    },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(width = 34.dp, height = 4.dp)
                .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f), CircleShape),
        )
    }
}

/**
 * The height of the sheet for where it stands ([RisingSheetState.position]): the content's own up to there, and what is
 * between it and the whole window above. In the whole window, what is under the status bar is left empty.
 */
private fun Modifier.risingHeight(state: RisingSheetState): Modifier = layout { measurable, constraints ->
    val room = constraints.maxHeight
    val position = state.position
    if (position > 0f) {
        state.room = room
        val height = state.height.roundToInt().coerceIn(0, room)
        val inset = max(0, state.top - (room - height))
        val placeable = measurable.measure(Constraints.fixed(constraints.maxWidth, max(0, height - inset)))
        layout(placeable.width, height) { placeable.place(0, inset) }
    } else {
        val most = min(room, state.most)
        val placeable = measurable.measure(constraints.copy(minHeight = 0, maxHeight = most))
        state.measured(placeable.height, room)
        val height = state.height.roundToInt().coerceIn(0, room)
        // On its way down from the whole window ([RisingSheetState.rest]) it is still under the status bar.
        layout(placeable.width, height) { placeable.place(0, max(0, state.top - (room - height))) }
    }
}

/** Where a [RisingSheet] stands, and how a finger moves it. */
@Stable
private class RisingSheetState(
    private val scope: CoroutineScope,
    private val fling: Float,
    /** How far up a sheet is pulled, in pixels, to go on to what is above it. */
    private val far: Float,
    private val onDismiss: () -> Unit,
    /** Opens what is above the sheet, or null when the whole window is the most it can be. */
    private val expand: () -> (() -> Unit)?,
    private val onTouch: () -> Unit,
) : NestedScrollConnection {
    /** [CLOSED] (-1), [FITTED] (0) as tall as the content, [FULL] (1) the whole window, and everything between them. */
    var position by mutableFloatStateOf(CLOSED)
        private set

    /** Where it is going, or stands. */
    private var target by mutableFloatStateOf(CLOSED)

    /** The height of the content, on the way there from the content before it. */
    var fitted by mutableFloatStateOf(0f)
        private set
    private var fittedTarget = 0

    /** The most the content takes before the sheet is dragged up, and the height of the status bar, in pixels. */
    var most by mutableIntStateOf(0)
    var top by mutableIntStateOf(0)
    var room = 0
    private var moving: Job? = null
    private var resizing: Job? = null

    /** The finger that is down now scrolled the content: going back to its top does not close the sheet (U5). */
    private var scrolled = false

    /** That finger pulls the sheet up to what is above it: it came down on the handle, or on content that all fits. */
    private var pullsOpen = false

    /** How high the sheet stood when it came down, in pixels. */
    private var heldAt = 0f

    val isFull: Boolean get() = target == FULL

    /** The height that is in sight, in pixels. */
    val height: Float
        get() = if (position > 0f) fitted + position * (room - fitted) else fitted * (1f + position)

    /** 0 until the sheet touches the status bar, and 1 at the top of the window: its corners are square there. */
    val reachesTop: Float
        get() = if (top == 0) 0f else (1f - (room - height) / top).coerceIn(0f, 1f)

    /** The content is [height] tall now. A sheet in sight goes there, and one that is about to rise starts from it. */
    fun measured(height: Int, room: Int) {
        this.room = room
        if (height == fittedTarget) return
        val first = fittedTarget == 0 || position <= CLOSED
        fittedTarget = height
        resizing?.cancel()
        if (first) {
            fitted = height.toFloat()
        } else {
            resizing = scope.launch {
                animate(fitted, height.toFloat(), animationSpec = spring(stiffness = STIFFNESS)) { value, _ ->
                    fitted = value
                }
            }
        }
    }

    /** A finger came down. */
    fun touched(contentFits: Boolean) {
        scrolled = false
        pullsOpen = contentFits
        heldAt = height
    }

    /** It came down on the handle, which hears of it after the whole sheet did. */
    fun handleTouched() {
        pullsOpen = true
    }

    fun rise() = go(if (target == FULL) FULL else FITTED)

    fun sink() = go(CLOSED)

    fun fill() {
        onTouch()
        go(FULL)
    }

    fun fit() {
        onTouch()
        go(FITTED)
    }

    fun close() {
        go(CLOSED)
        onDismiss()
    }

    /** On to what is above the sheet: it fills the window on the way there. */
    fun open(expand: () -> Unit) {
        fill()
        expand()
    }

    /** Other content came into a sheet that is the whole window: from there it goes to the height of that content. */
    fun rest() {
        if (target != FULL) return
        moving?.cancel()
        fitted = height
        fittedTarget = UNKNOWN
        position = FITTED
        target = FITTED
    }

    private fun go(to: Float, velocity: Float = 0f) {
        target = to
        moving?.cancel()
        if (position == to) return
        moving = scope.launch {
            val spec = if (to == CLOSED) {
                tween<Float>(CLOSE_MS, easing = FastOutLinearInEasing)
            } else {
                spring(stiffness = STIFFNESS, visibilityThreshold = 0.001f)
            }
            animate(position, to, velocity, spec) { value, _ -> position = value }
        }
    }

    /** Moves the edge of the sheet by [delta] pixels, down when it is positive, and returns how far it went. */
    fun move(delta: Float): Float {
        if (target == CLOSED && moving?.isActive == true) return 0f
        moving?.cancel()
        onTouch()
        val before = height
        val next = (before - delta).coerceIn(0f, room.toFloat())
        val more = (room - fitted).coerceAtLeast(1f)
        position = if (next > fitted) (next - fitted) / more else next / fitted.coerceAtLeast(1f) - 1f
        return before - next
    }

    /** The finger let go at [velocity] pixels a second: on to the place in its direction, or back to the nearest one. */
    fun release(velocity: Float) {
        val above = expand().takeIf { pullsOpen && position > FITTED }
        when {
            above != null && (velocity < -fling || (velocity <= fling && height - heldAt > far)) -> open(above)
            velocity > fling -> if (position > 0f) go(FITTED) else close()
            velocity < -fling -> go(if (position < 0f) FITTED else FULL)
            position > HALF -> go(FULL)
            position < -CLOSE_PAST -> close()
            else -> go(FITTED)
        }
    }

    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        // Up: the sheet first, until it is the whole window, and then what is in it. Down: a sheet that was pulled down
        // comes back up before its content scrolls.
        if (source != NestedScrollSource.UserInput || available.y >= 0f || position >= FULL) return Offset.Zero
        return Offset(0f, move(available.y))
    }

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (source != NestedScrollSource.UserInput) return Offset.Zero
        if (consumed.y != 0f) {
            scrolled = true
            onTouch()
        }
        // Down, when the content was at its top as the finger came down: the sheet.
        return if (available.y > 0f && !scrolled) Offset(0f, move(available.y)) else Offset.Zero
    }

    override suspend fun onPreFling(available: Velocity): Velocity {
        when {
            position == FITTED -> return Velocity.Zero

            // Pulled to the top of the window: it stays there, and what is in it goes on scrolling.
            position == FULL && (target == FULL || !pullsOpen || expand() == null) -> {
                target = FULL
                return Velocity.Zero
            }
        }
        release(available.y)
        return available
    }
}

/** A rectangle with its two top corners round. */
private class SheetShape(private val radius: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        Outline.Rounded(
            RoundRect(Rect(Offset.Zero, size), topLeft = CornerRadius(radius), topRight = CornerRadius(radius)),
        )
}

/** No content was measured since the sheet became other content. */
private const val UNKNOWN = -1

private const val CLOSED = -1f
private const val FITTED = 0f
private const val FULL = 1f

/** A sheet let go above the middle goes on to the whole window. */
private const val HALF = 0.4f

/** A sheet let go this far down closes. */
private const val CLOSE_PAST = 0.3f

/** A pull up this far opens what is above the sheet, as the assistant's own handle does ([DragToDismiss]). */
private val EXPAND = 48.dp

/** The most of the window that a sheet takes by itself: what is behind it stays in sight. */
private const val FITTED_MOST = 0.86f
private const val DIM = 0.32f
private const val FLING = 700
private const val CLOSE_MS = 180

/** The sheet is in its place in a sixth of a second: whoever asked waits for what is written on it. */
private const val STIFFNESS = 1500f
private val MAX_WIDTH = 640.dp
private val CORNER = 28.dp
private val SHADOW = 8.dp
private val HANDLE_HEIGHT = 26.dp

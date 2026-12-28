package io.github.efrul.ozersheli.ui.common

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import androidx.compose.ui.zIndex
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Things dragged into a new order: the rows of a group, or the tiles of a [grid]. The one that is held follows the
 * finger, and takes the place of another once it is nearer to that place than to its own, while the others move aside.
 * The order is kept here from the start of the drag until the saved one is the same ([settle]), so that nothing jumps
 * back while it is being saved.
 *
 * The things are the children of one layout, which has [reorderHost], and each of them has [reorderItem]. A row is
 * dragged by its [DragHandle], and a tile by a long press ([reorderByLongPress]), as on a phone's home screen.
 */
@Stable
class Reorder<K : Any>(private val grid: Boolean = false) {
    private var order by mutableStateOf<List<K>?>(null)

    /** The one under the finger. */
    var held by mutableStateOf<K?>(null)
        private set

    /** Where the finger is, in the coordinates of the window's content. */
    private var finger by mutableStateOf(Offset.Zero)

    /** The point that the finger holds, from the top left of the thing; null until that is laid out. */
    private var grip: Offset? = null

    /** The finger moved since it took hold: only then does an edge scroll. */
    private var dragged = false

    /** Counts the scrolls under a finger that rests, after each of which the held one is placed again. */
    private var scrolls by mutableIntStateOf(0)
    private var host: LayoutCoordinates? = null
    private val places = HashMap<K, Rect>()

    /** Set from a change of places until the held one is laid out in its new one: what is known before that is old. */
    private var moving = false

    /** [saved] in the order it is being dragged into. */
    fun arrange(saved: List<K>): List<K> {
        val shown = order ?: return saved
        return shown.filter { it in saved } + saved.filter { it !in shown }
    }

    /**
     * Picks [key] up at [at], in the window's content. It stays where it is, or where it is first laid out, until the
     * finger moves.
     */
    fun hold(key: K, at: Offset, saved: List<K>) {
        order = arrange(saved)
        finger = at
        moving = false
        dragged = false
        grip = places[key]?.let(::gripOf)
        held = key
    }

    /** The finger is at [to]; whether the held one took another place. */
    fun drag(to: Offset): Boolean {
        val key = held ?: return false
        finger = to
        dragged = true
        val shown = order ?: return false
        val own = places[key]?.takeIf { !moving } ?: return false
        val point = local(to) ?: return false
        val middle = point - (grip ?: own.half()) + own.half()
        val from = shown.indexOf(key)
        val next = shown.indices.minByOrNull { index ->
            // Where its middle would be in the place of the one at [index]: they may be of different heights.
            val there = places[shown[index]] ?: return@minByOrNull Float.MAX_VALUE
            val center = when {
                index > from -> there.bottomRight - own.half()
                index < from -> there.topLeft + own.half()
                else -> own.center
            }
            if (grid) (center - middle).getDistanceSquared() else (center.y - middle.y) * (center.y - middle.y)
        } ?: return false
        if (next == from) return false
        order = shown.moved(from, next)
        moving = true
        return true
    }

    /** The finger lifted: the new order to save, or null when it is as [saved]. */
    fun drop(saved: List<K>): List<K>? {
        held = null
        return arrange(saved).takeIf { it != saved }
    }

    /** Moves [key] by [by] places without a finger (TalkBack): the new order to save, or null at the end of it. */
    fun move(key: K, by: Int, saved: List<K>): List<K>? {
        val shown = arrange(saved)
        val from = shown.indexOf(key)
        if (from < 0 || from + by !in shown.indices) return null
        return shown.moved(from, from + by).also { order = it }
    }

    /** [saved] was read again: once it is the order shown here, it is followed from then on. */
    fun settle(saved: List<K>) {
        if (held == null && order != null && order == saved) order = null
    }

    /** Which one is at [point] of the host. */
    internal fun at(point: Offset): K? = places.entries.firstOrNull { point in it.value }?.key

    internal fun attach(coordinates: LayoutCoordinates) {
        host = coordinates
    }

    internal fun placed(key: K, place: Rect) {
        places[key] = place
        if (key != held) return
        moving = false
        if (grip == null) grip = gripOf(place)
    }

    internal fun removed(key: K) {
        places.remove(key)
    }

    /** Where the held one is drawn: under the finger, and in its column when it is a row. */
    internal fun position(place: Rect): Offset {
        scrolls
        val point = local(finger) ?: return place.topLeft
        val at = point - (grip ?: place.half())
        return if (grid) at else Offset(place.left, at.y)
    }

    /** How far the finger is past the visible part of the things, less [edge]: negative above it, 0 inside. */
    internal fun pastEdge(edge: Float): Float {
        val shown = host?.takeIf { dragged && it.isAttached } ?: return 0f
        val visible = shown.boundsInRoot()
        val top = shown.positionInRoot().y
        return when {
            finger.y < visible.top + edge && top < visible.top -> finger.y - visible.top - edge

            finger.y > visible.bottom - edge && top + shown.size.height > visible.bottom ->
                finger.y - visible.bottom + edge

            else -> 0f
        }
    }

    internal fun scrolled() {
        scrolls++
        drag(finger)
    }

    private fun gripOf(place: Rect): Offset? = local(finger)?.minus(place.topLeft)

    private fun local(point: Offset): Offset? =
        host?.takeIf { it.isAttached }?.let { it.localPositionOf(it.findRootCoordinates(), point) }

    private fun Rect.half() = Offset(width / 2, height / 2)

    private fun List<K>.moved(from: Int, to: Int): List<K> = toMutableList().apply { add(to, removeAt(from)) }
}

/** A [Reorder] that follows [saved] whenever it is read again. */
@Composable
fun <K : Any> rememberReorder(saved: List<K>, grid: Boolean = false): Reorder<K> {
    val reorder = remember { Reorder<K>(grid) }
    LaunchedEffect(reorder, saved) { reorder.settle(saved) }
    return reorder
}

/** The layout whose children are dragged. Near the edge of what is seen of it, [scroll] moves on under the finger. */
@Composable
fun <K : Any> Modifier.reorderHost(reorder: Reorder<K>, scroll: ScrollableState? = null): Modifier {
    if (scroll != null && reorder.held != null) {
        val edge = with(LocalDensity.current) { SCROLL_EDGE.toPx() }
        LaunchedEffect(reorder, scroll) {
            while (true) {
                withInfiniteAnimationFrameNanos { }
                val past = reorder.pastEdge(edge)
                if (past != 0f && scroll.scrollBy(past * SCROLL_SHARE) != 0f) reorder.scrolled()
            }
        }
    }
    return onPlaced(reorder::attach)
}

/** One of the things: drawn under the finger while it is held, and moving to its place when another takes it. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun <K : Any> Modifier.reorderItem(reorder: Reorder<K>, key: K): Modifier {
    val scope = rememberCoroutineScope()
    val spec = MaterialTheme.motionScheme.fastSpatialSpec<Offset>()
    val still = OzerTheme.reducedMotion
    val glide = remember(key) { Glide() }
    DisposableEffect(reorder, key) { onDispose { reorder.removed(key) } }
    val held = reorder.held == key
    return this
        .zIndex(if (held) 1f else 0f)
        .layout { measurable, constraints ->
            val thing = measurable.measure(constraints)
            layout(thing.width, thing.height) {
                val here = coordinates?.positionInParent()
                if (here == null) {
                    thing.place(IntOffset.Zero)
                    return@layout
                }
                val place = Rect(here, Size(thing.width.toFloat(), thing.height.toFloat()))
                reorder.placed(key, place)
                val at = if (held) {
                    glide.hold(reorder.position(place))
                } else {
                    glide.to(
                        here,
                        scope,
                        spec.takeIf {
                            !still
                        },
                    )
                }
                thing.place((at - here).round())
            }
        }
}

/** What is [held] stands over the others: a little larger, and with a shadow. Goes after [reorderItem]. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun Modifier.lifted(held: Boolean, shape: Shape): Modifier {
    val up by animateFloatAsState(if (held) 1f else 0f, MaterialTheme.motionScheme.fastEffectsSpec(), label = "lifted")
    return graphicsLayer {
        scaleX = 1f + LIFTED_SCALE * up
        scaleY = scaleX
        shadowElevation = LIFTED_SHADOW.toPx() * up
        this.shape = shape
    }
}

/** The way of a thing to its place, from where it was last seen. */
private class Glide {
    private val at = Animatable(Offset.Zero, Offset.VectorConverter)
    private var place: Offset? = null
    private var seen: Offset? = null

    /** It is held at [point], and will go to its place from there. */
    fun hold(point: Offset): Offset {
        seen = point
        place = null
        return point
    }

    /** Where it is drawn now on its way to [target]; without a [spec] it is there at once. */
    fun to(target: Offset, scope: CoroutineScope, spec: FiniteAnimationSpec<Offset>?): Offset {
        // Read first, so that each step of the way lays it out again.
        val now = at.value
        if (place == target) return now.also { seen = it }
        val from = seen
        place = target
        if (from == null || spec == null) {
            seen = target
            scope.launch { at.snapTo(target) }
            return target
        }
        scope.launch {
            at.snapTo(from)
            at.animateTo(target, spec)
        }
        return from
    }
}

/**
 * A long press on one of the things picks it up, and it is dropped where the finger lifts: [onDrop] gets the new order,
 * and [onStay] the one that was held and never moved. What is under the finger gets nothing of a drag, not even the
 * tap at its end. Where the things are not here yet, [find] says which one is pressed at a point, and [onHold] brings
 * them, with the finger in the window's content.
 */
@Composable
fun <K : Any> Modifier.reorderByLongPress(
    reorder: Reorder<K>,
    saved: List<K>,
    onDrop: (List<K>) -> Unit,
    onStay: (K) -> Unit = {},
    find: (Offset) -> K? = reorder::at,
    onHold: (K, Offset) -> Unit = { _, _ -> },
): Modifier {
    val haptics = LocalHapticFeedback.current
    val latest by rememberUpdatedState(saved)
    val dropped by rememberUpdatedState(onDrop)
    val stayed by rememberUpdatedState(onStay)
    val finds by rememberUpdatedState(find)
    val holds by rememberUpdatedState(onHold)
    val own = remember { Here() }
    return onPlaced { own.coordinates = it }.pointerInput(reorder) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val long = awaitLongPressOrCancellation(down.id) ?: return@awaitEachGesture
            // By its handle.
            if (reorder.held != null) return@awaitEachGesture
            val key = finds(long.position) ?: return@awaitEachGesture
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            val root = own.root(long.position)
            reorder.hold(key, root, latest)
            holds(key, root)
            var moved = false
            do {
                // Before what is under the finger, which would scroll with it, or take the end of the drag for a tap.
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val change = event.changes.firstOrNull { it.id == down.id }
                event.changes.forEach { it.consume() }
                if (change != null && change.pressed) {
                    if ((change.position - long.position).getDistance() > viewConfiguration.touchSlop) moved = true
                    if (moved && reorder.drag(own.root(change.position))) {
                        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                    }
                }
            } while (change != null && change.pressed)
            reorder.drop(latest)?.let(dropped)
            if (!moved) stayed(key)
        }
    }
}

/**
 * Drags from the moment the finger is down, as by a handle: [onStart] gets where it is, [onDrag] each move, and [onEnd]
 * comes when it lifts. The press is taken, so the row under the handle answers neither a tap there nor a long press by
 * a finger that rests before it moves.
 */
internal suspend fun PointerInputScope.dragByHandle(
    onStart: (Offset) -> Unit,
    onDrag: (PointerInputChange) -> Unit,
    onEnd: () -> Unit,
) = awaitEachGesture {
    val down = awaitFirstDown(requireUnconsumed = false)
    down.consume()
    onStart(down.position)
    try {
        drag(down.id) { change ->
            onDrag(change)
            change.consume()
        }
    } finally {
        onEnd()
    }
}

/** The dots at the end of a row, by which it is dragged. */
@Composable
fun <K : Any> DragHandle(
    reorder: Reorder<K>,
    key: K,
    saved: List<K>,
    onDrop: (List<K>) -> Unit,
    tag: String,
    tint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    val haptics = LocalHapticFeedback.current
    val latest by rememberUpdatedState(saved)
    val dropped by rememberUpdatedState(onDrop)
    val own = remember { Here() }
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(48.dp)
            .testTag(tag)
            .onPlaced { own.coordinates = it }
            .pointerInput(reorder, key) {
                dragByHandle(
                    onStart = { reorder.hold(key, own.root(it), latest) },
                    onDrag = { change ->
                        if (reorder.drag(own.root(change.position))) {
                            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        }
                    },
                    onEnd = { reorder.drop(latest)?.let(dropped) },
                )
            },
    ) {
        Icon(
            painter = painterResource(OzerIcons.DragIndicator),
            contentDescription = null,
            tint = tint,
        )
    }
}

/** "הזזה למעלה" and "הזזה למטה" for TalkBack, on the row of [key]. */
@Composable
fun <K : Any> Modifier.reorderActions(
    reorder: Reorder<K>,
    key: K,
    saved: List<K>,
    onDrop: (List<K>) -> Unit,
): Modifier {
    val moves = reorderMoves(reorder, key, saved, onDrop)
    return semantics { customActions = moves }
}

/** What [reorderActions] gives a row, for one that has actions of its own beside them. */
@Composable
internal fun <K : Any> reorderMoves(
    reorder: Reorder<K>,
    key: K,
    saved: List<K>,
    onDrop: (List<K>) -> Unit,
): List<CustomAccessibilityAction> {
    val up = stringResource(R.string.list_item_move_up)
    val down = stringResource(R.string.list_item_move_down)
    val shown = reorder.arrange(saved)
    fun action(label: String, by: Int) = CustomAccessibilityAction(label) {
        reorder.move(key, by, saved)?.let(onDrop) != null
    }
    return listOfNotNull(
        action(up, -1).takeIf { shown.firstOrNull() != key },
        action(down, 1).takeIf { shown.lastOrNull() != key },
    )
}

/** Where a layout is, for its pointer input to say where the finger is in the window's content. */
private class Here {
    var coordinates: LayoutCoordinates? = null

    fun root(point: Offset): Offset = coordinates?.takeIf { it.isAttached }?.localToRoot(point) ?: point
}

private const val LIFTED_SCALE = 0.03f
private val LIFTED_SHADOW = 8.dp

/** This close to the edge of what is seen, a drag scrolls. */
private val SCROLL_EDGE = 48.dp

/** The share of the way past the edge that is scrolled in each frame. */
private const val SCROLL_SHARE = 0.18f

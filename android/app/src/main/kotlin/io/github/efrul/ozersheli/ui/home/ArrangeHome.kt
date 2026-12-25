package io.github.efrul.ozersheli.ui.home

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.animate
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.data.prefs.HomeLayout
import io.github.efrul.ozersheli.data.prefs.HomeSection
import io.github.efrul.ozersheli.designsystem.component.GroupGap
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.ui.common.Reorder
import io.github.efrul.ozersheli.ui.common.reorderByLongPress
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The dashboard's sections folded into rows, to be put in order ([ArrangeHome]): which of them is under the finger, and
 * where the list of them is in its window. A long press folds them around the finger, so the row of the section that was
 * pressed is right under it, whatever its place; when the finger lifts the list goes to where it can be seen whole.
 */
@Stable
internal class HomeFold {
    val reorder = Reorder<HomeSection>()

    var open by mutableStateOf(false)
        private set

    /** The finger's height in the window's content when it opened, and which row has to be there; null for no finger. */
    private var start: Pair<Float, Int>? = null
    private var count = 1

    /** Where the list starts in its window: at first, once laid out, and how far it was moved since. */
    private var first: Float? = null
    private val moved = mutableFloatStateOf(0f)

    /** The heights of the window and of the whole list. */
    private var window = 0
    private var rows = 0

    private val top: Float get() = (first ?: 0f) + moved.floatValue
    private val lowest: Float get() = min(0, window - rows).toFloat()

    /** Scrolls the list in its window. While it is out of where it rests, it only comes nearer. */
    val scroll = ScrollableState { by ->
        val now = top
        val to = (now - by).coerceIn(min(lowest, now), max(0f, now))
        moved.floatValue += to - now
        now - to
    }

    /** Opens the list; with [section] held at the height [finger], around it. */
    fun open(order: List<HomeSection>, section: HomeSection? = null, finger: Float = 0f) {
        start = section?.let { finger to order.indexOf(it) }
        count = order.size
        first = null
        moved.floatValue = 0f
        open = true
    }

    fun close() {
        open = false
    }

    /** Where to place the list, [rows] high with [gap] between its rows, in a window [window] high that starts at [y]. */
    fun place(y: Float, window: Int, rows: Int, gap: Int): Int {
        this.window = window
        this.rows = rows
        if (first == null) {
            val step = (rows + gap).toFloat() / count
            val row = step - gap
            // The row of the section is under the finger, or as near to it as it can be seen.
            first = start?.let { (finger, index) ->
                (finger - y - row / 2).coerceIn(0f, max(0f, window - row)) - step * index
            } ?: 0f
        }
        return top.roundToInt()
    }

    /** Brings the list back to where it rests, once nothing is held. */
    suspend fun settle(spec: FiniteAnimationSpec<Float>) {
        val from = top
        val to = from.coerceIn(lowest, 0f)
        if (from != to) animate(from, to, animationSpec = spec) { value, _ -> moved.floatValue += value - top }
    }
}

/**
 * "סידור המסך הראשי", over the dashboard (docs/design/screens.md §1): all of its sections as rows, to put in order and
 * to hide. It opens around the section that was pressed long, which is dragged at once, as a widget on a phone's home
 * screen, and stays after the finger lifts, until "סיום" or back.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ArrangeHome(
    fold: HomeFold,
    layout: HomeLayout,
    onOrder: (List<HomeSection>) -> Unit,
    onShown: (HomeSection, Boolean) -> Unit,
) {
    BackHandler(enabled = fold.open, onBack = fold::close)
    AnimatedVisibility(visible = fold.open, enter = fadeIn(), exit = fadeOut()) {
        val title = stringResource(R.string.home_arrange_title)
        Surface(
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier
                .fillMaxSize()
                .semantics { paneTitle = title },
        ) {
            Column(Modifier.systemBarsPadding()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = OzerTheme.spacing.screen)
                        .padding(top = 12.dp),
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleLargeEmphasized,
                        modifier = Modifier
                            .weight(1f)
                            .semantics { heading() },
                    )
                    Button(onClick = fold::close) { Text(stringResource(R.string.home_arrange_done)) }
                }
                Text(
                    text = stringResource(R.string.home_arrange_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .padding(horizontal = OzerTheme.spacing.screen)
                        .padding(top = 4.dp, bottom = UNDER_HINT),
                )
                val spec = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
                LaunchedEffect(fold.reorder.held == null) {
                    if (fold.reorder.held == null) fold.settle(spec)
                }
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        // A lifted row is larger than its place: at the top it goes into the space under the hint.
                        .drawWithContent { clipRect(top = -UNDER_HINT.toPx()) { this@drawWithContent.drawContent() } }
                        .scrollable(fold.scroll, Orientation.Vertical, reverseDirection = true),
                ) {
                    HomeSections(
                        layout = layout,
                        onOrder = onOrder,
                        onShown = onShown,
                        reorder = fold.reorder,
                        scroll = fold.scroll,
                        modifier = Modifier.layout { measurable, constraints ->
                            val list = measurable.measure(
                                constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity),
                            )
                            layout(list.width, constraints.maxHeight) {
                                val y = coordinates?.positionInRoot()?.y ?: return@layout
                                list.place(0, fold.place(y, constraints.maxHeight, list.height, GroupGap.roundToPx()))
                            }
                        },
                    )
                }
            }
        }
    }
    LaunchedEffect(layout.order) { fold.reorder.settle(layout.order) }
}

/** The space between what the screen says and its rows. */
private val UNDER_HINT = 12.dp

/**
 * A long press on a section of the dashboard opens [fold] with it under the finger. Where the tiles of a section have a
 * long press of their own, only its title does.
 */
@Composable
internal fun Modifier.foldByLongPress(
    fold: HomeFold,
    list: LazyListState,
    order: List<HomeSection>,
    onOrder: (List<HomeSection>) -> Unit,
): Modifier {
    val title = with(LocalDensity.current) { TITLE_HEIGHT.toPx() }
    return reorderByLongPress(
        reorder = fold.reorder,
        saved = order,
        onDrop = onOrder,
        find = { at -> list.sectionAt(at, title) },
        onHold = { section, at -> fold.open(order, section, at.y) },
    )
}

/**
 * The section of the dashboard that a press at [at] is on, whose title is [title] high; null for the header, and for
 * tiles with a press of their own.
 */
private fun LazyListState.sectionAt(at: Offset, title: Float): HomeSection? {
    val y = at.y + layoutInfo.viewportStartOffset
    val item = layoutInfo.visibleItemsInfo.firstOrNull { y >= it.offset && y < it.offset + it.size } ?: return null
    val section = HomeSection.entries.firstOrNull { it.itemKey == item.key } ?: return null
    return section.takeIf { !it.hasOwnPress || y - item.offset < title }
}

/** The row of a section's title and its actions (`SectionCard`). */
private val TITLE_HEIGHT = 48.dp

/** The key of the section's item in the dashboard's list. */
internal val HomeSection.itemKey: String get() = name.lowercase()

/** Its tiles say why they are suggested, or are dragged, on a long press. */
private val HomeSection.hasOwnPress: Boolean
    get() = this == HomeSection.SUGGESTED || this == HomeSection.QUICK || this == HomeSection.STATS

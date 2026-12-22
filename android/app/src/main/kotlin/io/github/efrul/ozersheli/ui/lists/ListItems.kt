package io.github.efrul.ozersheli.ui.lists

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import io.github.efrul.ozersheli.data.model.ListItem
import io.github.efrul.ozersheli.data.repo.ItemQuantity
import io.github.efrul.ozersheli.designsystem.component.GroupGap
import io.github.efrul.ozersheli.designsystem.component.rowTitleStyle
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme

/**
 * Open items dragged by their handle into a new order (the design review, D9). While the finger moves the order is
 * kept here ([ids]) and the dragged row follows it ([offset]); when it lifts, [end] gives the order for the list to
 * save, and [arrange] keeps showing it until the saved list has it ([settle]), so the rows do not jump back.
 */
@Stable
internal class ItemDrag(private val listState: LazyListState) {
    var ids by mutableStateOf<List<Long>?>(null)
        private set
    var draggingId by mutableStateOf<Long?>(null)
        private set
    var offset by mutableFloatStateOf(0f)
        private set

    /** [items] in the order being dragged or saved, with their current data. */
    fun arrange(items: List<ListItem>): List<ListItem> {
        val order = ids ?: return items
        val byId = items.associateBy { it.id }
        return order.mapNotNull { byId[it] } + items.filter { it.id !in order }
    }

    fun start(id: Long, items: List<ListItem>) {
        ids = arrange(items).map { it.id }
        draggingId = id
        offset = 0f
    }

    /**
     * Moves the dragged row by [dy]. When its middle passes over another open row, the two change places, and the
     * offset is corrected by the distance between them, so the row stays under the finger.
     */
    fun drag(dy: Float) {
        val id = draggingId ?: return
        val order = ids ?: return
        offset += dy
        val visible = listState.layoutInfo.visibleItemsInfo
        val current = visible.firstOrNull { it.key == id } ?: return
        val middle = current.offset + current.size / 2f + offset
        val target = visible.firstOrNull { info ->
            info.key != id && info.key in order && middle > info.offset && middle < info.offset + info.size
        } ?: return
        val from = order.indexOf(id)
        val to = order.indexOf(target.key)
        ids = order.toMutableList().apply { add(to, removeAt(from)) }
        offset -= target.offset - current.offset
    }

    /** The finger lifted: the new order, or null when nothing moved. */
    fun end(items: List<ListItem>): List<Long>? {
        draggingId ?: return null
        draggingId = null
        offset = 0f
        return ids?.takeIf { it != items.map { item -> item.id } }
    }

    /** Shows [order] until the list has it, after a move made without a drag (TalkBack). */
    fun hold(order: List<Long>) {
        ids = order
    }

    /** Once the saved list is in the shown order, the list is shown as it is again. */
    fun settle(items: List<ListItem>) {
        if (draggingId == null && ids == items.map { it.id }) ids = null
    }
}

/**
 * A list row that a swipe to either side removes (the design review, D9): it slides off a red strip with a bin, on
 * the side it uncovers. [enabled] is false while the row is dragged.
 */
@Composable
internal fun SwipeToRemove(
    shape: Shape,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    val state = rememberSwipeToDismissBoxState()
    val colors = MaterialTheme.colorScheme
    SwipeToDismissBox(
        state = state,
        modifier = modifier,
        gesturesEnabled = enabled,
        onDismiss = { onRemove() },
        backgroundContent = {
            // At rest it would still show as a red line around the row's corners.
            if (state.dismissDirection == SwipeToDismissBoxValue.Settled) return@SwipeToDismissBox
            val start = state.dismissDirection == SwipeToDismissBoxValue.StartToEnd
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = OzerTheme.spacing.screen, vertical = GroupGap / 2)
                    .background(colors.errorContainer, shape)
                    .padding(horizontal = 20.dp),
                contentAlignment = if (start) Alignment.CenterStart else Alignment.CenterEnd,
            ) {
                Icon(painterResource(OzerIcons.Delete), contentDescription = null, tint = colors.onErrorContainer)
            }
        },
    ) { content() }
}

/**
 * An item: its check box, its text, its quantity if it has one ("×2", "1 ק״ג", the design review, D39), and for an open
 * item a drag handle at the end ([handle] holds the drag). There is no remove button on the row: a swipe removes it,
 * and TalkBack has [actions] (move up, move down, remove). TalkBack says the item with its quantity first ("2 חלב").
 */
@Composable
internal fun ItemRow(
    item: ListItem,
    shape: Shape,
    onToggle: (ListItem) -> Unit,
    actions: List<CustomAccessibilityAction>,
    modifier: Modifier = Modifier,
    handle: Modifier? = null,
    dragging: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = { onToggle(item) },
        shape = shape,
        color = colors.surfaceContainer,
        shadowElevation = if (dragging) 6.dp else 0.dp,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = OzerTheme.spacing.screen, vertical = GroupGap / 2)
            .heightIn(min = OzerTheme.spacing.listItemMinHeight)
            .semantics { customActions = actions },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 4.dp)) {
            Checkbox(checked = item.done, onCheckedChange = { onToggle(item) })
            val quantity = item.quantity
            Text(
                text = item.text,
                style = rowTitleStyle.copy(
                    textDecoration = if (item.done) TextDecoration.LineThrough else null,
                    textDirection = TextDirection.Content,
                ),
                color = if (item.done) colors.onSurfaceVariant else colors.onSurface,
                modifier = Modifier
                    .weight(1f)
                    .then(
                        if (quantity == null) {
                            Modifier
                        } else {
                            Modifier.semantics { contentDescription = ItemQuantity.inline(item) }
                        },
                    ),
            )
            if (quantity != null) {
                Text(
                    text = quantity,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        // "×2" and "10" read left to right, "1 ק״ג" right to left.
                        textDirection = if (quantity.any { it in '\u05D0'..'\u05EA' }) {
                            TextDirection.Content
                        } else {
                            TextDirection.Ltr
                        },
                    ),
                    color = colors.onSurfaceVariant,
                    modifier = Modifier
                        .padding(start = 8.dp, end = if (handle == null) 12.dp else 4.dp)
                        .testTag(QUANTITY_TAG)
                        .clearAndSetSemantics {},
                )
            }
            if (handle != null) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .testTag(DRAG_HANDLE_TAG)
                        .then(handle),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(OzerIcons.DragIndicator),
                        contentDescription = null,
                        tint = colors.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/** The drag handle of an item, for tests. */
internal const val DRAG_HANDLE_TAG = "list-item-drag-handle"

/** The quantity at the side of an item, for tests. */
internal const val QUANTITY_TAG = "list-item-quantity"

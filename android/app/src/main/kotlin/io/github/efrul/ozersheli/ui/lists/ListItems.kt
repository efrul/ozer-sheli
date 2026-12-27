package io.github.efrul.ozersheli.ui.lists

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import io.github.efrul.ozersheli.R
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
     * Moves the dragged row by [dy]. When its middle passes over another row, the two change places, and the
     * offset is corrected by the distance between them, so the row stays under the finger.
     */
    fun drag(dy: Float) {
        val id = draggingId ?: return
        val order = ids ?: return
        offset += dy
        val visible = listState.layoutInfo.visibleItemsInfo
        // Until the last change of places is laid out, the rows are known where they were before it.
        val laidOut = visible.map { it.key }.filter { it in order }
        if (laidOut != order.filter { it in laidOut }) return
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
        settle(items)
        return ids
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
 * An item: its check box, its text, its quantity if it has one ("×2", "1 ק״ג", the design review, D39), and a drag
 * handle at the end ([handle] holds the drag). A tap checks it, a long press ([onPick]) starts choosing
 * several, and a tap on the quantity ([onEdit]) changes it. There is no remove button on the row: a swipe removes it,
 * and TalkBack has [actions]. TalkBack says the item with its quantity first ("2 חלב").
 *
 * While several are being chosen, [chosen] says whether this one is, and a tap adds or takes it out; while quantities
 * are being set, [onStep] puts "−" and "+" around the quantity.
 */
@Composable
internal fun ItemRow(
    item: ListItem,
    shape: Shape,
    onClick: () -> Unit,
    actions: List<CustomAccessibilityAction>,
    modifier: Modifier = Modifier,
    chosen: Boolean? = null,
    onPick: (() -> Unit)? = null,
    onEdit: (() -> Unit)? = null,
    onStep: ((up: Boolean) -> Unit)? = null,
    handle: Modifier? = null,
    dragging: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        // Held, it is a card of its own over the others, as the rows of the home screen are.
        shape = if (dragging) OzerTheme.shapes.card else shape,
        color = when {
            chosen == true -> colors.primaryContainer
            dragging -> colors.surfaceContainerHighest
            else -> colors.surfaceContainer
        },
        shadowElevation = if (dragging) 6.dp else 0.dp,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = OzerTheme.spacing.screen, vertical = GroupGap / 2),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            // The tap is inside the surface: a clip around it would cut its shadow, and before Android 13 it may keep
            // the corners of the place in the group that the row was dragged from.
            modifier = Modifier
                .combinedClickable(
                    role = Role.Checkbox,
                    onLongClickLabel = stringResource(R.string.list_item_pick).takeIf { onPick != null },
                    onLongClick = onPick,
                    onClick = onClick,
                )
                .semantics {
                    toggleableState = ToggleableState(chosen ?: item.done)
                    customActions = actions
                }
                .heightIn(min = OzerTheme.spacing.listItemMinHeight)
                .padding(horizontal = 4.dp),
        ) {
            Box(Modifier.size(48.dp), Alignment.Center) {
                when (chosen) {
                    null -> Checkbox(checked = item.done, onCheckedChange = null)
                    true -> Icon(painterResource(OzerIcons.CheckCircle), null, tint = colors.primary)
                    false -> Icon(painterResource(OzerIcons.Unchecked), null, tint = colors.onSurfaceVariant)
                }
            }
            ItemName(item, Modifier.weight(1f))
            when {
                onStep != null -> QuantityStepper(item, onStep)
                item.quantity != null -> Quantity(item.quantity.orEmpty(), last = handle == null, onEdit)
            }
            if (handle != null) DragHandle(handle)
        }
    }
}

@Composable
private fun ItemName(item: ListItem, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Text(
        text = item.text,
        style = rowTitleStyle.copy(
            textDecoration = if (item.done) TextDecoration.LineThrough else null,
            textDirection = TextDirection.Content,
        ),
        color = if (item.done) colors.onSurfaceVariant else colors.onSurface,
        modifier = if (item.quantity == null) {
            modifier
        } else {
            modifier.semantics { contentDescription = ItemQuantity.inline(item) }
        },
    )
}

/** "×2" at the side of a row; a tap on it changes it, for which TalkBack has an action of the row. */
@Composable
private fun Quantity(quantity: String, last: Boolean, onEdit: (() -> Unit)?) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .testTag(QUANTITY_TAG)
            // Before the tap, or TalkBack would stop at a button without a name.
            .clearAndSetSemantics {}
            .clip(CircleShape)
            .then(if (onEdit == null) Modifier else Modifier.clickable(onClick = onEdit))
            .heightIn(min = 44.dp)
            .padding(start = 8.dp, end = if (last) 12.dp else 8.dp),
    ) {
        Text(
            text = quantity,
            style = MaterialTheme.typography.bodyMedium.copy(textDirection = quantityDirection(quantity)),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** "− 2 +" at the side of a row, or in the item's panel around [value]. */
@Composable
internal fun QuantityStepper(
    item: ListItem,
    onStep: (up: Boolean) -> Unit,
    modifier: Modifier = Modifier,
    value: @Composable () -> Unit = { StepperValue(item.quantity) },
) {
    Row(
        modifier = modifier.background(MaterialTheme.colorScheme.surfaceContainerHighest, CircleShape),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StepButton(
            icon = OzerIcons.Less,
            label = stringResource(R.string.list_quantity_less, item.text),
            enabled = item.quantity != null,
        ) { onStep(false) }
        value()
        StepButton(OzerIcons.Add, stringResource(R.string.list_quantity_more, item.text)) { onStep(true) }
    }
}

@Composable
private fun StepperValue(quantity: String?) {
    val shown = ItemQuantity.plain(quantity).ifEmpty { "1" }
    Text(
        text = shown,
        style = MaterialTheme.typography.bodyMedium.copy(textDirection = quantityDirection(shown)),
        textAlign = TextAlign.Center,
        maxLines = 1,
        modifier = Modifier
            .testTag(QUANTITY_TAG)
            .widthIn(min = 22.dp),
    )
}

@Composable
private fun StepButton(@DrawableRes icon: Int, label: String, enabled: Boolean = true, onClick: () -> Unit) {
    val color = MaterialTheme.colorScheme.onSurface
    Box(
        modifier = Modifier
            .size(width = 40.dp, height = 42.dp)
            .clip(CircleShape)
            .clickable(enabled = enabled, onClick = onClick, role = Role.Button),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(icon),
            contentDescription = label,
            tint = if (enabled) color else color.copy(alpha = 0.38f),
            modifier = Modifier.size(20.dp),
        )
    }
}

/** "×2" and "10" read left to right, "1 ק״ג" right to left. */
internal fun quantityDirection(quantity: String): TextDirection =
    if (quantity.any { it in '\u05D0'..'\u05EA' }) TextDirection.Content else TextDirection.Ltr

@Composable
private fun DragHandle(drag: Modifier) {
    Box(
        modifier = Modifier
            .size(48.dp)
            .testTag(DRAG_HANDLE_TAG)
            .then(drag),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(OzerIcons.DragIndicator),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** The drag handle of an item, for tests. */
internal const val DRAG_HANDLE_TAG = "list-item-drag-handle"

/** The quantity at the side of an item, for tests. */
internal const val QUANTITY_TAG = "list-item-quantity"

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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxColors
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.compositeOver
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
import io.github.efrul.ozersheli.designsystem.component.rowTitleStyle
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme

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
                    .background(colors.errorContainer, shape)
                    .padding(horizontal = 20.dp),
                contentAlignment = if (start) Alignment.CenterStart else Alignment.CenterEnd,
            ) {
                Icon(painterResource(OzerIcons.Delete), contentDescription = null, tint = colors.onErrorContainer)
            }
        },
    ) { content() }
}

/** What the rows of a list are drawn in, on its paper: at rest, held, and chosen among others. */
@Immutable
internal data class RowColors(val container: Color, val held: Color, val chosen: Color) {
    companion object {
        /** On [paper], whose text is in the color [content]. */
        fun on(paper: Color, content: Color) = RowColors(
            container = content.copy(alpha = 0.07f).compositeOver(paper),
            held = content.copy(alpha = 0.14f).compositeOver(paper),
            chosen = content.copy(alpha = 0.22f).compositeOver(paper),
        )
    }
}

/**
 * An item: its check box, its text, its quantity if it has one ("×2", "1 ק״ג", the design review, D39), and at its end
 * the [handle] that drags it. A tap checks it, a long press ([onPick]) starts choosing several, and a tap on the quantity
 * ([onEdit]) changes it. There is no remove button on the row: a swipe removes it, and TalkBack has [actions]. TalkBack
 * says the item with its quantity first ("2 חלב").
 *
 * While several are being chosen, [chosen] says whether this one is, and a tap adds or takes it out; while quantities
 * are being set, [onStep] puts "−" and "+" around the quantity.
 */
@Composable
internal fun ItemRow(
    item: ListItem,
    shape: Shape,
    colors: RowColors,
    onClick: () -> Unit,
    actions: List<CustomAccessibilityAction>,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    chosen: Boolean? = null,
    onPick: (() -> Unit)? = null,
    onEdit: (() -> Unit)? = null,
    onStep: ((up: Boolean) -> Unit)? = null,
    dragging: Boolean = false,
    handle: (@Composable () -> Unit)? = null,
) {
    val content = LocalContentColor.current
    val container = when {
        chosen == true -> colors.chosen
        dragging -> colors.held
        else -> colors.container
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            // In the shape, and not only clipped to it: before Android 13 a clip may stay in the old one.
            .background(container, shape)
            .clip(shape)
            .combinedClickable(
                enabled = enabled,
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
            .padding(horizontal = 2.dp),
    ) {
        Box(Modifier.size(48.dp), Alignment.Center) {
            when (chosen) {
                null -> Checkbox(checked = item.done, onCheckedChange = null, colors = checkColors(content, container))
                true -> Icon(painterResource(OzerIcons.CheckCircle), null)
                false -> Icon(painterResource(OzerIcons.Unchecked), null, tint = content.copy(alpha = SOFT))
            }
        }
        ItemName(item, Modifier.weight(1f).padding(vertical = 4.dp))
        when {
            onStep != null -> QuantityStepper(item, onStep)
            item.quantity != null -> Quantity(item.quantity.orEmpty(), last = handle == null, onEdit)
        }
        handle?.invoke()
    }
}

/** A check box in the color of what is written on the paper. */
@Composable
internal fun checkColors(content: Color, container: Color): CheckboxColors = CheckboxDefaults.colors(
    checkedColor = content.copy(alpha = 0.8f),
    uncheckedColor = content.copy(alpha = 0.8f),
    checkmarkColor = container,
)

@Composable
private fun ItemName(item: ListItem, modifier: Modifier = Modifier) {
    Text(
        text = item.text,
        style = rowTitleStyle.copy(
            textDecoration = if (item.done) TextDecoration.LineThrough else null,
            textDirection = TextDirection.Content,
        ),
        color = LocalContentColor.current.copy(alpha = if (item.done) DONE else 1f),
        modifier = if (item.quantity == null) {
            modifier
        } else {
            modifier.semantics { contentDescription = ItemQuantity.inline(item) }
        },
    )
}

/** "×2" at the side of a row; a tap on it changes it, for which TalkBack has an action of the row. */
@Composable
internal fun Quantity(quantity: String, last: Boolean, onEdit: (() -> Unit)?) {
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
            color = LocalContentColor.current.copy(alpha = SOFT),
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
        modifier = modifier.background(LocalContentColor.current.copy(alpha = 0.1f), CircleShape),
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
    val color = LocalContentColor.current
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

/** What is beside the words of a row, and the words of one that is checked. */
private const val SOFT = 0.75f
private const val DONE = 0.65f

/** The quantity at the side of an item, for tests. */
internal const val QUANTITY_TAG = "list-item-quantity"

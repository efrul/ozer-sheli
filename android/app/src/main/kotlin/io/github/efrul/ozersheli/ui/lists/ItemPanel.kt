package io.github.efrul.ozersheli.ui.lists

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.data.model.ListItem
import io.github.efrul.ozersheli.data.model.ListSummary
import io.github.efrul.ozersheli.data.repo.ItemQuantity
import io.github.efrul.ozersheli.designsystem.component.FilterPill
import io.github.efrul.ozersheli.designsystem.component.GroupRow
import io.github.efrul.ozersheli.designsystem.component.PillRow
import io.github.efrul.ozersheli.designsystem.component.RowGroup
import io.github.efrul.ozersheli.designsystem.component.RowTone
import io.github.efrul.ozersheli.designsystem.component.TitleField
import io.github.efrul.ozersheli.designsystem.component.rowTitleStyle
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.ui.common.Panel
import io.github.efrul.ozersheli.ui.common.PanelButtons

/**
 * An item's name and quantity, changed together: the quantity by "−" and "+", or typed as it is said ("חצי קילו"), and
 * the units it is in.
 */
@Composable
internal fun ItemPanel(item: ListItem, onSave: (ListItem) -> Unit, onDismiss: () -> Unit) {
    var text by rememberSaveable(item.id) { mutableStateOf(item.text) }
    var quantity by rememberSaveable(item.id) { mutableStateOf(ItemQuantity.plain(item.quantity)) }
    val now = item.copy(text = text.trim(), quantity = ItemQuantity.typed(text.trim(), quantity))
    Panel(
        onDismiss = onDismiss,
        full = true,
        footer = {
            PanelButtons(
                confirm = stringResource(R.string.action_save),
                dismiss = stringResource(R.string.action_cancel),
                onConfirm = { onSave(now) },
                onDismiss = onDismiss,
                enabled = now.text.isNotEmpty(),
            )
        },
    ) {
        TitleField(text, stringResource(R.string.list_item_name), onChange = { text = it }, singleLine = false)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = OzerTheme.spacing.screen)
                .padding(start = 6.dp, top = 14.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(stringResource(R.string.list_item_quantity), style = rowTitleStyle)
            QuantityStepper(
                item = now,
                onStep = { up -> quantity = ItemQuantity.plain(ItemQuantity.step(now.text, now.quantity, up)) },
                value = { QuantityField(quantity, onChange = { quantity = it }) },
            )
        }
        val unit = ItemQuantity.unit(now.quantity)
        val setUnit: (String?) -> Unit = {
            quantity = ItemQuantity.plain(ItemQuantity.inUnit(now.text, now.quantity, it))
        }
        PillRow {
            item(key = "pieces") {
                FilterPill(stringResource(R.string.list_unit_pieces), selected = unit == null, { setUnit(null) })
            }
            items(ItemQuantity.UNITS_OFFERED, key = { it }) { offered ->
                FilterPill(offered, selected = unit == offered, onClick = { setUnit(offered) })
            }
        }
    }
}

/** The quantity as it is written, which can be typed over ("2", "חצי קילו", "חבילה גדולה"). */
@Composable
private fun QuantityField(quantity: String, onChange: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val label = stringResource(R.string.list_item_quantity)
    BasicTextField(
        value = quantity,
        onValueChange = onChange,
        singleLine = true,
        textStyle = rowTitleStyle.copy(
            color = colors.onSurface,
            textAlign = TextAlign.Center,
            textDirection = quantityDirection(quantity),
        ),
        cursorBrush = SolidColor(colors.primary),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        modifier = Modifier
            .width(96.dp)
            .semantics { contentDescription = label },
        decorationBox = { field ->
            Box(contentAlignment = Alignment.Center) {
                if (quantity.isEmpty()) {
                    Text(
                        "1",
                        style = rowTitleStyle,
                        color = colors.onSurfaceVariant,
                        modifier = Modifier.clearAndSetSemantics {
                        },
                    )
                }
                field()
            }
        },
    )
}

/** Where the chosen items go: another of the [lists], or a new one. */
@Composable
internal fun MovePanel(
    lists: List<ListSummary>,
    onList: (ListSummary) -> Unit,
    onNew: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var naming by rememberSaveable { mutableStateOf(false) }
    if (naming) {
        NameDialog(stringResource(R.string.lists_new), initial = "", onDone = onNew, onDismiss = { naming = false })
        return
    }
    Panel(onDismiss = onDismiss, title = stringResource(R.string.list_move)) {
        RowGroup {
            lists.forEach { list ->
                GroupRow(title = list.name, plainIcon = OzerIcons.Checklist, onClick = { onList(list) })
            }
            GroupRow(
                title = stringResource(R.string.lists_new),
                plainIcon = OzerIcons.Add,
                tone = RowTone.ACTION,
                onClick = { naming = true },
            )
        }
    }
}

/** Asks for the name of a list. */
@Composable
internal fun NameDialog(title: String, initial: String, onDone: (String) -> Unit, onDismiss: () -> Unit) {
    var name by rememberSaveable { mutableStateOf(initial) }
    // A name is all that is asked here, so the keyboard is there at once.
    val focus = remember { FocusRequester() }
    LaunchedEffect(focus) { focus.requestFocus() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(stringResource(R.string.list_name_label)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { if (name.isNotBlank()) onDone(name.trim()) }),
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focus),
            )
        },
        confirmButton = {
            TextButton(onClick = { onDone(name.trim()) }, enabled = name.isNotBlank()) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

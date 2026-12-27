package io.github.efrul.ozersheli.ui.lists

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.data.model.ListItem
import io.github.efrul.ozersheli.data.model.TaskListWithItems
import io.github.efrul.ozersheli.data.repo.ItemQuantity
import io.github.efrul.ozersheli.designsystem.component.rowDetailStyle
import io.github.efrul.ozersheli.designsystem.component.rowTitleStyle
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.designsystem.theme.OzerColors
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.ui.common.ActionIcon
import io.github.efrul.ozersheli.ui.notes.CARD_ROWS
import io.github.efrul.ozersheli.ui.notes.CardRow
import io.github.efrul.ozersheli.ui.notes.ChosenMark
import io.github.efrul.ozersheli.ui.notes.MoreRows
import io.github.efrul.ozersheli.ui.notes.cardTap
import io.github.efrul.ozersheli.ui.notes.rememberCardRows

/**
 * A list among the notes, in a card like theirs (docs/design/screens.md §4): its name, "+", which opens it to add to it,
 * and up to [maxRows] of its items ([rememberCardRows]), whose boxes are checked here. A tap anywhere else is [onOpen],
 * and a long press is [onPick]; while cards are being chosen, [chosen] says whether this one is.
 */
@Composable
internal fun ListCard(
    list: TaskListWithItems,
    onOpen: () -> Unit,
    onAdd: () -> Unit,
    onCheck: (ListItem) -> Unit,
    modifier: Modifier = Modifier,
    maxRows: Int = CARD_ROWS,
    chosen: Boolean? = null,
    onPick: (() -> Unit)? = null,
) {
    val tint = OzerTheme.noteTint(null)
    val deeper = remember(tint) { OzerColors.chosen(tint) }
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = OzerTheme.shapes.note,
        color = if (chosen == true) deeper else tint.container,
        contentColor = tint.content,
    ) {
        Box(
            Modifier
                .cardTap(
                    role = if (chosen == null) Role.Button else Role.Checkbox,
                    pickLabel = stringResource(R.string.notes_pick),
                    onPick = onPick,
                    onClick = onOpen,
                )
                .semantics { if (chosen != null) toggleableState = ToggleableState(chosen) },
        ) {
            Column(Modifier.padding(vertical = 4.dp)) {
                CardTitle(list, onAdd.takeIf { chosen == null })
                val shown = rememberCardRows(list.sortedItems, maxRows, ListItem::id, ListItem::done)
                shown.forEach { item ->
                    val check = { onCheck(item) }.takeIf { chosen == null }
                    CardRow(ItemQuantity.inline(item), item.done, onCheck = check, onPick = onPick)
                }
                val end = Modifier.padding(horizontal = 15.dp, vertical = 8.dp)
                val more = list.open.size - shown.count { !it.done }
                when {
                    list.items.isEmpty() -> Text(stringResource(R.string.list_empty_title), end, style = rowDetailStyle)
                    more > 0 -> MoreRows(more, end)
                }
            }
            if (chosen == true) ChosenMark(Modifier.align(Alignment.TopEnd))
        }
    }
}

/** The name of [list], which a pin follows when it is pinned, and "+"; while there is no [onAdd], its room stays. */
@Composable
private fun CardTitle(list: TaskListWithItems, onAdd: (() -> Unit)?) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .padding(start = 15.dp, end = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = list.list.name,
                style = rowTitleStyle.copy(fontWeight = FontWeight.SemiBold, textDirection = TextDirection.Content),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (list.list.pinned) {
                Icon(
                    painter = painterResource(OzerIcons.PinFilled),
                    contentDescription = stringResource(R.string.note_pinned),
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        if (onAdd != null) {
            ActionIcon(OzerIcons.Add, stringResource(R.string.list_card_add, list.list.name), onAdd)
        } else {
            Spacer(Modifier.size(48.dp))
        }
    }
}

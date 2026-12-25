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
import androidx.compose.ui.semantics.heading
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

/**
 * A list among the notes, in a card like theirs (docs/design/screens.md §4): its name, which opens it, "+", which opens
 * it to add to it, and its first [maxRows] open items, which are checked here. A long press is [onPick]; while cards
 * are being chosen, [chosen] says whether this one is, and a tap anywhere on it is [onOpen].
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
    val pick = stringResource(R.string.notes_pick)
    val opens = if (chosen == null) Modifier.cardTap(Role.Button, pick, onPick, onOpen) else Modifier
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = OzerTheme.shapes.note,
        color = if (chosen == true) deeper else tint.container,
        contentColor = tint.content,
    ) {
        Box(
            if (chosen == null) {
                Modifier
            } else {
                Modifier
                    .cardTap(Role.Checkbox, pick, onPick, onOpen)
                    .semantics { toggleableState = ToggleableState(chosen) }
            },
        ) {
            Column(Modifier.padding(vertical = 4.dp)) {
                CardTitle(list, onAdd.takeIf { chosen == null }, opens)
                val open = list.open
                val shown = open.take(maxRows)
                shown.forEach { item ->
                    val check = { onCheck(item) }.takeIf { chosen == null }
                    CardRow(ItemQuantity.inline(item), done = false, onCheck = check, onPick = onPick)
                }
                val end = opens
                    .fillMaxWidth()
                    .padding(horizontal = 15.dp, vertical = 8.dp)
                when {
                    list.items.isEmpty() -> Text(stringResource(R.string.list_empty_title), end, style = rowDetailStyle)
                    open.isEmpty() -> Text(stringResource(R.string.list_all_done), end, style = rowDetailStyle)
                    open.size > shown.size -> MoreRows(open.size - shown.size, end)
                }
            }
            if (chosen == true) ChosenMark(Modifier.align(Alignment.TopEnd))
        }
    }
}

/** The name of [list], which a pin follows when it is pinned, and "+"; while there is no [onAdd], its room stays. */
@Composable
private fun CardTitle(list: TaskListWithItems, onAdd: (() -> Unit)?, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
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
                modifier = Modifier
                    .weight(1f, fill = false)
                    .semantics { heading() },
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

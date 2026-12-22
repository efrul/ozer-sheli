package io.github.efrul.ozersheli.ui.lists

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.data.model.ListItem
import io.github.efrul.ozersheli.data.model.TaskListWithItems
import io.github.efrul.ozersheli.data.repo.ItemQuantity
import io.github.efrul.ozersheli.designsystem.component.rowDetailStyle
import io.github.efrul.ozersheli.designsystem.component.rowTitleStyle
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.ui.common.ActionIcon

/** A card for each list, in two columns of cards as high as their lists; the last one makes a new list. */
@Composable
internal fun ListCards(
    state: ListsUiState,
    onOpen: (Long) -> Unit,
    onAdd: (Long) -> Unit,
    onToggle: (ListItem) -> Unit,
    onNew: () -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyVerticalStaggeredGrid(
        columns = StaggeredGridCells.Adaptive(minSize = 148.dp),
        contentPadding = PaddingValues(horizontal = OzerTheme.spacing.screen, vertical = 4.dp),
        verticalItemSpacing = 10.dp,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = modifier,
    ) {
        items(state.lists, key = { it.list.id }) { list ->
            ListCard(
                list = list,
                current = list.list.id == state.current?.list?.id,
                onOpen = { onOpen(list.list.id) },
                onAdd = { onAdd(list.list.id) },
                onToggle = onToggle,
                modifier = Modifier.animateItem(),
            )
        }
        item(key = "new") {
            Surface(
                onClick = onNew,
                shape = OzerTheme.shapes.note,
                color = Color.Transparent,
                contentColor = MaterialTheme.colorScheme.primary,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Row(
                    modifier = Modifier
                        .heightIn(min = 56.dp)
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(painterResource(OzerIcons.Add), contentDescription = null, modifier = Modifier.size(22.dp))
                    Text(stringResource(R.string.lists_new), style = rowTitleStyle)
                }
            }
        }
    }
}

/**
 * A list in its card: its name, which opens it, "+", which opens it to add to it, and its first open items, which are
 * checked here.
 */
@Composable
private fun ListCard(
    list: TaskListWithItems,
    current: Boolean,
    onOpen: () -> Unit,
    onAdd: () -> Unit,
    onToggle: (ListItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val open = list.open
    val shown = open.take(CARD_ITEMS)
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = OzerTheme.shapes.note,
        color = if (current) colors.primaryContainer else colors.surfaceContainer,
        contentColor = if (current) colors.onPrimaryContainer else colors.onSurface,
    ) {
        Column(Modifier.padding(vertical = 4.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onOpen, role = Role.Button)
                    .heightIn(min = 48.dp)
                    .padding(start = 14.dp, end = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = list.list.name,
                    style = rowTitleStyle.copy(fontWeight = FontWeight.SemiBold, textDirection = TextDirection.Content),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .semantics { heading() },
                )
                if (list.list.pinned) {
                    Icon(
                        painter = painterResource(OzerIcons.PinFilled),
                        contentDescription = stringResource(R.string.note_pinned),
                        modifier = Modifier.size(18.dp),
                    )
                }
                ActionIcon(OzerIcons.Add, stringResource(R.string.list_card_add, list.list.name), onAdd)
            }
            shown.forEach { item -> CardItem(item, onToggle) }
            val rest = when {
                list.items.isEmpty() -> stringResource(R.string.list_empty_title)
                open.isEmpty() -> stringResource(R.string.list_all_done)
                open.size > shown.size -> stringResource(R.string.note_more_items, open.size - shown.size)
                else -> null
            }
            if (rest != null) {
                Text(
                    text = rest,
                    style = rowDetailStyle,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onOpen)
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                )
            }
        }
    }
}

@Composable
private fun CardItem(item: ListItem, onToggle: (ListItem) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(value = item.done, role = Role.Checkbox, onValueChange = { onToggle(item) })
            .heightIn(min = 44.dp)
            .padding(horizontal = 12.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        Icon(painterResource(OzerIcons.CheckBoxBlank), contentDescription = null, modifier = Modifier.size(22.dp))
        Text(
            text = ItemQuantity.inline(item),
            style = rowTitleStyle.copy(fontSize = 15.sp, lineHeight = 19.sp, textDirection = TextDirection.Content),
            // Half a small screen at a large font holds a word a line: "להחליף / נורה / במטבח".
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** How many open items a card shows; the rest are "ועוד 3". */
private const val CARD_ITEMS = 5

package io.github.efrul.ozersheli.ui.home

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.data.action.Action
import io.github.efrul.ozersheli.data.action.ActionCatalog
import io.github.efrul.ozersheli.data.prefs.HomeStat
import io.github.efrul.ozersheli.designsystem.component.GroupGap
import io.github.efrul.ozersheli.designsystem.component.GroupRow
import io.github.efrul.ozersheli.designsystem.component.GroupTitle
import io.github.efrul.ozersheli.designsystem.component.PickTile
import io.github.efrul.ozersheli.designsystem.component.RowGroup
import io.github.efrul.ozersheli.designsystem.component.RowTone
import io.github.efrul.ozersheli.designsystem.component.TileGrid
import io.github.efrul.ozersheli.designsystem.component.rowDetailStyle
import io.github.efrul.ozersheli.designsystem.component.rowShape
import io.github.efrul.ozersheli.designsystem.component.rowTitleStyle
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.ui.common.ActionIcon
import io.github.efrul.ozersheli.ui.common.DragHandle
import io.github.efrul.ozersheli.ui.common.Panel
import io.github.efrul.ozersheli.ui.common.lifted
import io.github.efrul.ozersheli.ui.common.rememberReorder
import io.github.efrul.ozersheli.ui.common.reorderActions
import io.github.efrul.ozersheli.ui.common.reorderByLongPress
import io.github.efrul.ozersheli.ui.common.reorderHost
import io.github.efrul.ozersheli.ui.common.reorderItem

/** One thing that a section of the dashboard can hold: an action, or a tile of "נתונים". */
@Immutable
internal data class HomeThing(val id: String, val label: String, @param:DrawableRes val icon: Int)

/**
 * "עריכה" of "גישה מהירה" (docs/design/screens.md §1): the chosen actions, in order, up to [ActionCatalog.QUICK_MAX],
 * and the rest to add: the user's own first, each with a pencil that opens its editor, and "פעולה חדשה" (U17).
 */
@Composable
internal fun QuickPanel(
    chosen: List<Action>,
    personal: List<Action>,
    onChange: (List<String>) -> Unit,
    onNew: () -> Unit,
    onEdit: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val rest = (personal + ActionCatalog.all).filter { action -> chosen.none { it.id == action.id } }
    ContentPanel(
        title = stringResource(R.string.home_quick),
        detail = stringResource(R.string.home_quick_pick_hint),
        chosen = chosen.map { it.thing() },
        more = rest.map { it.thing() },
        max = ActionCatalog.QUICK_MAX,
        onChange = onChange,
        onDismiss = onDismiss,
        own = remember(personal) { personal.map { it.id }.toSet() },
        onEdit = onEdit,
        onNew = onNew,
    )
}

/** "עריכה" of "נתונים" (U20): the tiles that are shown, in order, and the rest to add. */
@Composable
internal fun StatsPanel(chosen: List<HomeStat>, onChange: (List<HomeStat>) -> Unit, onDismiss: () -> Unit) {
    ContentPanel(
        title = stringResource(R.string.home_stats),
        detail = stringResource(R.string.home_stats_pick_hint),
        chosen = chosen.map { HomeThing(it.name, stringResource(it.label()), it.icon()) },
        more = (HomeStat.entries - chosen.toSet()).map { HomeThing(it.name, stringResource(it.label()), it.icon()) },
        max = HomeStat.MAX,
        onChange = { ids -> onChange(ids.map(HomeStat::valueOf)) },
        onDismiss = onDismiss,
    )
}

private fun Action.thing() = HomeThing(id, label, OzerIcons.byName(icon))

/**
 * What is in a section of the dashboard: rows that are dragged into order, by the handle or by a long press, and taken
 * out, and under them what can be added, as tiles. Every change is saved at once, and at least one stays.
 */
@Composable
private fun ContentPanel(
    title: String,
    detail: String,
    chosen: List<HomeThing>,
    more: List<HomeThing>,
    max: Int,
    onChange: (List<String>) -> Unit,
    onDismiss: () -> Unit,
    own: Set<String> = emptySet(),
    onEdit: (String) -> Unit = {},
    onNew: (() -> Unit)? = null,
) {
    val saved = chosen.map { it.id }
    // What was tapped shows at once, and the next tap goes on from it, before it is read back from the settings.
    var now by remember(saved) { mutableStateOf(saved) }
    val things = remember(chosen, more) { (chosen + more).associateBy { it.id } }
    val reorder = rememberReorder(now)
    fun change(ids: List<String>) {
        now = ids
        onChange(ids)
    }
    Panel(onDismiss = onDismiss, title = title, detail = detail, full = true) {
        val order = reorder.arrange(now)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = OzerTheme.spacing.screen)
                .reorderHost(reorder)
                .reorderByLongPress(reorder, now, ::change),
            verticalArrangement = Arrangement.spacedBy(GroupGap),
        ) {
            order.forEachIndexed { index, id ->
                val thing = things[id] ?: return@forEachIndexed
                key(id) {
                    val held = reorder.held == id
                    val shape = if (held) OzerTheme.shapes.card else rowShape(index, order.size)
                    val colors = MaterialTheme.colorScheme
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .reorderItem(reorder, id)
                            .lifted(held, shape)
                            .fillMaxWidth()
                            .background(
                                color = if (held) colors.surfaceContainerHighest else colors.surfaceContainerLow,
                                shape = shape,
                            )
                            .heightIn(min = 56.dp)
                            .padding(end = 4.dp),
                    ) {
                        DragHandle(reorder, id, now, ::change, tag = CONTENT_HANDLE_TAG + id)
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .semantics(mergeDescendants = true) {}
                                .reorderActions(reorder, id, now, ::change),
                        ) {
                            Icon(painterResource(thing.icon), contentDescription = null, tint = colors.primary)
                            Text(thing.label, style = rowTitleStyle)
                        }
                        if (id in own) EditIcon(thing, onEdit)
                        if (order.size > 1) {
                            ActionIcon(
                                OzerIcons.Close,
                                stringResource(R.string.home_thing_remove, thing.label),
                                onClick = { change(now - id) },
                            )
                        }
                    }
                }
            }
        }
        val (mine, others) = things.values.filter { it.id !in now }.partition { it.id in own }
        if (now.size < max) {
            GroupTitle(stringResource(R.string.home_thing_add))
            if (onNew != null) {
                RowGroup {
                    GroupRow(
                        title = stringResource(R.string.home_quick_new_action),
                        plainIcon = OzerIcons.Add,
                        tone = RowTone.ACTION,
                        onClick = onNew,
                    )
                    mine.forEach { thing ->
                        GroupRow(
                            title = thing.label,
                            plainIcon = thing.icon,
                            trailing = { EditIcon(thing, onEdit) },
                            onClick = { change(now + thing.id) },
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
            TileGrid(
                tiles = others.map { thing -> PickTile(thing.icon, thing.label) { change(now + thing.id) } },
                modifier = Modifier.padding(horizontal = OzerTheme.spacing.screen),
            )
        } else if (mine.isNotEmpty() || others.isNotEmpty()) {
            Text(
                text = stringResource(R.string.home_things_full),
                style = rowDetailStyle,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = OzerTheme.spacing.screen + 6.dp, vertical = 12.dp),
            )
        }
        Spacer(Modifier.height(16.dp))
    }
}

/** The pencil of one of the user's own actions. */
@Composable
private fun EditIcon(thing: HomeThing, onEdit: (String) -> Unit) {
    ActionIcon(OzerIcons.Edit, stringResource(R.string.home_quick_edit_action, thing.label), { onEdit(thing.id) })
}

/** The icon of a tile of "נתונים". */
@DrawableRes
internal fun HomeStat.icon(): Int = when (this) {
    HomeStat.BATTERY -> OzerIcons.Battery
    HomeStat.STORAGE -> OzerIcons.Storage
    HomeStat.SCREEN_TIME -> OzerIcons.Smartphone
    HomeStat.REMINDERS_TODAY -> OzerIcons.Reminder
    HomeStat.LIST_ITEMS -> OzerIcons.Checklist
    HomeStat.NOTES -> OzerIcons.Note
    HomeStat.MISSED_CALLS -> OzerIcons.Call
    HomeStat.DAF_YOMI -> OzerIcons.Today
}

/** The test tag of the drag handle of a thing in a section's panel, followed by its id. */
internal const val CONTENT_HANDLE_TAG = "home-content-handle-"

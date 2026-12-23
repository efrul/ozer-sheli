package io.github.efrul.ozersheli.ui.home

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.data.prefs.HomeLayout
import io.github.efrul.ozersheli.data.prefs.HomeSection
import io.github.efrul.ozersheli.data.prefs.HomeStat
import io.github.efrul.ozersheli.designsystem.component.GroupGap
import io.github.efrul.ozersheli.designsystem.component.rowDetailStyle
import io.github.efrul.ozersheli.designsystem.component.rowShape
import io.github.efrul.ozersheli.designsystem.component.rowTitleStyle
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.ui.common.DragHandle
import io.github.efrul.ozersheli.ui.common.Reorder
import io.github.efrul.ozersheli.ui.common.lifted
import io.github.efrul.ozersheli.ui.common.rememberReorder
import io.github.efrul.ozersheli.ui.common.reorderActions
import io.github.efrul.ozersheli.ui.common.reorderByLongPress
import io.github.efrul.ozersheli.ui.common.reorderHost
import io.github.efrul.ozersheli.ui.common.reorderItem

/**
 * The dashboard's sections as rows (docs/design/screens.md §1, §10): dragged into a new order by the handle, or by a
 * long press anywhere on the row, each with a switch that shows or hides it. TalkBack moves a section with "הזזה
 * למעלה" and "הזזה למטה". The order is saved when the finger lifts.
 */
@Composable
internal fun HomeSections(
    layout: HomeLayout,
    onOrder: (List<HomeSection>) -> Unit,
    onShown: (HomeSection, Boolean) -> Unit,
    modifier: Modifier = Modifier,
    reorder: Reorder<HomeSection> = rememberReorder(layout.order),
    scroll: ScrollableState? = null,
) {
    val saved = layout.order
    val order = reorder.arrange(saved)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = OzerTheme.spacing.screen)
            .reorderHost(reorder, scroll)
            .reorderByLongPress(reorder, saved, onOrder),
        verticalArrangement = Arrangement.spacedBy(GroupGap),
    ) {
        order.forEachIndexed { index, section ->
            key(section) {
                val held = reorder.held == section
                val shape = if (held) OzerTheme.shapes.card else rowShape(index, order.size)
                val colors = MaterialTheme.colorScheme
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .reorderItem(reorder, section)
                        .lifted(held, shape)
                        .fillMaxWidth()
                        // In the shape, and not only clipped to it: before Android 13 a clip may stay in the old one.
                        .background(if (held) colors.surfaceContainerHighest else colors.surfaceContainerLow, shape)
                        .clip(shape),
                ) {
                    DragHandle(reorder, section, saved, onOrder, tag = HOME_HANDLE_TAG + section.name)
                    val shown = section !in layout.hidden
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .toggleable(value = shown, role = Role.Switch, onValueChange = { onShown(section, it) })
                            .reorderActions(reorder, section, saved, onOrder)
                            .heightIn(min = 56.dp)
                            .padding(end = 14.dp, top = 6.dp, bottom = 6.dp),
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = stringResource(section.label()),
                                style = rowTitleStyle,
                                color = if (shown) colors.onSurface else colors.onSurfaceVariant,
                            )
                            // The one that is not always there when it is on.
                            if (section == HomeSection.AUTOMATIONS) {
                                Text(
                                    text = stringResource(R.string.home_section_automations),
                                    style = rowDetailStyle,
                                    color = colors.onSurfaceVariant,
                                )
                            }
                        }
                        Switch(checked = shown, onCheckedChange = null)
                    }
                }
            }
        }
    }
}

/** The dashboard section's title, as the dashboard shows it. */
@StringRes
internal fun HomeSection.label(): Int = when (this) {
    HomeSection.SUGGESTED -> R.string.home_suggested
    HomeSection.QUICK -> R.string.home_quick
    HomeSection.UPCOMING -> R.string.home_upcoming
    HomeSection.LISTS -> R.string.home_lists
    HomeSection.NOTES -> R.string.home_notes
    HomeSection.STATS -> R.string.home_stats
    HomeSection.AUTOMATIONS -> R.string.home_automations
}

/** The name of a tile of "נתונים", as on the tile. */
@StringRes
internal fun HomeStat.label(): Int = when (this) {
    HomeStat.BATTERY -> R.string.stat_battery
    HomeStat.STORAGE -> R.string.stat_storage
    HomeStat.SCREEN_TIME -> R.string.stat_screen_time
    HomeStat.REMINDERS_TODAY -> R.string.stat_reminders_today
    HomeStat.LIST_ITEMS -> R.string.stat_list_items
    HomeStat.NOTES -> R.string.stat_notes
    HomeStat.MISSED_CALLS -> R.string.stat_missed_calls
    HomeStat.DAF_YOMI -> R.string.stat_daf_yomi
}

/** The test tag of a section's drag handle, followed by the section's name. */
internal const val HOME_HANDLE_TAG = "home-order-handle-"

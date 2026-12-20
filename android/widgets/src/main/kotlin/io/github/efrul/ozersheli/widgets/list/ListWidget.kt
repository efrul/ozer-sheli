package io.github.efrul.ozersheli.widgets.list

import android.content.Context
import androidx.annotation.DrawableRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.clickable
import androidx.glance.appwidget.CheckBox
import androidx.glance.appwidget.CheckboxDefaults
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.LinearProgressIndicator
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.itemsIndexed
import androidx.glance.appwidget.provideContent
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.state.GlanceStateDefinition
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import io.github.efrul.ozersheli.data.model.ListItem
import io.github.efrul.ozersheli.data.model.ListSummary
import io.github.efrul.ozersheli.data.model.TaskList
import io.github.efrul.ozersheli.data.model.TaskListWithItems
import io.github.efrul.ozersheli.data.prefs.AppearanceSettings
import io.github.efrul.ozersheli.data.repo.ItemQuantity
import io.github.efrul.ozersheli.data.repo.ListsRepository
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.widgets.R
import io.github.efrul.ozersheli.widgets.WidgetIntents
import io.github.efrul.ozersheli.widgets.config.WidgetSettings
import io.github.efrul.ozersheli.widgets.style.AccentButton
import io.github.efrul.ozersheli.widgets.style.ItemPosition
import io.github.efrul.ozersheli.widgets.style.ItemSurface
import io.github.efrul.ozersheli.widgets.style.WidgetFrame
import io.github.efrul.ozersheli.widgets.style.WidgetText
import io.github.efrul.ozersheli.widgets.style.WidgetTheme
import io.github.efrul.ozersheli.widgets.style.largeText
import io.github.efrul.ozersheli.widgets.style.widgetPalette
import io.github.efrul.ozersheli.widgets.widgetDependencies
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

/**
 * The list widget (2×2, 3×2, 4×2 by default, 4×4): a checklist that is checked in place and a "+" that opens the
 * list with the add field focused (docs/design/widgets.md). The list is chosen in the configuration screen; with
 * no choice, the first pinned list (or the first list) is shown. From four cells wide it adds the progress.
 */
class ListWidget : GlanceAppWidget() {
    override val stateDefinition: GlanceStateDefinition<*> = PreferencesGlanceStateDefinition
    override val sizeMode: SizeMode = SizeMode.Responsive(setOf(SMALL, MEDIUM, WIDE, LARGE))

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val deps = context.widgetDependencies()
        // Loaded up front, so the first frame (and the configuration preview) already shows the list.
        val snapshot = deps.lists.snapshot()
        val initialLook = deps.settings.appearance.first()
        provideContent {
            val settings = WidgetSettings.from(currentState())
            val appearance by deps.settings.appearance.collectAsState(initialLook)
            val state by remember(settings.listId) { deps.lists.widgetState(settings.listId) }
                .collectAsState(snapshot.stateFor(settings.listId))
            WidgetTheme(settings, appearance) { ListContent(state) }
        }
    }

    override suspend fun providePreview(context: Context, widgetCategory: Int) {
        val sample = sampleList(context)
        provideContent { WidgetTheme(WidgetSettings(), AppearanceSettings()) { ListContent(sample) } }
    }

    private companion object {
        val SMALL = DpSize(110.dp, 110.dp)
        val MEDIUM = DpSize(180.dp, 110.dp)
        val WIDE = DpSize(250.dp, 110.dp)
        val LARGE = DpSize(250.dp, 250.dp)
    }
}

class ListWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = ListWidget()
}

/** Checks or unchecks an item from the widget. The widget redraws from the database flow. */
class ToggleItemAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val itemId = parameters[ItemIdKey] ?: return
        context.widgetDependencies().lists.toggle(itemId)
        ListWidget().update(context, glanceId)
    }

    companion object {
        val ItemIdKey = ActionParameters.Key<Long>("item_id")
    }
}

internal sealed interface ListWidgetState {
    data object NoLists : ListWidgetState

    data class Ready(val list: TaskListWithItems) : ListWidgetState
}

/** The list a widget shows: the chosen one, else the first pinned one, else the first. */
internal fun List<ListSummary>.target(chosen: Long?): ListSummary? =
    firstOrNull { it.id == chosen } ?: firstOrNull { it.pinned } ?: firstOrNull()

@OptIn(ExperimentalCoroutinesApi::class)
internal fun ListsRepository.widgetState(chosen: Long?): Flow<ListWidgetState> = summaries.flatMapLatest { all ->
    val target = all.target(chosen)
    if (target == null) {
        flowOf(ListWidgetState.NoLists)
    } else {
        observe(target.id).map { list -> list?.let { ListWidgetState.Ready(it) } ?: ListWidgetState.NoLists }
    }
}

/** Every list with its items, read once when a widget session starts. */
internal class ListsSnapshot(
    private val summaries: List<ListSummary>,
    private val lists: Map<Long, TaskListWithItems>,
) {
    fun stateFor(chosen: Long?): ListWidgetState =
        summaries.target(chosen)?.let { lists[it.id] }?.let { ListWidgetState.Ready(it) } ?: ListWidgetState.NoLists
}

internal suspend fun ListsRepository.snapshot(): ListsSnapshot {
    val all = summaries.first()
    return ListsSnapshot(all, all.mapNotNull { get(it.id) }.associateBy { it.list.id })
}

@DrawableRes
internal fun listIcon(name: String?): Int = when (name) {
    "cart", "shopping" -> OzerIcons.Cart
    "work" -> OzerIcons.Work
    "home" -> OzerIcons.Home
    else -> OzerIcons.Checklist
}

@Composable
private fun ListContent(state: ListWidgetState) {
    WidgetFrame {
        when (state) {
            ListWidgetState.NoLists -> NoLists()
            is ListWidgetState.Ready -> ReadyList(state.list)
        }
    }
}

@Composable
private fun NoLists() {
    val context = LocalContext.current
    val palette = widgetPalette
    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .padding(12.dp)
            .clickable(actionStartActivity(WidgetIntents.openList(context, listId = null, focusAdd = true))),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Image(
            provider = ImageProvider(OzerIcons.Checklist),
            contentDescription = null,
            modifier = GlanceModifier.size(28.dp),
            colorFilter = ColorFilter.tint(palette.content),
        )
        Spacer(GlanceModifier.height(6.dp))
        Text(
            text = context.getString(R.string.widget_list_none),
            style = WidgetText.body(palette.content).copy(textAlign = TextAlign.Center),
        )
        Text(
            text = context.getString(R.string.widget_list_create),
            style = WidgetText.label(palette.contentVariant).copy(textAlign = TextAlign.Center),
        )
    }
}

@Composable
private fun ReadyList(list: TaskListWithItems) {
    val context = LocalContext.current
    val palette = widgetPalette
    val size = LocalSize.current
    val wide = size.width >= 250.dp
    // Two cells with large text: the list's name needs the room of its icon, and an item may take more than a line.
    val tight = size.width < 180.dp && largeText()
    val items = list.sortedItems
    val done = items.count { it.done }
    Column(GlanceModifier.fillMaxSize().padding(start = 12.dp, end = 8.dp, top = 8.dp, bottom = 8.dp)) {
        Row(
            modifier = GlanceModifier
                .fillMaxWidth()
                .clickable(actionStartActivity(WidgetIntents.openList(context, list.list.id))),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!tight) {
                Image(
                    provider = ImageProvider(listIcon(list.list.icon)),
                    contentDescription = null,
                    modifier = GlanceModifier.size(22.dp),
                    colorFilter = ColorFilter.tint(palette.content),
                )
                Spacer(GlanceModifier.width(8.dp))
            }
            Text(
                text = list.list.name,
                style = WidgetText.title(palette.content, if (tight) 16.sp else 18.sp),
                maxLines = 1,
                modifier = GlanceModifier.defaultWeight(),
            )
            if (wide && items.isNotEmpty()) {
                Text(
                    text = context.getString(R.string.widget_list_progress, done, items.size),
                    style = WidgetText.label(palette.contentVariant, 14.sp),
                    maxLines = 1,
                )
                Spacer(GlanceModifier.width(8.dp))
            }
            AccentButton(
                icon = OzerIcons.Add,
                description = context.getString(R.string.widget_list_add),
                onClick = actionStartActivity(WidgetIntents.openList(context, list.list.id, focusAdd = true)),
                size = 44.dp,
            )
        }
        if (wide && items.isNotEmpty()) {
            Spacer(GlanceModifier.height(6.dp))
            LinearProgressIndicator(
                progress = done.toFloat() / items.size,
                modifier = GlanceModifier.fillMaxWidth().height(4.dp).padding(end = 4.dp),
                color = palette.accent,
                backgroundColor = palette.item.color,
            )
        }
        Spacer(GlanceModifier.height(8.dp))
        if (items.isEmpty()) {
            Box(GlanceModifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = context.getString(R.string.widget_list_empty),
                    style = WidgetText.body(palette.contentVariant).copy(textAlign = TextAlign.Center),
                )
            }
        } else {
            LazyColumn(GlanceModifier.fillMaxSize()) {
                itemsIndexed(items, itemId = { _, item -> item.id }) { index, item ->
                    Column(GlanceModifier.fillMaxWidth()) {
                        ItemSurface(
                            modifier = GlanceModifier.fillMaxWidth().padding(end = 4.dp),
                            position = ItemPosition.of(index, items.size),
                        ) {
                            CheckBox(
                                checked = item.done,
                                onCheckedChange = actionRunCallback<ToggleItemAction>(
                                    actionParametersOf(ToggleItemAction.ItemIdKey to item.id),
                                ),
                                text = ItemQuantity.inline(item),
                                style = WidgetText.body(
                                    color = if (item.done) palette.onItemVariant else palette.onItem,
                                    size = if (tight) 14.sp else 15.sp,
                                    done = item.done,
                                ),
                                colors = if (palette.dynamicColors) {
                                    CheckboxDefaults.colors()
                                } else {
                                    CheckboxDefaults.colors(
                                        checkedColor = palette.checked,
                                        uncheckedColor = palette.onItem,
                                    )
                                },
                                maxLines = if (tight) 3 else 1,
                                modifier = GlanceModifier
                                    .fillMaxWidth()
                                    .padding(horizontal = if (tight) 4.dp else 6.dp, vertical = 2.dp),
                            )
                        }
                        Spacer(GlanceModifier.height(2.dp))
                    }
                }
            }
        }
    }
}

/** The picker preview's list (Android 15+), from the sketches. */
private fun sampleList(context: Context): ListWidgetState {
    val now = 0L
    val list = TaskList(
        id = 1,
        name = context.getString(R.string.widget_sample_list),
        icon = "cart",
        createdAt = now,
    )
    val items = context.resources.getStringArray(R.array.widget_sample_list_items).mapIndexed { i, text ->
        ListItem(
            id = i + 1L,
            listId = 1,
            text = text,
            done = i == 3,
            position = i,
            createdAt = now,
        )
    }
    return ListWidgetState.Ready(TaskListWithItems(list, items))
}

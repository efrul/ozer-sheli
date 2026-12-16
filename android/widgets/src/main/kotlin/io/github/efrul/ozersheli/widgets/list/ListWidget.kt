package io.github.efrul.ozersheli.widgets.list

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.clickable
import androidx.glance.appwidget.CheckBox
import androidx.glance.appwidget.CircularProgressIndicator
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.components.CircleIconButton
import androidx.glance.appwidget.components.FilledButton
import androidx.glance.appwidget.components.Scaffold
import androidx.glance.appwidget.components.TitleBar
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.state.GlanceStateDefinition
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextDecoration
import androidx.glance.text.TextStyle
import io.github.efrul.ozersheli.data.model.TaskListWithItems
import io.github.efrul.ozersheli.data.repo.ListsRepository
import io.github.efrul.ozersheli.widgets.OzerGlanceTheme
import io.github.efrul.ozersheli.widgets.R
import io.github.efrul.ozersheli.widgets.WidgetIntents
import io.github.efrul.ozersheli.widgets.widgetDependencies
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import io.github.efrul.ozersheli.designsystem.R as DsR

/**
 * The list widget (2x2 to 4x4, 4x2 by default): a checklist that is checked in place and a "+" that opens the
 * list with the add field focused (docs/design/widgets.md). The list comes from the configuration activity; with
 * no choice, the first pinned list (or the first list) is shown.
 */
class ListWidget : GlanceAppWidget() {
    override val stateDefinition: GlanceStateDefinition<*> = PreferencesGlanceStateDefinition
    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val lists = context.widgetDependencies().lists
        provideContent {
            val chosen = currentState<Preferences>()[ListIdKey]
            val state by remember(chosen) { lists.widgetState(chosen) }.collectAsState(ListWidgetState.Loading)
            OzerGlanceTheme { ListContent(state) }
        }
    }

    companion object {
        /** The chosen list, per widget instance. Absent = automatic. */
        val ListIdKey = longPreferencesKey("list_id")

        suspend fun choose(context: Context, glanceId: GlanceId, listId: Long?) {
            updateAppWidgetState(context, glanceId) { prefs ->
                if (listId == null) prefs.remove(ListIdKey) else prefs[ListIdKey] = listId
            }
            ListWidget().update(context, glanceId)
        }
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
    data object Loading : ListWidgetState

    data object NoLists : ListWidgetState

    data class Ready(val list: TaskListWithItems) : ListWidgetState
}

@OptIn(ExperimentalCoroutinesApi::class)
internal fun ListsRepository.widgetState(chosen: Long?): Flow<ListWidgetState> = summaries.flatMapLatest { all ->
    val target = all.firstOrNull { it.id == chosen } ?: all.firstOrNull { it.pinned } ?: all.firstOrNull()
    if (target == null) {
        flowOf(ListWidgetState.NoLists)
    } else {
        observe(target.id).map { list -> list?.let { ListWidgetState.Ready(it) } ?: ListWidgetState.NoLists }
    }
}

@Composable
private fun ListContent(state: ListWidgetState) {
    val context = LocalContext.current
    val colors = GlanceTheme.colors
    when (state) {
        ListWidgetState.Loading -> Scaffold {
            Box(GlanceModifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = colors.primary)
            }
        }

        ListWidgetState.NoLists -> Scaffold(
            titleBar = {
                TitleBar(
                    startIcon = ImageProvider(DsR.drawable.ic_checklist),
                    title = context.getString(R.string.widget_list_label),
                    iconColor = colors.primary,
                )
            },
        ) {
            Column(
                modifier = GlanceModifier.fillMaxSize().padding(bottom = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = context.getString(R.string.widget_list_none),
                    style = TextStyle(color = colors.onSurfaceVariant, fontSize = 14.sp, textAlign = TextAlign.Center),
                )
                Spacer(GlanceModifier.height(8.dp))
                FilledButton(
                    text = context.getString(R.string.widget_list_create),
                    onClick = actionStartActivity(WidgetIntents.openList(context, listId = null, focusAdd = true)),
                )
            }
        }

        is ListWidgetState.Ready -> ReadyList(state.list)
    }
}

@Composable
private fun ReadyList(list: TaskListWithItems) {
    val context = LocalContext.current
    val colors = GlanceTheme.colors
    val items = list.sortedItems
    Scaffold(
        titleBar = {
            TitleBar(
                startIcon = ImageProvider(DsR.drawable.ic_checklist),
                title = list.list.name,
                iconColor = colors.primary,
                modifier = GlanceModifier.clickable(actionStartActivity(WidgetIntents.openList(context, list.list.id))),
                actions = {
                    CircleIconButton(
                        imageProvider = ImageProvider(DsR.drawable.ic_add),
                        contentDescription = context.getString(R.string.widget_list_add),
                        onClick = actionStartActivity(
                            WidgetIntents.openList(context, list.list.id, focusAdd = true),
                        ),
                        backgroundColor = null,
                        contentColor = colors.onSurface,
                    )
                },
            )
        },
    ) {
        if (items.isEmpty()) {
            Box(GlanceModifier.fillMaxSize().padding(bottom = 12.dp), contentAlignment = Alignment.Center) {
                Text(
                    text = context.getString(R.string.widget_list_empty),
                    style = TextStyle(color = colors.onSurfaceVariant, fontSize = 14.sp, textAlign = TextAlign.Center),
                )
            }
        } else {
            LazyColumn(GlanceModifier.fillMaxSize()) {
                items(items, itemId = { it.id }) { item ->
                    CheckBox(
                        checked = item.done,
                        onCheckedChange = actionRunCallback<ToggleItemAction>(
                            actionParametersOf(ToggleItemAction.ItemIdKey to item.id),
                        ),
                        text = item.text,
                        style = TextStyle(
                            color = if (item.done) colors.onSurfaceVariant else colors.onSurface,
                            fontSize = 15.sp,
                            textDecoration = if (item.done) TextDecoration.LineThrough else TextDecoration.None,
                        ),
                        maxLines = 1,
                        modifier = GlanceModifier.fillMaxWidth().padding(vertical = 2.dp),
                    )
                }
            }
        }
    }
}

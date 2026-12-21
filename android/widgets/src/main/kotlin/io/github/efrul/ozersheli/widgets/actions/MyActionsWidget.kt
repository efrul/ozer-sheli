package io.github.efrul.ozersheli.widgets.actions

import android.content.Context
import android.util.Log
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
import androidx.glance.action.Action
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.provideContent
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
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
import io.github.efrul.ozersheli.data.action.ActionCatalog
import io.github.efrul.ozersheli.data.action.ActionDoes
import io.github.efrul.ozersheli.data.action.Switch
import io.github.efrul.ozersheli.data.action.SwitchState
import io.github.efrul.ozersheli.data.prefs.AppearanceSettings
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.widgets.R
import io.github.efrul.ozersheli.widgets.WidgetIntents
import io.github.efrul.ozersheli.widgets.config.WidgetKind
import io.github.efrul.ozersheli.widgets.config.WidgetSettings
import io.github.efrul.ozersheli.widgets.style.ItemSurface
import io.github.efrul.ozersheli.widgets.style.Tone
import io.github.efrul.ozersheli.widgets.style.WidgetFrame
import io.github.efrul.ozersheli.widgets.style.WidgetText
import io.github.efrul.ozersheli.widgets.style.WidgetTheme
import io.github.efrul.ozersheli.widgets.style.largeText
import io.github.efrul.ozersheli.widgets.style.tapTarget
import io.github.efrul.ozersheli.widgets.style.widgetPalette
import io.github.efrul.ozersheli.widgets.widgetDependencies
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import io.github.efrul.ozersheli.data.action.Action as OzerAction

/**
 * "הפעולות שלי" (U35, docs/design/widgets.md): the actions chosen in the widget's configuration, from the app's
 * catalog (`ActionCatalog`, ADR-0019). 1×1 shows the first as one icon in an M3E shape, 2×2 the first four and 4×2
 * eight, as tiles.
 *
 * A switch the app can turn over itself switches in place ([RunActionCallback]), without opening a window, and every
 * tile of a switch says its state in a word ("דולק", "כבוי"), at 1×1 too. Any other action, and a switch Android lets
 * the app only open the settings of, opens the assistant with only the action's id ([WidgetIntents.runAction]), which
 * runs it with `runAction`, as the dashboard does.
 */
class MyActionsWidget : GlanceAppWidget() {
    override val stateDefinition: GlanceStateDefinition<*> = PreferencesGlanceStateDefinition
    override val sizeMode: SizeMode = SizeMode.Responsive(setOf(SINGLE, GRID, WIDE))

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val deps = context.widgetDependencies()
        val initialLook = deps.settings.appearance.first()
        val initialActions = deps.actions.first()
        val initialQuick = deps.settings.quickActions.first()
        val initialStates = deps.switchStates().first()
        provideContent {
            val settings = WidgetSettings.from(currentState())
            val appearance by deps.settings.appearance.collectAsState(initialLook)
            val actions by deps.actions.collectAsState(initialActions)
            // Until actions are chosen for it, it shows what "גישה מהירה" on the dashboard shows (U19).
            val quick by deps.settings.quickActions.collectAsState(initialQuick)
            // Read when it is drawn (ADR-0019), and again when the torch changes or an action ran.
            val states by remember { deps.switchStates() }.collectAsState(initialStates)
            val tiles = actionTiles(settings.actionIds, quick, actions, states, context)
            WidgetTheme(settings, appearance) { MyActionsContent(settings, tiles) }
        }
    }

    override suspend fun providePreview(context: Context, widgetCategory: Int) {
        val tiles = actionTiles(emptyList(), ActionCatalog.QUICK_DEFAULT, ActionCatalog.all, SAMPLE_STATES, context)
        provideContent {
            WidgetTheme(WidgetSettings(), AppearanceSettings()) { MyActionsContent(WidgetSettings(), tiles) }
        }
    }

    internal companion object {
        val SINGLE = DpSize(40.dp, 40.dp)
        val GRID = DpSize(110.dp, 110.dp)
        val WIDE = DpSize(250.dp, 110.dp)

        /** The most actions it shows, and so the most the configuration lets choose: two rows of four at 4×2. */
        const val MAX_ACTIONS = 8

        /** The picker preview's states: the torch on, as in the sketch. */
        private val SAMPLE_STATES = mapOf(
            Switch.TORCH to SwitchState(on = true),
            Switch.BLUETOOTH to SwitchState(on = false),
            Switch.WIFI to SwitchState(on = true),
        )
    }
}

class MyActionsWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = MyActionsWidget()
}

/**
 * Switches a switch over from the widget ([MyActionsWidget]) and draws it again. The app runs it through `runAction`;
 * when it no longer can in place (the state became unknown, root was turned off), the assistant runs it instead.
 */
class RunActionCallback : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val id = parameters[ActionIdKey] ?: return
        val ran = try {
            context.widgetDependencies().runInPlace(id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Running $id in place failed", e)
            false
        }
        if (!ran) context.startActivity(WidgetIntents.runAction(context, id))
        MyActionsWidget().update(context, glanceId)
    }

    companion object {
        val ActionIdKey = ActionParameters.Key<String>("action_id")
        private const val TAG = "MyActionsWidget"
    }
}

/**
 * An action as a tile. [state] is its switch's state in a word, or null when it is not a switch or the state is
 * unknown; [inPlace] when a tap switches it without opening a window. [description] is what TalkBack reads.
 */
internal data class ActionTile(
    val id: String,
    val label: String,
    @DrawableRes val icon: Int,
    val state: String?,
    val on: Boolean,
    val inPlace: Boolean,
    val description: String,
)

/**
 * The tiles of [ids] in their order, found in [actions] (the app's and the user's own); an id no longer there (a
 * personal action deleted, one of a newer version) is left out. With none chosen, or none left, [defaults]: what
 * "גישה מהירה" shows, and the app's choice for it when that leaves none either.
 */
internal fun actionTiles(
    ids: List<String>,
    defaults: List<String>,
    actions: List<OzerAction>,
    states: Map<Switch, SwitchState>,
    context: Context,
): List<ActionTile> {
    val byId = actions.associateBy { it.id }
    val chosen = ids.mapNotNull { byId[it] }
        .ifEmpty { defaults.mapNotNull { byId[it] } }
        .ifEmpty { ActionCatalog.QUICK_DEFAULT.mapNotNull { byId[it] } }
    return chosen.distinctBy { it.id }.take(MyActionsWidget.MAX_ACTIONS).map { it.toTile(states, context) }
}

private fun OzerAction.toTile(states: Map<Switch, SwitchState>, context: Context): ActionTile {
    val switch = (does as? ActionDoes.Toggle)?.switch
    val state = switch?.let { states[it] } ?: SwitchState(on = null)
    val word = when (state.on) {
        true -> context.getString(R.string.widget_action_on)
        false -> context.getString(R.string.widget_action_off)
        null -> null
    }
    val opensSettings = switch != null && state.opensSettings
    val description = listOfNotNull(
        label,
        word,
        context.getString(R.string.widget_action_opens_settings).takeIf { opensSettings },
    ).joinToString(". ")
    return ActionTile(
        id = id,
        label = label,
        icon = OzerIcons.byName(icon),
        state = if (switch == null) null else word,
        on = state.on == true,
        inPlace = switch != null && state.on != null && !opensSettings,
        description = description,
    )
}

/** What a tap on [tile] does: switch it in place, or open the assistant to run it. */
private fun ActionTile.onTap(context: Context): Action = if (inPlace) {
    actionRunCallback<RunActionCallback>(actionParametersOf(RunActionCallback.ActionIdKey to id))
} else {
    actionStartActivity(WidgetIntents.runAction(context, id))
}

@Composable
private fun MyActionsContent(settings: WidgetSettings, tiles: List<ActionTile>) {
    val size = LocalSize.current
    when {
        size.width >= MyActionsWidget.WIDE.width && size.height >= MyActionsWidget.WIDE.height ->
            TileGrid(tiles.take(MyActionsWidget.MAX_ACTIONS), columns = 4)

        size.width >= MyActionsWidget.GRID.width && size.height >= MyActionsWidget.GRID.height ->
            TileGrid(tiles.take(4), columns = 2)

        else -> SingleAction(settings, tiles.firstOrNull())
    }
}

/** 1×1: the first action as one icon in an M3E shape, filled when its switch is on, with its state under it. */
@Composable
private fun SingleAction(settings: WidgetSettings, tile: ActionTile?) {
    val context = LocalContext.current
    val palette = widgetPalette
    val on = tile?.on == true
    val color = if (on) palette.onAccent else palette.accent
    WidgetFrame(
        modifier = if (tile ==
            null
        ) {
            GlanceModifier
        } else {
            GlanceModifier.tapTarget(tile.onTap(context), tile.description)
        },
        shape = settings.shape ?: WidgetKind.MY_ACTIONS.defaultShape,
        fill = if (on) Tone(palette.accent) else null,
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalAlignment = Alignment.CenterVertically) {
            Image(
                provider = ImageProvider(tile?.icon ?: OzerIcons.Bolt),
                contentDescription = null,
                modifier = GlanceModifier.size(if (tile?.state == null) 30.dp else 24.dp),
                colorFilter = ColorFilter.tint(color),
            )
            tile?.state?.let { state ->
                Text(text = state, style = WidgetText.label(color, 11.sp), maxLines = 1)
            }
        }
    }
}

/** 2×2 and 4×2: the tiles in rows of [columns]; a short last row keeps the columns of the first. */
@Composable
private fun TileGrid(tiles: List<ActionTile>, columns: Int) {
    WidgetFrame(GlanceModifier.padding(6.dp)) {
        Column(GlanceModifier.fillMaxSize()) {
            tiles.chunked(columns).forEachIndexed { row, line ->
                if (row > 0) Spacer(GlanceModifier.height(4.dp))
                Row(GlanceModifier.fillMaxWidth().defaultWeight()) {
                    line.forEachIndexed { column, tile ->
                        if (column > 0) Spacer(GlanceModifier.width(4.dp))
                        ActionTileView(tile, GlanceModifier.defaultWeight())
                    }
                    repeat(columns - line.size) {
                        Spacer(GlanceModifier.width(4.dp))
                        Spacer(GlanceModifier.defaultWeight())
                    }
                }
            }
        }
    }
}

/**
 * One tile: icon, name and, for a switch, its state; filled in the accent while the switch is on. With large text the
 * icon makes room first, so the name and the state stay whole (docs/design/widgets.md, "גופן גדול").
 */
@Composable
private fun ActionTileView(tile: ActionTile, modifier: GlanceModifier) {
    val context = LocalContext.current
    val palette = widgetPalette
    val content = if (tile.on) palette.onAccent else palette.onItem
    val large = largeText()
    ItemSurface(
        modifier = modifier.fillMaxHeight().tapTarget(tile.onTap(context), tile.description),
        tone = if (tile.on) Tone(palette.accent) else null,
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = GlanceModifier.fillMaxSize().padding(horizontal = 2.dp, vertical = 2.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!large) {
                Image(
                    provider = ImageProvider(tile.icon),
                    contentDescription = null,
                    modifier = GlanceModifier.size(20.dp),
                    colorFilter = ColorFilter.tint(content),
                )
                Spacer(GlanceModifier.height(2.dp))
            }
            Text(
                text = tile.label,
                style = WidgetText.label(content, 12.sp).copy(textAlign = TextAlign.Center),
                maxLines = if (tile.state == null) 2 else 1,
            )
            tile.state?.let { state ->
                Text(
                    text = state,
                    style = WidgetText.body(content, 11.sp).copy(textAlign = TextAlign.Center),
                    maxLines = 1,
                )
            }
        }
    }
}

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
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.state.GlanceStateDefinition
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import io.github.efrul.ozersheli.data.action.ActionCatalog
import io.github.efrul.ozersheli.data.action.ActionDoes
import io.github.efrul.ozersheli.data.action.AppScreen
import io.github.efrul.ozersheli.data.action.Switch
import io.github.efrul.ozersheli.data.action.SwitchState
import io.github.efrul.ozersheli.data.prefs.AppearanceSettings
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.widgets.R
import io.github.efrul.ozersheli.widgets.WidgetIntents
import io.github.efrul.ozersheli.widgets.config.WidgetKind
import io.github.efrul.ozersheli.widgets.config.WidgetSettings
import io.github.efrul.ozersheli.widgets.style.CellGrid
import io.github.efrul.ozersheli.widgets.style.ItemSurface
import io.github.efrul.ozersheli.widgets.style.TileContent
import io.github.efrul.ozersheli.widgets.style.TileFit
import io.github.efrul.ozersheli.widgets.style.TileWords
import io.github.efrul.ozersheli.widgets.style.Tiles
import io.github.efrul.ozersheli.widgets.style.Tone
import io.github.efrul.ozersheli.widgets.style.WidgetFrame
import io.github.efrul.ozersheli.widgets.style.WidgetText
import io.github.efrul.ozersheli.widgets.style.WidgetTheme
import io.github.efrul.ozersheli.widgets.style.canTouch
import io.github.efrul.ozersheli.widgets.style.isOneCell
import io.github.efrul.ozersheli.widgets.style.largestText
import io.github.efrul.ozersheli.widgets.style.rememberTextRoom
import io.github.efrul.ozersheli.widgets.style.tapTarget
import io.github.efrul.ozersheli.widgets.style.tiles
import io.github.efrul.ozersheli.widgets.style.widgetPalette
import io.github.efrul.ozersheli.widgets.widgetDependencies
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import io.github.efrul.ozersheli.data.action.Action as OzerAction

/**
 * "הפעולות שלי" (U35, docs/design/widgets.md): the actions chosen in the widget's configuration, from the app's
 * catalog (`ActionCatalog`, ADR-0019). 1×1 shows the first as one icon in an M3E shape, and any larger size as many as
 * have room for their names, as tiles.
 *
 * A switch the app can turn over itself switches in place ([RunActionCallback]), without opening a window, and every
 * tile of a switch says its state in a word ("דולק", "כבוי"), at 1×1 too. A screen opens in the app. Any other action,
 * and a switch Android lets the app only open the settings of, opens the assistant with only the action's id
 * ([WidgetIntents.runAction]), which runs it with `runAction`, as the dashboard does.
 */
class MyActionsWidget : GlanceAppWidget() {
    override val stateDefinition: GlanceStateDefinition<*> = PreferencesGlanceStateDefinition
    override val sizeMode: SizeMode = SizeMode.Exact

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
        /** The most actions it shows, and so the most the configuration lets choose. */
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
 * unknown; [inPlace] when a tap switches it without opening a window, and [screen] the one that a tap opens, if that is
 * all it does. [description] is what TalkBack reads.
 */
internal data class ActionTile(
    val id: String,
    val label: String,
    @DrawableRes val icon: Int,
    val state: String?,
    val on: Boolean,
    val inPlace: Boolean,
    val description: String,
    val screen: AppScreen? = null,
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
        screen = (does as? ActionDoes.OpenScreen)?.screen,
    )
}

/** What a tap on the tile does: switch it in place, open its screen, or open the assistant to run it. */
private fun ActionTile.onTap(context: Context): Action = when {
    inPlace -> actionRunCallback<RunActionCallback>(actionParametersOf(RunActionCallback.ActionIdKey to id))
    screen != null -> actionStartActivity(WidgetIntents.openScreen(context, screen))
    else -> actionStartActivity(WidgetIntents.runAction(context, id))
}

@Composable
private fun MyActionsContent(settings: WidgetSettings, tiles: List<ActionTile>) {
    val size = LocalSize.current
    val room = rememberTextRoom()
    if (size.isOneCell || tiles.size < 2) {
        SingleAction(settings, tiles.firstOrNull())
        return
    }
    val inner = DpSize(size.width - FRAME * 2, size.height - FRAME * 2)
    val words = tiles.map { TileWords(it.label, it.state) }

    fun most(fits: (TileFit) -> Boolean): CellGrid? = CellGrid.most(tiles.size, inner, GAP) {
        it.cell.canTouch && fits(room.tiles(words.take(it.cells), it.cell))
    }
    // As many as have their icon and their whole name. In a small widget that may be only one, and then the icons make
    // room for the names, and in a very narrow one the names for the icons.
    val grid =
        most { it.whole }?.takeIf { it.cells > 1 } ?: most { it.lines > 0 }?.takeIf { it.cells > 1 } ?: most { true }
            ?: CellGrid(1, 1, inner)
    val fit = room.tiles(words.take(grid.cells), grid.cell)
    WidgetFrame(GlanceModifier.padding(FRAME)) {
        Tiles(tiles, grid, GAP) { index, tile, modifier -> ActionTileView(tile, words[index], fit, modifier) }
    }
}

/** 1×1: the first action as one icon in an M3E shape, filled when its switch is on, with its state under it. */
@Composable
private fun SingleAction(settings: WidgetSettings, tile: ActionTile?) {
    val context = LocalContext.current
    val palette = widgetPalette
    val on = tile?.on == true
    val color = if (on) palette.onAccent else palette.accent
    val side = LocalSize.current.run { minOf(width, height) }
    val room = rememberTextRoom()
    WidgetFrame(
        modifier = tile?.let { GlanceModifier.tapTarget(it.onTap(context), it.description) } ?: GlanceModifier,
        shape = settings.shape ?: WidgetKind.MY_ACTIONS.defaultShape,
        fill = if (on) Tone(palette.accent) else null,
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalAlignment = Alignment.CenterVertically) {
            Image(
                provider = ImageProvider(tile?.icon ?: OzerIcons.Bolt),
                contentDescription = null,
                modifier = GlanceModifier.size(if (tile?.state == null) side * SINGLE_ICON else side * ICON_OVER_STATE),
                colorFilter = ColorFilter.tint(color),
            )
            tile?.state?.let { state ->
                val text = largestText(11, 18) { room.line(it, FontWeight.Medium) <= side * STATE }
                Text(text = state, style = WidgetText.label(color, text), maxLines = 1)
            }
        }
    }
}

/** One tile: icon, name and, for a switch, its state; filled in the accent while the switch is on. */
@Composable
private fun ActionTileView(tile: ActionTile, words: TileWords, fit: TileFit, modifier: GlanceModifier) {
    val context = LocalContext.current
    val palette = widgetPalette
    ItemSurface(
        modifier = modifier.tapTarget(tile.onTap(context), tile.description),
        tone = if (tile.on) Tone(palette.accent) else null,
        contentAlignment = Alignment.Center,
    ) { TileContent(tile.icon, words, fit, if (tile.on) palette.onAccent else palette.onItem) }
}

private val FRAME = 6.dp
private val GAP = 4.dp

/** The icon in a shape, alone and over a state, and the line of the state, of the shape's side. */
private const val SINGLE_ICON = 0.46f
private const val ICON_OVER_STATE = 0.36f
private const val STATE = 0.26f

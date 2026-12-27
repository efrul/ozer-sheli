package io.github.efrul.ozersheli.widgets.suggest

import android.content.Context
import androidx.annotation.DrawableRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.provideContent
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Spacer
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.state.GlanceStateDefinition
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import io.github.efrul.ozersheli.data.action.ActionDoes
import io.github.efrul.ozersheli.data.action.AppScreen
import io.github.efrul.ozersheli.data.prefs.AppearanceSettings
import io.github.efrul.ozersheli.data.suggest.RankedSuggestion
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.widgets.R
import io.github.efrul.ozersheli.widgets.WidgetIntents
import io.github.efrul.ozersheli.widgets.config.WidgetSettings
import io.github.efrul.ozersheli.widgets.style.CellGrid
import io.github.efrul.ozersheli.widgets.style.EmptyState
import io.github.efrul.ozersheli.widgets.style.RoundIcon
import io.github.efrul.ozersheli.widgets.style.TextRoom
import io.github.efrul.ozersheli.widgets.style.Tiles
import io.github.efrul.ozersheli.widgets.style.WidgetFrame
import io.github.efrul.ozersheli.widgets.style.WidgetText
import io.github.efrul.ozersheli.widgets.style.WidgetTheme
import io.github.efrul.ozersheli.widgets.style.rememberTextRoom
import io.github.efrul.ozersheli.widgets.style.tapTarget
import io.github.efrul.ozersheli.widgets.style.widgetPalette
import io.github.efrul.ozersheli.widgets.widgetDependencies
import kotlinx.coroutines.flow.first

/**
 * Suggested actions (docs/design/widgets.md): the ranking of the dashboard and the assistant window (`SuggestionFeed`), as
 * icons in circles with a label, as many as have room for what they are called.
 *
 * A tap on an action that opens a screen opens it in the app. Any other opens the assistant with only the action's id
 * ([WidgetIntents.runSuggestion]); the app finds the action in the ranking again and runs it through the normal request flow, so the widget never carries request text. The
 * launcher owns long press, so the "why" of each action is what TalkBack reads for it.
 */
class SuggestionsWidget : GlanceAppWidget() {
    override val stateDefinition: GlanceStateDefinition<*> = PreferencesGlanceStateDefinition
    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val deps = context.widgetDependencies()
        val initialLook = deps.settings.appearance.first()
        val initial = deps.suggestions.current()
        provideContent {
            val settings = WidgetSettings.from(currentState())
            val appearance by deps.settings.appearance.collectAsState(initialLook)
            // Ranked again every minute while the widget's session lives, like the dashboard.
            val ranked by remember { deps.suggestions.observe() }.collectAsState(initial)
            WidgetTheme(settings, appearance) { SuggestionsContent(ranked.forWidget()) }
        }
    }

    override suspend fun providePreview(context: Context, widgetCategory: Int) {
        val samples = sampleSuggestions(context)
        provideContent {
            WidgetTheme(WidgetSettings(), AppearanceSettings()) { SuggestionsContent(samples) }
        }
    }

    internal companion object {
        /** The most actions the widget shows. */
        const val MAX_ACTIONS = 8
    }
}

class SuggestionsWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = SuggestionsWidget()
}

/**
 * An action as the widget shows it. [why] is the ranking's explanation ("בדרך כלל בשעה הזו"), for TalkBack, and [screen]
 * the one that a tap opens, if that is all it does.
 */
internal data class SuggestionTile(
    val id: String,
    val label: String,
    @DrawableRes val icon: Int,
    val why: String,
    val screen: AppScreen? = null,
)

/** The widget's actions, best first: one per request (as the chips), at most [SuggestionsWidget.MAX_ACTIONS]. */
internal fun List<RankedSuggestion>.forWidget(): List<SuggestionTile> = distinctBy { it.action.does }
    .take(SuggestionsWidget.MAX_ACTIONS)
    .map {
        val screen = (it.action.does as? ActionDoes.OpenScreen)?.screen
        SuggestionTile(it.id, it.action.label, OzerIcons.byName(it.action.icon), it.explanation, screen)
    }

/** What TalkBack reads for an action: its label, then why it is suggested. */
internal fun SuggestionTile.description(): String = if (why.isBlank()) label else "$label. $why"

@Composable
private fun SuggestionsContent(tiles: List<SuggestionTile>) {
    val context = LocalContext.current
    val size = LocalSize.current
    val inner = DpSize(size.width - SIDES * 2, size.height - DOWN * 2)
    val room = rememberTextRoom()
    WidgetFrame(GlanceModifier.padding(horizontal = SIDES, vertical = DOWN)) {
        if (tiles.isEmpty()) {
            EmptyState(
                icon = OzerIcons.Sparkle,
                title = context.getString(R.string.widget_suggestions_none),
                hint = context.getString(R.string.widget_suggestions_open),
                onClick = actionStartActivity(WidgetIntents.openAssistant(context, WidgetIntents.MODE_OPEN)),
                room = inner,
            )
        } else {
            val fit = SuggestionFit.of(tiles.map { it.label }, inner, room)
            Tiles(tiles, fit.grid, GAP, aligned = true) { index, tile, modifier ->
                SuggestionButton(tile, index, fit, modifier)
            }
        }
    }
}

/**
 * How the suggested actions are set out: their [grid], the size of a circle and the room [above] it, and the size and the
 * lines of a label.
 */
internal data class SuggestionFit(
    val grid: CellGrid,
    val circle: Dp,
    val text: TextUnit,
    val lines: Int,
    val above: Dp,
) {
    companion object {
        /**
         * The grid that says the most of [labels]: one that is cut counts for less than a whole one. Of those alike, the one
         * with the most actions, and then the roomiest. An action is called what the user said, which may be too long for
         * any cell, so a label may still end in "…".
         */
        fun of(labels: List<String>, size: DpSize, room: TextRoom): SuggestionFit {
            fun whole(grid: CellGrid, text: TextUnit, lines: Int): Int = labels.take(grid.cells).count {
                room.wordWidth(it, text, FontWeight.Medium) <= grid.cell.width - LABEL_SIDES * 2 &&
                    room.lines(it, text, FontWeight.Medium, grid.cell.width - LABEL_SIDES * 2) <= lines
            }

            fun lines(grid: CellGrid, text: TextUnit, circle: Dp): Int =
                ((grid.cell.height - circle - UNDER) / room.line(text, FontWeight.Medium)).toInt().coerceIn(1, 2)

            fun best(grid: CellGrid): Int = whole(grid, SMALLEST.sp, lines(grid, SMALLEST.sp, CIRCLES.first.dp))

            val choices = CellGrid.choices(labels.size, size, GAP)
            val least = CIRCLES.first.dp + UNDER + room.line(SMALLEST.sp, FontWeight.Medium)
            val grid = choices.filter { it.cell.width >= LEAST_WIDTH && it.cell.height >= least }.maxWithOrNull(
                compareBy(
                    {
                        val shown = it.cells.coerceAtMost(labels.size)
                        best(it) + (shown - best(it)) * CUT
                    },
                    { it.cells.coerceAtMost(labels.size) },
                    { it.roomy() },
                ),
            ) ?: choices.first()
            // The text and the circle grow together, as long as no label is cut for it.
            for (text in LARGEST downTo SMALLEST) {
                val circle = (CIRCLES.first + (text - SMALLEST) * 4).dp
                val lines = lines(grid, text.sp, circle)
                if (whole(grid, text.sp, lines) < best(grid)) continue
                // The circles of the grid are in line, whether a label has one line or two.
                val width = grid.cell.width - LABEL_SIDES * 2
                val used = labels.take(grid.cells).maxOf { room.lines(it, text.sp, FontWeight.Medium, width) }
                val left = grid.cell.height - UNDER - room.line(text.sp, FontWeight.Medium) * minOf(lines, used)
                if (left >= circle) {
                    val large = minOf(circle + (left - circle) / 3, CIRCLES.last.dp, width)
                    return SuggestionFit(grid, large, text.sp, lines, above = (left - large) / 2)
                }
            }
            return SuggestionFit(grid, minOf(CIRCLES.first.dp, grid.cell.width), SMALLEST.sp, lines = 1, above = 0.dp)
        }

        private const val SMALLEST = 11
        private const val LARGEST = 16
        private const val CUT = 0.45f
        private val CIRCLES = 40..64
        private val LEAST_WIDTH = 56.dp
        val LABEL_SIDES = 2.dp
        val UNDER = 4.dp
    }
}

/** One action: its icon in a circle of the [index]-th color, over its label. */
@Composable
private fun SuggestionButton(tile: SuggestionTile, index: Int, fit: SuggestionFit, modifier: GlanceModifier) {
    val context = LocalContext.current
    val opens = tile.screen?.let { WidgetIntents.openScreen(context, it) }
        ?: WidgetIntents.runSuggestion(context, tile.id)
    Column(
        modifier = modifier
            .padding(start = SuggestionFit.LABEL_SIDES, end = SuggestionFit.LABEL_SIDES, top = fit.above)
            .tapTarget(actionStartActivity(opens), tile.description()),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        RoundIcon(icon = tile.icon, index = index, size = fit.circle)
        Spacer(GlanceModifier.height(SuggestionFit.UNDER))
        Text(
            text = tile.label,
            style = WidgetText.label(widgetPalette.content, fit.text).copy(textAlign = TextAlign.Center),
            maxLines = fit.lines,
        )
    }
}

/** The picker preview's actions (Android 15+), from the sketches. */
private fun sampleSuggestions(context: Context): List<SuggestionTile> {
    val labels = context.resources.getStringArray(R.array.widget_sample_suggestions)
    val icons = listOf("timer", "phone", "navigation", "torch", "note", "cart", "agenda", "alarm")
    return labels.zip(icons).mapIndexed { index, (label, icon) ->
        SuggestionTile(id = "sample.$index", label = label, icon = OzerIcons.byName(icon), why = "")
    }
}

private val SIDES = 4.dp
private val DOWN = 6.dp
private val GAP = 4.dp

package io.github.efrul.ozersheli.widgets.suggest

import android.content.Context
import androidx.annotation.DrawableRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.DpSize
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
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.state.GlanceStateDefinition
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import io.github.efrul.ozersheli.data.prefs.AppearanceSettings
import io.github.efrul.ozersheli.data.suggest.RankedSuggestion
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.widgets.R
import io.github.efrul.ozersheli.widgets.WidgetIntents
import io.github.efrul.ozersheli.widgets.config.WidgetSettings
import io.github.efrul.ozersheli.widgets.style.EmptyState
import io.github.efrul.ozersheli.widgets.style.ShapedIcon
import io.github.efrul.ozersheli.widgets.style.WidgetFrame
import io.github.efrul.ozersheli.widgets.style.WidgetText
import io.github.efrul.ozersheli.widgets.style.WidgetTheme
import io.github.efrul.ozersheli.widgets.style.tapTarget
import io.github.efrul.ozersheli.widgets.style.widgetPalette
import io.github.efrul.ozersheli.widgets.widgetDependencies
import kotlinx.coroutines.flow.first

/**
 * Suggested actions (4×1 with four actions, 4×2 with eight; docs/design/widgets.md): the ranking of the dashboard
 * and the assistant window (`SuggestionFeed`), as icons in M3E shapes with a label.
 *
 * A tap opens the assistant with only the action's id ([WidgetIntents.runSuggestion]); the app finds the action in
 * the ranking again and runs it through the normal request flow, so the widget never carries request text. The
 * launcher owns long press, so the "why" of each action is what TalkBack reads for it.
 */
class SuggestionsWidget : GlanceAppWidget() {
    override val stateDefinition: GlanceStateDefinition<*> = PreferencesGlanceStateDefinition
    override val sizeMode: SizeMode = SizeMode.Responsive(setOf(ROW, GRID))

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
        val ROW = DpSize(250.dp, 40.dp)
        val GRID = DpSize(250.dp, 110.dp)

        const val COLUMNS = 4

        /** The most actions the widget shows: two rows of four. */
        const val MAX_ACTIONS = 2 * COLUMNS
    }
}

class SuggestionsWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = SuggestionsWidget()
}

/** An action as the widget shows it. [why] is the ranking's explanation ("בדרך כלל בשעה הזו"), for TalkBack. */
internal data class SuggestionTile(val id: String, val label: String, @DrawableRes val icon: Int, val why: String)

/** The widget's actions, best first: one per request (as the chips), at most [SuggestionsWidget.MAX_ACTIONS]. */
internal fun List<RankedSuggestion>.forWidget(): List<SuggestionTile> = distinctBy { it.action.does }
    .take(SuggestionsWidget.MAX_ACTIONS)
    .map { SuggestionTile(it.id, it.action.label, OzerIcons.byName(it.action.icon), it.explanation) }

/** What TalkBack reads for an action: its label, then why it is suggested. */
internal fun SuggestionTile.description(): String = if (why.isBlank()) label else "$label. $why"

@Composable
private fun SuggestionsContent(tiles: List<SuggestionTile>) {
    val context = LocalContext.current
    val rows = if (LocalSize.current.height >= SuggestionsWidget.GRID.height) 2 else 1
    val shown = tiles.take(rows * SuggestionsWidget.COLUMNS)
    WidgetFrame(GlanceModifier.padding(horizontal = 4.dp, vertical = 6.dp)) {
        if (shown.isEmpty()) {
            EmptyState(
                icon = OzerIcons.Sparkle,
                title = context.getString(R.string.widget_suggestions_none),
                hint = context.getString(R.string.widget_suggestions_open),
                onClick = actionStartActivity(WidgetIntents.openAssistant(context, WidgetIntents.MODE_OPEN)),
            )
        } else {
            Column(GlanceModifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                shown.chunked(SuggestionsWidget.COLUMNS).forEachIndexed { row, line ->
                    if (row > 0) Spacer(GlanceModifier.height(4.dp))
                    Row(
                        modifier = GlanceModifier.fillMaxWidth().defaultWeight(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        line.forEachIndexed { column, tile ->
                            SuggestionButton(
                                tile = tile,
                                index = row * SuggestionsWidget.COLUMNS + column,
                                modifier = GlanceModifier.defaultWeight(),
                            )
                        }
                        // A short last row keeps the columns of the first.
                        repeat(SuggestionsWidget.COLUMNS - line.size) { Spacer(GlanceModifier.defaultWeight()) }
                    }
                }
            }
        }
    }
}

/** One action: its icon in the [index]-th shape and color, over its label. */
@Composable
private fun SuggestionButton(tile: SuggestionTile, index: Int, modifier: GlanceModifier) {
    val context = LocalContext.current
    val palette = widgetPalette
    Column(
        modifier = modifier
            .fillMaxHeight()
            .tapTarget(actionStartActivity(WidgetIntents.runSuggestion(context, tile.id)), tile.description()),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ShapedIcon(icon = tile.icon, index = index, size = 44.dp)
        Spacer(GlanceModifier.height(4.dp))
        Text(
            text = tile.label,
            style = WidgetText.label(palette.content, 12.sp).copy(textAlign = TextAlign.Center),
            maxLines = 1,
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

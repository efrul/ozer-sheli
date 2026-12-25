package io.github.efrul.ozersheli.widgets.capture

import android.content.Context
import android.content.Intent
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.provideContent
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.state.GlanceStateDefinition
import androidx.glance.state.PreferencesGlanceStateDefinition
import io.github.efrul.ozersheli.data.model.ListSummary
import io.github.efrul.ozersheli.data.prefs.AppearanceSettings
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.widgets.R
import io.github.efrul.ozersheli.widgets.WidgetIntents
import io.github.efrul.ozersheli.widgets.config.CaptureAction
import io.github.efrul.ozersheli.widgets.config.WidgetKind
import io.github.efrul.ozersheli.widgets.config.WidgetSettings
import io.github.efrul.ozersheli.widgets.list.target
import io.github.efrul.ozersheli.widgets.style.CellGrid
import io.github.efrul.ozersheli.widgets.style.ItemSurface
import io.github.efrul.ozersheli.widgets.style.TileContent
import io.github.efrul.ozersheli.widgets.style.TileFit
import io.github.efrul.ozersheli.widgets.style.TileWords
import io.github.efrul.ozersheli.widgets.style.Tiles
import io.github.efrul.ozersheli.widgets.style.Tone
import io.github.efrul.ozersheli.widgets.style.WidgetFrame
import io.github.efrul.ozersheli.widgets.style.WidgetTheme
import io.github.efrul.ozersheli.widgets.style.canTouch
import io.github.efrul.ozersheli.widgets.style.isOneCell
import io.github.efrul.ozersheli.widgets.style.rememberTextRoom
import io.github.efrul.ozersheli.widgets.style.tapTarget
import io.github.efrul.ozersheli.widgets.style.tiles
import io.github.efrul.ozersheli.widgets.style.widgetPalette
import io.github.efrul.ozersheli.widgets.widgetDependencies
import kotlinx.coroutines.flow.first

/**
 * The quick capture widget (docs/design/widgets.md): note, reminder, add to a list and speak. At 1×1 it is one icon in an
 * M3E shape that does what the configuration chose; at any larger size it has as many of the four as fit, in this order,
 * in rows and columns that suit it.
 */
class QuickCaptureWidget : GlanceAppWidget() {
    override val stateDefinition: GlanceStateDefinition<*> = PreferencesGlanceStateDefinition
    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val deps = context.widgetDependencies()
        val initialLook = deps.settings.appearance.first()
        val initialLists = deps.lists.summaries.first()
        provideContent {
            val settings = WidgetSettings.from(currentState())
            val appearance by deps.settings.appearance.collectAsState(initialLook)
            val lists by deps.lists.summaries.collectAsState(initialLists)
            WidgetTheme(settings, appearance) { CaptureContent(settings, lists) }
        }
    }

    override suspend fun providePreview(context: Context, widgetCategory: Int) {
        provideContent {
            WidgetTheme(WidgetSettings(), AppearanceSettings()) { CaptureContent(WidgetSettings(), emptyList()) }
        }
    }
}

class QuickCaptureWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = QuickCaptureWidget()
}

/** The four ways to capture, in the order of the sketches. */
internal enum class Capture(@DrawableRes val icon: Int, @StringRes val label: Int) {
    NOTE(OzerIcons.Note, R.string.widget_capture_note),
    REMINDER(OzerIcons.Reminder, R.string.widget_capture_reminder),
    LIST(OzerIcons.PlaylistAdd, R.string.widget_capture_list),
    VOICE(OzerIcons.Mic, R.string.widget_capture_voice),
    ;

    /** Where it leads: a new note, a new reminder, the add field of the main list, or the assistant listening. */
    fun intent(context: Context, lists: List<ListSummary>): Intent = when (this) {
        NOTE -> WidgetIntents.openNote(context, noteId = null)
        REMINDER -> WidgetIntents.openReminders(context, create = true)
        LIST -> WidgetIntents.openList(context, lists.target(null)?.id, focusAdd = true)
        VOICE -> WidgetIntents.openAssistant(context, WidgetIntents.MODE_LISTEN)
    }
}

@Composable
private fun CaptureContent(settings: WidgetSettings, lists: List<ListSummary>) {
    val context = LocalContext.current
    val size = LocalSize.current
    if (size.isOneCell) {
        SingleCapture(settings)
        return
    }
    val inner = DpSize(size.width - FRAME * 2, size.height - FRAME * 2)
    val grid = CellGrid.most(Capture.entries.size, inner, GAP) { it.cell.canTouch } ?: CellGrid(1, 1, inner)
    val words = Capture.entries.map { TileWords(context.getString(it.label)) }
    // What the icons mean is clear without their names, where these do not fit.
    val fit = rememberTextRoom().tiles(words.take(grid.cells), grid.cell, iconFirst = true)
    WidgetFrame(GlanceModifier.padding(FRAME)) {
        Tiles(Capture.entries, grid, GAP) { index, capture, modifier ->
            CaptureButton(capture, lists, filled = index == 0, fit = fit, modifier = modifier)
        }
    }
}

/** One capture button, as [fit] says. The first one is [filled] with the accent. */
@Composable
private fun CaptureButton(
    capture: Capture,
    lists: List<ListSummary>,
    filled: Boolean,
    fit: TileFit,
    modifier: GlanceModifier,
) {
    val context = LocalContext.current
    val palette = widgetPalette
    val label = context.getString(capture.label)
    ItemSurface(
        modifier = modifier.tapTarget(actionStartActivity(capture.intent(context, lists)), label),
        pill = fit.beside,
        tone = if (filled) Tone(palette.accent) else palette.item,
        contentAlignment = Alignment.Center,
    ) { TileContent(capture.icon, TileWords(label), fit, if (filled) palette.onAccent else palette.onItem) }
}

/** 1×1: the configured action as one icon in an M3E shape. */
@Composable
private fun SingleCapture(settings: WidgetSettings) {
    val context = LocalContext.current
    val palette = widgetPalette
    val (icon, label, intent) = when (settings.captureAction) {
        CaptureAction.CREATE -> Triple(
            OzerIcons.Add,
            R.string.widget_plus,
            WidgetIntents.openAssistant(context, WidgetIntents.MODE_CREATE),
        )

        CaptureAction.NOTE -> Triple(Capture.NOTE.icon, Capture.NOTE.label, Capture.NOTE.intent(context, emptyList()))

        CaptureAction.REMINDER -> Triple(
            Capture.REMINDER.icon,
            Capture.REMINDER.label,
            Capture.REMINDER.intent(context, emptyList()),
        )

        CaptureAction.VOICE -> Triple(
            OzerIcons.MicFilled,
            Capture.VOICE.label,
            Capture.VOICE.intent(context, emptyList()),
        )
    }
    WidgetFrame(
        modifier = GlanceModifier.tapTarget(actionStartActivity(intent), context.getString(label)),
        shape = settings.shape ?: WidgetKind.QUICK_CAPTURE.defaultShape,
        contentAlignment = Alignment.Center,
    ) {
        Image(
            provider = ImageProvider(icon),
            contentDescription = null,
            modifier = GlanceModifier.size(LocalSize.current.run { minOf(width, height) } * SINGLE_ICON),
            colorFilter = ColorFilter.tint(palette.accent),
        )
    }
}

private val FRAME = 6.dp
private val GAP = 6.dp

/** The icon in a shape, of the shape's side. */
private const val SINGLE_ICON = 0.46f

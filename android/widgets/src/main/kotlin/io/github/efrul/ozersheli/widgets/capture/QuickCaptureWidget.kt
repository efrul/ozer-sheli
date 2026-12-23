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
import androidx.compose.ui.unit.sp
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
import io.github.efrul.ozersheli.data.model.ListSummary
import io.github.efrul.ozersheli.data.prefs.AppearanceSettings
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.widgets.R
import io.github.efrul.ozersheli.widgets.WidgetIntents
import io.github.efrul.ozersheli.widgets.config.CaptureAction
import io.github.efrul.ozersheli.widgets.config.WidgetKind
import io.github.efrul.ozersheli.widgets.config.WidgetSettings
import io.github.efrul.ozersheli.widgets.list.target
import io.github.efrul.ozersheli.widgets.style.ItemSurface
import io.github.efrul.ozersheli.widgets.style.Tone
import io.github.efrul.ozersheli.widgets.style.WidgetFrame
import io.github.efrul.ozersheli.widgets.style.WidgetText
import io.github.efrul.ozersheli.widgets.style.WidgetTheme
import io.github.efrul.ozersheli.widgets.style.largeText
import io.github.efrul.ozersheli.widgets.style.tapTarget
import io.github.efrul.ozersheli.widgets.style.widgetPalette
import io.github.efrul.ozersheli.widgets.widgetDependencies
import kotlinx.coroutines.flow.first

/**
 * The quick capture widget (1×1, 2×1, 2×2; docs/design/widgets.md): note, reminder, add to a list and speak. At
 * 1×1 it is one icon in an M3E shape that does what the configuration chose; at 2×1 it offers a note and a
 * reminder; at 2×2 all four, as a grid, or as a column of pills when the cell is tall.
 */
class QuickCaptureWidget : GlanceAppWidget() {
    override val stateDefinition: GlanceStateDefinition<*> = PreferencesGlanceStateDefinition
    override val sizeMode: SizeMode = SizeMode.Responsive(setOf(SINGLE, PAIR, GRID, TALL))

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

    internal companion object {
        val SINGLE = DpSize(40.dp, 40.dp)
        val PAIR = DpSize(110.dp, 40.dp)
        val GRID = DpSize(110.dp, 110.dp)
        val TALL = DpSize(110.dp, 180.dp)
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
    val size = LocalSize.current
    when {
        size.height >= QuickCaptureWidget.TALL.height -> WidgetFrame(GlanceModifier.padding(8.dp)) {
            Column(GlanceModifier.fillMaxSize()) {
                Capture.entries.forEachIndexed { index, capture ->
                    if (index > 0) Spacer(GlanceModifier.height(6.dp))
                    CaptureButton(capture, lists, filled = index == 0, pill = true, GlanceModifier.defaultWeight())
                }
            }
        }

        size.height >= QuickCaptureWidget.GRID.height -> WidgetFrame(GlanceModifier.padding(8.dp)) {
            Column(GlanceModifier.fillMaxSize()) {
                Capture.entries.chunked(2).forEachIndexed { row, pair ->
                    if (row > 0) Spacer(GlanceModifier.height(6.dp))
                    Row(GlanceModifier.fillMaxWidth().defaultWeight()) {
                        pair.forEachIndexed { index, capture ->
                            if (index > 0) Spacer(GlanceModifier.width(6.dp))
                            CaptureButton(
                                capture = capture,
                                lists = lists,
                                filled = row == 0 && index == 0,
                                pill = false,
                                modifier = GlanceModifier.defaultWeight().fillMaxHeight(),
                            )
                        }
                    }
                }
            }
        }

        size.width >= QuickCaptureWidget.PAIR.width -> WidgetFrame(GlanceModifier.padding(6.dp)) {
            Row(GlanceModifier.fillMaxSize()) {
                CaptureButton(
                    Capture.NOTE,
                    lists,
                    filled = true,
                    pill = false,
                    GlanceModifier.defaultWeight().fillMaxHeight(),
                )
                Spacer(GlanceModifier.width(6.dp))
                CaptureButton(
                    Capture.REMINDER,
                    lists,
                    filled = false,
                    pill = false,
                    GlanceModifier.defaultWeight().fillMaxHeight(),
                )
            }
        }

        else -> SingleCapture(settings)
    }
}

/** One capture button: icon over label, or icon beside label in a [pill]. The first one is [filled] with the accent. */
@Composable
private fun CaptureButton(
    capture: Capture,
    lists: List<ListSummary>,
    filled: Boolean,
    pill: Boolean,
    modifier: GlanceModifier = GlanceModifier,
) {
    val context = LocalContext.current
    val palette = widgetPalette
    val tone = if (filled) Tone(palette.accent) else palette.item
    val color = if (filled) palette.onAccent else palette.onItem
    val label = context.getString(capture.label)
    val large = largeText()
    ItemSurface(
        modifier = modifier.tapTarget(actionStartActivity(capture.intent(context, lists)), label),
        pill = pill,
        tone = tone,
        contentAlignment = Alignment.Center,
    ) {
        val icon = @Composable {
            Image(
                provider = ImageProvider(capture.icon),
                contentDescription = null,
                modifier = GlanceModifier.size(22.dp),
                colorFilter = ColorFilter.tint(color),
            )
        }
        if (pill) {
            Row(
                modifier = GlanceModifier.fillMaxWidth().padding(horizontal = if (large) 10.dp else 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                icon()
                Spacer(GlanceModifier.width(if (large) 6.dp else 10.dp))
                Text(text = label, style = WidgetText.label(color, if (large) 14.sp else 15.sp), maxLines = 1)
            }
        } else {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalAlignment = Alignment.CenterVertically) {
                icon()
                Spacer(GlanceModifier.height(2.dp))
                Text(text = label, style = WidgetText.label(color, if (large) 12.sp else 13.sp), maxLines = 1)
            }
        }
    }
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
            modifier = GlanceModifier.size(30.dp),
            colorFilter = ColorFilter.tint(palette.accent),
        )
    }
}

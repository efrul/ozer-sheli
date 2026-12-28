package io.github.efrul.ozersheli.widgets.commandbar

import android.content.Context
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
import androidx.glance.action.Action
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.state.GlanceStateDefinition
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.glance.text.Text
import io.github.efrul.ozersheli.data.prefs.AppearanceSettings
import io.github.efrul.ozersheli.widgets.R
import io.github.efrul.ozersheli.widgets.WidgetIntents
import io.github.efrul.ozersheli.widgets.config.WidgetSettings
import io.github.efrul.ozersheli.widgets.style.AccentButton
import io.github.efrul.ozersheli.widgets.style.PlainIconButton
import io.github.efrul.ozersheli.widgets.style.WidgetFrame
import io.github.efrul.ozersheli.widgets.style.WidgetText
import io.github.efrul.ozersheli.widgets.style.WidgetTheme
import io.github.efrul.ozersheli.widgets.style.largestText
import io.github.efrul.ozersheli.widgets.style.rememberTextRoom
import io.github.efrul.ozersheli.widgets.style.tapTarget
import io.github.efrul.ozersheli.widgets.style.widgetPalette
import io.github.efrul.ozersheli.widgets.widgetDependencies
import kotlinx.coroutines.flow.first
import io.github.efrul.ozersheli.designsystem.R as DsR

/**
 * The command bar widget (4×1, 5×1): the app's mark opens the assistant, "מה לעשות?" opens it with the keyboard,
 * "+" offers quick creation and the mic opens it listening (docs/design/widgets.md). Below four cells only the
 * field and the mic remain.
 */
class CommandBarWidget : GlanceAppWidget() {
    override val stateDefinition: GlanceStateDefinition<*> = PreferencesGlanceStateDefinition
    override val sizeMode: SizeMode = SizeMode.Responsive(setOf(NARROW, WIDE))

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val settings = context.widgetDependencies().settings
        val initial = settings.appearance.first()
        provideContent {
            val appearance by settings.appearance.collectAsState(initial)
            WidgetTheme(WidgetSettings.from(currentState()), appearance) { CommandBarContent() }
        }
    }

    override suspend fun providePreview(context: Context, widgetCategory: Int) {
        provideContent { WidgetTheme(WidgetSettings(), AppearanceSettings()) { CommandBarContent() } }
    }

    private companion object {
        val NARROW = DpSize(180.dp, 40.dp)
        val WIDE = DpSize(250.dp, 40.dp)
    }
}

class CommandBarWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = CommandBarWidget()
}

@Composable
private fun CommandBarContent() {
    val context = LocalContext.current
    val palette = widgetPalette
    val width = LocalSize.current.width
    val wide = width >= 250.dp
    val room = rememberTextRoom()
    val placeholder = context.getString(R.string.widget_command_placeholder)
    // Beside the mark, "+" and the microphone, or the microphone alone.
    val left = width - 16.dp - (if (wide) MARK + 8.dp + BUTTON * 2 else 12.dp + BUTTON)
    val text = largestText(8, 16) { room.width(placeholder, it) <= left }
    fun open(mode: String): Action = actionStartActivity(WidgetIntents.openAssistant(context, mode))
    WidgetFrame(pill = true) {
        Row(
            modifier = GlanceModifier.fillMaxSize().padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (wide) {
                AppMark(
                    onClick = open(WidgetIntents.MODE_OPEN),
                    description = context.getString(R.string.widget_assistant),
                )
                Spacer(GlanceModifier.width(8.dp))
            } else {
                Spacer(GlanceModifier.width(12.dp))
            }
            Box(
                modifier = GlanceModifier
                    .defaultWeight()
                    .fillMaxHeight()
                    .tapTarget(open(WidgetIntents.MODE_TYPE), context.getString(R.string.widget_type)),
                contentAlignment = Alignment.CenterStart,
            ) {
                Text(
                    text = placeholder,
                    style = WidgetText.body(palette.contentVariant, text),
                    maxLines = 1,
                )
            }
            if (wide) {
                PlainIconButton(
                    icon = DsR.drawable.ic_add,
                    description = context.getString(R.string.widget_plus),
                    onClick = open(WidgetIntents.MODE_CREATE),
                )
            }
            AccentButton(
                icon = DsR.drawable.ic_mic_fill,
                description = context.getString(R.string.widget_mic),
                onClick = open(WidgetIntents.MODE_LISTEN),
            )
        }
    }
}

private val MARK = 40.dp
private val MARK_ICON = 24.dp
private val BUTTON = 48.dp

/** The app's mark, of its icon, in an M3E Cookie. */
@Composable
private fun AppMark(onClick: Action, description: String) {
    val palette = widgetPalette
    Box(
        modifier = GlanceModifier
            .size(MARK)
            .background(
                imageProvider = ImageProvider(R.drawable.widget_shape_cookie),
                contentScale = ContentScale.Fit,
                colorFilter = ColorFilter.tint(palette.accent),
            )
            .tapTarget(onClick, description),
        contentAlignment = Alignment.Center,
    ) {
        // The box is named by what a tap on it does.
        Image(
            provider = ImageProvider(DsR.drawable.ic_golem),
            contentDescription = null,
            colorFilter = ColorFilter.tint(palette.onAccent),
            modifier = GlanceModifier.size(MARK_ICON),
        )
    }
}

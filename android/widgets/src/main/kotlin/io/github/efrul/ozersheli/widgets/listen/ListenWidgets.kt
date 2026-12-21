package io.github.efrul.ozersheli.widgets.listen

import android.content.Context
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
import androidx.glance.layout.Box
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
import io.github.efrul.ozersheli.data.action.ActionCatalog
import io.github.efrul.ozersheli.data.prefs.AppearanceSettings
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.widgets.R
import io.github.efrul.ozersheli.widgets.WidgetIntents
import io.github.efrul.ozersheli.widgets.config.WidgetKind
import io.github.efrul.ozersheli.widgets.config.WidgetSettings
import io.github.efrul.ozersheli.widgets.style.AccentButton
import io.github.efrul.ozersheli.widgets.style.WidgetFrame
import io.github.efrul.ozersheli.widgets.style.WidgetText
import io.github.efrul.ozersheli.widgets.style.WidgetTheme
import io.github.efrul.ozersheli.widgets.style.largeText
import io.github.efrul.ozersheli.widgets.style.tapTarget
import io.github.efrul.ozersheli.widgets.style.widgetPalette
import io.github.efrul.ozersheli.widgets.widgetDependencies
import kotlinx.coroutines.flow.first

/**
 * What a widget that listens for one tool listens for (U35, docs/design/widgets.md): the action of the catalog it runs
 * (`ActionDoes.Listen`), so the assistant sends what is said to that tool only, and how it asks.
 */
internal enum class Listening(
    val actionId: String,
    @DrawableRes val icon: Int,
    @StringRes val label: Int,
    @StringRes val prompt: Int,
) {
    DICTATE(ActionCatalog.DICTATE, OzerIcons.Note, R.string.widget_dictate_label, R.string.widget_dictate_prompt),
    DIAL(ActionCatalog.DIAL, OzerIcons.Call, R.string.widget_dial_label, R.string.widget_dial_prompt),
    SONG(ActionCatalog.SONG, OzerIcons.Music, R.string.widget_song_label, R.string.widget_song_prompt),
    ;

    /** Opens the assistant listening for this tool: only the action's id goes in the intent. */
    fun intent(context: Context) = WidgetIntents.runAction(context, actionId)
}

/** The base of the three: the instance's style, and [content] in it. */
abstract class ListenWidget internal constructor(private val listening: Listening) : GlanceAppWidget() {
    override val stateDefinition: GlanceStateDefinition<*> = PreferencesGlanceStateDefinition

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val settings = context.widgetDependencies().settings
        val initial = settings.appearance.first()
        provideContent {
            val appearance by settings.appearance.collectAsState(initial)
            val chosen = WidgetSettings.from(currentState())
            WidgetTheme(chosen, appearance) { ListenContent(listening, chosen) }
        }
    }

    override suspend fun providePreview(context: Context, widgetCategory: Int) {
        provideContent {
            WidgetTheme(WidgetSettings(), AppearanceSettings()) { ListenContent(listening, WidgetSettings()) }
        }
    }

    internal companion object {
        val SINGLE = DpSize(40.dp, 40.dp)
        val BAR = DpSize(180.dp, 40.dp)
    }
}

/** "הכתבה" (1×1): listens for a new note right away. */
class DictateWidget : ListenWidget(Listening.DICTATE) {
    override val sizeMode: SizeMode = SizeMode.Responsive(setOf(SINGLE))
}

/** "חיוג" (1×1, 4×1): listens for the name of a contact. */
class DialWidget : ListenWidget(Listening.DIAL) {
    override val sizeMode: SizeMode = SizeMode.Responsive(setOf(SINGLE, BAR))
}

/** "שיר" (4×1): listens for a song, a singer or an album, to play in the music player. */
class SongWidget : ListenWidget(Listening.SONG) {
    override val sizeMode: SizeMode = SizeMode.Responsive(setOf(BAR))
}

class DictateWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = DictateWidget()
}

class DialWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = DialWidget()
}

class SongWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = SongWidget()
}

@Composable
private fun ListenContent(listening: Listening, settings: WidgetSettings) {
    if (LocalSize.current.width >= ListenWidget.BAR.width) ListenBar(listening) else ListenButton(listening, settings)
}

/** 1×1: the tool's icon in an M3E shape, with a mic, so it is clear that it listens. */
@Composable
private fun ListenButton(listening: Listening, settings: WidgetSettings) {
    val context = LocalContext.current
    val palette = widgetPalette
    val kind = if (listening == Listening.DIAL) WidgetKind.DIAL else WidgetKind.DICTATE
    WidgetFrame(
        modifier = GlanceModifier.tapTarget(
            actionStartActivity(listening.intent(context)),
            context.getString(listening.label),
        ),
        shape = settings.shape ?: kind.defaultShape,
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Image(
                provider = ImageProvider(listening.icon),
                contentDescription = null,
                modifier = GlanceModifier.size(26.dp),
                colorFilter = ColorFilter.tint(palette.accent),
            )
            Image(
                provider = ImageProvider(OzerIcons.MicFilled),
                contentDescription = null,
                modifier = GlanceModifier.size(16.dp),
                colorFilter = ColorFilter.tint(palette.accent),
            )
        }
    }
}

/**
 * 4×1: a bar that asks ("איזה שיר לנגן?"), with the tool's icon and the mic, as the command bar. The whole bar starts
 * listening. With large text the icon makes room for the question.
 */
@Composable
private fun ListenBar(listening: Listening) {
    val context = LocalContext.current
    val palette = widgetPalette
    val listen = actionStartActivity(listening.intent(context))
    WidgetFrame(pill = true) {
        Row(
            modifier = GlanceModifier
                .fillMaxSize()
                .padding(horizontal = 8.dp)
                .tapTarget(listen, context.getString(listening.prompt)),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!largeText()) {
                Spacer(GlanceModifier.width(8.dp))
                Image(
                    provider = ImageProvider(listening.icon),
                    contentDescription = null,
                    modifier = GlanceModifier.size(22.dp),
                    colorFilter = ColorFilter.tint(palette.contentVariant),
                )
            }
            Spacer(GlanceModifier.width(10.dp))
            Box(GlanceModifier.defaultWeight().fillMaxHeight(), contentAlignment = Alignment.CenterStart) {
                Text(
                    text = context.getString(listening.prompt),
                    style = WidgetText.body(palette.content, 16.sp),
                    maxLines = 1,
                )
            }
            AccentButton(
                icon = OzerIcons.MicFilled,
                description = context.getString(listening.label),
                onClick = listen,
            )
        }
    }
}

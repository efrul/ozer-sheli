package io.github.efrul.ozersheli.widgets.minyan

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.glance.GlanceId
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.provideContent
import androidx.glance.currentState
import androidx.glance.state.GlanceStateDefinition
import androidx.glance.state.PreferencesGlanceStateDefinition
import io.github.efrul.ozersheli.data.prefs.AppearanceSettings
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.widgets.R
import io.github.efrul.ozersheli.widgets.WidgetIntents
import io.github.efrul.ozersheli.widgets.WidgetMinyanim
import io.github.efrul.ozersheli.widgets.config.WidgetSettings
import io.github.efrul.ozersheli.widgets.style.EmptyState
import io.github.efrul.ozersheli.widgets.style.WidgetFrame
import io.github.efrul.ozersheli.widgets.style.WidgetTheme
import io.github.efrul.ozersheli.widgets.widgetDependencies
import io.github.efrul.ozersheli.widgets.zmanim.TimesContent
import io.github.efrul.ozersheli.widgets.zmanim.TimesWidgetReceiver
import io.github.efrul.ozersheli.widgets.zmanim.WidgetZman
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.ChronoUnit

/**
 * "מניינים" (ADR-0024, docs/design/widgets.md): the prayers still to come in the user's synagogues on the first day that has
 * any, drawn as "זמני היום" is ([TimesContent]), the next one marked. It redraws when the next one passes, when the
 * synagogues change, and when the clock, the time zone or the city for zmanim does. A tap opens the minyanim screen.
 */
class MinyanimWidget : GlanceAppWidget() {
    override val stateDefinition: GlanceStateDefinition<*> = PreferencesGlanceStateDefinition
    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val deps = context.widgetDependencies()
        val initialLook = deps.settings.appearance.first()
        val initialPlace = deps.settings.zmanim.first()
        val initial = deps.comingMinyanim(LocalDateTime.now(deps.clock), initialPlace)
        provideContent {
            val settings = WidgetSettings.from(currentState())
            val appearance by deps.settings.appearance.collectAsState(initialLook)
            val place by deps.settings.zmanim.collectAsState(initialPlace)
            // Read on every redraw, so what passed goes with the clock.
            val now = LocalDateTime.now(deps.clock)
            val coming by produceState(initial, now.truncatedTo(ChronoUnit.MINUTES), place) {
                value = deps.comingMinyanim(now, place)
                // An update that comes while this one is still alive only draws again: what changed is read from here.
                deps.minyanimChanges.drop(1).collect {
                    value = deps.comingMinyanim(LocalDateTime.now(deps.clock), place)
                }
            }
            val next = coming?.prayers?.firstOrNull()
            LaunchedEffect(next) {
                val at = next?.at?.atZone(deps.clock.zone)?.toInstant() ?: return@LaunchedEffect
                TimesWidgetReceiver.redrawAt(context, MinyanimWidgetReceiver::class.java, at)
            }
            WidgetTheme(settings, appearance) { MinyanimContent(coming, now) }
        }
    }

    override suspend fun providePreview(context: Context, widgetCategory: Int) {
        val date = LocalDate.of(2026, 12, 16)
        val coming = context.resources.getStringArray(R.array.widget_sample_minyanim)
            .zip(listOf(LocalTime.of(13, 15), LocalTime.of(16, 21), LocalTime.of(17, 27)))
            .map { (name, time) ->
                WidgetZman(name, name.substringBefore(": "), date.atTime(time), where = name.substringAfter(": "))
            }
            .let { WidgetMinyanim(context.getString(R.string.widget_minyanim_sample_day), it) }
        provideContent {
            WidgetTheme(WidgetSettings(), AppearanceSettings()) { MinyanimContent(coming, date.atTime(12, 50)) }
        }
    }
}

class MinyanimWidgetReceiver : TimesWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = MinyanimWidget()
}

@Composable
private fun MinyanimContent(coming: WidgetMinyanim?, now: LocalDateTime) {
    val context = LocalContext.current
    val open = actionStartActivity(WidgetIntents.openMinyanim(context))
    if (coming == null) {
        WidgetFrame {
            EmptyState(
                icon = OzerIcons.Synagogue,
                title = context.getString(R.string.widget_minyanim_none),
                hint = context.getString(R.string.widget_minyanim_add),
                onClick = open,
                room = LocalSize.current,
            )
        }
        return
    }
    TimesContent(
        times = coming.prayers,
        next = coming.prayers.firstOrNull(),
        now = now,
        icon = OzerIcons.Synagogue,
        title = context.getString(R.string.widget_minyanim_label),
        details = listOf(coming.day),
        open = open,
    )
}

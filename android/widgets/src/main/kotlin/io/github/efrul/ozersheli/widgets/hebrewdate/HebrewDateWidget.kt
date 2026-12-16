package io.github.efrul.ozersheli.widgets.hebrewdate

import android.content.Context
import android.content.Intent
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
import androidx.glance.appwidget.updateAll
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.state.GlanceStateDefinition
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.glance.text.Text
import io.github.efrul.ozersheli.data.prefs.AppearanceSettings
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.widgets.R
import io.github.efrul.ozersheli.widgets.WidgetDates
import io.github.efrul.ozersheli.widgets.WidgetIntents
import io.github.efrul.ozersheli.widgets.config.WidgetKind
import io.github.efrul.ozersheli.widgets.config.WidgetSettings
import io.github.efrul.ozersheli.widgets.config.WidgetShape
import io.github.efrul.ozersheli.widgets.style.ShapedIcon
import io.github.efrul.ozersheli.widgets.style.WidgetFrame
import io.github.efrul.ozersheli.widgets.style.WidgetText
import io.github.efrul.ozersheli.widgets.style.WidgetTheme
import io.github.efrul.ozersheli.widgets.style.tapTarget
import io.github.efrul.ozersheli.widgets.style.widgetPalette
import io.github.efrul.ozersheli.widgets.widgetDependencies
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/**
 * One day as the Hebrew date widget shows it. The app fills the Hebrew date (ICU). The optional fields come from
 * `:core:builtins` (KosherJava: the Jewish calendar, and zmanim for a saved location); the widget shows each one
 * only when it is present.
 *
 * @property day the day of the Hebrew month, in Hebrew numerals: "ו׳".
 * @property month the Hebrew month: "טבת", "אדר ב׳".
 * @property year the year without the thousands: "תשפ״ז".
 * @property parsha this week's Torah portion: "ויגש".
 * @property holiday a holiday or a special day: "חנוכה".
 * @property candleLighting the next candle lighting (Friday or a holiday eve) in the coming week.
 * @property nextZman the next halachic time today ("שקיעה" at 16:38).
 */
data class HebrewDayInfo(
    val date: LocalDate,
    val day: String,
    val month: String,
    val year: String,
    val parsha: String? = null,
    val holiday: String? = null,
    val candleLighting: LocalDateTime? = null,
    val nextZman: Zman? = null,
) {
    /** "ו׳ בטבת". */
    val dayAndMonth: String get() = "$day ב$month"

    /** "ו׳ בטבת תשפ״ז". */
    val full: String get() = "$dayAndMonth $year"
}

/** A halachic time of the day: its Hebrew name ("שקיעה") and when. */
data class Zman(val name: String, val at: LocalTime)

/**
 * The Hebrew date widget (2×1, 4×1, and 2×2 in a shape; docs/design/widgets.md): the Hebrew and the Gregorian date,
 * and the parsha, a holiday, candle lighting or the next zman when the app provides them. It redraws every half
 * hour and when the clock or the time zone changes, so the date turns soon after midnight.
 */
class HebrewDateWidget : GlanceAppWidget() {
    override val stateDefinition: GlanceStateDefinition<*> = PreferencesGlanceStateDefinition
    override val sizeMode: SizeMode = SizeMode.Responsive(setOf(NARROW, WIDE, SQUARE))

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val deps = context.widgetDependencies()
        val initialLook = deps.settings.appearance.first()
        provideContent {
            val settings = WidgetSettings.from(currentState())
            val appearance by deps.settings.appearance.collectAsState(initialLook)
            // Read on every redraw (each update recomposes), so the date follows the clock.
            val today = LocalDate.now(deps.clock)
            val day = remember(today) { deps.hebrewDay(today) }
            WidgetTheme(settings, appearance) { HebrewDateContent(day, settings.shape, today) }
        }
    }

    override suspend fun providePreview(context: Context, widgetCategory: Int) {
        provideContent {
            WidgetTheme(WidgetSettings(), AppearanceSettings()) { HebrewDateContent(SAMPLE, null, SAMPLE.date) }
        }
    }

    internal companion object {
        val NARROW = DpSize(110.dp, 40.dp)
        val WIDE = DpSize(250.dp, 40.dp)
        val SQUARE = DpSize(110.dp, 110.dp)

        /** The picker preview's day, from the sketches. */
        val SAMPLE = HebrewDayInfo(LocalDate.of(2026, 12, 16), day = "ו׳", month = "טבת", year = "תשפ״ז")
    }
}

/** Also redraws when the clock or the time zone changes (broadcasts that still reach manifest receivers). */
class HebrewDateWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = HebrewDateWidget()

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_TIME_CHANGED || intent.action == Intent.ACTION_TIMEZONE_CHANGED) {
            val pending = goAsync()
            scope.launch {
                try {
                    glanceAppWidget.updateAll(context)
                } finally {
                    pending.finish()
                }
            }
            return
        }
        super.onReceive(context, intent)
    }

    private companion object {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }
}

@Composable
private fun HebrewDateContent(day: HebrewDayInfo, shape: WidgetShape?, today: LocalDate) {
    val size = LocalSize.current
    val open = actionStartActivity(WidgetIntents.openApp(LocalContext.current))
    val description = LocalContext.current.getString(R.string.widget_hebrew_date_label)
    when {
        size.height >= HebrewDateWidget.SQUARE.height -> WidgetFrame(
            modifier = GlanceModifier.tapTarget(open, description),
            shape = shape ?: WidgetKind.HEBREW_DATE.defaultShape,
            contentAlignment = Alignment.Center,
        ) { SquareDate(day) }

        size.width >= HebrewDateWidget.WIDE.width -> WidgetFrame(
            modifier = GlanceModifier.tapTarget(open, description).padding(horizontal = 12.dp),
            contentAlignment = Alignment.CenterStart,
        ) { WideDate(day, today) }

        else -> WidgetFrame(
            modifier = GlanceModifier.tapTarget(open, description).padding(horizontal = 14.dp, vertical = 4.dp),
            contentAlignment = Alignment.CenterStart,
        ) { NarrowDate(day) }
    }
}

/** "ו׳ בטבת" over "רביעי, 16.12 · ויגש". */
@Composable
private fun NarrowDate(day: HebrewDayInfo) {
    val palette = widgetPalette
    Column(verticalAlignment = Alignment.CenterVertically) {
        Text(text = day.dayAndMonth, style = WidgetText.display(palette.content, 20.sp), maxLines = 1)
        Text(
            text = listOfNotNull(gregorianShort(day.date), day.parsha ?: day.holiday).joinToString(" · "),
            style = WidgetText.label(palette.contentVariant),
            maxLines = 1,
        )
    }
}

/** An icon, the full Hebrew date over the Gregorian one, and at the end candle lighting or the next zman. */
@Composable
private fun WideDate(day: HebrewDayInfo, today: LocalDate) {
    val context = LocalContext.current
    val palette = widgetPalette
    val side: Pair<String, LocalTime>? = day.candleLighting?.let { candles ->
        val label = if (candles.toLocalDate() == today) {
            context.getString(R.string.widget_hebrew_candles_today)
        } else {
            context.getString(R.string.widget_hebrew_candles_on, WidgetDates.shortWeekday(candles.toLocalDate()))
        }
        label to candles.toLocalTime()
    } ?: day.nextZman?.let { it.name to it.at }
    val icon = if (day.candleLighting != null) OzerIcons.Candle else OzerIcons.Today
    Row(GlanceModifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
        ShapedIcon(icon = icon, index = 0, size = 44.dp)
        Spacer(GlanceModifier.width(12.dp))
        Column(GlanceModifier.defaultWeight()) {
            Text(text = day.full, style = WidgetText.title(palette.content, 17.sp), maxLines = 1)
            val extras =
                listOfNotNull(day.parsha?.let { context.getString(R.string.widget_hebrew_parsha, it) }, day.holiday)
            Text(
                text = if (extras.isEmpty()) {
                    "${WidgetDates.weekday(day.date)}, ${WidgetDates.dayMonth(day.date)}"
                } else {
                    (listOf(gregorianShort(day.date)) + extras).joinToString(" · ")
                },
                style = WidgetText.body(palette.contentVariant, 13.sp),
                maxLines = 1,
            )
        }
        if (side != null) {
            Spacer(GlanceModifier.width(8.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text(text = side.first, style = WidgetText.label(palette.contentVariant), maxLines = 1)
                Text(text = WidgetDates.time(side.second), style = WidgetText.display(palette.content, 22.sp))
            }
        }
    }
}

/** A calendar page in a shape: "רביעי 16.12", a large "ו׳", the month, and the parsha when known. */
@Composable
private fun SquareDate(day: HebrewDayInfo) {
    val palette = widgetPalette
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = "${WidgetDates.shortWeekday(day.date)} ${WidgetDates.numeric(day.date)}",
            style = WidgetText.label(palette.contentVariant),
            maxLines = 1,
        )
        Text(text = day.day, style = WidgetText.display(palette.content, 34.sp), maxLines = 1)
        Text(text = day.month, style = WidgetText.title(palette.content, 16.sp), maxLines = 1)
        (day.parsha ?: day.holiday)?.let {
            Text(text = it, style = WidgetText.label(palette.contentVariant), maxLines = 1)
        }
    }
}

/** "רביעי, 16.12". */
private fun gregorianShort(date: LocalDate): String = "${WidgetDates.shortWeekday(date)}, ${WidgetDates.numeric(date)}"

package io.github.efrul.ozersheli.widgets.hebrewdate

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import io.github.efrul.ozersheli.widgets.style.largeText
import io.github.efrul.ozersheli.widgets.style.tapTarget
import io.github.efrul.ozersheli.widgets.style.widgetPalette
import io.github.efrul.ozersheli.widgets.widgetDependencies
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.ChronoUnit

/**
 * One day as the Hebrew date widget shows it. The app fills the Hebrew date (ICU). The optional fields come from
 * `:core:builtins` (KosherJava: the Jewish calendar, and zmanim for a saved location); the widget shows each one
 * only when it is present.
 *
 * @property date the Gregorian date of the moment.
 * @property day the day of the Hebrew month, in Hebrew numerals: "ו׳".
 * @property month the Hebrew month: "טבת", "אדר ב׳".
 * @property year the year without the thousands: "תשפ״ז".
 * @property parsha this week's Torah portion: "ויגש".
 * @property holiday a holiday or a special day: "ג׳ חנוכה", "ראש חודש טבת".
 * @property candleLighting the next candle lighting (Friday or a holiday eve) in the coming week.
 * @property nextZman the end of the Shabbat or holiday while in it ("צאת השבת", which may be tomorrow), else the day's
 *   next sunrise, midday, sunset or nightfall ("שקיעה" at 16:37).
 * @property evening the Hebrew day begins at sunset: from then until midnight [day], [month], [year] and [holiday] are
 *   those of the day after [date].
 * @property turnsAt the next sunset, when the Hebrew date turns.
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
    val evening: Boolean = false,
    val turnsAt: LocalDateTime? = null,
) {
    /** "ו׳ בטבת". */
    val dayAndMonth: String get() = "$day ב$month"

    /** "ו׳ בטבת תשפ״ז". */
    val full: String get() = "$dayAndMonth $year"
}

/** A halachic time: its Hebrew name ("שקיעה") and when. */
data class Zman(val name: String, val at: LocalDateTime)

/**
 * What the wide layout shows at its end: candle lighting when it is today or tomorrow; otherwise the next zman (the end
 * of Shabbat while in it); after nightfall, the coming candle lighting. [at] is when it passes, to redraw then.
 */
internal sealed interface SideTime {
    val at: LocalDateTime

    data class Candles(override val at: LocalDateTime) : SideTime

    data class Next(val name: String, override val at: LocalDateTime) : SideTime

    companion object {
        fun of(day: HebrewDayInfo, today: LocalDate): SideTime? {
            val candles = day.candleLighting
            val zman = day.nextZman
            val soon = candles != null && !candles.toLocalDate().isAfter(today.plusDays(1))
            return when {
                candles != null && (soon || zman == null) -> Candles(candles)
                zman != null -> Next(zman.name, zman.at)
                else -> null
            }
        }
    }
}

/**
 * The Hebrew date widget (2×1, 4×1, and 2×2 in a shape; docs/design/widgets.md): the Hebrew and the Gregorian date,
 * a holiday or the parsha, and candle lighting or the next zman. It redraws every half hour, when the clock or the time
 * zone changes, when the time it shows passes, and at sunset, when the Hebrew date turns.
 */
class HebrewDateWidget : GlanceAppWidget() {
    override val stateDefinition: GlanceStateDefinition<*> = PreferencesGlanceStateDefinition
    override val sizeMode: SizeMode = SizeMode.Responsive(setOf(NARROW, WIDE, SQUARE))

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val deps = context.widgetDependencies()
        val initialLook = deps.settings.appearance.first()
        val initialCity = deps.settings.zmanimCity.first()
        provideContent {
            val settings = WidgetSettings.from(currentState())
            val appearance by deps.settings.appearance.collectAsState(initialLook)
            val city by deps.settings.zmanimCity.collectAsState(initialCity)
            // Read on every redraw (each update recomposes), so the date and the next zman follow the clock.
            val now = LocalDateTime.now(deps.clock)
            val day = remember(now.truncatedTo(ChronoUnit.MINUTES), city) { deps.hebrewDay(now, city) }
            val side = SideTime.of(day, now.toLocalDate())
            val redraw = listOfNotNull(side?.at, day.turnsAt).minOrNull()
            LaunchedEffect(redraw) {
                redraw?.let { HebrewDateWidgetReceiver.redrawAt(context, it.atZone(deps.clock.zone).toInstant()) }
            }
            WidgetTheme(settings, appearance) { HebrewDateContent(day, side, settings.shape, now.toLocalDate()) }
        }
    }

    override suspend fun providePreview(context: Context, widgetCategory: Int) {
        provideContent {
            WidgetTheme(WidgetSettings(), AppearanceSettings()) { HebrewDateContent(SAMPLE, null, null, SAMPLE.date) }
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

/**
 * Also redraws when the clock or the time zone changes (broadcasts that still reach manifest receivers), and when the
 * time the widget shows passes ([redrawAt]).
 */
class HebrewDateWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = HebrewDateWidget()

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action in REDRAW_ACTIONS) {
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

    companion object {
        private const val ACTION_REDRAW = "io.github.efrul.ozersheli.widgets.action.REDRAW_HEBREW_DATE"
        private val REDRAW_ACTIONS = setOf(Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED, ACTION_REDRAW)
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

        /**
         * Redraws every Hebrew date widget soon after [at], when the candle lighting or zman it shows has passed. The
         * alarm is inexact and does not wake the device (no permission needed); a later call replaces it.
         */
        fun redrawAt(context: Context, at: Instant) {
            val alarms = context.getSystemService(AlarmManager::class.java) ?: return
            val intent = Intent(context, HebrewDateWidgetReceiver::class.java).setAction(ACTION_REDRAW)
            val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            val operation = PendingIntent.getBroadcast(context, 0, intent, flags)
            alarms.set(AlarmManager.RTC, at.plusSeconds(REDRAW_DELAY_S).toEpochMilli(), operation)
        }

        private const val REDRAW_DELAY_S = 5L
    }
}

@Composable
private fun HebrewDateContent(day: HebrewDayInfo, side: SideTime?, shape: WidgetShape?, today: LocalDate) {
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
        ) { WideDate(day, side, today) }

        else -> WidgetFrame(
            modifier = GlanceModifier.tapTarget(open, description).padding(horizontal = 14.dp, vertical = 4.dp),
            contentAlignment = Alignment.CenterStart,
        ) { NarrowDate(day) }
    }
}

/**
 * "ו׳ בטבת" over "רביעי, 16.12 · ויגש" (or the holiday on a holiday), and after sunset "רביעי בערב · ויגש". With large
 * text, "ויגש" has a line of its own.
 */
@Composable
private fun NarrowDate(day: HebrewDayInfo) {
    val context = LocalContext.current
    val palette = widgetPalette
    val civil = if (day.evening) weekday(context, day, WidgetDates.shortWeekday(day.date)) else gregorianShort(day.date)
    val details = listOfNotNull(civil, day.holiday ?: day.parsha)
    Column(verticalAlignment = Alignment.CenterVertically) {
        Text(text = day.dayAndMonth, style = WidgetText.display(palette.content, 20.sp), maxLines = 1)
        (if (largeText()) details else listOf(details.joinToString(" · "))).forEach { line ->
            Text(text = line, style = WidgetText.label(palette.contentVariant), maxLines = 1)
        }
    }
}

/**
 * An icon, the full Hebrew date over the Gregorian one with the holiday and the parsha, and at the end candle lighting
 * or the next zman ([SideTime]). With large text the Hebrew date takes two lines, and under it there is only the
 * holiday or the parsha, if there is one.
 */
@Composable
private fun WideDate(day: HebrewDayInfo, time: SideTime?, today: LocalDate) {
    val context = LocalContext.current
    val palette = widgetPalette
    val side: Pair<String, LocalTime>? = when (time) {
        is SideTime.Candles -> {
            val date = time.at.toLocalDate()
            val label = if (date == today) {
                context.getString(R.string.widget_hebrew_candles_today)
            } else {
                context.getString(R.string.widget_hebrew_candles_on, WidgetDates.shortWeekday(date))
            }
            label to time.at.toLocalTime()
        }

        is SideTime.Next -> time.name to time.at.toLocalTime()

        null -> null
    }
    val icon = if (time is SideTime.Candles) OzerIcons.Candle else OzerIcons.Today
    Row(GlanceModifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
        ShapedIcon(icon = icon, index = 0, size = 44.dp)
        Spacer(GlanceModifier.width(12.dp))
        Column(GlanceModifier.defaultWeight()) {
            val large = largeText()
            Text(
                text = day.full,
                style = WidgetText.title(palette.content, 17.sp),
                maxLines = if (large) 2 else 1,
            )
            val extras =
                listOfNotNull(day.holiday, day.parsha?.let { context.getString(R.string.widget_hebrew_parsha, it) })
            val short = "${weekday(context, day, WidgetDates.shortWeekday(day.date))}, ${WidgetDates.numeric(day.date)}"
            Text(
                text = when {
                    large -> extras.firstOrNull() ?: short
                    extras.isNotEmpty() -> (listOf(short) + extras).joinToString(" · ")
                    else -> "${weekday(context, day, WidgetDates.weekday(day.date))}, ${WidgetDates.dayMonth(day.date)}"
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

/**
 * A calendar page in a shape: "רביעי 16.12" ("רביעי בערב" after sunset), a large "ו׳", the month, and the holiday or
 * the parsha. With large text the last one gives way, since the shape is narrow at its top and bottom.
 */
@Composable
private fun SquareDate(day: HebrewDayInfo) {
    val context = LocalContext.current
    val palette = widgetPalette
    val name = WidgetDates.shortWeekday(day.date)
    val large = largeText()
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = if (day.evening) weekday(context, day, name) else "$name ${WidgetDates.numeric(day.date)}",
            style = WidgetText.label(palette.contentVariant),
            maxLines = 1,
        )
        Text(
            text = day.day,
            style = WidgetText.display(palette.content, if (large) 28.sp else 34.sp),
            maxLines = 1,
        )
        Text(text = day.month, style = WidgetText.title(palette.content, 16.sp), maxLines = 1)
        (day.holiday ?: day.parsha)?.takeUnless { large }?.let {
            Text(text = it, style = WidgetText.label(palette.contentVariant), maxLines = 1)
        }
    }
}

/** "רביעי, 16.12". */
private fun gregorianShort(date: LocalDate): String = "${WidgetDates.shortWeekday(date)}, ${WidgetDates.numeric(date)}"

/**
 * [name] ("רביעי", "יום רביעי"), or "רביעי בערב" after sunset: the Hebrew date already shows the next day, and the
 * weekday says why without lengthening it.
 */
private fun weekday(context: Context, day: HebrewDayInfo, name: String): String =
    if (day.evening) context.getString(R.string.widget_hebrew_evening, name) else name

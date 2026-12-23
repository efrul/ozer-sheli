package io.github.efrul.ozersheli.widgets.zmanim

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
import androidx.glance.appwidget.updateAll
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
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import io.github.efrul.ozersheli.data.action.ActionCatalog
import io.github.efrul.ozersheli.data.prefs.AppearanceSettings
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.widgets.R
import io.github.efrul.ozersheli.widgets.WidgetDates
import io.github.efrul.ozersheli.widgets.WidgetIntents
import io.github.efrul.ozersheli.widgets.config.WidgetSettings
import io.github.efrul.ozersheli.widgets.style.ItemSurface
import io.github.efrul.ozersheli.widgets.style.Tone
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

/** One of the day's zmanim for a widget: its `zmanim.get` [id], its full [name] and when it is, in the phone's zone. */
data class WidgetZman(val id: String, val name: String, val at: LocalDateTime)

/**
 * The day the widget shows: [zmanim] in order, [place] where they are ("ירושלים") and [hebrewDate] ("ו׳ בטבת"). Once
 * the last of today's has passed it is tomorrow's, so there is always one to come.
 */
internal data class ZmanimDay(
    val date: LocalDate,
    val place: String?,
    val hebrewDate: String,
    val zmanim: List<WidgetZman>,
)

/**
 * "זמני היום" (U34, docs/design/widgets.md; sketch `widgets-cal`): at 4×2 and 5×2 the day's zmanim in two columns,
 * at 2×2 the next and the three after it. The next is marked, and what passed is in the secondary color. It redraws
 * when the next one passes, and when the clock, the time zone or the city for zmanim changes.
 */
class ZmanimWidget : GlanceAppWidget() {
    override val stateDefinition: GlanceStateDefinition<*> = PreferencesGlanceStateDefinition
    override val sizeMode: SizeMode = SizeMode.Responsive(setOf(SQUARE, WIDE))

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val deps = context.widgetDependencies()
        val initialLook = deps.settings.appearance.first()
        val initialCity = deps.settings.zmanimCity.first()
        provideContent {
            val settings = WidgetSettings.from(currentState())
            val appearance by deps.settings.appearance.collectAsState(initialLook)
            val city by deps.settings.zmanimCity.collectAsState(initialCity)
            // Read on every redraw, so what passed and what is next follow the clock.
            val now = LocalDateTime.now(deps.clock)
            val day = remember(now.truncatedTo(ChronoUnit.MINUTES), city) {
                zmanimDay(now) { date ->
                    ZmanimDay(
                        date = date,
                        place = deps.zmanimPlaceName(city),
                        hebrewDate = deps.hebrewDay(date.atTime(NOON), city).dayAndMonth,
                        zmanim = deps.dayZmanim(date, city).filter { it.id in ZmanimWidget.SHOWN },
                    )
                }
            }
            val next = day.zmanim.firstOrNull { it.at.isAfter(now) }
            LaunchedEffect(next) {
                next?.let { ZmanimWidgetReceiver.redrawAt(context, it.at.atZone(deps.clock.zone).toInstant()) }
            }
            WidgetTheme(settings, appearance) { ZmanimContent(day, next, now) }
        }
    }

    override suspend fun providePreview(context: Context, widgetCategory: Int) {
        val day = sampleDay(context)
        val now = day.date.atTime(SAMPLE_NOW)
        provideContent {
            WidgetTheme(WidgetSettings(), AppearanceSettings()) {
                ZmanimContent(day, day.zmanim.firstOrNull { it.at.isAfter(now) }, now)
            }
        }
    }

    internal companion object {
        val SQUARE = DpSize(110.dp, 110.dp)
        val WIDE = DpSize(250.dp, 110.dp)

        /**
         * The zmanim it shows, of all the day's (`DayZmanim.day`, as on the zmanim screen): the ten of the sketch
         * `widgets-cal`, from dawn to nightfall, and candle lighting on its days.
         */
        val SHOWN = setOf(
            "alot", "sunrise", "sof_shma", "sof_tefila", "chatzot",
            "mincha_gedola", "mincha_ketana", "plag", "sunset", "tzeit", "candle_lighting",
        )

        /** What 2×2 shows: the next zman and the three after it; with large text two after it, each name over its time. */
        const val SQUARE_ROWS = 4
        const val SQUARE_LARGE_ROWS = 3

        /** What 4×2 shows with large text: the next zman and the four after it, in one column. */
        const val WIDE_LARGE_ROWS = 5

        private val NOON = LocalTime.NOON
        private val SAMPLE_NOW = LocalTime.of(9, 30)
    }
}

/** Today's zmanim at [now], from [load]; tomorrow's once today's last one has passed, or when today has none. */
internal fun zmanimDay(now: LocalDateTime, load: (LocalDate) -> ZmanimDay): ZmanimDay {
    val today = load(now.toLocalDate())
    return if (today.zmanim.any { it.at.isAfter(now) }) today else load(now.toLocalDate().plusDays(1))
}

/**
 * Also redraws when the clock or the time zone changes, and soon after the next zman passes ([redrawAt]), so the next
 * one is marked in time.
 */
class ZmanimWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = ZmanimWidget()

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
        private const val ACTION_REDRAW = "io.github.efrul.ozersheli.widgets.action.REDRAW_ZMANIM"
        private val REDRAW_ACTIONS = setOf(Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED, ACTION_REDRAW)
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

        /** Redraws every zmanim widget soon after [at]; inexact, without waking the phone; a later call replaces it. */
        fun redrawAt(context: Context, at: Instant) {
            val alarms = context.getSystemService(AlarmManager::class.java) ?: return
            val intent = Intent(context, ZmanimWidgetReceiver::class.java).setAction(ACTION_REDRAW)
            val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            val operation = PendingIntent.getBroadcast(context, 0, intent, flags)
            alarms.set(AlarmManager.RTC, at.plusSeconds(REDRAW_DELAY_S).toEpochMilli(), operation)
        }

        private const val REDRAW_DELAY_S = 5L
    }
}

/** A zman's name as the widget writes it: shorter than `zmanim.get`'s where it is long ("סוף שמע"). */
internal fun WidgetZman.shortName(context: Context): String = when (id) {
    "sof_shma" -> context.getString(R.string.widget_zmanim_sof_shma)
    "sof_tefila" -> context.getString(R.string.widget_zmanim_sof_tefila)
    else -> name
}

@Composable
private fun ZmanimContent(day: ZmanimDay, next: WidgetZman?, now: LocalDateTime) {
    val context = LocalContext.current
    val size = LocalSize.current
    // The zmanim screen (U23), through the catalog's action for it, by its id only.
    val open = actionStartActivity(WidgetIntents.runAction(context, ActionCatalog.ZMANIM))
    WidgetFrame(
        GlanceModifier.tapTarget(open, context.getString(R.string.widget_zmanim_label))
            .padding(horizontal = 10.dp, vertical = 8.dp),
    ) {
        Column(GlanceModifier.fillMaxSize()) {
            val wide = size.width >= ZmanimWidget.WIDE.width
            val large = largeText()
            Header(day, wide)
            Spacer(GlanceModifier.height(4.dp))
            val from = next?.let(day.zmanim::indexOf)?.coerceAtLeast(0) ?: 0
            when {
                // With large text, what passed makes room first: the next ones, in one column.
                wide && large -> ZmanimColumn(
                    day.zmanim.drop(from).take(ZmanimWidget.WIDE_LARGE_ROWS),
                    next,
                    now,
                    GlanceModifier.fillMaxWidth().defaultWeight(),
                )

                wide -> {
                    val half = (day.zmanim.size + 1) / 2
                    Row(GlanceModifier.fillMaxWidth().defaultWeight()) {
                        ZmanimColumn(day.zmanim.take(half), next, now, GlanceModifier.defaultWeight().fillMaxHeight())
                        Spacer(GlanceModifier.width(8.dp))
                        ZmanimColumn(day.zmanim.drop(half), next, now, GlanceModifier.defaultWeight().fillMaxHeight())
                    }
                }

                else -> ZmanimColumn(
                    day.zmanim.drop(from).take(if (large) ZmanimWidget.SQUARE_LARGE_ROWS else ZmanimWidget.SQUARE_ROWS),
                    next,
                    now,
                    GlanceModifier.fillMaxWidth().defaultWeight(),
                    stacked = large,
                )
            }
        }
    }
}

/**
 * The widget's title, with the place and the Hebrew date at its end when it is wide ("ירושלים · ו׳ בטבת"), and the
 * weekday when it is tomorrow's. With large text the icon makes room first.
 */
@Composable
private fun Header(day: ZmanimDay, wide: Boolean) {
    val context = LocalContext.current
    val palette = widgetPalette
    val large = largeText()
    Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        if (!large) {
            Image(
                provider = ImageProvider(OzerIcons.byName("zmanim")),
                contentDescription = null,
                modifier = GlanceModifier.size(18.dp),
                colorFilter = ColorFilter.tint(palette.content),
            )
            Spacer(GlanceModifier.width(6.dp))
        }
        Text(
            text = context.getString(R.string.widget_zmanim_label),
            style = WidgetText.title(palette.content, 15.sp),
            maxLines = 1,
        )
        if (wide) {
            Spacer(GlanceModifier.defaultWeight())
            Text(
                text = listOfNotNull(day.place, day.hebrewDate).joinToString(" · "),
                style = WidgetText.label(palette.contentVariant, 12.sp),
                maxLines = 1,
            )
        }
    }
}

/**
 * Zmanim one under the other, the name at the start and the time at the end, or [stacked], the time under the name;
 * the [next] one highlighted, as in the app.
 */
@Composable
private fun ZmanimColumn(
    zmanim: List<WidgetZman>,
    next: WidgetZman?,
    now: LocalDateTime,
    modifier: GlanceModifier,
    stacked: Boolean = false,
) {
    Column(modifier) {
        zmanim.forEach { zman ->
            val row = GlanceModifier.fillMaxWidth().defaultWeight()
            ZmanRow(zman, zman == next, !zman.at.isAfter(now), row, stacked)
        }
    }
}

@Composable
private fun ZmanRow(zman: WidgetZman, next: Boolean, past: Boolean, modifier: GlanceModifier, stacked: Boolean) {
    val context = LocalContext.current
    val palette = widgetPalette
    val color = when {
        next -> palette.highlight.content
        past -> palette.contentVariant
        else -> palette.content
    }
    val size = if (largeText()) 12.sp else 13.sp
    ItemSurface(
        modifier = modifier,
        pill = true,
        tone = if (next) palette.highlight.tone else Tone(palette.accent, alpha = 0f),
    ) {
        val name = zman.shortName(context)
        val time = WidgetDates.time(zman.at.toLocalTime())
        val bold = WidgetText.body(color, size).copy(fontWeight = FontWeight.Bold)
        if (stacked) {
            Column(GlanceModifier.fillMaxWidth().padding(horizontal = 8.dp)) {
                Text(text = name, style = WidgetText.body(color, size), maxLines = 1)
                Text(text = time, style = bold, maxLines = 1)
            }
        } else {
            Row(
                GlanceModifier.fillMaxWidth().padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = name,
                    style = WidgetText.body(color, size),
                    maxLines = 1,
                    modifier = GlanceModifier.defaultWeight(),
                )
                Text(text = time, style = bold, maxLines = 1)
            }
        }
    }
}

/** The picker preview's day: Wednesday of the sketches in Jerusalem, rounded as the sketch shows it. */
private fun sampleDay(context: Context): ZmanimDay {
    val date = LocalDate.of(2026, 12, 16)
    val names = context.resources.getStringArray(R.array.widget_sample_zmanim)
    val times = listOf("05:15", "06:33", "09:03", "09:53", "11:35", "12:05", "14:32", "15:34", "16:37", "17:17")
    val zmanim = names.zip(times).mapIndexed { index, (name, time) ->
        WidgetZman("sample.$index", name, date.atTime(LocalTime.parse(time)))
    }
    return ZmanimDay(date, context.getString(R.string.widget_zmanim_sample_place), "ו׳ בטבת", zmanim)
}

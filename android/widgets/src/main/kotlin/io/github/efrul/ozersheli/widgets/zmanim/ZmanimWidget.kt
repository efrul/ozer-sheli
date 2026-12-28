package io.github.efrul.ozersheli.widgets.zmanim

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.annotation.DrawableRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.Action
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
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
import io.github.efrul.ozersheli.data.action.AppScreen
import io.github.efrul.ozersheli.data.prefs.AppearanceSettings
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.widgets.R
import io.github.efrul.ozersheli.widgets.WidgetDates
import io.github.efrul.ozersheli.widgets.WidgetIntents
import io.github.efrul.ozersheli.widgets.config.WidgetSettings
import io.github.efrul.ozersheli.widgets.style.ItemSurface
import io.github.efrul.ozersheli.widgets.style.TextRoom
import io.github.efrul.ozersheli.widgets.style.Tone
import io.github.efrul.ozersheli.widgets.style.WidgetFrame
import io.github.efrul.ozersheli.widgets.style.WidgetHeader
import io.github.efrul.ozersheli.widgets.style.WidgetText
import io.github.efrul.ozersheli.widgets.style.WidgetTheme
import io.github.efrul.ozersheli.widgets.style.largestText
import io.github.efrul.ozersheli.widgets.style.rememberTextRoom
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
 * One of the day's zmanim for a widget: its `zmanim.get` [id], its full [name] and when it is, in the phone's zone. A
 * prayer (ADR-0024) also has [where] it is, the name of its synagogue.
 */
data class WidgetZman(val id: String, val name: String, val at: LocalDateTime, val where: String? = null)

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
 * "זמני היום" (U34, docs/design/widgets.md; sketch `widgets-cal`): the day's zmanim, a line for each, as many and as
 * large as the widget has room for ([ZmanimPlan]). When the whole day does not fit it starts from the next one, and one
 * row of cells has the next ones side by side. The next is marked, and what passed is in the secondary color. It redraws
 * when the next one passes, and when the clock, the time zone or the city for zmanim changes.
 */
class ZmanimWidget : GlanceAppWidget() {
    override val stateDefinition: GlanceStateDefinition<*> = PreferencesGlanceStateDefinition
    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val deps = context.widgetDependencies()
        val initialLook = deps.settings.appearance.first()
        val initialPlace = deps.settings.zmanim.first()
        val widget = runCatching { GlanceAppWidgetManager(context).getAppWidgetId(id) }.getOrDefault(0)
        provideContent {
            val settings = WidgetSettings.from(currentState())
            val appearance by deps.settings.appearance.collectAsState(initialLook)
            val place by deps.settings.zmanim.collectAsState(initialPlace)
            // Read on every redraw, so what passed and what is next follow the clock.
            val now = LocalDateTime.now(deps.clock)
            val shown = settings.zmanim ?: SHOWN
            val day = remember(now.truncatedTo(ChronoUnit.MINUTES), place, shown) {
                zmanimDay(now) { date ->
                    ZmanimDay(
                        date = date,
                        place = deps.zmanimPlaceName(place),
                        hebrewDate = deps.hebrewDay(date.atTime(NOON), place).dayAndMonth,
                        zmanim = deps.dayZmanim(date, place).filter { it.id in shown },
                    )
                }
            }
            val next = day.zmanim.firstOrNull { it.at.isAfter(now) }
            LaunchedEffect(next) {
                val at = next?.at?.atZone(deps.clock.zone)?.toInstant() ?: return@LaunchedEffect
                TimesWidgetReceiver.redrawAt(context, ZmanimWidgetReceiver::class.java, at, widget)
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
        /**
         * The zmanim it shows until others are chosen in its settings, of all the day's (`DayZmanim.day`, as on the zmanim
         * screen): the ten of the sketch `widgets-cal`, from dawn to nightfall, midnight, and candle lighting on its days.
         */
        val SHOWN = setOf(
            "alot", "sunrise", "sof_shma", "sof_tefila", "chatzot",
            "mincha_gedola", "mincha_ketana", "plag", "sunset", "tzeit", "candle_lighting",
            "chatzot_layla",
        )

        private val NOON = LocalTime.NOON
        private val SAMPLE_NOW = LocalTime.of(9, 30)
    }
}

/**
 * Today's zmanim at [now], from [load]; tomorrow's once today's last one has passed, or when today has none. When only
 * candle lighting was chosen it is the next day that has it, always within a week.
 */
internal fun zmanimDay(now: LocalDateTime, load: (LocalDate) -> ZmanimDay): ZmanimDay {
    val today = now.toLocalDate()
    return (0L..WEEK).asSequence().map { load(today.plusDays(it)) }.firstOrNull { day ->
        day.zmanim.any { it.at.isAfter(now) }
    } ?: load(today)
}

private const val WEEK = 7L

class ZmanimWidgetReceiver : TimesWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = ZmanimWidget()
}

/**
 * The receiver of a widget of times. It also redraws when the clock or the time zone changes, and soon after the next one
 * passes ([redrawAt]), so the next one is marked in time.
 */
abstract class TimesWidgetReceiver : GlanceAppWidgetReceiver() {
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
        private const val ACTION_REDRAW = "io.github.efrul.ozersheli.widgets.action.REDRAW_TIMES"
        private val REDRAW_ACTIONS = setOf(Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED, ACTION_REDRAW)
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

        /**
         * Redraws the widgets of [receiver] soon after [at]; inexact, without waking the phone. A later call replaces
         * it, but not that of another [widget]: where each shows times of its own, each has its next one.
         */
        fun redrawAt(context: Context, receiver: Class<out TimesWidgetReceiver>, at: Instant, widget: Int = 0) {
            val alarms = context.getSystemService(AlarmManager::class.java) ?: return
            val intent = Intent(context, receiver).setAction(ACTION_REDRAW)
            val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            val operation = PendingIntent.getBroadcast(context, widget, intent, flags)
            alarms.set(AlarmManager.RTC, at.plusSeconds(REDRAW_DELAY_S).toEpochMilli(), operation)
        }

        private const val REDRAW_DELAY_S = 5L
    }
}

/** A zman's name as the widget writes it: shorter than `zmanim.get`'s where it is long ("סוף שמע"). */
internal fun WidgetZman.shortName(context: Context): String = when (id) {
    "sof_shma" -> context.getString(R.string.widget_zmanim_sof_shma)
    "sof_tefila" -> context.getString(R.string.widget_zmanim_sof_tefila)
    "tzeit_rt" -> context.getString(R.string.widget_zmanim_tzeit_rt)
    else -> name
}

/** All of it but the time, on one line: "מנחה · אוהל משה". */
private fun WidgetZman.line(context: Context): String = listOfNotNull(shortName(context), where).joinToString(" · ")

private val WidgetZman.time: String get() = WidgetDates.time(at.toLocalTime())

/** On two lines, the first is where it is, when it has a place, and the second is the rest: "מנחה 13:15". */
private fun WidgetZman.over(context: Context): String = where ?: shortName(context)

private fun WidgetZman.under(context: Context): String = if (where == null) time else "${shortName(context)} $time"

@Composable
private fun ZmanimContent(day: ZmanimDay, next: WidgetZman?, now: LocalDateTime) {
    val context = LocalContext.current
    TimesContent(
        times = day.zmanim,
        next = next,
        now = now,
        icon = OzerIcons.byName("zmanim"),
        title = context.getString(R.string.widget_zmanim_label),
        // "ירושלים · ו׳ בטבת", or the date alone.
        details = listOf(listOfNotNull(day.place, day.hebrewDate).joinToString(" · "), day.hebrewDate),
        // The zmanim screen (U23).
        open = actionStartActivity(WidgetIntents.openScreen(context, AppScreen.ZMANIM)),
    )
}

/**
 * The [times] of a day in the room there is, under a [title] with one of the [details]; with one row of cells only the
 * [next] ones. "זמני היום" and "מניינים" are both drawn by it. A tap anywhere [open]s the screen of them.
 */
@Composable
internal fun TimesContent(
    times: List<WidgetZman>,
    next: WidgetZman?,
    now: LocalDateTime,
    @DrawableRes icon: Int,
    title: String,
    details: List<String>,
    open: Action,
) {
    val context = LocalContext.current
    val size = LocalSize.current
    val room = rememberTextRoom()
    val frame = GlanceModifier.tapTarget(open, title)
    val from = next?.let(times::indexOf)?.coerceAtLeast(0) ?: 0
    if (size.height < STRIP) {
        WidgetFrame(frame.padding(horizontal = 8.dp, vertical = 6.dp)) {
            ZmanimStrip(times, from, next, DpSize(size.width - 16.dp, size.height - 12.dp), room)
        }
        return
    }
    WidgetFrame(frame.padding(horizontal = 10.dp, vertical = 8.dp)) {
        Column(GlanceModifier.fillMaxSize()) {
            val width = size.width - 20.dp
            val titleSize = if (size.height >= TALL && size.width >= WIDE) 17 else 15
            WidgetHeader(
                icon = icon,
                title = title,
                onClick = open,
                room = width,
                size = titleSize,
                details = details,
            )
            Spacer(GlanceModifier.height(4.dp))
            val widest = width - ZmanimPlan.SIDES
            val height = size.height - 16.dp - 4.dp - room.line(titleSize.sp, FontWeight.Bold)
            val plan = ZmanimPlan.of(times.size, width, height) { text ->
                ZmanRoom(
                    name = times.maxOfOrNull { room.width(it.line(context), text.sp) } ?: 0.dp,
                    time = room.width(WIDEST_TIME, text.sp, FontWeight.Bold),
                    line = room.line(text.sp, FontWeight.Bold),
                    // In the smallest text, a name too long for the widget is cut at its end: it does not leave it empty.
                    over = (times.maxOfOrNull { room.width(it.over(context), text.sp) } ?: 0.dp)
                        .let { if (text == ZmanimPlan.SMALLEST) it.coerceAtMost(widest) else it },
                    under = times.maxOfOrNull { room.width(it.under(context), text.sp, FontWeight.Bold) } ?: 0.dp,
                )
            }
            // What passed makes room first; the last ones of the day keep the widget full.
            val shown = times.drop(from.coerceAtMost((times.size - plan.cells).coerceAtLeast(0)))
                .take(plan.cells)
            Row(GlanceModifier.fillMaxWidth().defaultWeight()) {
                shown.chunked(plan.rows).forEachIndexed { index, column ->
                    if (index > 0) Spacer(GlanceModifier.width(ZmanimPlan.COLUMN_GAP))
                    ZmanimColumn(column, next, now, plan, GlanceModifier.defaultWeight().fillMaxHeight())
                }
            }
        }
    }
}

/**
 * One row of cells: the zmanim side by side [from] the next one, each name over its time, as many as have room for their
 * names. At the end of the day the last ones keep it full.
 */
@Composable
private fun ZmanimStrip(zmanim: List<WidgetZman>, from: Int, next: WidgetZman?, size: DpSize, room: TextRoom) {
    if (zmanim.isEmpty()) return
    val context = LocalContext.current
    val palette = widgetPalette
    fun shown(count: Int) = zmanim.drop(from.coerceAtMost(zmanim.size - count)).take(count)
    // The one that has no room for its line has where it is over the rest, as on two lines.
    val stacked = room.width(shown(1).first().line(context), 12.sp) + STRIP_SIDES > size.width
    fun name(zman: WidgetZman) = if (stacked) zman.over(context) else zman.line(context)
    fun time(zman: WidgetZman) = if (stacked) zman.under(context) else zman.time
    fun across(name: TextUnit, count: Int) = (shown(count).maxOf { room.width(name(it), name) } + STRIP_SIDES) * count
    val count = (zmanim.size.coerceAtMost(STRIP_MOST) downTo 1).firstOrNull { across(12.sp, it) <= size.width } ?: 1
    val name = largestText(12, 16) { across(it, count) <= size.width && room.line(it) * 2.4f <= size.height }
    fun widestOf(count: Int, text: TextUnit) = shown(count).maxOf { room.width(time(it), text, FontWeight.Bold) }
    val time = largestText(12, 26) {
        room.line(it, FontWeight.Bold) + room.line(name) <= size.height &&
            (maxOf(room.width(WIDEST_TIME, it, FontWeight.Bold), widestOf(count, it)) + STRIP_SIDES) * count <=
            size.width
    }
    Row(GlanceModifier.fillMaxSize()) {
        shown(count).forEach { zman ->
            val color = if (zman == next && count > 1) palette.highlight.content else palette.content
            ItemSurface(
                modifier = GlanceModifier.defaultWeight().fillMaxHeight(),
                tone = if (zman == next && count > 1) palette.highlight.tone else Tone(palette.accent, alpha = 0f),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(text = name(zman), style = WidgetText.body(color, name), maxLines = 1)
                    Text(
                        text = time(zman),
                        style = WidgetText.title(color, time),
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/**
 * One column of the [plan]: the zmanim under each other, the [next] one highlighted, as in the app. A Column of Glance
 * takes ten children, so eleven zmanim are in two halves of six places.
 */
@Composable
private fun ZmanimColumn(
    zmanim: List<WidgetZman>,
    next: WidgetZman?,
    now: LocalDateTime,
    plan: ZmanimPlan,
    modifier: GlanceModifier,
) {
    val parts = (plan.rows + MOST_CHILDREN - 1) / MOST_CHILDREN
    val places = (plan.rows + parts - 1) / parts
    Column(modifier) {
        (zmanim + List(parts * places - zmanim.size) { null }).chunked(places).forEach { part ->
            Column(GlanceModifier.fillMaxWidth().defaultWeight()) {
                part.forEach { zman ->
                    val row = GlanceModifier.fillMaxWidth().defaultWeight()
                    if (zman == null) Spacer(row) else ZmanRow(zman, zman == next, !zman.at.isAfter(now), plan, row)
                }
            }
        }
    }
}

@Composable
private fun ZmanRow(zman: WidgetZman, next: Boolean, past: Boolean, plan: ZmanimPlan, modifier: GlanceModifier) {
    val palette = widgetPalette
    val color = when {
        next -> palette.highlight.content
        past -> palette.contentVariant
        else -> palette.content
    }
    val context = LocalContext.current
    val style = WidgetText.body(color, plan.text.sp)
    ItemSurface(
        modifier = modifier,
        pill = true,
        tone = if (next) palette.highlight.tone else Tone(palette.accent, alpha = 0f),
    ) {
        val sides = GlanceModifier.fillMaxWidth().padding(horizontal = ZmanimPlan.SIDES / 2)
        if (plan.stacked) {
            Column(sides) {
                Text(text = zman.over(context), style = style, maxLines = 1)
                Text(text = zman.under(context), style = style.copy(fontWeight = FontWeight.Bold), maxLines = 1)
            }
        } else {
            Row(sides, verticalAlignment = Alignment.CenterVertically) {
                Text(text = zman.line(context), style = style, maxLines = 1, modifier = GlanceModifier.defaultWeight())
                Text(text = zman.time, style = style.copy(fontWeight = FontWeight.Bold), maxLines = 1)
            }
        }
    }
}

/** Lower than this there is one row of cells, with no room for a title over the zmanim. */
private val STRIP = 100.dp
private val TALL = 260.dp
private val WIDE = 240.dp
private val STRIP_SIDES = 10.dp
private const val STRIP_MOST = 6
private const val MOST_CHILDREN = 10
private const val WIDEST_TIME = "20:00"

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

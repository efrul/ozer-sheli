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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.state.GlanceStateDefinition
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.unit.ColorProvider
import io.github.efrul.ozersheli.data.prefs.AppearanceSettings
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.widgets.R
import io.github.efrul.ozersheli.widgets.WidgetDates
import io.github.efrul.ozersheli.widgets.WidgetIntents
import io.github.efrul.ozersheli.widgets.config.WidgetKind
import io.github.efrul.ozersheli.widgets.config.WidgetSettings
import io.github.efrul.ozersheli.widgets.config.WidgetShape
import io.github.efrul.ozersheli.widgets.style.RoundIcon
import io.github.efrul.ozersheli.widgets.style.TextRoom
import io.github.efrul.ozersheli.widgets.style.WidgetFrame
import io.github.efrul.ozersheli.widgets.style.WidgetText
import io.github.efrul.ozersheli.widgets.style.WidgetTheme
import io.github.efrul.ozersheli.widgets.style.drawable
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
 * @property nextZman the end of the Shabbat or holiday while in it ("צאת השבת", which may be tomorrow), else the next of
 *   all the day's zmanim ("שקיעה" at 16:37), by a short name ("סוף שמע גר״א").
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
 * The Hebrew date widget (docs/design/widgets.md): the Hebrew and the Gregorian date, a holiday or the parsha, and candle
 * lighting or the next zman. In one row of cells they are lines; from two rows the date is a calendar page in a shape
 * ([PageFit]), alone where the widget is about square, and with the rest beside or under it where it is not. It redraws
 * every half hour, when the clock or the time zone changes, when the time it shows passes, and at sunset, when the Hebrew
 * date turns.
 */
class HebrewDateWidget : GlanceAppWidget() {
    override val stateDefinition: GlanceStateDefinition<*> = PreferencesGlanceStateDefinition
    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val deps = context.widgetDependencies()
        val initialLook = deps.settings.appearance.first()
        val initialPlace = deps.settings.zmanim.first()
        provideContent {
            val settings = WidgetSettings.from(currentState())
            val appearance by deps.settings.appearance.collectAsState(initialLook)
            val place by deps.settings.zmanim.collectAsState(initialPlace)
            // Read on every redraw (each update recomposes), so the date and the next zman follow the clock.
            val now = LocalDateTime.now(deps.clock)
            val day = remember(now.truncatedTo(ChronoUnit.MINUTES), place) { deps.hebrewDay(now, place) }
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
    val tap = GlanceModifier.tapTarget(open, LocalContext.current.getString(R.string.widget_hebrew_date_label))
    val page = shape ?: WidgetKind.HEBREW_DATE.defaultShape ?: WidgetShape.CIRCLE
    val ratio = size.width / size.height
    when {
        size.height < PAGE && size.width < LINE -> WidgetFrame(
            modifier = tap.padding(horizontal = 14.dp, vertical = 4.dp),
            contentAlignment = Alignment.CenterStart,
        ) { NarrowDate(day, DpSize(size.width - 28.dp, size.height - 8.dp)) }

        size.height < PAGE -> WidgetFrame(
            modifier = tap.padding(horizontal = 12.dp),
            contentAlignment = Alignment.CenterStart,
        ) { WideDate(day, side, today, DpSize(size.width - 24.dp, size.height - 8.dp)) }

        ratio in ABOUT_SQUARE -> WidgetFrame(modifier = tap, shape = page, contentAlignment = Alignment.Center) {
            FullPage(day, side, today, page, minOf(size.width, size.height))
        }

        else -> WidgetFrame(tap.padding(12.dp)) {
            DateCard(day, side, today, page, DpSize(size.width - 24.dp, size.height - 24.dp))
        }
    }
}

/**
 * One row of two cells: "ו׳ בטבת" over "רביעי, 16.12 · ויגש" (or the holiday on a holiday), and after sunset "רביעי בערב
 * · ויגש". Where that is too long, "ויגש" has a line of its own.
 */
@Composable
private fun NarrowDate(day: HebrewDayInfo, size: DpSize) {
    val context = LocalContext.current
    val palette = widgetPalette
    val room = rememberTextRoom()
    val civil = if (day.evening) weekday(context, day, WidgetDates.shortWeekday(day.date)) else gregorianShort(day.date)
    val details = listOfNotNull(civil, day.holiday ?: day.parsha)
    val line = details.joinToString(" · ")
    val lines = if (room.width(line, 12.sp, FontWeight.Medium) <= size.width) listOf(line) else details
    val small = largestText(12, 15) { text ->
        lines.all { room.width(it, text, FontWeight.Medium) <= size.width } &&
            room.line(text) * lines.size <= size.height / 2
    }
    val date = largestText(16, 32) {
        room.width(day.dayAndMonth, it, FontWeight.Bold) <= size.width &&
            room.line(it, FontWeight.Bold) + room.line(small) * lines.size <= size.height
    }
    Column(verticalAlignment = Alignment.CenterVertically) {
        Text(text = day.dayAndMonth, style = WidgetText.display(palette.content, date), maxLines = 1)
        lines.forEach { Text(text = it, style = WidgetText.label(palette.contentVariant, small), maxLines = 1) }
    }
}

/** What [SideTime] says: "הדלקת נרות" and when, or the name of the next zman and when. */
private fun SideTime.words(context: Context, today: LocalDate): Pair<String, String> {
    val label = when (this) {
        is SideTime.Candles -> if (at.toLocalDate() == today) {
            context.getString(R.string.widget_hebrew_candles_today)
        } else {
            context.getString(R.string.widget_hebrew_candles_on, WidgetDates.shortWeekday(at.toLocalDate()))
        }

        is SideTime.Next -> name
    }
    return label to WidgetDates.time(at.toLocalTime())
}

/** What is said of a time, and then in fewer words, for where the first has no room: "סוף שמע גר״א", and "שמע גר״א". */
private fun Pair<String, String>.orShorter(): List<Pair<String, String>> =
    listOf(this, copy(first = first.removePrefix(END_OF))).distinct()

private const val END_OF = "סוף "

/** The holiday and "פרשת ויגש", as many as there are. */
private fun HebrewDayInfo.extras(context: Context): List<String> =
    listOfNotNull(holiday, parsha?.let { context.getString(R.string.widget_hebrew_parsha, it) })

/**
 * One row of three cells or more: an icon, the full Hebrew date over the Gregorian one with the holiday and the parsha,
 * and at the end candle lighting or the next zman ([SideTime]). The icon makes room first, and what the second line says
 * after the holiday or the parsha; then the year, some of the name of the time ([orShorter]), and the time itself. The date
 * is never cut.
 */
@Composable
private fun WideDate(day: HebrewDayInfo, time: SideTime?, today: LocalDate, size: DpSize) {
    val context = LocalContext.current
    val palette = widgetPalette
    val room = rememberTextRoom()
    val extras = day.extras(context)
    val short = "${weekday(context, day, WidgetDates.shortWeekday(day.date))}, ${WidgetDates.numeric(day.date)}"
    val long = "${weekday(context, day, WidgetDates.weekday(day.date))}, ${WidgetDates.dayMonth(day.date)}"
    val details = listOfNotNull(
        (listOf(short) + extras).joinToString(" · ").takeIf { extras.isNotEmpty() } ?: long,
        extras.firstOrNull()?.let { "$short · ${day.holiday ?: day.parsha}" },
        extras.firstOrNull(),
        short,
        day.holiday ?: day.parsha,
    )

    fun widthBeside(side: Pair<String, String>?): Dp = size.width - (
        side?.let { (label, at) ->
            maxOf(room.width(label, 12.sp, FontWeight.Medium), room.width(at, 22.sp, FontWeight.Bold)) + 8.dp
        } ?: 0.dp
        )

    val sides = time?.words(context, today)?.orShorter() ?: listOf(null)
    val (text, side) = sides.flatMap { side -> listOf(day.full, day.dayAndMonth).map { it to side } }
        .firstOrNull { (text, side) ->
            val width = widthBeside(side)
            room.width(text, 15.sp, FontWeight.Bold) <= width && details.any { room.width(it, 13.sp) <= width }
        } ?: return NarrowDate(day, size)
    val left = widthBeside(side)
    val icon = text == day.full && left - room.width(text, 17.sp, FontWeight.Bold) >= ROUND_ICON
    val width = if (icon) left - ROUND_ICON else left
    val date = largestText(15, 24) { room.width(text, it, FontWeight.Bold) <= width }
    val said = details.firstOrNull { room.width(it, 13.sp) <= width } ?: details.last()
    val small = largestText(13, 15) { room.width(said, it) <= width }
    Row(GlanceModifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
        if (icon) {
            RoundIcon(if (time is SideTime.Candles) OzerIcons.Candle else OzerIcons.Today, index = 0, size = 44.dp)
            Spacer(GlanceModifier.width(12.dp))
        }
        Column(GlanceModifier.defaultWeight()) {
            Text(text = text, style = WidgetText.title(palette.content, date), maxLines = 1)
            Text(text = said, style = WidgetText.body(palette.contentVariant, small), maxLines = 1)
        }
        if (side != null) {
            Spacer(GlanceModifier.width(8.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text(text = side.first, style = WidgetText.label(palette.contentVariant), maxLines = 1)
                Text(text = side.second, style = WidgetText.display(palette.content, 22.sp), maxLines = 1)
            }
        }
    }
}

/**
 * The whole widget as a calendar page in a [shape] of [side]: "רביעי 16.12" ("רביעי בערב" after sunset), a large "ו׳" and
 * the month, and as the shape grows the holiday or the parsha, and then candle lighting or the next zman.
 */
@Composable
private fun FullPage(day: HebrewDayInfo, time: SideTime?, today: LocalDate, shape: WidgetShape, side: Dp) {
    val context = LocalContext.current
    val name = WidgetDates.shortWeekday(day.date)
    val civil = PageLine(if (day.evening) weekday(context, day, name) else "$name ${WidgetDates.numeric(day.date)}", 12)
    val date = listOf(PageLine(day.day, 38, strong = true), PageLine(day.month, 16, strong = true))
    val extra = PageLine(day.holiday ?: day.parsha.orEmpty(), 12).takeIf { it.text.isNotEmpty() }
    val next = time?.words(context, today)?.orShorter().orEmpty().map { (label, at) -> PageLine("$label $at", 12) }
    DatePage(
        PageFit.of(
            choices = next.map { listOfNotNull(civil, *date.toTypedArray(), extra, it) to 1.3f } + listOf(
                listOfNotNull(civil, *date.toTypedArray(), extra) to 1f,
                listOf(civil) + date to 0f,
            ),
            shape = shape,
            side = side,
            room = rememberTextRoom(),
        ),
        content = widgetPalette.content,
        variant = widgetPalette.contentVariant,
    )
}

/** The lines of [fit] in the middle of the shape they are in. */
@Composable
private fun DatePage(fit: PageFit, content: ColorProvider, variant: ColorProvider) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalAlignment = Alignment.CenterVertically) {
        fit.lines.forEach { line ->
            val size = fit.size(line)
            Text(
                text = line.text,
                style = if (line.strong) WidgetText.display(content, size) else WidgetText.label(variant, size),
                maxLines = 1,
            )
        }
    }
}

/**
 * Two rows of cells or more, much wider than high or the other way: the day and the month as a page in a [shape], and
 * beside it, or under it, the weekday, the Gregorian date, the holiday and the parsha, and candle lighting or the next
 * zman.
 */
@Composable
private fun DateCard(day: HebrewDayInfo, time: SideTime?, today: LocalDate, shape: WidgetShape, size: DpSize) {
    val context = LocalContext.current
    val palette = widgetPalette
    val room = rememberTextRoom()
    val wide = size.width > size.height
    val side = if (wide) minOf(size.height, size.width * PAGE_SHARE) else minOf(size.width, size.height * PAGE_SHARE)
    val highlight = palette.highlight
    val page = @Composable {
        Box(
            modifier = GlanceModifier.size(side).background(
                imageProvider = ImageProvider(shape.drawable(outline = false)),
                alpha = highlight.tone.alpha,
                contentScale = ContentScale.Fit,
                colorFilter = ColorFilter.tint(highlight.tone.color),
            ),
            contentAlignment = Alignment.Center,
        ) {
            DatePage(
                PageFit.of(
                    choices = listOf(
                        listOf(PageLine(day.day, 34, strong = true), PageLine(day.month, 16, strong = true)) to 0f,
                    ),
                    shape = shape,
                    side = side,
                    room = room,
                ),
                content = highlight.content,
                variant = highlight.content,
            )
        }
    }
    val details = @Composable { width: Dp, height: Dp ->
        val fit = DateDetails.of(context, day, time?.words(context, today), DpSize(width, height), room)
        Column(
            horizontalAlignment = if (wide) Alignment.Start else Alignment.CenterHorizontally,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            fit.lines.forEach { line ->
                val style = when (line.role) {
                    DateLine.Role.WEEKDAY, DateLine.Role.TIME -> WidgetText.title(palette.content, line.size(fit.text))
                    else -> WidgetText.body(palette.contentVariant, line.size(fit.text))
                }
                Text(text = line.text, style = style, maxLines = 1)
            }
        }
    }
    if (wide) {
        Row(GlanceModifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
            page()
            Spacer(GlanceModifier.width(14.dp))
            details(size.width - side - 14.dp, size.height)
        }
    } else {
        Column(
            modifier = GlanceModifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            page()
            Spacer(GlanceModifier.height(10.dp))
            details(size.width, size.height - side - 10.dp)
        }
    }
}

/** A line beside the page of the date, or under it. */
private data class DateLine(val role: Role, val text: String) {
    enum class Role { WEEKDAY, DATE, DAY, LABEL, TIME }

    fun size(text: TextUnit): TextUnit = when (role) {
        Role.WEEKDAY -> (text.value + 2).sp
        Role.TIME -> (text.value * TIME_SCALE).sp
        else -> text
    }

    private companion object {
        const val TIME_SCALE = 1.4f
    }
}

/** What is said beside the page of the date, and the size of its [text]. */
private data class DateDetails(val lines: List<DateLine>, val text: TextUnit) {
    companion object {
        /**
         * The most that fits in [size]: the weekday, the Gregorian date as fully as there is room to write it, the holiday
         * and the parsha, and what [next] says over its time.
         */
        fun of(
            context: Context,
            day: HebrewDayInfo,
            next: Pair<String, String>?,
            size: DpSize,
            room: TextRoom,
        ): DateDetails {
            val first = DateLine(DateLine.Role.WEEKDAY, weekday(context, day, WidgetDates.weekday(day.date)))
            val short = WidgetDates.numeric(day.date)
            val dates = listOf(
                "${WidgetDates.dayMonth(day.date)} ${day.date.year}",
                WidgetDates.dayMonth(day.date),
                short,
            )
                .map { DateLine(DateLine.Role.DATE, it) }
            val days = day.extras(context).map { DateLine(DateLine.Role.DAY, it) }
            val last = next?.orShorter().orEmpty().map { (label, at) ->
                listOf(DateLine(DateLine.Role.LABEL, label), DateLine(DateLine.Role.TIME, at))
            }

            fun fits(lines: List<DateLine>, text: TextUnit): Boolean = lines.all {
                // The name of a holiday may be longer than any room.
                it.role == DateLine.Role.DAY || room.width(it.text, it.size(text), FontWeight.Bold) <= size.width
            } && lines.fold(0.dp) { sum, it -> sum + room.line(it.size(text), FontWeight.Bold) } <= size.height

            // The least that matters goes first: the time, the parsha after a holiday, and then either.
            val rests = last.map { days + it } + last.map { days.take(1) + it }
            val choices = (rests + listOf(days, days.take(1), emptyList()))
                .flatMap { rest -> dates.map { date -> listOf(first, date) + rest } }
            val lines = choices.firstOrNull { fits(it, LEAST) } ?: listOf(first)
            return DateDetails(lines, largestText(12, 20) { fits(lines, it) })
        }

        private val LEAST = 13.sp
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

/** From this height the date is a page, and from this width one row of cells has room for the full date. */
private val PAGE = 110.dp
private val LINE = 185.dp

/** Width to height, where the page alone fills the widget best. */
private val ABOUT_SQUARE = 0.75f..1.3f
private const val PAGE_SHARE = 0.5f

/** The icon at the start of the line, and the gap after it. */
private val ROUND_ICON = 56.dp

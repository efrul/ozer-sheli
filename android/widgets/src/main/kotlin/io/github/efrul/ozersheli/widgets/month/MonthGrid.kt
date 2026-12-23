package io.github.efrul.ozersheli.widgets.month

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import androidx.annotation.IdRes
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp
import androidx.glance.unit.ColorProvider
import androidx.glance.unit.ResourceColorProvider
import io.github.efrul.ozersheli.widgets.R
import io.github.efrul.ozersheli.widgets.WidgetDay
import io.github.efrul.ozersheli.widgets.WidgetIntents
import io.github.efrul.ozersheli.widgets.WidgetMark
import io.github.efrul.ozersheli.widgets.WidgetMonth
import io.github.efrul.ozersheli.widgets.style.Fill
import io.github.efrul.ozersheli.widgets.style.MarkColors
import io.github.efrul.ozersheli.widgets.style.Tone
import io.github.efrul.ozersheli.widgets.style.WidgetPalette
import java.time.LocalDate
import kotlin.math.roundToInt

/**
 * The days of "חודש": the names of the week over its days, and Shabbat a column of its own shade, as on the calendar.
 *
 * Views of our own (`layout/widget_month_grid`, `layout/widget_month_day`) rather than Glance's: before Android 13
 * Glance wraps each of its views in several more, and before Android 12 it sends them twice, for a phone held upright
 * and on its side. A month of days was then more than an app may send at once, so the launcher never drew it.
 */
internal class MonthGrid(
    private val context: Context,
    private val palette: WidgetPalette,
    private val texts: DayTexts,
) {
    private val day = configured(Configuration.UI_MODE_NIGHT_NO)
    private val night = configured(Configuration.UI_MODE_NIGHT_YES)

    fun views(month: WidgetMonth, today: LocalDate): RemoteViews {
        val grid = RemoteViews(context.packageName, R.layout.widget_month_grid)
        grid.fill(R.id.month_shabbat, palette.quiet)
        val names = context.resources.getStringArray(R.array.widget_month_weekdays)
        WEEKDAY_IDS.forEachIndexed { index, id ->
            val shabbat = index == WEEKDAY_IDS.lastIndex
            grid.write(id, names[index], texts.weekday, if (shabbat) palette.marks.event else palette.contentVariant)
        }
        WEEK_IDS.forEachIndexed { index, id ->
            val week = month.weeks.getOrNull(index)
            grid.removeAllViews(id)
            grid.setViewVisibility(id, if (week == null) View.GONE else View.VISIBLE)
            week?.forEach { grid.addView(id, cell(it, it.date == today)) }
        }
        return grid
    }

    /**
     * One day: its date in the month's calendar large, the other one's under it, and bars for what it has. Today is
     * filled strongly, and a holiday softly. A tap opens the calendar on it. A day of another month is an empty place.
     */
    private fun cell(day: WidgetDay, today: Boolean): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_month_day)
        if (!day.inMonth) {
            views.setViewVisibility(R.id.month_day, View.INVISIBLE)
            return views
        }
        val fill = when {
            today -> Fill(Tone(palette.accent), palette.onAccent)
            day.holiday -> palette.holiday
            else -> null
        }
        if (fill != null) {
            views.setViewVisibility(R.id.month_day_fill, View.VISIBLE)
            views.fill(R.id.month_day_fill, fill.tone)
        }
        views.write(R.id.month_day_main, day.main, texts.main, fill?.content ?: palette.content)
        val other = day.other
        if (other != null && texts.showOther) {
            views.setViewVisibility(R.id.month_day_other, View.VISIBLE)
            views.write(R.id.month_day_other, other, texts.other, fill?.content ?: palette.contentVariant)
        }
        day.marks.zip(MARK_IDS).forEach { (mark, id) ->
            views.setViewVisibility(id, View.VISIBLE)
            views.color(id, "setColorFilter", if (today) palette.onAccent else palette.marks.of(mark))
        }
        views.setContentDescription(R.id.month_day, day.description)
        views.setOnClickPendingIntent(R.id.month_day, open(day.date))
        return views
    }

    private fun open(date: LocalDate): PendingIntent {
        // Intents that differ only in their extras are one PendingIntent, so each day is told apart by its data.
        val intent = WidgetIntents.openCalendar(context, date).setData(Uri.fromParts("month-widget", "$date", null))
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        return PendingIntent.getActivity(context, 0, intent, flags)
    }

    private fun RemoteViews.write(@IdRes id: Int, text: String, size: Dp, color: ColorProvider) {
        setTextViewText(id, text)
        setTextViewTextSize(id, TypedValue.COMPLEX_UNIT_DIP, size.value)
        color(id, "setTextColor", color)
    }

    private fun RemoteViews.fill(@IdRes id: Int, tone: Tone) {
        color(id, "setColorFilter", tone.color)
        setInt(id, "setImageAlpha", (tone.alpha * OPAQUE).roundToInt())
    }

    /** From Android 12 the launcher picks between day and night, and follows the wallpaper, without another update. */
    @SuppressLint("RestrictedApi") // The only way to the resource behind one of Glance's system colors.
    private fun RemoteViews.color(@IdRes id: Int, method: String, color: ColorProvider) {
        when {
            Build.VERSION.SDK_INT < Build.VERSION_CODES.S -> setInt(id, method, color.getColor(context).toArgb())
            color is ResourceColorProvider -> setColor(id, method, color.resId)
            else -> setColorInt(id, method, color.getColor(day).toArgb(), color.getColor(night).toArgb())
        }
    }

    private fun configured(mode: Int): Context {
        val configuration = Configuration(context.resources.configuration)
        configuration.uiMode = (configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or mode
        return context.createConfigurationContext(configuration)
    }

    private companion object {
        const val OPAQUE = 255
        val WEEKDAY_IDS = intArrayOf(
            R.id.month_weekday_0,
            R.id.month_weekday_1,
            R.id.month_weekday_2,
            R.id.month_weekday_3,
            R.id.month_weekday_4,
            R.id.month_weekday_5,
            R.id.month_weekday_6,
        )
        val WEEK_IDS = intArrayOf(
            R.id.month_week_0,
            R.id.month_week_1,
            R.id.month_week_2,
            R.id.month_week_3,
            R.id.month_week_4,
            R.id.month_week_5,
        )
        val MARK_IDS = listOf(R.id.month_day_mark_0, R.id.month_day_mark_1, R.id.month_day_mark_2)
    }
}

private fun MarkColors.of(mark: WidgetMark): ColorProvider = when (mark) {
    WidgetMark.EVENT -> event
    WidgetMark.DEVICE -> device
    WidgetMark.REMINDER -> reminder
}

/**
 * The sizes of what is written in a day that has a [tile]: parts of its height, as on the calendar, whatever the size of
 * the phone's text, so that nothing is cut, and no wider than it. Where the two dates of a day do not fit, the main one
 * stays.
 *
 * @param widest how wide the widest main date is for each unit of its size ("כ״ט" is wider than "29").
 */
internal class DayTexts(tile: DpSize, both: Boolean, widest: Float) {
    val showOther = both && tile.height >= LOWEST_FOR_BOTH
    val main: Dp = minOf(tile.height * (if (showOther) MAIN else ALONE), tile.width * ACROSS / widest)
        .coerceIn(9.dp, 19.dp)
    val other: Dp = (tile.height * OTHER).coerceIn(7.5.dp, 13.dp)
    val weekday: Dp = 11.dp

    private companion object {
        val LOWEST_FOR_BOTH = 28.dp
        const val MAIN = 0.37f
        const val OTHER = 0.25f
        const val ALONE = 0.48f

        /** Of the width of a day, so that the dates of two days do not touch. */
        const val ACROSS = 0.88f
    }
}

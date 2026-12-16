package io.github.efrul.ozersheli.platform

import android.annotation.SuppressLint
import android.icu.text.SimpleDateFormat
import android.icu.util.ULocale
import androidx.annotation.StringRes
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.widgets.hebrewdate.HebrewDayInfo
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Date

/**
 * Dates as the dashboard shows them (docs/design/screens.md §1): "יום רביעי, 16 בדצמבר" and "ו׳ בטבת תשפ״ז".
 * The Hebrew date comes from ICU here; `core:builtins` (KosherJava) adds the parsha and holidays later.
 */
object HebrewDates {
    private val locale = HebrewLocale.locale
    private val header = DateTimeFormatter.ofPattern("EEEE, d בMMMM", locale)
    private val dayMonth = DateTimeFormatter.ofPattern("d בMMMM", locale)
    private val weekday = DateTimeFormatter.ofPattern("EEEE", locale)
    private val time = DateTimeFormatter.ofPattern("HH:mm", locale)

    /** "יום רביעי, 16 בדצמבר". */
    fun gregorianHeader(date: LocalDate): String = header.format(date)

    /** "16 בדצמבר". */
    fun dayMonth(date: LocalDate): String = dayMonth.format(date)

    /** "יום רביעי". */
    fun weekday(date: LocalDate): String = weekday.format(date)

    /** "08:00" (24-hour clock, as in Israel). */
    fun time(value: LocalTime): String = time.format(value)

    /** "ו׳ בטבת תשפ״ז". Hebrew numerals, the year without the thousands. */
    // A fixed Hebrew-calendar pattern with an explicit ICU locale, not a device date format.
    @SuppressLint("SimpleDateFormat")
    fun hebrewDate(date: LocalDate, zone: ZoneId = ZoneId.systemDefault()): String {
        val format = SimpleDateFormat("d בMMMM y", HEBREW_CALENDAR)
        val instant = date.atTime(12, 0).atZone(zone).toInstant()
        // ICU writes the year with its thousands ("ה׳תשפ״ז"); everyday use drops them. A day "ה׳" has a space after it.
        return format.format(Date.from(instant)).replace(YEAR_THOUSANDS, "")
    }

    private val YEAR_THOUSANDS = Regex("ה׳(?=[\u05D0-\u05EA])")

    /**
     * [date] for the Hebrew date widget: the day, month and year of the Hebrew calendar ("ו׳", "טבת", "תשפ״ז").
     * The parsha, holidays, candle lighting and zmanim stay null until `core:builtins` (KosherJava) is wired.
     */
    @SuppressLint("SimpleDateFormat")
    fun dayInfo(date: LocalDate, zone: ZoneId = ZoneId.systemDefault()): HebrewDayInfo {
        val instant = Date.from(date.atTime(12, 0).atZone(zone).toInstant())
        fun part(pattern: String) = SimpleDateFormat(pattern, HEBREW_CALENDAR).format(instant)
        return HebrewDayInfo(
            date = date,
            day = part("d"),
            month = part("MMMM"),
            year = part("y").replace(YEAR_THOUSANDS, ""),
        )
    }

    private val HEBREW_CALENDAR = ULocale("he_IL@calendar=hebrew;numbers=hebr")

    /**
     * A short relative time for lists of reminders: "20:00" today, "מחר 06:30", "יום שישי 09:00" this week,
     * otherwise "18 בדצמבר 09:00".
     */
    fun relative(at: LocalDateTime, now: LocalDateTime, tomorrowWord: String): String {
        val days = java.time.temporal.ChronoUnit.DAYS.between(now.toLocalDate(), at.toLocalDate())
        val clock = time(at.toLocalTime())
        return when {
            days == 0L -> clock
            days == 1L -> "$tomorrowWord $clock"
            days in 2..6 -> "${weekday(at.toLocalDate())} $clock"
            else -> "${dayMonth(at.toLocalDate())} $clock"
        }
    }

    /** "בוקר טוב" … "לילה טוב" by the hour. */
    @StringRes
    fun greeting(time: LocalTime): Int = when (time.hour) {
        in 5..11 -> R.string.greeting_morning
        in 12..16 -> R.string.greeting_noon
        in 17..20 -> R.string.greeting_evening
        else -> R.string.greeting_night
    }
}

package io.github.efrul.ozersheli.platform

import android.annotation.SuppressLint
import android.icu.text.SimpleDateFormat
import android.icu.util.ULocale
import androidx.annotation.StringRes
import io.github.efrul.ozersheli.R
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
        val format = SimpleDateFormat("d בMMMM y", ULocale("he_IL@calendar=hebrew;numbers=hebr"))
        val instant = date.atTime(12, 0).atZone(zone).toInstant()
        // ICU writes the year with its thousands ("ה׳תשפ״ז"); everyday use drops them. A day "ה׳" has a space after it.
        return format.format(Date.from(instant)).replace(YEAR_THOUSANDS, "")
    }

    private val YEAR_THOUSANDS = Regex("ה׳(?=[\u05D0-\u05EA])")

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

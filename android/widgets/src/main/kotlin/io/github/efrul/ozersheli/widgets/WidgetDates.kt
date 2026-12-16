package io.github.efrul.ozersheli.widgets

import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/** Gregorian dates and times as the widgets write them, in Hebrew, like the app (docs/design/screens.md §1). */
internal object WidgetDates {
    private val locale: Locale = Locale.forLanguageTag("he-IL")
    private val time = DateTimeFormatter.ofPattern("HH:mm", locale)
    private val weekday = DateTimeFormatter.ofPattern("EEEE", locale)
    private val dayMonth = DateTimeFormatter.ofPattern("d בMMMM", locale)
    private val numeric = DateTimeFormatter.ofPattern("d.M", locale)

    /** "08:00" (24-hour clock, as in Israel). */
    fun time(value: LocalTime): String = time.format(value)

    /** "יום רביעי". */
    fun weekday(date: LocalDate): String = weekday.format(date)

    /** "רביעי", for tight places. */
    fun shortWeekday(date: LocalDate): String = weekday(date).removePrefix("יום ").trim()

    /** "16 בדצמבר". */
    fun dayMonth(date: LocalDate): String = dayMonth.format(date)

    /** "16.12". */
    fun numeric(date: LocalDate): String = numeric.format(date)

    /**
     * The day of [date] next to a time, seen from [today]: null for today, [tomorrow] or [yesterday], the weekday
     * within the coming week ("יום שישי"), otherwise "24.12".
     */
    fun day(date: LocalDate, today: LocalDate, tomorrow: String, yesterday: String): String? =
        when (ChronoUnit.DAYS.between(today, date)) {
            0L -> null
            1L -> tomorrow
            -1L -> yesterday
            in 2L..6L -> weekday(date)
            else -> numeric(date)
        }
}

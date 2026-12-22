package io.github.efrul.ozersheli.platform

import android.annotation.SuppressLint
import android.icu.text.SimpleDateFormat
import android.icu.util.ULocale
import androidx.annotation.StringRes
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.builtins.DayZmanim
import io.github.efrul.ozersheli.builtins.ZmanimPlace
import io.github.efrul.ozersheli.builtins.ZmanimPlaces
import io.github.efrul.ozersheli.widgets.hebrewdate.HebrewDayInfo
import io.github.efrul.ozersheli.widgets.hebrewdate.Zman
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Date
import io.github.efrul.ozersheli.builtins.HebrewDates as KosherDates

/**
 * Dates as the dashboard shows them (docs/design/screens.md §1): "יום רביעי, 16 בדצמבר" and "ו׳ בטבת תשפ״ז · פרשת
 * ויגש". The Hebrew date comes from ICU; the parsha, holidays and zmanim from `core:builtins` (KosherJava), at the city
 * chosen in settings (Jerusalem by default).
 */
object HebrewDates {
    private val locale = HebrewLocale.locale
    private val header = DateTimeFormatter.ofPattern("EEEE, d בMMMM", locale)
    private val dayMonth = DateTimeFormatter.ofPattern("d בMMMM", locale)
    private val month = DateTimeFormatter.ofPattern("LLLL", locale)
    private val weekday = DateTimeFormatter.ofPattern("EEEE", locale)
    private val time = DateTimeFormatter.ofPattern("HH:mm", locale)

    /** "יום רביעי, 16 בדצמבר". */
    fun gregorianHeader(date: LocalDate): String = header.format(date)

    /** "16 בדצמבר". */
    fun dayMonth(date: LocalDate): String = dayMonth.format(date)

    /** "דצמבר". */
    fun month(date: LocalDate): String = month.format(date)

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
     * The day of [now] for the Hebrew date widget and the dashboard: the Hebrew date in parts from ICU ("ו׳", "טבת",
     * "תשפ״ז"), and from `core:builtins` at [place] this week's parsha (next week's once Shabbat is out), the day's
     * holiday, the next candle lighting in the coming week, and the next zman: the end of Shabbat or a holiday while in
     * it, else the day's next sunrise, midday, sunset or nightfall. [now] and the times are in [zone], the device's.
     *
     * The Hebrew day begins at sunset at [place]: from then on the Hebrew date and the holiday are the next day's, and
     * [HebrewDayInfo.evening] says so.
     */
    @SuppressLint("SimpleDateFormat")
    fun dayInfo(
        now: LocalDateTime,
        zone: ZoneId = ZoneId.systemDefault(),
        place: ZmanimPlace = ZmanimPlaces.JERUSALEM,
    ): HebrewDayInfo {
        val date = now.toLocalDate()
        // KosherJava works in the place's time zone; the widget shows the device's.
        val there = now.atZone(zone).withZoneSameInstant(place.zone).toLocalDateTime()
        fun here(at: LocalDateTime) = at.atZone(place.zone).withZoneSameInstant(zone).toLocalDateTime()
        val hebrewDay = DayZmanim.hebrewDay(there, place)
        val instant = Date.from(hebrewDay.atTime(12, 0).atZone(zone).toInstant())
        fun part(pattern: String) = SimpleDateFormat(pattern, HEBREW_CALENDAR).format(instant)
        val calendar = KosherDates(place.inIsrael)
        val havdalah = DayZmanim.havdalah(there, place)
        val shabbatOut = date.dayOfWeek == DayOfWeek.SATURDAY && havdalah == null
        val zman = havdalah ?: DayZmanim.next(there, place)
        return HebrewDayInfo(
            date = date,
            day = part("d"),
            month = part("MMMM"),
            year = part("y").replace(YEAR_THOUSANDS, ""),
            parsha = calendar.parsha(if (shabbatOut) date.plusDays(1) else date),
            holiday = calendar.holiday(hebrewDay),
            candleLighting = DayZmanim.nextCandleLighting(there, place)?.let(::here),
            nextZman = zman?.let { Zman(it.name, here(it.at)) },
            evening = hebrewDay != there.toLocalDate(),
            turnsAt = DayZmanim.nextSunset(there, place)?.let(::here),
        )
    }

    /**
     * The dashboard's Hebrew line: "ו׳ בטבת תשפ״ז · פרשת ויגש", with the holiday in place of the parsha on one, and
     * after sunset "ליל ז׳ בטבת תשפ״ז", since the Gregorian date above it is still the day's.
     */
    fun hebrewHeader(day: HebrewDayInfo): String {
        val date = if (day.evening) "ליל ${day.full}" else day.full
        return listOfNotNull(date, day.holiday ?: day.parsha?.let { "פרשת $it" }).joinToString(" · ")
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

    /**
     * The day of [date] as "הבא בתור" writes it under the time: "היום", "מחר", "אתמול", "יום שישי" this week, otherwise
     * "18 בדצמבר".
     */
    fun dayWord(date: LocalDate, today: LocalDate, words: DayWords): String {
        val days = java.time.temporal.ChronoUnit.DAYS.between(today, date)
        return when {
            days == 0L -> words.today
            days == 1L -> words.tomorrow
            days == -1L -> words.yesterday
            days in 2..6 -> weekday(date)
            else -> dayMonth(date)
        }
    }

    /** The words of [dayWord], from the app's strings. */
    data class DayWords(val today: String, val tomorrow: String, val yesterday: String)

    /** "בוקר טוב" … "לילה טוב" by the hour. */
    @StringRes
    fun greeting(time: LocalTime): Int = when (time.hour) {
        in 5..11 -> R.string.greeting_morning
        in 12..16 -> R.string.greeting_noon
        in 17..20 -> R.string.greeting_evening
        else -> R.string.greeting_night
    }
}

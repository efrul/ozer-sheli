package io.github.efrul.ozersheli.builtins

import com.kosherjava.zmanim.hebrewcalendar.JewishCalendar
import com.kosherjava.zmanim.hebrewcalendar.JewishDate
import com.kosherjava.zmanim.hebrewcalendar.TefilaRules
import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import io.github.efrul.ozersheli.engine.HebrewText
import io.github.efrul.ozersheli.engine.Values
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * `hebcal.prayer { part, date }` → `said` and `text`: whether a [part] of the prayers is said on a day (today by default):
 * `tachanun`, `hallel`, `yaale` ("יעלה ויבוא"), `rain` ("משיב הרוח", "ותן טל ומטר", and until when) or `all`: Tachanun,
 * the rain, and whichever of the others is said, with "על הניסים". By KosherJava's
 * rules for [place]'s calendar, in Israel or abroad. Where communities differ (Tachanun in the week after Shavuot, Hallel
 * on Independence Day) it says that they do, and `said` is null.
 */
class HebcalPrayer(private val place: suspend () -> ZmanimPlace = { ZmanimPlaces.JERUSALEM }) : Builtin {
    override val id: String = "hebcal.prayer"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult = guarded {
        val today = context.now.toLocalDate()
        val date = Args.date(args, "date", context.now) ?: today
        val where = place()
        val dates = HebrewDates(where.inIsrael)
        val day = HebrewText.relativeDay(date, today)
        val why = dates.holiday(date)?.let { " ($it)" }.orEmpty()
        val (said, text) = when (val part = Args.requireText(args, "part")) {
            "tachanun" -> tachanun(dates.calendar(date), day, why)

            "hallel" -> hallel(dates.calendar(date), day, why)

            "yaale" -> rules.isYaalehVeyavoRecited(dates.calendar(date)).let {
                it to answer(day, it, "יעלה ויבוא", why)
            }

            "rain" -> null to rain(where, dates, date, day)

            "all" -> null to all(dates.calendar(date), day, why, rain(where, dates, date, ""))

            else -> throw ArgumentException("unknown part '$part'")
        }
        BuiltinResult(data = mapOf("said" to said, "text" to text, "date" to date.toString()))
    }

    private fun tachanun(day: JewishCalendar, label: String, why: String): Pair<Boolean?, String> {
        val morning = most.isTachanunRecitedShacharis(day)
        if (morning != fewest.isTachanunRecitedShacharis(day)) {
            return null to "$label יש מנהגים שונים: יש קהילות שאומרות תחנון, ויש שלא."
        }
        if (!morning) return false to answer(label, false, "תחנון", why)
        val afternoon = rules.isTachanunRecitedMincha(day)
        return true to if (afternoon) answer(label, true, "תחנון", why) else "$label אומרים תחנון בשחרית, ולא במנחה."
    }

    private fun hallel(day: JewishCalendar, label: String, why: String): Pair<Boolean?, String> {
        day.isUseModernHolidays = true
        val modern =
            day.yomTovIndex == JewishCalendar.YOM_HAATZMAUT || day.yomTovIndex == JewishCalendar.YOM_YERUSHALAYIM
        day.isUseModernHolidays = false
        return when {
            modern -> null to "$label יש מנהגים שונים: יש קהילות שאומרות הלל, ויש שלא."
            rules.isHallelShalemRecited(day) -> true to answer(label, true, "הלל שלם", why)
            rules.isHallelRecited(day) -> true to answer(label, true, "חצי הלל", why)
            else -> false to answer(label, false, "הלל", why)
        }
    }

    /** Hallel and the like are told of only on a day that they may be said on, and the day is named once. */
    private fun all(day: JewishCalendar, label: String, why: String, rain: String): String = listOfNotNull(
        tachanun(day, label, why).second,
        hallel(day, "", "").takeIf { it.first != false }?.second,
        answer("", true, "יעלה ויבוא", "").takeIf { rules.isYaalehVeyavoRecited(day) },
        answer("", true, "על הניסים", "").takeIf { rules.isAlHanissimRecited(day) },
        rain,
    ).joinToString("\n") { it.trim() }

    private fun answer(label: String, said: Boolean, what: String, why: String): String =
        "$label ${if (said) "אומרים" else "לא אומרים"} $what$why."

    /** What is said in the second blessing and in the blessing of the years, each with when it changes. */
    private fun rain(place: ZmanimPlace, dates: HebrewDates, date: LocalDate, label: String): String {
        val day = dates.calendar(date)
        val praise = if (rules.isMoridHatalRecited(day)) {
            "\"מוריד הטל\", עד מוסף של שמיני עצרת"
        } else {
            "\"משיב הרוח ומוריד הגשם\", עד מוסף של א׳ בפסח"
        }
        val request = if (rules.isVeseinTalUmatarRecited(day)) {
            "\"ותן טל ומטר לברכה\", עד ערב פסח"
        } else {
            val eve = generateSequence(date) { it.plusDays(1) }.take(DAYS_IN_LEAP_YEAR)
                .first { rules.isVeseinTalUmatarStartingTonight(dates.calendar(it)) }
            // In Israel it goes by the Hebrew date, and abroad by the sun.
            val from = if (place.inIsrael) {
                dates.format(
                    eve.plusDays(1),
                    withYear = false,
                )
            } else {
                HebrewText.date(eve.plusDays(1))
            }
            "\"ותן ברכה\", ו\"ותן טל ומטר\" מתחיל בליל $from"
        }
        return "$label אומרים $praise. בברכת השנים: $request."
    }

    private companion object {
        const val DAYS_IN_LEAP_YEAR = 390
        val rules = TefilaRules()

        /** Whoever says Tachanun on each of the days that communities differ on, and whoever leaves it out on all. */
        val most = tachanun(said = true)
        val fewest = tachanun(said = false)

        private fun tachanun(said: Boolean) = TefilaRules().apply {
            isTachanunRecitedWeekOfPurim = said
            isTachanunRecitedWeekOfHod = said
            isTachanunRecitedEndOfTishrei = said
            isTachanunRecitedWeekAfterShavuos = said
            isTachanunRecited13SivanOutOfIsrael = said
            isTachanunRecitedPesachSheni = said
            isTachanunRecited15IyarOutOfIsrael = said
            isTachanunRecitedMinchaErevLagBaomer = said
            isTachanunRecitedShivasYemeiHamiluim = said
        }
    }
}

/**
 * `hebcal.month { what }` → `text` and `date`, about the moon and the year, from today on: `molad` of the coming month as
 * it is announced ("יום שישי, 8 בינואר, 14:23 ו-5 חלקים"), `levana`, the times to bless the moon, `mevarchim`, the next
 * Shabbat that blesses a month, with its Rosh Chodesh and molad, `tekufa`, the next one (by Shmuel), `leap`, whether the
 * year has two Adars, and `shmita`, the next one.
 */
class HebcalMonth(private val dates: HebrewDates = HebrewDates()) : Builtin {
    override val id: String = "hebcal.month"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult = guarded {
        val today = context.now.toLocalDate()
        val (date, text) = when (val what = Args.requireText(args, "what")) {
            "molad" -> nextMonth(today).let { it to "המולד של ${dates.month(it)}: ${molad(it)}." }
            "levana" -> levana(context)
            "mevarchim" -> mevarchim(today)
            "tekufa" -> tekufa(context)
            "leap" -> today to leap(dates.calendar(today).jewishYear)
            "shmita" -> today to shmita(dates.calendar(today).jewishYear)
            else -> throw ArgumentException("unknown question '$what'")
        }
        BuiltinResult(data = mapOf("text" to text, "date" to date.toString()))
    }

    /** The first day of the Hebrew month after the one of [date]. */
    private fun nextMonth(date: LocalDate): LocalDate =
        generateSequence(date.plusDays(1)) { it.plusDays(1) }.first { dates.calendar(it).jewishDayOfMonth == 1 }

    private fun molad(first: LocalDate): String {
        val molad = dates.calendar(first).molad
        val time = "%02d:%02d".format(molad.moladHours, molad.moladMinutes)
        val parts = when (molad.moladChalakim) {
            0 -> ""
            1 -> " וחלק אחד"
            else -> " ו-${molad.moladChalakim} חלקים"
        }
        return "${day(molad.localDate)}, $time$parts"
    }

    private fun levana(context: BuiltinContext): Pair<LocalDate, String> {
        fun at(instant: Instant) = LocalDateTime.ofInstant(instant, context.zone)
        val today = context.now.toLocalDate()
        val month = listOf(today, nextMonth(today)).first {
            at(dates.calendar(it).sofZmanKidushLevana15Days).isAfter(context.now)
        }
        val moon = dates.calendar(month)
        fun said(instant: Instant) = at(instant).let { "${day(it.toLocalDate())} ב-${Values.hm(it.toLocalTime())}" }
        val from = at(moon.tchilasZmanKidushLevana3Days).toLocalDate()
        return from to
            "ברכת הלבנה של ${dates.month(
                month,
            )}: שלושה ימים אחרי המולד, מ${said(moon.tchilasZmanKidushLevana3Days)}. " +
            "שבעה ימים, מ${said(moon.tchilasZmanKidushLevana7Days)}. " +
            "עד ${said(moon.sofZmanKidushLevanaBetweenMoldos)}, ויש מאריכים עד ${said(moon.sofZmanKidushLevana15Days)}."
    }

    private fun mevarchim(today: LocalDate): Pair<LocalDate, String> {
        val shabbat = generateSequence(today) { it.plusDays(1) }.first { dates.calendar(it).isShabbosMevorchim }
        val first = nextMonth(shabbat)
        val month = dates.month(first)
        // The 30th of the month before is a day of Rosh Chodesh too.
        val eve = first.minusDays(1).takeIf { dates.calendar(it).isRoshChodesh }
        val days = if (eve == null) day(first) else "${day(eve)}, ו${day(first)}"
        return shabbat to
            "מברכים את חודש $month ב${day(shabbat).removePrefix("יום ")}. ראש חודש: $days. המולד: ${molad(first)}."
    }

    private fun tekufa(context: BuiltinContext): Pair<LocalDate, String> {
        val zone = context.zone
        val at = generateSequence(context.now.toLocalDate()) { it.plusDays(1) }.take(MOST_DAYS_TO_TEKUFA)
            .firstNotNullOf { day ->
                dates.calendar(day).getTekufaAsInstant(false)?.let { LocalDateTime.ofInstant(it, zone) }
                    ?.takeIf { it.isAfter(context.now) }
            }
        val name = when (at.monthValue) {
            in 3..5 -> "ניסן"
            in 6..8 -> "תמוז"
            in 9..11 -> "תשרי"
            else -> "טבת"
        }
        return at.toLocalDate() to "תקופת $name: ${day(at.toLocalDate())} ב-${Values.hm(at.toLocalTime())}."
    }

    private fun leap(year: Int): String {
        val next = generateSequence(year + 1) { it + 1 }.first { JewishDate.isJewishLeapYear(it) }
        val more = "השנה המעוברת הבאה: ${dates.year(next)}."
        return if (JewishDate.isJewishLeapYear(year)) {
            "${dates.year(year)} היא שנה מעוברת, עם שני חודשי אדר. $more"
        } else {
            "${dates.year(year)} היא לא שנה מעוברת. $more"
        }
    }

    private fun shmita(year: Int): String {
        val inCycle = year % SHMITA
        if (inCycle == 0) return "${dates.year(year)} היא שנת שמיטה. השמיטה הבאה: ${dates.year(year + SHMITA)}."
        return "${dates.year(
            year,
        )} היא השנה ה-$inCycle לשמיטה. שנת השמיטה הבאה: ${dates.year(year - inCycle + SHMITA)}."
    }

    private fun day(date: LocalDate): String = "יום ${HebrewText.weekday(date)}, ${HebrewText.date(date)}"

    private companion object {
        const val SHMITA = 7
        const val MOST_DAYS_TO_TEKUFA = 100
    }
}

package io.github.efrul.ozersheli.builtins

import com.kosherjava.zmanim.hebrewcalendar.JewishCalendar
import com.kosherjava.zmanim.hebrewcalendar.YomiCalculator
import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import io.github.efrul.ozersheli.engine.HebrewDateFormatter
import io.github.efrul.ozersheli.engine.HebrewText
import io.github.efrul.ozersheli.engine.Values
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import com.kosherjava.zmanim.hebrewcalendar.HebrewDateFormatter as KosherFormatter

/**
 * Hebrew dates with KosherJava, in Hebrew letters with geresh and gershayim: `ו׳ בטבת תשפ״ז`. Holidays follow the
 * Land of Israel calendar unless [inIsrael] is false.
 */
class HebrewDates(private val inIsrael: Boolean = true) : HebrewDateFormatter {
    /** `ו׳ בטבת`, or `ו׳ בטבת תשפ״ז` [withYear]. */
    override fun format(date: LocalDate, withYear: Boolean): String {
        val calendar = calendar(date)
        val day = formatter.formatHebrewNumber(calendar.jewishDayOfMonth)
        val month = formatter.formatMonth(calendar)
        val base = "$day ב$month"
        return if (withYear) "$base ${year(calendar.jewishYear)}" else base
    }

    /** The Hebrew month of [date]: `טבת`, `אדר א׳`. */
    fun month(date: LocalDate): String = formatter.formatMonth(calendar(date))

    /** `תשפ״ז` for 5787. */
    fun year(year: Int): String = formatter.formatHebrewNumber(year)

    fun number(n: Int): String = formatter.formatHebrewNumber(n)

    fun calendar(date: LocalDate): JewishCalendar = JewishCalendar(date).also { it.setInIsrael(inIsrael) }

    /**
     * The Torah portion of the week: the one read on the Shabbat on or after [date] (`ויגש`). When that Shabbat is a
     * holiday with its own reading, the next regular portion.
     */
    fun parsha(date: LocalDate): String? {
        var shabbat = date.plusDays((6L - date.dayOfWeek.value % 7 + 7) % 7)
        repeat(MAX_WEEKS) {
            val parshah = calendar(shabbat).parshah
            if (parshah != JewishCalendar.Parshah.NONE) return formatter.formatParshah(parshah)
            shabbat = shabbat.plusWeeks(1)
        }
        return null
    }

    /**
     * What is read on the Shabbat on or after [date]: its portion, or on a holiday that has a reading of its own that
     * one, and the next portion ("הקריאה של חול המועד פסח. הפרשה הבאה: אחרי מות").
     */
    fun parshaOn(date: LocalDate): String? {
        val shabbat = date.plusDays((6L - date.dayOfWeek.value % 7 + 7) % 7)
        val next = parsha(shabbat) ?: return null
        if (calendar(shabbat).parshah != JewishCalendar.Parshah.NONE) return next
        return "הקריאה של ${holiday(shabbat) ?: "החג"}. הפרשה הבאה: $next"
    }

    /** The holiday, fast day or Rosh Chodesh of [date] (`חנוכה`, `ראש חודש טבת`), or null. */
    fun holiday(date: LocalDate): String? {
        val calendar = calendar(date)
        val yomTov = formatter.formatYomTov(calendar).takeIf { it.isNotBlank() }
        val roshChodesh = if (calendar.isRoshChodesh) {
            formatter.formatRoshChodesh(calendar).takeIf {
                it.isNotBlank()
            }
        } else {
            null
        }
        return listOfNotNull(yomTov, roshChodesh).distinct().joinToString(", ").ifEmpty { null }
    }

    /** The day of the Omer (1–49), or null outside the Omer. */
    fun omer(date: LocalDate): Int? = calendar(date).dayOfOmer.takeIf { it > 0 }

    /** The Daf Yomi (Bavli) of [date]: `ערכין כ״ט`. */
    fun dafYomi(date: LocalDate): String? =
        runCatching { formatter.formatDafYomiBavli(YomiCalculator.getDafYomiBavli(calendar(date))) }.getOrNull()

    /** Every field of `hebcal.today` and `hebcal.convert` for [date]. */
    fun describe(date: LocalDate): Map<String, Any?> {
        val calendar = calendar(date)
        val hebrew = format(date, withYear = true)
        val holiday = holiday(date)
        return linkedMapOf(
            "hebrew" to hebrew,
            "text" to listOfNotNull(hebrew, holiday).joinToString(", "),
            "short" to format(date, withYear = false),
            "day" to calendar.jewishDayOfMonth.toLong(),
            "dayHebrew" to number(calendar.jewishDayOfMonth),
            "month" to formatter.formatMonth(calendar),
            "year" to calendar.jewishYear.toLong(),
            "yearHebrew" to year(calendar.jewishYear),
            "weekday" to HebrewText.weekday(date),
            "date" to date.toString(),
            "parsha" to parsha(date),
            "holiday" to holiday,
            "omer" to omer(date)?.toLong(),
            "dafYomi" to dafYomi(date),
        )
    }

    private companion object {
        const val MAX_WEEKS = 4

        /**
         * One for all: each new one reads the names of the months and the portions again, and the zmanim of a day make
         * about fifteen [HebrewDates]. It changes only by its setters, so any thread may use it.
         */
        val formatter = KosherFormatter().apply {
            isHebrewFormat = true
            isUseGershGershayim = true
        }
    }
}

/**
 * `hebcal.today {}` → `hebrew` ("ו׳ בטבת תשפ״ז"), `text` (with the day's holiday or Rosh Chodesh: "כ״ה בכסלו תשפ״ז,
 * חנוכה"), `parsha`, `holiday`, `omer`, `dafYomi`, `weekday` and the date parts, all of today's date.
 *
 * From sunset at [place] (the city chosen in settings; Jerusalem by default) the next Hebrew day has begun: `evening`
 * is true, `tonight` and `tonightHoliday` describe it, and `text` says it ("ו׳ בטבת תשפ״ז, ומהשקיעה כבר ז׳ בטבת").
 * Once Shabbat is out, `parsha` is the coming week's, as on the Hebrew date widget. Holidays and the parsha follow the
 * place's calendar, in Israel or abroad.
 */
class HebcalToday(private val place: suspend () -> ZmanimPlace = { ZmanimPlaces.JERUSALEM }) : Builtin {
    override val id: String = "hebcal.today"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val where = place()
        val dates = HebrewDates(where.inIsrael)
        val now = context.now
        val today = now.toLocalDate()
        val data = dates.describe(today).toMutableMap()
        if (today.dayOfWeek == DayOfWeek.SATURDAY && DayZmanim.havdalah(now, where) == null) {
            data["parsha"] = dates.parsha(today.plusDays(1))
        }
        val tonight = DayZmanim.hebrewDay(now, where)
        data["evening"] = tonight != today
        if (tonight != today) {
            val newYear = dates.calendar(tonight).jewishYear != dates.calendar(today).jewishYear
            val holiday = dates.holiday(tonight)
            data["tonight"] = dates.format(tonight, withYear = true)
            data["tonightHoliday"] = holiday
            val next = listOfNotNull(dates.format(tonight, withYear = newYear), holiday).joinToString(", ")
            data["text"] = "${data["text"]}, ומהשקיעה כבר $next"
        }
        return BuiltinResult(data = data)
    }
}

/**
 * `hebcal.convert { date }` → `hebrew` and the other fields of `hebcal.today` for that date, and `parshaText`, what is
 * read on its Shabbat ([HebrewDates.parshaOn]): `parsha` is the week's, and skips a holiday.
 */
class HebcalConvert(private val dates: HebrewDates = HebrewDates()) : Builtin {
    override val id: String = "hebcal.convert"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult = guarded {
        val date = Args.date(args, "date", context.now) ?: context.now.toLocalDate()
        BuiltinResult(data = dates.describe(date) + ("parshaText" to dates.parshaOn(date)))
    }
}

/**
 * `hebcal.next { event }` → `date`, `daysLeft`, `text` ("עוד 12 ימים"), `name`, `hebrew`, `weekday`. [event] is
 * `shabbat`, `rosh_chodesh`, `holiday` (the next holiday of any kind), a holiday by id or Hebrew name (`chanukah`,
 * "פסח"), a day of a Hebrew month: "23 shvat", "כ״ג בשבט", "ג׳ תמוז" (its `name` is then the date, "כ״ג בשבט"), or a
 * date as the date slot gives it, `2027-01-05` (its `name` is its Hebrew date; a date that has passed fails), or a
 * [Parsha] by its id: the Shabbat it is read on.
 * Today counts: during Chanukah, the next Chanukah is today. With `back` it is the last one before today, and its last
 * day: "לפני 16 ימים" after Chanukah.
 */
class HebcalNext(private val dates: HebrewDates = HebrewDates()) : Builtin {
    override val id: String = "hebcal.next"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult = guarded {
        val event = Args.requireText(args, "event")
        val today = context.now.toLocalDate()
        val back = Values.truthy(args["back"])
        // A date the date slot already read ("כ״ו בטבת", "5 בינואר"): count the days to it, however far.
        val exact = runCatching { LocalDate.parse(event.trim()) }.getOrNull()
        val date = if (exact != null) {
            exact.takeIf { !it.isBefore(today) } ?: throw ArgumentException("'$event' has passed")
        } else {
            Events.day(event, today, dates, back)
        }
        val days = ChronoUnit.DAYS.between(today, date)
        BuiltinResult(
            data = mapOf(
                "date" to date.toString(),
                "daysLeft" to days,
                "text" to DayCounts.text(days),
                // "The next holiday" names the day it found, a day of a month is its date, and a named event keeps
                // its own name.
                "name" to when {
                    exact != null -> dates.format(date, withYear = date.isAfter(today.plusYears(1)))

                    Events.isDayOfMonth(event) -> dates.format(date, withYear = false)

                    else -> dates.holiday(date)?.takeIf { Events.isGeneric(event) }
                        // "ח׳ חנוכה" is the last day of the holiday, which was.
                        ?.let { if (back) it.replace(Regex("^[א-ח]׳ "), "") else it }
                        ?: Events.label(event)
                },
                "hebrew" to dates.format(date, withYear = true),
                "weekday" to HebrewText.weekday(date),
            ),
        )
    }
}

/** Calendar events that `hebcal.next` can look for. */
internal object Events {
    private typealias Test = (LocalDate, JewishCalendar) -> Boolean

    private fun yomTov(vararg indexes: Int): Test = { _, c -> c.yomTovIndex in indexes }

    private val shabbat: Test = { date, _ -> date.dayOfWeek == DayOfWeek.SATURDAY }
    private val roshChodesh: Test = { _, c -> c.isRoshChodesh }

    /** "The next holiday": the festivals people call חג, not fasts, eves or minor days. */
    private val holiday: Test = yomTov(
        JewishCalendar.ROSH_HASHANA, JewishCalendar.YOM_KIPPUR, JewishCalendar.SUCCOS,
        JewishCalendar.SHEMINI_ATZERES, JewishCalendar.SIMCHAS_TORAH, JewishCalendar.CHANUKAH, JewishCalendar.PURIM,
        JewishCalendar.PESACH, JewishCalendar.YOM_HAATZMAUT, JewishCalendar.SHAVUOS,
    )

    private val shviiShelPesach: Test = { _, c ->
        c.yomTovIndex == JewishCalendar.PESACH && c.jewishDayOfMonth == SHVII_SHEL_PESACH
    }

    private val BY_ID: Map<String, Pair<Test, String>> = linkedMapOf(
        "shabbat" to (shabbat to "שבת"),
        "rosh_chodesh" to (roshChodesh to "ראש חודש"),
        "holiday" to (holiday to "חג"),
        "rosh_hashana" to (yomTov(JewishCalendar.ROSH_HASHANA) to "ראש השנה"),
        "yom_kippur" to (yomTov(JewishCalendar.YOM_KIPPUR) to "יום כיפור"),
        "sukkot" to (yomTov(JewishCalendar.SUCCOS) to "סוכות"),
        "simchat_torah" to (yomTov(JewishCalendar.SIMCHAS_TORAH, JewishCalendar.SHEMINI_ATZERES) to "שמחת תורה"),
        "chanukah" to (yomTov(JewishCalendar.CHANUKAH) to "חנוכה"),
        "tu_bishvat" to (yomTov(JewishCalendar.TU_BESHVAT) to "ט״ו בשבט"),
        "purim" to (yomTov(JewishCalendar.PURIM) to "פורים"),
        "pesach" to (yomTov(JewishCalendar.PESACH) to "פסח"),
        "yom_hashoah" to (yomTov(JewishCalendar.YOM_HASHOAH) to "יום השואה"),
        "yom_hazikaron" to (yomTov(JewishCalendar.YOM_HAZIKARON) to "יום הזיכרון"),
        "yom_haatzmaut" to (yomTov(JewishCalendar.YOM_HAATZMAUT) to "יום העצמאות"),
        "lag_baomer" to (yomTov(JewishCalendar.LAG_BAOMER) to "ל״ג בעומר"),
        "yom_yerushalayim" to (yomTov(JewishCalendar.YOM_YERUSHALAYIM) to "יום ירושלים"),
        "shavuot" to (yomTov(JewishCalendar.SHAVUOS) to "שבועות"),
        "tisha_beav" to (yomTov(JewishCalendar.TISHA_BEAV) to "תשעה באב"),
        "tu_beav" to (yomTov(JewishCalendar.TU_BEAV) to "ט״ו באב"),
        "shvii_pesach" to (shviiShelPesach to "שביעי של פסח"),
    )

    private val NAMES: Map<String, String> = mapOf(
        "שבת" to "shabbat", "ראש חודש" to "rosh_chodesh", "חג" to "holiday", "חגים" to "holiday",
        "ראש השנה" to "rosh_hashana", "יום כיפור" to "yom_kippur", "יום הכיפורים" to "yom_kippur",
        "כיפור" to "yom_kippur", "סוכות" to "sukkot", "שמחת תורה" to "simchat_torah", "חנוכה" to "chanukah",
        "טו בשבט" to "tu_bishvat", "פורים" to "purim", "פסח" to "pesach", "יום השואה" to "yom_hashoah",
        "יום הזיכרון" to "yom_hazikaron", "יום הזכרון" to "yom_hazikaron", "יום העצמאות" to "yom_haatzmaut",
        "לג בעומר" to "lag_baomer", "יום ירושלים" to "yom_yerushalayim", "שבועות" to "shavuot",
        "תשעה באב" to "tisha_beav", "טו באב" to "tu_beav",
    ).mapKeys { (name, _) -> HebrewKeys.key(name) }

    /** The test for [event] (an id, a Hebrew name or a day of a Hebrew month), or null when it is unknown. */
    fun find(event: String): Test? = idOf(event)?.let { BY_ID.getValue(it).first }
        ?: Parsha.find(event)?.let { parsha -> { _, c -> parsha.isOn(c) } }
        ?: dayOfMonth(event)?.let { (day, month) -> { _, c -> c.jewishDayOfMonth == day && inMonth(month, c) } }

    /** True when [event] is a day of a Hebrew month ("23 shvat", "כ״ג בשבט") rather than a named event. */
    fun isDayOfMonth(event: String): Boolean = idOf(event) == null && dayOfMonth(event) != null

    /** Month ids, as the `hebrew_month` list of core.hebcal has them. */
    private val MONTH_IDS = setOf(
        "tishrei", "cheshvan", "kislev", "tevet", "shvat", "adar", "adar1", "adar2", "nisan", "iyar", "sivan",
        "tamuz", "av", "elul",
    )

    private val MONTH_NAMES: Map<String, String> = mapOf(
        "תשרי" to "tishrei", "חשון" to "cheshvan", "חשוון" to "cheshvan", "מרחשון" to "cheshvan",
        "מרחשוון" to "cheshvan", "מר חשוון" to "cheshvan", "כסלו" to "kislev", "כסליו" to "kislev", "טבת" to "tevet",
        "שבט" to "shvat", "אדר" to "adar", "אדר א" to "adar1", "אדר ראשון" to "adar1", "אדר ב" to "adar2",
        "אדר שני" to "adar2", "ניסן" to "nisan", "אייר" to "iyar", "איר" to "iyar", "סיון" to "sivan",
        "סיוון" to "sivan", "תמוז" to "tamuz", "אב" to "av", "מנחם אב" to "av", "אלול" to "elul",
    ).mapKeys { (name, _) -> HebrewKeys.key(name) }

    /** "23 shvat", "כ״ג בשבט", "ט״ו באב": the day (1–30) and the month id, or null. */
    private fun dayOfMonth(event: String): Pair<Int, String>? {
        val words = event.trim().split(Regex("\\s+"))
        if (words.size < 2) return null
        val day = dayNumber(words[0])?.takeIf { it in 1..MAX_DAY } ?: return null
        val rest = words.drop(1).joinToString(" ")
        val month = rest.lowercase().takeIf { it in MONTH_IDS } ?: monthOf(rest) ?: return null
        return day to month
    }

    private fun monthOf(name: String): String? {
        val key = HebrewKeys.key(name)
        return MONTH_NAMES[key] ?: key.takeIf { it.length > 2 && it[0] == 'ב' }?.let { MONTH_NAMES[it.substring(1)] }
    }

    /** "23", or a day in Hebrew letters with or without geresh and gershayim ("כ״ג", "כג", "ג׳"). */
    private fun dayNumber(word: String): Int? {
        word.toIntOrNull()?.let { return it }
        val letters = word.filter { it.isLetter() }
        if (letters.isEmpty() || letters.any { it !in Gematria.VALUES }) return null
        return letters.sumOf { Gematria.VALUES.getValue(it) }
    }

    /**
     * Whether [c] is in [month]. Adar in a leap year is Adar II, where Purim falls; "אדר א" is Adar I, and in a common
     * year both are the one Adar.
     */
    private fun inMonth(month: String, c: JewishCalendar): Boolean = c.jewishMonth == when (month) {
        "nisan" -> JewishCalendar.NISSAN
        "iyar" -> JewishCalendar.IYAR
        "sivan" -> JewishCalendar.SIVAN
        "tamuz" -> JewishCalendar.TAMMUZ
        "av" -> JewishCalendar.AV
        "elul" -> JewishCalendar.ELUL
        "tishrei" -> JewishCalendar.TISHREI
        "cheshvan" -> JewishCalendar.CHESHVAN
        "kislev" -> JewishCalendar.KISLEV
        "tevet" -> JewishCalendar.TEVES
        "shvat" -> JewishCalendar.SHEVAT
        "adar", "adar2" -> if (c.isJewishLeapYear) JewishCalendar.ADAR_II else JewishCalendar.ADAR
        "adar1" -> JewishCalendar.ADAR
        else -> return false
    }

    private const val MAX_DAY = 30
    private const val SHVII_SHEL_PESACH = 21

    /** The next day of [event] from [from] on, or with [back] the last one before it; within a year. */
    fun day(event: String, from: LocalDate, dates: HebrewDates, back: Boolean = false): LocalDate {
        val test = find(event) ?: throw ArgumentException("unknown event '$event'")
        val days = if (back) {
            generateSequence(from.minusDays(1)) {
                it.minusDays(1)
            }
        } else {
            generateSequence(from) { it.plusDays(1) }
        }
        // KosherJava has the days from Yom HaShoah to Yom Yerushalayim only when asked for: by their names, and not as
        // "the next holiday".
        val modern = !isGeneric(event)
        return days.take(MAX_DAYS).firstOrNull { day ->
            test(day, dates.calendar(day).also { it.isUseModernHolidays = modern })
        } ?: throw ArgumentException("no '$event' within a year")
    }

    /** A Hebrew year of thirteen months, and the days that a portion moves from year to year. */
    private const val MAX_DAYS = 400

    /** The Hebrew name of [event]. */
    fun label(event: String): String =
        idOf(event)?.let { BY_ID.getValue(it).second } ?: Parsha.find(event)?.label ?: event

    /** True for events that stand for several days with names of their own (any holiday, Rosh Chodesh). */
    fun isGeneric(event: String): Boolean = idOf(event) in GENERIC

    private val GENERIC = setOf("holiday", "rosh_chodesh")

    private fun idOf(event: String): String? {
        val id = event.trim().lowercase()
        if (id in BY_ID) return id
        return NAMES[HebrewKeys.key(event)]
    }
}

/**
 * `hebcal.omer {}` → `day` (1–49), `text` ("היום 23 לעומר, שהם שלושה שבועות ושני ימים"), `hebrew` ("כ״ג בעומר") and
 * `evening`. From sunset at [place] it is the count of the coming night ("הערב סופרים 24 לעומר, …"), since the Hebrew
 * day begins in the evening. Fails outside the Omer.
 */
class HebcalOmer(private val place: suspend () -> ZmanimPlace = { ZmanimPlaces.JERUSALEM }) : Builtin {
    override val id: String = "hebcal.omer"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult = guarded {
        val where = place()
        val dates = HebrewDates(where.inIsrael)
        val day = DayZmanim.hebrewDay(context.now, where)
        val evening = day != context.now.toLocalDate()
        val omer = dates.omer(day) ?: throw ArgumentException("not in the omer")
        val count = if (omer == 1) "יום אחד" else "$omer"
        val text = (if (evening) "הערב סופרים" else "היום") + " $count לעומר" + OmerWords.weeks(omer)
        BuiltinResult(
            data = mapOf(
                "day" to omer.toLong(),
                "text" to text,
                "hebrew" to "${dates.number(omer)} בעומר",
                "evening" to evening,
            ),
        )
    }
}

/** The weeks and days of an Omer count, as in the blessing: ", שהם שלושה שבועות ושני ימים". */
internal object OmerWords {
    private val WEEKS = listOf(
        "",
        "שבוע אחד",
        "שני שבועות",
        "שלושה שבועות",
        "ארבעה שבועות",
        "חמישה שבועות",
        "שישה שבועות",
        "שבעה שבועות",
    )
    private val DAYS = listOf("", "יום אחד", "שני ימים", "שלושה ימים", "ארבעה ימים", "חמישה ימים", "שישה ימים")

    fun weeks(day: Int): String {
        if (day < DAYS_IN_WEEK) return ""
        val days = day % DAYS_IN_WEEK
        return ", שהם " + WEEKS[day / DAYS_IN_WEEK] + if (days > 0) " ו" + DAYS[days] else ""
    }

    private const val DAYS_IN_WEEK = 7
}

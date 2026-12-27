package io.github.efrul.ozersheli.builtins

import com.kosherjava.zmanim.ComprehensiveZmanimCalendar
import com.kosherjava.zmanim.hebrewcalendar.JewishCalendar
import com.kosherjava.zmanim.util.GeoLocation
import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import io.github.efrul.ozersheli.engine.HebrewText
import io.github.efrul.ozersheli.engine.Values
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.abs

/**
 * A place for zmanim: coordinates, time zone, the local custom for candle lighting (minutes before sunset) and
 * whether the Land of Israel calendar applies.
 *
 * @property elevation how high the place is above the land around it, in meters. In Israel it is the height above the sea
 * @property byElevation sunrise and sunset as they are seen from that height, the default: the sun is seen earlier in the
 * morning and later in the evening, by more than four and a half minutes in Jerusalem. Else as on a plain ("מישור")
 */
data class ZmanimPlace(
    val id: String,
    val name: String,
    val latitude: Double,
    val longitude: Double,
    val elevation: Double = 0.0,
    val zone: ZoneId = ISRAEL,
    val candleLightingMinutes: Int = 18,
    val inIsrael: Boolean = true,
    /** Other names the place is called by. */
    val aliases: List<String> = emptyList(),
    val byElevation: Boolean = true,
) {
    /** The height that sunrise and sunset are seen from. Below the sea, as in Tiberias, it is the sea's. */
    internal val height: Double get() = if (byElevation) elevation.coerceAtLeast(0.0) else 0.0

    companion object {
        val ISRAEL: ZoneId = ZoneId.of("Asia/Jerusalem")
    }
}

/**
 * Israeli cities and diaspora communities, with the usual candle-lighting custom: 40 minutes in Jerusalem, 30 in
 * Haifa, 18 elsewhere. The heights in Israel are those of [Localities], and Jerusalem's is of the Temple Mount. Abroad
 * none is given: the land around those cities is as high as they are (Johannesburg, 1,750 meters above the sea, is on a
 * plateau), and from there the sun is seen to set as on a plain.
 */
object ZmanimPlaces {
    val JERUSALEM = ZmanimPlace("jerusalem", "ירושלים", 31.778, 35.2354, 754.0, candleLightingMinutes = 40)

    val ALL: List<ZmanimPlace> = listOf(
        JERUSALEM,
        ZmanimPlace("tel_aviv", "תל אביב", 32.0853, 34.7818, 15.0, aliases = listOf("תל אביב יפו", "תא", "יפו")),
        ZmanimPlace("haifa", "חיפה", 32.794, 34.9896, 101.0, candleLightingMinutes = 30),
        ZmanimPlace("beer_sheva", "באר שבע", 31.252, 34.7915, 285.0, aliases = listOf("בש")),
        ZmanimPlace("petah_tikva", "פתח תקווה", 32.0871, 34.8875, 60.0, aliases = listOf("פתח תקוה", "פתח-תקווה")),
        ZmanimPlace("bnei_brak", "בני ברק", 32.0807, 34.8338, 51.0),
        ZmanimPlace("netanya", "נתניה", 32.3215, 34.8532, 38.0),
        ZmanimPlace("ashdod", "אשדוד", 31.8044, 34.6553, 27.0),
        ZmanimPlace("ashkelon", "אשקלון", 31.6688, 34.5743, 42.0),
        ZmanimPlace("rishon_lezion", "ראשון לציון", 31.9642, 34.8044, 56.0, aliases = listOf("ראשלצ", "ראשון")),
        ZmanimPlace("holon", "חולון", 32.0158, 34.7874, 24.0),
        ZmanimPlace("rehovot", "רחובות", 31.8928, 34.8113, 46.0),
        ZmanimPlace("modiin", "מודיעין", 31.8969, 35.0104, 276.0, aliases = listOf("מודיעין מכבים רעות")),
        ZmanimPlace("beit_shemesh", "בית שמש", 31.7514, 34.9886, 282.0),
        ZmanimPlace("herzliya", "הרצליה", 32.1624, 34.8447, 28.0),
        ZmanimPlace("raanana", "רעננה", 32.1848, 34.8713, 49.0),
        ZmanimPlace("kfar_saba", "כפר סבא", 32.1782, 34.9076, 57.0),
        ZmanimPlace("hadera", "חדרה", 32.434, 34.9196, 13.0),
        ZmanimPlace("zichron_yaakov", "זכרון יעקב", 32.5707, 34.9514, 190.0, candleLightingMinutes = 30),
        ZmanimPlace("afula", "עפולה", 32.6078, 35.2897, 62.0),
        ZmanimPlace("tiberias", "טבריה", 32.7922, 35.5312, -39.0),
        ZmanimPlace("safed", "צפת", 32.9646, 35.496, 779.0, aliases = listOf("צפת עיר הקודש")),
        ZmanimPlace("nazareth", "נצרת", 32.6996, 35.3035, 333.0, aliases = listOf("נוף הגליל")),
        ZmanimPlace("karmiel", "כרמיאל", 32.9171, 35.2952, 314.0),
        ZmanimPlace("ariel", "אריאל", 32.1065, 35.1855, 560.0),
        ZmanimPlace("efrat", "אפרת", 31.6537, 35.1508, 942.0),
        ZmanimPlace("maale_adumim", "מעלה אדומים", 31.7772, 35.2981, 498.0),
        ZmanimPlace("eilat", "אילת", 29.5577, 34.9519, 63.0),
        ZmanimPlace("new_york", "ניו יורק", 40.7128, -74.006, zone = ZoneId.of("America/New_York"), inIsrael = false),
        ZmanimPlace(
            "los_angeles",
            "לוס אנג'לס",
            34.0522,
            -118.2437,
            zone = ZoneId.of("America/Los_Angeles"),
            inIsrael = false,
        ),
        ZmanimPlace("miami", "מיאמי", 25.7617, -80.1918, zone = ZoneId.of("America/New_York"), inIsrael = false),
        ZmanimPlace("toronto", "טורונטו", 43.6532, -79.3832, zone = ZoneId.of("America/Toronto"), inIsrael = false),
        ZmanimPlace("montreal", "מונטריאול", 45.5019, -73.5674, zone = ZoneId.of("America/Toronto"), inIsrael = false),
        ZmanimPlace("london", "לונדון", 51.5074, -0.1278, zone = ZoneId.of("Europe/London"), inIsrael = false),
        ZmanimPlace("manchester", "מנצ'סטר", 53.4808, -2.2426, zone = ZoneId.of("Europe/London"), inIsrael = false),
        ZmanimPlace("paris", "פריז", 48.8566, 2.3522, zone = ZoneId.of("Europe/Paris"), inIsrael = false),
        ZmanimPlace("antwerp", "אנטוורפן", 51.2194, 4.4025, zone = ZoneId.of("Europe/Brussels"), inIsrael = false),
        ZmanimPlace("moscow", "מוסקבה", 55.7558, 37.6173, zone = ZoneId.of("Europe/Moscow"), inIsrael = false),
        ZmanimPlace(
            "buenos_aires",
            "בואנוס איירס",
            -34.6037,
            -58.3816,
            zone = ZoneId.of("America/Argentina/Buenos_Aires"),
            inIsrael = false,
        ),
        ZmanimPlace(
            "johannesburg",
            "יוהנסבורג",
            -26.2041,
            28.0473,
            zone = ZoneId.of("Africa/Johannesburg"),
            inIsrael = false,
        ),
        ZmanimPlace(
            "melbourne",
            "מלבורן",
            -37.8136,
            144.9631,
            zone = ZoneId.of("Australia/Melbourne"),
            inIsrael = false,
        ),
    )

    /** The settings' id for "לפי המיקום": zmanim where the phone is ([at]). */
    const val HERE = "here"

    /** The time zones of Israel, Judea and Samaria, and Gaza: a phone set to one of them uses the Israeli calendar. */
    private val ISRAEL_ZONES = setOf("Asia/Jerusalem", "Asia/Tel_Aviv", "Israel", "Asia/Hebron", "Asia/Gaza")

    /** Abroad, a place on [ALL] this near names the position. */
    private const val ABROAD_NEAR_KM = 50.0

    /**
     * Zmanim at [latitude], [longitude] ("לפי המיקום" in settings), in the phone's [zone]. In Israel (an Israeli
     * [zone]) the place is named after the locality it is in or near ([Localities.at]), and takes that city's custom for
     * candle lighting when it has one (Jerusalem 40 minutes, Haifa 30, else 18), and its height. Abroad it is named after
     * a place on [ALL] within 50 km, or has no name, and follows the diaspora calendar.
     */
    fun at(
        latitude: Double,
        longitude: Double,
        zone: ZoneId,
        localities: List<Locality> = Localities.all,
    ): ZmanimPlace {
        val israel = zone.id in ISRAEL_ZONES
        val named: String?
        val custom: ZmanimPlace?
        var elevation = 0.0
        if (israel) {
            val near = Localities.at(latitude, longitude, localities)?.locality
            named = near?.name
            custom = ALL.firstOrNull { it.inIsrael && it.name == named }
            elevation = custom?.elevation ?: near?.elevation?.toDouble() ?: 0.0
        } else {
            custom = ALL.filterNot { it.inIsrael }
                .map { it to Localities.distanceKm(latitude, longitude, it.latitude, it.longitude) }
                .filter { it.second <= ABROAD_NEAR_KM }
                .minByOrNull { it.second }?.first
            named = custom?.name
        }
        return ZmanimPlace(
            id = HERE,
            name = named.orEmpty(),
            latitude = latitude,
            longitude = longitude,
            elevation = elevation,
            zone = zone,
            candleLightingMinutes = custom?.candleLightingMinutes ?: DEFAULT_CANDLES,
            inIsrael = israel,
        )
    }

    private const val DEFAULT_CANDLES = 18

    private val byName: Map<String, ZmanimPlace> = buildMap {
        for (place in ALL) {
            put(place.id, place)
            for (name in listOf(place.name) + place.aliases) put(HebrewKeys.key(name), place)
        }
    }

    /** The place called [name] (Hebrew name, alias or id), or null. A leading ב or ל is ignored. */
    fun find(name: String): ZmanimPlace? {
        val trimmed = name.trim()
        byName[trimmed.lowercase()]?.let { return it }
        val key = HebrewKeys.key(trimmed)
        byName[key]?.let { return it }
        if (key.length > 2 && key[0] in "בל") return byName[key.substring(1)]
        return null
    }

    /** The place that a request names, or [chosen] in the settings when it names none ([name] is null). */
    internal suspend fun named(name: String?, chosen: suspend () -> ZmanimPlace): ZmanimPlace {
        val place = chosen()
        val said = find(name ?: return place) ?: throw ArgumentException("unknown city '$name'")
        return said.copy(byElevation = place.byElevation)
    }
}

/**
 * `zmanim.get { which, date, city }` → `time` (`HH:mm`), `text` ("סוף זמן קריאת שמע לפי המג״א: 08:27, ולפי הגר״א:
 * 09:02"), `label` ("הדלקת נרות ביום שישי"), `name`, `date`, `city`, and for [Zman.twoOpinions] also `mga` and `gra`.
 * [which] is a [Zman] id. Without a date, candle lighting and havdalah are the next ones (this Friday, this Shabbat or
 * holiday), the fast times are the next fast's (or today's), and other times are today's, or tomorrow's once today's
 * has passed. The place is [city], else
 * [place] (the saved location or the city chosen in settings; Jerusalem by default). A city that was named is in `text`,
 * and one abroad has its own clock: "today" is its day.
 *
 * The date may also be an `event` of `hebcal.next` ("yom_kippur", or a [Parsha]: its Shabbat), and the candles of a holy
 * day are those of its eve. With `before` or `after`, as [TriggerZmanim] takes them, it is the time so long beside the
 * zman ("חצי שעה לפני השקיעה מחר ב-16:17"). With `range` "week" `text` has the seven days of a zman that comes every day,
 * and with `past` it is the last one there was, and how long ago ("שקיעה, היום ב-16:46 (לפני שעתיים ו-13 דקות)").
 *
 * Sunrise and sunset are as they are seen from the height of the place, or as on a plain when the user chose so
 * ([ZmanimPlace.byElevation]), and Rabbeinu Tam's nightfall is 72 minutes after that sunset. Everything else is by the
 * sunrise and the sunset of a plain, at the height of the sea, as on Israeli calendars: candle lighting is the place's
 * custom before it, and the Gra's day, with mincha and plag, runs between the two. Tzeit and havdalah are at 8.5° below
 * the horizon, dawn at 16.1°, misheyakir at 11.5°, and the Magen Avraham's day from dawn to 16.1° in the evening
 * (docs/skills-system/builtins.md). Fasts are from dawn (Tisha B'Av from the sunset before, on a plain, which is the
 * earlier; Yom Kippur from candle lighting) until 6.45° (Yom Kippur: havdalah). Times are rounded to the safe side: a
 * time before which something may not be done up, a time by which it must be done down.
 */
class ZmanimGet(private val place: suspend () -> ZmanimPlace = { ZmanimPlaces.JERUSALEM }) : Builtin {
    override val id: String = "zmanim.get"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult = guarded {
        val which = Args.requireText(args, "which").lowercase()
        val zman = Zman.entries.firstOrNull { it.id == which } ?: throw ArgumentException(
            "unknown zman '$which' (${Zman.entries.joinToString(", ") { it.id }})",
        )
        val city = Args.text(args, "city")
        val where = ZmanimPlaces.named(city, place)
        val dates = HebrewDates(where.inIsrael)
        // Of a city abroad that was named, today and what has passed are by its own clock.
        val now = if (city == null || where.inIsrael) {
            context.now
        } else {
            context.now.atZone(context.zone).withZoneSameInstant(where.zone).toLocalDateTime()
        }
        val today = now.toLocalDate()
        val date = Args.date(args, "date", now)
        val event = if (date == null) Args.text(args, "event")?.let { Events.day(it, today, dates) } else null
        val given = when {
            zman != Zman.CANDLE_LIGHTING -> date ?: event

            // On a holy day whose own evening has candles (the second night of a holiday) a date is that evening.
            date != null && dates.calendar(date).hasCandleLighting() -> date

            else -> eveOf(date ?: event, dates)
        }
        val offset = TriggerArgs.seconds(args, "after") - TriggerArgs.seconds(args, "before")
        if (Args.text(args, "range") == WEEK && zman.isDaily) {
            return@guarded week(zman, where, given ?: today, today, dates).of(city?.let { where })
        }
        val on = when {
            Values.truthy(args["past"]) && given == null -> last(zman, where, now, dates)
            else -> next(zman, where, given, now, offset, dates)
        }
        answer(zman, on, offset, now, where, past = Values.truthy(args["past"])).of(city?.let { where })
    }

    /** The answer says the city only when it was said: "הדלקת נרות ביום שישי ב-15:36, בלונדון". */
    private fun BuiltinResult.of(said: ZmanimPlace?): BuiltinResult = if (said == null) {
        this
    } else {
        ", ב${said.name}".let { copy(data = data + mapOf("text" to "${data["text"]}$it", "place" to it)) }
    }

    /** A [Zman] on [date], called [name] that day. */
    private class On(val date: LocalDate, val opinions: List<Opinion>, val name: String)

    /** [zman] of the day [given], or the next one at [now], when it is moved by [offset] seconds. */
    private fun next(
        zman: Zman,
        where: ZmanimPlace,
        given: LocalDate?,
        now: LocalDateTime,
        offset: Long,
        dates: HebrewDates,
    ): On {
        val from = given ?: now.toLocalDate()
        if (zman == Zman.FAST_START || zman == Zman.FAST_END) {
            return fast(zman, where, nextDay(from) { dates.calendar(it).isTaanis }, dates)
        }
        val day = when (zman) {
            Zman.CANDLE_LIGHTING -> nextDay(from) { dates.calendar(it).hasCandleLighting() }
            Zman.HAVDALAH -> nextDay(from) { isLastHoly(it, dates) }
            else -> from
        }
        // Without a date, a time that has passed is the next one: "סוף זמן קריאת שמע" asked at night is the
        // morning's, and "מתי השקיעה" after sunset is tomorrow's.
        val times = ZmanimTimes.opinions(zman, where, day, dates)
        val passed = given == null && zman.isDaily &&
            times.isNotEmpty() && times.all { day.atTime(it.time).plusSeconds(offset).isBefore(now) }
        return on(zman, where, if (passed) day.plusDays(1) else day, dates)
    }

    /** The last [zman] that was before [now]. */
    private fun last(zman: Zman, where: ZmanimPlace, now: LocalDateTime, dates: HebrewDates): On =
        generateSequence(now.toLocalDate().plusDays(1)) {
            it.minusDays(1)
        }.take(MOST_DAYS_BACK).firstNotNullOfOrNull { day ->
            val calendar = dates.calendar(day)
            val comes = when (zman) {
                Zman.CANDLE_LIGHTING -> calendar.hasCandleLighting()
                Zman.HAVDALAH -> isLastHoly(day, dates)
                Zman.FAST_START, Zman.FAST_END -> calendar.isTaanis
                else -> true
            }
            if (!comes) return@firstNotNullOfOrNull null
            val on = if (zman.isDaily || zman == Zman.CANDLE_LIGHTING || zman == Zman.HAVDALAH) {
                on(zman, where, day, dates)
            } else {
                fast(zman, where, day, dates)
            }
            on.takeIf { on.opinions.all { on.date.atTime(it.time).isBefore(now) } }
        } ?: throw ArgumentException("no ${zman.id} in the last $MOST_DAYS_BACK days")

    private fun on(zman: Zman, where: ZmanimPlace, date: LocalDate, dates: HebrewDates): On {
        val opinions = ZmanimTimes.opinions(zman, where, date, dates)
        if (opinions.isEmpty()) throw ArgumentException("${zman.id} does not happen on $date in ${where.name}")
        return On(date, opinions, if (zman == Zman.HAVDALAH) ZmanimTimes.havdalahName(date, dates) else zman.label)
    }

    private fun fast(zman: Zman, where: ZmanimPlace, fastDay: LocalDate, dates: HebrewDates): On {
        val (date, time) = ZmanimTimes.fast(zman, where, fastDay, dates)
            ?: throw ArgumentException("${zman.id} does not happen on $fastDay in ${where.name}")
        return On(date, listOf(Opinion(null, time)), ZmanimTimes.fastName(zman, fastDay, dates))
    }

    /**
     * The eve of the holy day [given]: the candles of "שבת הבאה" are lit on the Friday before it, and those of a holiday
     * on the eve of its first day. Any other day is itself.
     */
    private fun eveOf(given: LocalDate?, dates: HebrewDates): LocalDate? {
        var day = given ?: return null
        while (dates.calendar(day).isAssurBemelacha) day = day.minusDays(1)
        return day
    }

    private fun isLastHoly(date: LocalDate, dates: HebrewDates): Boolean =
        dates.calendar(date).isAssurBemelacha && !dates.calendar(date.plusDays(1)).isAssurBemelacha

    private fun answer(
        zman: Zman,
        on: On,
        offset: Long,
        now: LocalDateTime,
        where: ZmanimPlace,
        past: Boolean,
    ): BuiltinResult {
        val today = now.toLocalDate()
        val side = if (offset < 0) "לפני" else "אחרי"
        val name = if (offset == 0L) on.name else "${HebrewText.duration(abs(offset))} $side ${zman.definite(on.name)}"
        val label = when {
            past -> "${on.name}, ${HebrewText.relativeDay(on.date, today)}"
            on.date == today -> name
            zman == Zman.HAVDALAH && ChronoUnit.DAYS.between(today, on.date) in 0..6 -> name
            else -> "$name ${HebrewText.relativeDay(on.date, today)}"
        }
        fun at(opinion: Opinion): LocalDateTime = on.date.atTime(opinion.time).plusSeconds(offset)
        fun hm(opinion: Opinion): String = Values.hm(at(opinion).toLocalTime())
        val single = on.opinions.singleOrNull()?.takeIf { it.by == null }
        val times = single?.let { "ב-${hm(it)}" } ?: on.opinions.joinToString(", ו") { "לפי ${it.by}: ${hm(it)}" }
        val ago = Duration.between(at(on.opinions.first()), now).toMinutes()
        val since = if (past && ago in 1 until MINUTES_IN_DAY) " (לפני ${HebrewText.duration(ago * 60)})" else ""
        return BuiltinResult(
            data = buildMap {
                put("time", hm(on.opinions.first()))
                put("text", "$label $times$since")
                put("label", label)
                put("name", name)
                put("date", on.date.toString())
                put("city", where.name)
                for (o in on.opinions) o.key?.let { put(it, hm(o)) }
            },
        )
    }

    /** [zman] of each of the seven days from [from]: "שקיעה: היום 16:46, מחר 16:47, יום שלישי 16:48, …". */
    private fun week(
        zman: Zman,
        where: ZmanimPlace,
        from: LocalDate,
        today: LocalDate,
        dates: HebrewDates,
    ): BuiltinResult {
        val days = (0L until DAYS_IN_WEEK).map { on(zman, where, from.plusDays(it), dates) }
        val lines = days.map { on ->
            val day = when (ChronoUnit.DAYS.between(today, on.date)) {
                0L -> "היום"
                1L -> "מחר"
                else -> HebrewText.weekday(on.date).let { if (it == "שבת") it else "יום $it" }
            }
            "$day ${on.opinions.joinToString(" ו-") { Values.hm(it.time) }}"
        }
        val by = days.first().opinions.mapNotNull { it.by }.joinToString(" ו") { "לפי $it" }
        val name = if (by.isEmpty()) zman.label else "${zman.label} $by"
        return BuiltinResult(
            data = mapOf(
                "time" to Values.hm(days.first().opinions.first().time),
                "text" to "$name: ${lines.joinToString(", ")}",
                "label" to zman.label,
                "name" to zman.label,
                "date" to from.toString(),
                "city" to where.name,
            ),
        )
    }

    private fun nextDay(from: LocalDate, test: (LocalDate) -> Boolean): LocalDate =
        generateSequence(from) { it.plusDays(1) }.take(MAX_DAYS).firstOrNull(test)
            ?: throw ArgumentException("nothing within $MAX_DAYS days")

    private companion object {
        /** Far enough for the next fast: the longest is from Esther's to the 17th of Tammuz, some four months. */
        const val MAX_DAYS = 200

        /** From the Fast of Esther back to the 10th of Tevet, and from the 17th of Tammuz to Esther's. */
        const val MOST_DAYS_BACK = 200
        const val WEEK = "week"
        const val DAYS_IN_WEEK = 7L
        const val MINUTES_IN_DAY = 24L * 60
    }
}

/** One opinion's time of a [Zman]: [by] is "המג״א" or "הגר״א" ([key] `mga`, `gra`), or null when there is one time. */
internal data class Opinion(val by: String?, val time: LocalTime, val key: String? = null)

/** The times of [Zman]s at a place: shared by `zmanim.get` and [DayZmanim]. */
internal object ZmanimTimes {
    /**
     * "צאת החג" when [date] is a holiday on which work is forbidden, else "צאת השבת", also on a Shabbat of Hanukkah,
     * Rosh Chodesh or Chol HaMoed.
     */
    fun havdalahName(date: LocalDate, dates: HebrewDates): String =
        if (dates.calendar(date).isYomTovAssurBemelacha) "צאת החג" else "צאת השבת"

    fun time(zman: Zman, where: ZmanimPlace, date: LocalDate, dates: HebrewDates): LocalTime? =
        opinions(zman, where, date, dates).firstOrNull()?.time

    /** [zman] on [date]: one time, or the Magen Avraham's and the Gra's for [Zman.twoOpinions]; empty when none. */
    fun opinions(zman: Zman, where: ZmanimPlace, date: LocalDate, dates: HebrewDates): List<Opinion> {
        val calendar = calendar(where, date)
        // On a holy day, the candles of the night after it wait for nightfall (a holiday's second night, a holiday
        // right after Shabbat), rounded up to be after it. Not on a Friday: Shabbat begins at sunset, so its candles
        // are lit before sunset, as on any Friday, also when the Friday is a holiday.
        val afterNightfall = zman == Zman.CANDLE_LIGHTING && dates.calendar(date).isAssurBemelacha &&
            date.dayOfWeek != DayOfWeek.FRIDAY
        val single: Instant? = when (zman) {
            Zman.CANDLE_LIGHTING ->
                if (afterNightfall) calendar.tzaisGeonim8Point5Degrees else calendar.candleLighting

            Zman.HAVDALAH, Zman.TZEIT -> calendar.tzaisGeonim8Point5Degrees

            Zman.SUNRISE -> calendar.sunrise

            Zman.SUNSET -> calendar.sunset

            Zman.CHATZOT -> calendar.chatzosHayom

            Zman.ALOT -> calendar.alos16Point1Degrees

            Zman.MISHEYAKIR -> calendar.misheyakir11Point5Degrees

            Zman.MINCHA_GEDOLA -> calendar.minchaGedolaGRAGreaterThan30

            Zman.MINCHA_KETANA -> calendar.minchaKetanaGRA

            Zman.PLAG -> calendar.plagHaminchaGRA

            Zman.TZEIT_RT -> calendar.sunset?.plus(RABBEINU_TAM)

            Zman.CHATZOT_LAYLA -> calendar.chatzosHalayla

            Zman.SOF_SHMA, Zman.SOF_TEFILA, Zman.FAST_START, Zman.FAST_END -> null
        }
        if (single != null) {
            val rounding = if (afterNightfall) Rounding.UP else zman.rounding
            return listOfNotNull(local(single, where, rounding)?.let { Opinion(null, it) })
        }
        val (mga, gra) = when (zman) {
            Zman.SOF_SHMA -> calendar.sofZmanShmaMGA16Point1Degrees to calendar.sofZmanShmaGRA
            Zman.SOF_TEFILA -> calendar.sofZmanTfilaMGA16Point1Degrees to calendar.sofZmanTfilaGRA
            else -> return emptyList()
        }
        return listOfNotNull(
            local(mga, where, zman.rounding)?.let { Opinion(MGA, it, "mga") },
            local(gra, where, zman.rounding)?.let { Opinion(GRA, it, "gra") },
        )
    }

    /**
     * When the fast on [fastDay] starts or ends ([zman] is [Zman.FAST_START] or [Zman.FAST_END]), as the date and time
     * it falls on: a minor fast from dawn, Tisha B'Av from the sunset before it, Yom Kippur from candle lighting on its
     * eve; all until 6.45° below the horizon (Rabbi Tucazinsky's Luach Eretz Yisrael), Yom Kippur until havdalah.
     */
    fun fast(zman: Zman, where: ZmanimPlace, fastDay: LocalDate, dates: HebrewDates): Pair<LocalDate, LocalTime>? {
        val kind = dates.calendar(fastDay).yomTovIndex
        val (date, instant) = when (zman) {
            Zman.FAST_START -> when (kind) {
                JewishCalendar.TISHA_BEAV -> fastDay.minusDays(1).let { it to calendar(where, it).seaLevelSunset }
                JewishCalendar.YOM_KIPPUR -> fastDay.minusDays(1).let { it to calendar(where, it).candleLighting }
                else -> fastDay to calendar(where, fastDay).alos16Point1Degrees
            }

            Zman.FAST_END -> fastDay to if (kind == JewishCalendar.YOM_KIPPUR) {
                calendar(where, fastDay).tzaisGeonim8Point5Degrees
            } else {
                calendar(where, fastDay).tzaisGeonim6Point45Degrees
            }

            else -> return null
        }
        return local(instant ?: return null, where, zman.rounding)?.let { date to it }
    }

    /** "תחילת צום עשרה בטבת", "סוף צום גדליה", "כניסת יום כיפור". */
    fun fastName(zman: Zman, fastDay: LocalDate, dates: HebrewDates): String {
        val fast = dates.holiday(fastDay)?.substringBefore(", ") ?: return zman.label
        if (dates.calendar(fastDay).yomTovIndex == JewishCalendar.YOM_KIPPUR) {
            return if (zman == Zman.FAST_START) "כניסת $fast" else "צאת $fast"
        }
        val word = if (zman == Zman.FAST_START) "תחילת" else "סוף"
        return if (fast.startsWith("צום") || fast.startsWith("תענית")) "$word $fast" else "$word צום $fast"
    }

    private fun calendar(where: ZmanimPlace, date: LocalDate): ComprehensiveZmanimCalendar {
        val location = GeoLocation(where.name, where.latitude, where.longitude, where.height, where.zone)
        return ComprehensiveZmanimCalendar(location).apply {
            localDate = date
            candleLightingOffset = where.candleLightingMinutes.toDouble()
        }
    }

    private fun local(instant: Instant?, where: ZmanimPlace, rounding: Rounding): LocalTime? {
        val local = instant?.atZone(where.zone)?.toLocalTime() ?: return null
        return when (rounding) {
            Rounding.DOWN -> local.truncatedTo(ChronoUnit.MINUTES)

            Rounding.UP -> {
                val whole = local.second == 0 && local.nano == 0
                if (whole) local else local.truncatedTo(ChronoUnit.MINUTES).plusMinutes(1)
            }

            Rounding.NEAREST -> local.plusSeconds(30).truncatedTo(ChronoUnit.MINUTES)
        }
    }

    private const val MGA = "המג״א"
    private const val GRA = "הגר״א"
    private val RABBEINU_TAM = Duration.ofMinutes(72)
}

internal enum class Rounding { DOWN, UP, NEAREST }

/**
 * The zmanim `zmanim.get` knows, by their `which` ids. [since] is the first app version (MAJOR.MINOR) that knows the
 * id: a pack whose `zman` list offers it declares an `engine` from that version (ZmanimPackTest). [rounding] goes to
 * the safe side: up for a time from which something may be done, down for one by which it must be done.
 */
internal enum class Zman(
    val id: String,
    val label: String,
    val rounding: Rounding,
    val since: String = "0.1",
    /** Given by both the Magen Avraham and the Gra ("לפי המג״א: 08:27, ולפי הגר״א: 09:02"). */
    val twoOpinions: Boolean = false,
    /** Its name where there is room for a word or two: the home screen's chip, a line of a widget. */
    val short: String = label,
) {
    CANDLE_LIGHTING("candle_lighting", "הדלקת נרות", Rounding.DOWN),
    HAVDALAH("havdalah", "צאת השבת", Rounding.UP),
    SUNRISE("sunrise", "זריחה", Rounding.UP),
    SUNSET("sunset", "שקיעה", Rounding.DOWN),
    TZEIT("tzeit", "צאת הכוכבים", Rounding.UP),
    CHATZOT("chatzot", "חצות היום", Rounding.NEAREST),
    ALOT("alot", "עלות השחר", Rounding.UP, "0.3"),
    MISHEYAKIR("misheyakir", "משיכיר", Rounding.UP, "0.3"),
    SOF_SHMA("sof_shma", "סוף זמן קריאת שמע", Rounding.DOWN, "0.3", twoOpinions = true, short = "סוף שמע"),
    SOF_TEFILA("sof_tefila", "סוף זמן תפילה", Rounding.DOWN, "0.3", twoOpinions = true, short = "סוף תפילה"),
    MINCHA_GEDOLA("mincha_gedola", "מנחה גדולה", Rounding.UP, "0.3"),
    MINCHA_KETANA("mincha_ketana", "מנחה קטנה", Rounding.UP, "0.3"),
    PLAG("plag", "פלג המנחה", Rounding.NEAREST, "0.3"),
    TZEIT_RT("tzeit_rt", "צאת הכוכבים לרבנו תם", Rounding.UP, "0.3", short = "צאת לרבנו תם"),
    CHATZOT_LAYLA("chatzot_layla", "חצות הלילה", Rounding.NEAREST, "0.3"),
    FAST_START("fast_start", "תחילת הצום", Rounding.DOWN, "0.3"),
    FAST_END("fast_end", "סוף הצום", Rounding.UP, "0.3"),
    ;

    /** Whether it comes every day, and not only on some of them. */
    val isDaily: Boolean get() = this != CANDLE_LIGHTING && this != HAVDALAH && this != FAST_START && this != FAST_END

    /** Its [name] with the definite article, where it has none: "לפני השקיעה", not "לפני שקיעה". */
    fun definite(name: String = label): String = when (this) {
        CANDLE_LIGHTING -> "הדלקת הנרות"
        SUNRISE -> "הזריחה"
        SUNSET -> "השקיעה"
        else -> name
    }
}

/** A time by its Hebrew name: "שקיעה" at 16:37, "צאת השבת" at 17:19. */
data class NamedTime(val name: String, val at: LocalDateTime)

/**
 * One of a day's zmanim on the zmanim screen (U23): its `zmanim.get` [id], its Hebrew [name], and its time, or both
 * opinions' ([times] holds one time, or the Magen Avraham's and then the Gra's).
 */
data class DayTime(val id: String, val name: String, val times: List<OpinionTime>) {
    /** The last of its times: the zman has passed only once all of them have. */
    val last: LocalTime get() = times.maxOf { it.time }

    /** The first of its times, which the screen counts down to. */
    val first: LocalTime get() = times.minOf { it.time }
}

/** One opinion's time: [by] is "מג״א" or "גר״א", or null when the zman has one time. */
data class OpinionTime(val by: String?, val time: LocalTime)

/**
 * The zmanim the app shows on its own surfaces (the Hebrew date widget, suggested actions), with the same calculation
 * and rounding as `zmanim.get`. Every time, given or returned, is in the place's time zone.
 */
object DayZmanim {
    /** Candle lighting on [date] at [place], or null when the day has none (not a Friday or the eve of a holiday). */
    fun candleLighting(date: LocalDate, place: ZmanimPlace = ZmanimPlaces.JERUSALEM): LocalTime? {
        val dates = HebrewDates(place.inIsrael)
        if (!dates.calendar(date).hasCandleLighting()) return null
        return ZmanimTimes.time(Zman.CANDLE_LIGHTING, place, date, dates)
    }

    /** The first candle lighting after [now] in the coming [days] days, or null. */
    fun nextCandleLighting(
        now: LocalDateTime,
        place: ZmanimPlace = ZmanimPlaces.JERUSALEM,
        days: Long = WEEK,
    ): LocalDateTime? = (0..days).asSequence()
        .map { now.toLocalDate().plusDays(it) }
        .mapNotNull { date -> candleLighting(date, place)?.let(date::atTime) }
        .firstOrNull { it.isAfter(now) }

    /**
     * The end of the Shabbat or holiday that [now] falls in, from candle lighting on its eve until havdalah: "צאת השבת"
     * or "צאת החג", on the last of the days in a row on which work is forbidden. Null at any other time.
     */
    fun havdalah(now: LocalDateTime, place: ZmanimPlace = ZmanimPlaces.JERUSALEM): NamedTime? {
        val dates = HebrewDates(place.inIsrael)
        val today = now.toLocalDate()
        val holy = dates.calendar(today).isAssurBemelacha
        val lit = candleLighting(today, place)?.let { !now.toLocalTime().isBefore(it) } ?: false
        if (!holy && !lit) return null
        var last = if (holy) today else today.plusDays(1)
        while (dates.calendar(last.plusDays(1)).isAssurBemelacha) last = last.plusDays(1)
        val at = ZmanimTimes.time(Zman.HAVDALAH, place, last, dates)?.let(last::atTime) ?: return null
        return NamedTime(ZmanimTimes.havdalahName(last, dates), at).takeIf { at.isAfter(now) }
    }

    /**
     * The date whose Hebrew day [now] falls in at [place]: from sunset on, the next one, since the Hebrew day begins in
     * the evening. Sunset is the one `zmanim.get` gives.
     */
    fun hebrewDay(now: LocalDateTime, place: ZmanimPlace = ZmanimPlaces.JERUSALEM): LocalDate {
        val today = now.toLocalDate()
        val sunset = sunset(today, place) ?: return today
        return if (now.toLocalTime().isBefore(sunset)) today else today.plusDays(1)
    }

    /** When the Hebrew date next turns after [now] at [place]: today's sunset, or tomorrow's once it has passed. */
    fun nextSunset(now: LocalDateTime, place: ZmanimPlace = ZmanimPlaces.JERUSALEM): LocalDateTime? =
        (0L..1L).asSequence()
            .map { now.toLocalDate().plusDays(it) }
            .mapNotNull { date -> sunset(date, place)?.let(date::atTime) }
            .firstOrNull { it.isAfter(now) }

    /** Sunset on [date] at [place], as `zmanim.get` gives it: the time the Hebrew date turns. */
    fun sunset(date: LocalDate, place: ZmanimPlace = ZmanimPlaces.JERUSALEM): LocalTime? =
        ZmanimTimes.time(Zman.SUNSET, place, date, HebrewDates(place.inIsrael))

    /**
     * Havdalah on [date] at [place] when the day ends a Shabbat or holiday ("צאת השבת", "צאת החג"), or null: the
     * calendar's day list shows it.
     */
    fun havdalahOn(date: LocalDate, place: ZmanimPlace = ZmanimPlaces.JERUSALEM): NamedTime? {
        val dates = HebrewDates(place.inIsrael)
        if (!dates.calendar(date).isAssurBemelacha || dates.calendar(date.plusDays(1)).isAssurBemelacha) return null
        val at = ZmanimTimes.time(Zman.HAVDALAH, place, date, dates) ?: return null
        return NamedTime(ZmanimTimes.havdalahName(date, dates), date.atTime(at))
    }

    /**
     * The next of all the day's zmanim ([day]) after [now] at [place], and of a zman with two opinions each at its own
     * time. It has a short name ("סוף שמע מג״א"), as a chip has room for. Null when none is left until midnight.
     */
    fun next(now: LocalDateTime, place: ZmanimPlace = ZmanimPlaces.JERUSALEM): NamedTime? {
        val date = now.toLocalDate()
        return day(date, place).flatMap { zman ->
            val short = Zman.entries.first { it.id == zman.id }.short
            zman.times.map { NamedTime(listOfNotNull(short, it.by).joinToString(" "), date.atTime(it.time)) }
        }.filter { it.at.isAfter(now) }.minByOrNull { it.at }
    }

    /**
     * All of [date]'s zmanim at [place], in the order of the day, from dawn to midnight, as the zmanim screen lists
     * them; candle lighting too on a day that has it. Same calculation and rounding as `zmanim.get`.
     */
    fun day(date: LocalDate, place: ZmanimPlace = ZmanimPlaces.JERUSALEM): List<DayTime> {
        val dates = HebrewDates(place.inIsrael)
        val zmanim = if (dates.calendar(date).hasCandleLighting()) LIST + Zman.CANDLE_LIGHTING else LIST
        return zmanim.mapNotNull { zman ->
            val opinions = ZmanimTimes.opinions(zman, place, date, dates)
            if (opinions.isEmpty()) return@mapNotNull null
            DayTime(zman.id, zman.label, opinions.map { OpinionTime(it.by?.removePrefix("ה"), it.time) })
        }.sortedBy { it.first }
    }

    private const val WEEK = 7L
    private val LIST = listOf(
        Zman.ALOT, Zman.MISHEYAKIR, Zman.SUNRISE, Zman.SOF_SHMA, Zman.SOF_TEFILA, Zman.CHATZOT, Zman.MINCHA_GEDOLA,
        Zman.MINCHA_KETANA, Zman.PLAG, Zman.SUNSET, Zman.TZEIT, Zman.TZEIT_RT, Zman.CHATZOT_LAYLA,
    )

    /** The Hebrew name of every zman that [day] can have, by its id, in the day's order: a choice of what to show. */
    val names: Map<String, String> =
        LIST.flatMap { if (it == Zman.SUNSET) listOf(Zman.CANDLE_LIGHTING, it) else listOf(it) }
            .associate { it.id to it.label }
}

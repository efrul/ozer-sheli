package io.github.efrul.ozersheli.builtins

import com.kosherjava.zmanim.ZmanimCalendar
import com.kosherjava.zmanim.util.GeoLocation
import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import io.github.efrul.ozersheli.engine.HebrewText
import io.github.efrul.ozersheli.engine.Values
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * A place for zmanim: coordinates, time zone, the local custom for candle lighting (minutes before sunset) and
 * whether the Land of Israel calendar applies.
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
) {
    companion object {
        val ISRAEL: ZoneId = ZoneId.of("Asia/Jerusalem")
    }
}

/**
 * Israeli cities and diaspora communities, with the usual candle-lighting custom: 40 minutes in Jerusalem, 30 in
 * Haifa, 18 elsewhere.
 */
object ZmanimPlaces {
    val JERUSALEM = ZmanimPlace("jerusalem", "ירושלים", 31.778, 35.2354, 754.0, candleLightingMinutes = 40)

    val ALL: List<ZmanimPlace> = listOf(
        JERUSALEM,
        ZmanimPlace("tel_aviv", "תל אביב", 32.0853, 34.7818, 5.0, aliases = listOf("תל אביב יפו", "תא", "יפו")),
        ZmanimPlace("haifa", "חיפה", 32.794, 34.9896, 30.0, candleLightingMinutes = 30),
        ZmanimPlace("beer_sheva", "באר שבע", 31.252, 34.7915, 280.0, aliases = listOf("בש")),
        ZmanimPlace("petah_tikva", "פתח תקווה", 32.0871, 34.8875, 50.0, aliases = listOf("פתח תקוה", "פתח-תקווה")),
        ZmanimPlace("bnei_brak", "בני ברק", 32.0807, 34.8338, 30.0),
        ZmanimPlace("netanya", "נתניה", 32.3215, 34.8532, 30.0),
        ZmanimPlace("ashdod", "אשדוד", 31.8044, 34.6553, 20.0),
        ZmanimPlace("ashkelon", "אשקלון", 31.6688, 34.5743, 20.0),
        ZmanimPlace("rishon_lezion", "ראשון לציון", 31.9642, 34.8044, 40.0, aliases = listOf("ראשלצ", "ראשון")),
        ZmanimPlace("holon", "חולון", 32.0158, 34.7874, 30.0),
        ZmanimPlace("rehovot", "רחובות", 31.8928, 34.8113, 60.0),
        ZmanimPlace("modiin", "מודיעין", 31.8969, 35.0104, 280.0, aliases = listOf("מודיעין מכבים רעות")),
        ZmanimPlace("beit_shemesh", "בית שמש", 31.7514, 34.9886, 250.0),
        ZmanimPlace("herzliya", "הרצליה", 32.1624, 34.8447, 40.0),
        ZmanimPlace("raanana", "רעננה", 32.1848, 34.8713, 50.0),
        ZmanimPlace("kfar_saba", "כפר סבא", 32.1782, 34.9076, 50.0),
        ZmanimPlace("hadera", "חדרה", 32.434, 34.9196, 20.0),
        ZmanimPlace("zichron_yaakov", "זכרון יעקב", 32.5707, 34.9514, 150.0, candleLightingMinutes = 30),
        ZmanimPlace("afula", "עפולה", 32.6078, 35.2897, 60.0),
        ZmanimPlace("tiberias", "טבריה", 32.7922, 35.5312, -200.0),
        ZmanimPlace("safed", "צפת", 32.9646, 35.496, 900.0, aliases = listOf("צפת עיר הקודש")),
        ZmanimPlace("nazareth", "נצרת", 32.6996, 35.3035, 350.0, aliases = listOf("נוף הגליל")),
        ZmanimPlace("karmiel", "כרמיאל", 32.9171, 35.2952, 250.0),
        ZmanimPlace("ariel", "אריאל", 32.1065, 35.1855, 600.0),
        ZmanimPlace("efrat", "אפרת", 31.6537, 35.1508, 900.0),
        ZmanimPlace("maale_adumim", "מעלה אדומים", 31.7772, 35.2981, 550.0),
        ZmanimPlace("eilat", "אילת", 29.5577, 34.9519, 10.0),
        ZmanimPlace("new_york", "ניו יורק", 40.7128, -74.006, 10.0, ZoneId.of("America/New_York"), inIsrael = false),
        ZmanimPlace(
            "los_angeles",
            "לוס אנג'לס",
            34.0522,
            -118.2437,
            71.0,
            ZoneId.of("America/Los_Angeles"),
            inIsrael = false,
        ),
        ZmanimPlace("miami", "מיאמי", 25.7617, -80.1918, 2.0, ZoneId.of("America/New_York"), inIsrael = false),
        ZmanimPlace("toronto", "טורונטו", 43.6532, -79.3832, 76.0, ZoneId.of("America/Toronto"), inIsrael = false),
        ZmanimPlace("montreal", "מונטריאול", 45.5019, -73.5674, 30.0, ZoneId.of("America/Toronto"), inIsrael = false),
        ZmanimPlace("london", "לונדון", 51.5074, -0.1278, 11.0, ZoneId.of("Europe/London"), inIsrael = false),
        ZmanimPlace("manchester", "מנצ'סטר", 53.4808, -2.2426, 38.0, ZoneId.of("Europe/London"), inIsrael = false),
        ZmanimPlace("paris", "פריז", 48.8566, 2.3522, 35.0, ZoneId.of("Europe/Paris"), inIsrael = false),
        ZmanimPlace("antwerp", "אנטוורפן", 51.2194, 4.4025, 10.0, ZoneId.of("Europe/Brussels"), inIsrael = false),
        ZmanimPlace("moscow", "מוסקבה", 55.7558, 37.6173, 156.0, ZoneId.of("Europe/Moscow"), inIsrael = false),
        ZmanimPlace(
            "buenos_aires",
            "בואנוס איירס",
            -34.6037,
            -58.3816,
            25.0,
            ZoneId.of("America/Argentina/Buenos_Aires"),
            inIsrael = false,
        ),
        ZmanimPlace(
            "johannesburg",
            "יוהנסבורג",
            -26.2041,
            28.0473,
            1753.0,
            ZoneId.of("Africa/Johannesburg"),
            inIsrael = false,
        ),
        ZmanimPlace(
            "melbourne",
            "מלבורן",
            -37.8136,
            144.9631,
            31.0,
            ZoneId.of("Australia/Melbourne"),
            inIsrael = false,
        ),
    )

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
}

/**
 * `zmanim.get { which, date, city }` → `time` (`HH:mm`), `label` ("הדלקת נרות ביום שישי"), `date`, `city`.
 * [which]: `candle_lighting`, `havdalah`, `sunrise`, `sunset`, `tzeit`, `chatzot`. Without a date, candle lighting and
 * havdalah are the next ones (this Friday, this Shabbat or holiday); other times are today's. The place is [city], else
 * [place] (the saved location or the city chosen in settings; Jerusalem by default).
 *
 * Sunrise and sunset are at sea level, as on Israeli calendars; candle lighting is sunset minus the place's custom;
 * tzeit and havdalah are at 8.5° below the horizon. Times are rounded to the safe side: candle lighting and sunset
 * down, havdalah, tzeit and sunrise up.
 */
class ZmanimGet(private val place: suspend () -> ZmanimPlace = { ZmanimPlaces.JERUSALEM }) : Builtin {
    override val id: String = "zmanim.get"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult = guarded {
        val which = Args.requireText(args, "which").lowercase()
        val zman = Zman.entries.firstOrNull { it.id == which } ?: throw ArgumentException(
            "unknown zman '$which' (${Zman.entries.joinToString(", ") { it.id }})",
        )
        val where =
            Args.text(args, "city")?.let { ZmanimPlaces.find(it) ?: throw ArgumentException("unknown city '$it'") }
                ?: place()
        val today = context.now.toLocalDate()
        val given = Args.date(args, "date", context.now)
        val dates = HebrewDates(where.inIsrael)
        val date = when (zman) {
            Zman.CANDLE_LIGHTING -> nextDay(given ?: today) { dates.calendar(it).hasCandleLighting() }

            Zman.HAVDALAH -> nextDay(given ?: today) {
                dates.calendar(it).isAssurBemelacha && !dates.calendar(it.plusDays(1)).isAssurBemelacha
            }

            else -> given ?: today
        }
        val time = ZmanimTimes.time(zman, where, date, dates)
            ?: throw ArgumentException("${zman.id} does not happen on $date in ${where.name}")
        val name = when (zman) {
            Zman.HAVDALAH -> ZmanimTimes.havdalahName(date, dates)
            else -> zman.label
        }
        val label = when {
            date == today -> name
            zman == Zman.HAVDALAH && ChronoUnit.DAYS.between(today, date) in 0..6 -> name
            else -> "$name ${HebrewText.relativeDay(date, today)}"
        }
        BuiltinResult(
            data = mapOf(
                "time" to Values.hm(time),
                "label" to label,
                "name" to name,
                "date" to date.toString(),
                "city" to where.name,
            ),
        )
    }

    private fun nextDay(from: LocalDate, test: (LocalDate) -> Boolean): LocalDate =
        generateSequence(from) { it.plusDays(1) }.take(MAX_DAYS).firstOrNull(test)
            ?: throw ArgumentException("nothing within $MAX_DAYS days")

    private companion object {
        const val MAX_DAYS = 60
    }
}

/** The times of [Zman]s at a place: shared by `zmanim.get` and [DayZmanim]. */
internal object ZmanimTimes {
    /**
     * "צאת החג" when [date] is a holiday on which work is forbidden, else "צאת השבת", also on a Shabbat of Hanukkah,
     * Rosh Chodesh or Chol HaMoed.
     */
    fun havdalahName(date: LocalDate, dates: HebrewDates): String =
        if (dates.calendar(date).isYomTovAssurBemelacha) "צאת החג" else "צאת השבת"

    fun time(zman: Zman, where: ZmanimPlace, date: LocalDate, dates: HebrewDates): LocalTime? {
        val location = GeoLocation(where.name, where.latitude, where.longitude, where.elevation, where.zone)
        val calendar = ZmanimCalendar(location).apply {
            localDate = date
            candleLightingOffset = where.candleLightingMinutes.toDouble()
        }
        val instant: Instant? = when (zman) {
            Zman.CANDLE_LIGHTING -> {
                // Candle lighting on a Shabbat or holiday night (a holiday right after Shabbat) is after nightfall.
                val holy = dates.calendar(date).isAssurBemelacha
                if (holy) calendar.tzaisGeonim8Point5Degrees else calendar.candleLighting
            }

            Zman.HAVDALAH, Zman.TZEIT -> calendar.tzaisGeonim8Point5Degrees

            Zman.SUNRISE -> calendar.seaLevelSunrise

            Zman.SUNSET -> calendar.seaLevelSunset

            Zman.CHATZOT -> calendar.chatzosHayom
        }
        val local = instant?.atZone(where.zone)?.toLocalTime() ?: return null
        return when (zman.rounding) {
            Rounding.DOWN -> local.truncatedTo(ChronoUnit.MINUTES)

            Rounding.UP -> {
                val whole = local.second == 0 && local.nano == 0
                if (whole) local else local.truncatedTo(ChronoUnit.MINUTES).plusMinutes(1)
            }

            Rounding.NEAREST -> local.plusSeconds(30).truncatedTo(ChronoUnit.MINUTES)
        }
    }
}

internal enum class Rounding { DOWN, UP, NEAREST }

internal enum class Zman(val id: String, val label: String, val rounding: Rounding) {
    CANDLE_LIGHTING("candle_lighting", "הדלקת נרות", Rounding.DOWN),
    HAVDALAH("havdalah", "צאת השבת", Rounding.UP),
    SUNRISE("sunrise", "זריחה", Rounding.UP),
    SUNSET("sunset", "שקיעה", Rounding.DOWN),
    TZEIT("tzeit", "צאת הכוכבים", Rounding.UP),
    CHATZOT("chatzot", "חצות היום", Rounding.NEAREST),
}

/** A time by its Hebrew name: "שקיעה" at 16:37, "צאת השבת" at 17:19. */
data class NamedTime(val name: String, val at: LocalDateTime)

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
     * the evening. Sunset is the one `zmanim.get` gives (at sea level, rounded down to the minute).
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

    private fun sunset(date: LocalDate, place: ZmanimPlace): LocalTime? =
        ZmanimTimes.time(Zman.SUNSET, place, date, HebrewDates(place.inIsrael))

    /** The next of the day's sunrise, midday, sunset and nightfall after [now] at [place]; null after nightfall. */
    fun next(now: LocalDateTime, place: ZmanimPlace = ZmanimPlaces.JERUSALEM): NamedTime? {
        val dates = HebrewDates(place.inIsrael)
        val day = now.toLocalDate()
        return DAY.asSequence().mapNotNull { zman ->
            ZmanimTimes.time(zman, place, day, dates)?.let { NamedTime(zman.label, day.atTime(it)) }
        }.firstOrNull { it.at.isAfter(now) }
    }

    private const val WEEK = 7L
    private val DAY = listOf(Zman.SUNRISE, Zman.CHATZOT, Zman.SUNSET, Zman.TZEIT)
}

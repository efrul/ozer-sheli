package io.github.efrul.ozersheli.builtins

import io.github.efrul.ozersheli.engine.HebrewText
import io.github.efrul.ozersheli.engine.Values
import java.time.Duration
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.abs

/**
 * What time it is elsewhere ("מה השעה בלונדון"), by the rules of the time zones that come with Java, and with Android: no
 * network is asked. The places are those of [ZmanimPlaces] and some more cities that people ask of, which have a clock
 * here and no zmanim.
 */
internal object WorldClock {
    /** The clock of a place: its [name] with the ב of being there, and its [zone]. */
    data class Place(val name: String, val zone: ZoneId)

    /** id | name | zone. */
    private val MORE = """
        israel|ישראל|Asia/Jerusalem
        berlin|ברלין|Europe/Berlin
        frankfurt|פרנקפורט|Europe/Berlin
        munich|מינכן|Europe/Berlin
        rome|רומא|Europe/Rome
        milan|מילאנו|Europe/Rome
        madrid|מדריד|Europe/Madrid
        barcelona|ברצלונה|Europe/Madrid
        lisbon|ליסבון|Europe/Lisbon
        amsterdam|אמסטרדם|Europe/Amsterdam
        brussels|בריסל|Europe/Brussels
        vienna|וינה|Europe/Vienna
        prague|פראג|Europe/Prague
        budapest|בודפשט|Europe/Budapest
        warsaw|ורשה|Europe/Warsaw
        krakow|קרקוב|Europe/Warsaw
        kyiv|קייב|Europe/Kiev
        uman|אומן|Europe/Kiev
        athens|אתונה|Europe/Athens
        istanbul|איסטנבול|Europe/Istanbul
        zurich|ציריך|Europe/Zurich
        geneva|ז'נבה|Europe/Zurich
        stockholm|שטוקהולם|Europe/Stockholm
        copenhagen|קופנהגן|Europe/Copenhagen
        oslo|אוסלו|Europe/Oslo
        helsinki|הלסינקי|Europe/Helsinki
        dublin|דבלין|Europe/Dublin
        bucharest|בוקרשט|Europe/Bucharest
        sofia|סופיה|Europe/Sofia
        cyprus|קפריסין|Asia/Nicosia
        tbilisi|טביליסי|Asia/Tbilisi
        baku|באקו|Asia/Baku
        dubai|דובאי|Asia/Dubai
        cairo|קהיר|Africa/Cairo
        morocco|מרוקו|Africa/Casablanca
        addis_ababa|אדיס אבבה|Africa/Addis_Ababa
        nairobi|ניירובי|Africa/Nairobi
        mumbai|מומבאי|Asia/Kolkata
        delhi|דלהי|Asia/Kolkata
        kathmandu|קטמנדו|Asia/Kathmandu
        bangkok|בנגקוק|Asia/Bangkok
        singapore|סינגפור|Asia/Singapore
        hong_kong|הונג קונג|Asia/Hong_Kong
        beijing|בייג'ינג|Asia/Shanghai
        shanghai|שנגחאי|Asia/Shanghai
        tokyo|טוקיו|Asia/Tokyo
        seoul|סיאול|Asia/Seoul
        manila|מנילה|Asia/Manila
        sydney|סידני|Australia/Sydney
        auckland|אוקלנד|Pacific/Auckland
        chicago|שיקגו|America/Chicago
        boston|בוסטון|America/New_York
        washington|וושינגטון|America/New_York
        philadelphia|פילדלפיה|America/New_York
        atlanta|אטלנטה|America/New_York
        houston|יוסטון|America/Chicago
        dallas|דאלאס|America/Chicago
        denver|דנבר|America/Denver
        las_vegas|לאס וגאס|America/Los_Angeles
        san_francisco|סן פרנסיסקו|America/Los_Angeles
        seattle|סיאטל|America/Los_Angeles
        vancouver|ונקובר|America/Vancouver
        mexico_city|מקסיקו סיטי|America/Mexico_City
        panama|פנמה|America/Panama
        sao_paulo|סאו פאולו|America/Sao_Paulo
        rio|ריו דה ז'נרו|America/Sao_Paulo
        santiago|סנטיאגו|America/Santiago
        bogota|בוגוטה|America/Bogota
        lima|לימה|America/Lima
        hawaii|הוואי|Pacific/Honolulu
    """.trimIndent().lines().associate { line ->
        val (id, name, zone) = line.split('|')
        id to Place(name, ZoneId.of(zone))
    }

    /** The place whose id or name is [said], or null. */
    fun find(said: String): Place? = MORE[said.trim().lowercase()]
        ?: ZmanimPlaces.find(said)?.let { Place(it.name, it.zone) }
        ?: HebrewKeys.key(said).let { key -> MORE.values.firstOrNull { HebrewKeys.key(it.name) == key } }

    /** [now], of the clock of [from], on the clock of [place]. */
    fun at(place: Place, now: LocalDateTime, from: ZoneId): LocalDateTime =
        now.atZone(from).withZoneSameInstant(place.zone).toLocalDateTime()

    /** "בלונדון השעה 17:00, שעתיים פחות מכאן.", and with the day when it is another one there ("כבר מחר, 02:00"). */
    fun text(place: Place, now: LocalDateTime, there: LocalDateTime): String {
        val day = when (ChronoUnit.DAYS.between(now.toLocalDate(), there.toLocalDate())) {
            0L -> "השעה"
            1L -> "כבר מחר, והשעה"
            else -> "עדיין אתמול, והשעה"
        }
        val minutes = Duration.between(now, there).toMinutes()
        val beside = when {
            minutes == 0L -> "כמו כאן"
            minutes < 0 -> "${HebrewText.duration(abs(minutes) * SECONDS)} פחות מכאן"
            else -> "${HebrewText.duration(minutes * SECONDS)} יותר מכאן"
        }
        return "ב${place.name} $day ${Values.hm(there.toLocalTime())}, $beside."
    }

    private const val SECONDS = 60L
}

package io.github.efrul.ozersheli.executors

import android.Manifest
import android.hardware.GeomagneticField
import io.github.efrul.ozersheli.builtins.Localities
import io.github.efrul.ozersheli.builtins.ZmanimPlace
import io.github.efrul.ozersheli.builtins.ZmanimPlaces
import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import io.github.efrul.ozersheli.platform.Compass
import io.github.efrul.ozersheli.platform.MissingAccess
import io.github.efrul.ozersheli.platform.PositionSource
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * `compass.read { to? }`: which way the phone points, and where `north`, `east`, `south`, `west` or `jerusalem` is from
 * it → `heading` and `bearing` in degrees from the true north, `turn` (degrees to the right, below 0 to the left) and
 * `text` ("ירושלים בדרום־מזרח, בערך 95 ק״מ מכאן. זה 30 מעלות ימינה מהכיוון של הטלפון."). It works offline.
 *
 * The way to Jerusalem is from the phone's position, and without it from the city of the zmanim, when that is far
 * enough from Jerusalem for the city to do. A phone without a compass is told the way by the winds alone.
 */
class CompassRead(
    private val compass: Compass,
    private val position: PositionSource,
    private val city: suspend () -> ZmanimPlace,
) : Builtin {
    override val id = "compass.read"

    private class Place(val latitude: Double, val longitude: Double, val name: String?)

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val to = Args.string(args, "to")
        val place = if (to == JERUSALEM) {
            where() ?: return BuiltinResult.fail(MissingAccess.reason(Manifest.permission.ACCESS_FINE_LOCATION))
        } else {
            city().let { Place(it.latitude, it.longitude, null) }
        }
        val holy = ZmanimPlaces.JERUSALEM
        val bearing = when (to) {
            null -> null
            JERUSALEM -> bearing(place.latitude, place.longitude, holy.latitude, holy.longitude)
            else -> WAYS[to] ?: return BuiltinResult.fail("compass.read: unknown way '$to'")
        }
        val magnetic = compass.heading()
        if (magnetic == null && to != JERUSALEM) return BuiltinResult.fail("compass.read: no_compass")
        // A compass shows the magnetic north, which in Israel is about five degrees east of the true one.
        val millis = context.now.atZone(context.zone).toInstant().toEpochMilli()
        val east = GeomagneticField(place.latitude.toFloat(), place.longitude.toFloat(), 0f, millis).declination
        val heading = magnetic?.let { (it.degrees + east + 360) % 360 }
        val turn = if (heading == null || bearing == null) null else (bearing - heading + 540) % 360 - 180
        val distance = Localities.distanceKm(place.latitude, place.longitude, holy.latitude, holy.longitude)
        val lines = listOfNotNull(
            if (to == JERUSALEM && bearing != null) jerusalem(bearing, distance, place.name) else null,
            if (to == null) heading?.let { "הטלפון פונה ל${wind(it)} (${it.roundToInt() % 360}°)." } else null,
            if (to != null && turn != null) turning(turn, to) else null,
            "אין בטלפון מצפן, ולכן רק לפי רוחות השמיים.".takeIf { magnetic == null },
            UNSURE.takeIf { magnetic?.sure == false },
        )
        return BuiltinResult(
            data = mapOf(
                "heading" to heading?.roundToInt()?.rem(360),
                "bearing" to bearing?.roundToInt()?.rem(360),
                "turn" to turn?.roundToInt(),
                "text" to lines.joinToString(" "),
            ),
        )
    }

    /** "ירושלים בדרום־מזרח, בערך 95 ק״מ מכאן (לפי חיפה)."; from Jerusalem itself, the way to the Temple Mount. */
    private fun jerusalem(bearing: Double, distance: Double, by: String?): String {
        val from = by?.let { " (לפי $it)" }.orEmpty()
        return if (distance < IN_CITY_KM) {
            "הר הבית ב${wind(bearing)} מכאן$from."
        } else {
            "ירושלים ב${wind(bearing)}, בערך ${distance.roundToInt()} ק״מ מכאן$from."
        }
    }

    /** Where the phone is, or else the city of the zmanim; null when that is too near Jerusalem to tell the way by it. */
    private suspend fun where(): Place? {
        (position.current() as? PositionSource.Result.Found)?.fix?.let { return Place(it.latitude, it.longitude, null) }
        val city = city()
        val holy = ZmanimPlaces.JERUSALEM
        val distance = Localities.distanceKm(city.latitude, city.longitude, holy.latitude, holy.longitude)
        return if (distance < NEAR_KM) null else Place(city.latitude, city.longitude, city.name)
    }

    private fun turning(turn: Double, to: String): String {
        val what = if (to == JERUSALEM) "זה" else "ה${wind(WAYS.getValue(to))}"
        val degrees = (abs(turn) / 5).roundToInt() * 5
        return when {
            degrees <= 5 && to == JERUSALEM -> "הטלפון פונה לשם עכשיו."
            degrees <= 5 -> "הטלפון פונה עכשיו ל${wind(WAYS.getValue(to))}."
            degrees >= 170 -> "$what בדיוק מאחור."
            else -> "$what $degrees מעלות ${side(turn)} מהכיוון של הטלפון."
        }
    }

    private fun side(turn: Double) = if (turn > 0) "ימינה" else "שמאלה"

    companion object {
        const val JERUSALEM = "jerusalem"
        private const val NEAR_KM = 15.0
        private const val IN_CITY_KM = 8.0
        private const val UNSURE = "המצפן לא בטוח: כדאי להתרחק ממתכת, להזיז את הטלפון בצורת 8 ולשאול שוב."
        private val WAYS = mapOf("north" to 0.0, "east" to 90.0, "south" to 180.0, "west" to 270.0)
        private val WINDS =
            listOf("צפון", "צפון־מזרח", "מזרח", "דרום־מזרח", "דרום", "דרום־מערב", "מערב", "צפון־מערב")

        fun wind(degrees: Double): String = WINDS[(degrees / 45).roundToInt() % WINDS.size]

        /** The way from one point to another along the earth, in degrees from the north. */
        fun bearing(fromLatitude: Double, fromLongitude: Double, toLatitude: Double, toLongitude: Double): Double {
            val from = Math.toRadians(fromLatitude)
            val to = Math.toRadians(toLatitude)
            val across = Math.toRadians(toLongitude - fromLongitude)
            val east = sin(across) * cos(to)
            val north = cos(from) * sin(to) - sin(from) * cos(to) * cos(across)
            return (Math.toDegrees(atan2(east, north)) + 360) % 360
        }
    }
}

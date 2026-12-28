package io.github.efrul.ozersheli.executors

import android.Manifest
import io.github.efrul.ozersheli.builtins.Localities
import io.github.efrul.ozersheli.builtins.Locality
import io.github.efrul.ozersheli.data.repo.HebrewText
import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import io.github.efrul.ozersheli.platform.HeadingSource
import io.github.efrul.ozersheli.platform.MissingAccess
import io.github.efrul.ozersheli.platform.NoFix
import io.github.efrul.ozersheli.platform.PositionSource
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * `compass.read { toward? }` → `heading` (degrees from the north), `side` ("צפון־מזרח") and `text`: which way the phone
 * faces, and where the north is from there. With `toward`, a locality of the bundled list ([Localities]) or a holy place
 * of Jerusalem, also `bearing`, and `text` says where to turn: "ירושלים בכיוון דרום־מזרח: מימין.". That takes the phone's
 * position, and without access to it fails with `permission android.permission.ACCESS_FINE_LOCATION`, as `location.here`.
 * A place that is not on the list, or a phone with no compass, is a failure.
 */
class CompassRead(
    private val heading: HeadingSource,
    private val position: PositionSource,
    private val localities: () -> List<Locality> = { Localities.all },
) : Builtin {
    override val id = "compass.read"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val toward = Args.string(args, "toward")
        val place = toward?.let { find(it) ?: return BuiltinResult.fail("unknown place") }
        val from = place?.let {
            when (val found = position.current()) {
                is PositionSource.Result.Found -> found.fix

                is PositionSource.Result.Missing -> return BuiltinResult.fail(
                    when (found.why) {
                        NoFix.PERMISSION -> MissingAccess.reason(Manifest.permission.ACCESS_FINE_LOCATION)
                        NoFix.OFF -> "location off"
                        NoFix.TIMEOUT -> "no position"
                    },
                )
            }
        }
        val faces = heading.current() ?: return BuiltinResult.fail("no compass")
        val bearing = from?.let { bearing(it.latitude, it.longitude, place.latitude, place.longitude) }
        val text = if (bearing == null) {
            "הטלפון פונה ל${side(faces.toDouble())}. הצפון ${turn(-faces.toDouble())}."
        } else {
            "${place.name} בכיוון ${side(bearing)}: ${turn(bearing - faces)}."
        }
        return BuiltinResult(
            data = mapOf(
                "heading" to faces.roundToInt() % FULL,
                "side" to side(faces.toDouble()),
                "bearing" to bearing?.let { it.roundToInt() % FULL },
                "text" to text,
            ),
        )
    }

    private fun find(name: String): Locality? {
        val said = HebrewText.normalize(name)
        val holy = HOLY.any { said == HebrewText.normalize(it) }
        if (holy) {
            return Locality(
                if ("כותל" in
                    said
                ) {
                    "הכותל"
                } else {
                    name.trim()
                },
                MOUNT_LATITUDE,
                MOUNT_LONGITUDE,
                population = 0,
            )
        }
        return localities().filter { HebrewText.normalize(it.name) == said }.maxByOrNull { it.population }
    }

    companion object {
        private const val FULL = 360
        private val SIDES =
            listOf("צפון", "צפון־מזרח", "מזרח", "דרום־מזרח", "דרום", "דרום־מערב", "מערב", "צפון־מערב")
        private val HOLY =
            listOf("ירושלים", "הר הבית", "בית המקדש", "מקום המקדש", "כותל", "הכותל", "כותל המערבי", "הכותל המערבי")

        // The Temple Mount: whoever asks for the direction of Jerusalem mostly asks where to face in prayer.
        private const val MOUNT_LATITUDE = 31.7780
        private const val MOUNT_LONGITUDE = 35.2354

        /** The side of the world at [degrees] from the north: "דרום־מזרח" for 135. */
        fun side(degrees: Double): String = SIDES[(((degrees % FULL + FULL) % FULL) / 45).roundToInt() % SIDES.size]

        /** Where something is that is [degrees] clockwise from ahead: "ישר קדימה", "מימין", "מאחור ומשמאל". */
        fun turn(degrees: Double): String {
            val off = ((degrees + 180) % FULL + FULL) % FULL - 180
            val hand = if (off > 0) "ימין" else "שמאל"
            return when {
                abs(off) <= 15 -> "ישר קדימה"
                abs(off) <= 60 -> "קדימה ומ$hand"
                abs(off) < 120 -> "מ$hand"
                abs(off) < 165 -> "מאחור ומ$hand"
                else -> "מאחור"
            }
        }

        /** The direction from one point to another on the globe, in degrees from the north, 0 until 360. */
        fun bearing(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
            val from = Math.toRadians(lat1)
            val to = Math.toRadians(lat2)
            val turn = Math.toRadians(lon2 - lon1)
            val y = sin(turn) * cos(to)
            val x = cos(from) * sin(to) - sin(from) * cos(to) * cos(turn)
            return (Math.toDegrees(atan2(y, x)) + FULL) % FULL
        }
    }
}

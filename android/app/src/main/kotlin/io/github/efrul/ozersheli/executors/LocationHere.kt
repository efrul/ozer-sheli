package io.github.efrul.ozersheli.executors

import android.Manifest
import io.github.efrul.ozersheli.builtins.Localities
import io.github.efrul.ozersheli.builtins.Locality
import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import io.github.efrul.ozersheli.engine.HebrewText
import io.github.efrul.ozersheli.platform.Fix
import io.github.efrul.ozersheli.platform.MissingAccess
import io.github.efrul.ozersheli.platform.NoFix
import io.github.efrul.ozersheli.platform.PositionSource
import io.github.efrul.ozersheli.platform.TransitAnswer
import io.github.efrul.ozersheli.platform.TransitApi
import org.json.JSONObject
import java.util.Locale
import kotlin.math.roundToInt

/**
 * `location.here`: the position from GPS, and the locality it is in or nearest to, from the bundled list
 * ([Localities]) → `latitude`, `longitude`, `accuracy`, `place`, `distanceKm`, `inside`, `geo` and `text` ("המיקום:
 * ירושלים.", "המיקום: ליד צור הדסה, בערך 2 ק״מ ממנו."). Offline: no address, only the locality. Without location access
 * it fails with `permission android.permission.ACCESS_FINE_LOCATION`, and the card asks for it.
 */
class LocationHere(
    private val position: PositionSource,
    private val transit: TransitApi? = null,
    private val localities: () -> List<Locality> = { Localities.all },
) : Builtin {
    override val id = "location.here"
    override val permissions: Set<String> = setOf(Manifest.permission.ACCESS_FINE_LOCATION)

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult =
        when (val found = position.current()) {
            is PositionSource.Result.Missing -> when (found.why) {
                NoFix.PERMISSION -> BuiltinResult.fail(MissingAccess.reason(Manifest.permission.ACCESS_FINE_LOCATION))
                NoFix.OFF -> BuiltinResult.fail("location off")
                NoFix.TIMEOUT -> BuiltinResult.fail("no position")
            }

            is PositionSource.Result.Found -> {
                val data = Whereabouts.of(found.fix, localities())
                val stop = nearestStop(found.fix)
                BuiltinResult(data = if (stop == null) data else data + ("text" to "${data["text"]}\n$stop"))
            }
        }

    /**
     * With Moovidos, the nearest stop and its street, as one more line. Only once the user has approved the assistant
     * there, so that "איפה אני" never brings up Moovidos's dialog.
     */
    private suspend fun nearestStop(fix: Fix): String? {
        val api = transit?.takeIf { it.approved } ?: return null
        val query = JSONObject().put(
            "type",
            "nearby",
        ).put("lat", fix.latitude).put("lon", fix.longitude).put("limit", 1)
        val stop = (api.query(query) as? TransitAnswer.Ok)?.data?.optJSONArray("stops")?.optJSONObject(0) ?: return null
        return TransitText.nearest(stop)
    }
}

/** Where a position is, in words. */
internal object Whereabouts {
    /** Farther than this from every locality, the answer gives the distance from the nearest instead of "ליד". */
    private const val NEAR_KM = 15.0

    /** A position older than this says so: it is where the phone was. */
    private const val OLD_MS = 10 * 60 * 1000L

    fun of(fix: Fix, places: List<Locality>): Map<String, Any?> {
        val found = Localities.at(fix.latitude, fix.longitude, places)
        val place = found?.locality
        val km = found?.distanceKm ?: 0.0
        val lat = "%.5f".format(Locale.ROOT, fix.latitude)
        val lon = "%.5f".format(Locale.ROOT, fix.longitude)
        val where = when {
            place == null -> "המיקום נמצא, אבל אין ברשימה יישוב קרוב."
            found?.inside == true -> "המיקום: ${place.name}."
            km < NEAR_KM -> "המיקום: ליד ${place.name}, בערך ${kilometers(km)} ממנו."
            else -> "המיקום: בערך ${kilometers(km)} ${hebrewPrefix("מ", place.name)}."
        }
        val age = when {
            fix.ageMillis > OLD_MS -> "\nזה המיקום האחרון שנמצא, מלפני ${HebrewText.duration(fix.ageMillis / 1000)}."
            else -> ""
        }
        return mapOf(
            "latitude" to fix.latitude,
            "longitude" to fix.longitude,
            "accuracy" to fix.accuracyMeters?.roundToInt(),
            "place" to place?.name,
            "distanceKm" to (km * 10).roundToInt() / 10.0,
            "inside" to (found?.inside == true),
            "geo" to "geo:$lat,$lon?q=$lat,$lon",
            "lat" to lat,
            "lon" to lon,
            "text" to where + age,
        )
    }

    /** "קילומטר", "2 ק״מ". */
    private fun kilometers(km: Double): String {
        val rounded = km.roundToInt().coerceAtLeast(1)
        return if (rounded == 1) "קילומטר" else "$rounded ק״מ"
    }
}

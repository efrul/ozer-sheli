package io.github.efrul.ozersheli.builtins

import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** A town, village or city with its Hebrew name ("איפה אני"), and its height above the sea in meters ([elevation]). */
data class Locality(
    val name: String,
    val latitude: Double,
    val longitude: Double,
    val population: Int,
    val elevation: Int = 0,
)

/** The locality nearest to a point, or the one it is in ([inside]), and how far its center is. */
data class NearestLocality(val locality: Locality, val distanceKm: Double, val inside: Boolean = false)

/**
 * The localities of Israel, Judea and Samaria with a Hebrew name, from GeoNames (CC BY 4.0;
 * `tools/places/build_localities.py`), bundled with the app so that "איפה אני" works offline. GeoNames is not complete:
 * a locality without a Hebrew name there is missing, and the nearest one is named instead.
 */
object Localities {
    val all: List<Locality> by lazy { load() }

    /** The locality nearest to [latitude], [longitude], or null when the list is empty. */
    fun nearest(latitude: Double, longitude: Double, localities: List<Locality> = all): NearestLocality? = localities
        .map { NearestLocality(it, distanceKm(latitude, longitude, it.latitude, it.longitude)) }
        .minByOrNull { it.distanceKm }

    /**
     * The locality [latitude], [longitude] is in, or else the nearest one; null when the list is empty. GeoNames gives a
     * point and not a boundary, so a place reaches [radiusKm] from its center. Within the reach of several, it is the
     * one whose center is nearest relative to its size: a village inside a city's reach, near the village's center, is
     * the village.
     */
    fun at(latitude: Double, longitude: Double, localities: List<Locality> = all): NearestLocality? {
        val measured = localities.map {
            NearestLocality(it, distanceKm(latitude, longitude, it.latitude, it.longitude))
        }
        val inside = measured.filter { it.distanceKm <= radiusKm(it.locality) }
            .minByOrNull { it.distanceKm / radiusKm(it.locality) }
        return inside?.copy(inside = true) ?: measured.minByOrNull { it.distanceKm }
    }

    /** How far from its center a place still counts as inside it: a village about a kilometer, Jerusalem about seven. */
    fun radiusKm(place: Locality): Double = 1.0 + 0.6 * sqrt(place.population / 10_000.0)

    /** Great-circle distance in kilometers (haversine). */
    fun distanceKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2).pow(2) + cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2).pow(2)
        return 2 * EARTH_RADIUS_KM * asin(sqrt(a))
    }

    /** One line a place: name, latitude, longitude, population, elevation, tab separated; "#" starts a comment. */
    fun parse(text: String): List<Locality> = text.lineSequence()
        .filter { it.isNotBlank() && !it.startsWith("#") }
        .mapNotNull { line ->
            val parts = line.split('\t')
            if (parts.size < 3) return@mapNotNull null
            val lat = parts[1].toDoubleOrNull() ?: return@mapNotNull null
            val lon = parts[2].toDoubleOrNull() ?: return@mapNotNull null
            fun number(i: Int) = parts.getOrNull(i)?.trim()?.toIntOrNull() ?: 0
            Locality(parts[0].trim(), lat, lon, population = number(3), elevation = number(4))
        }
        .toList()

    private fun load(): List<Locality> {
        val stream = Localities::class.java.getResourceAsStream(RESOURCE) ?: return emptyList()
        return stream.bufferedReader(Charsets.UTF_8).use { parse(it.readText()) }
    }

    private const val RESOURCE = "localities.tsv"
    private const val EARTH_RADIUS_KM = 6371.0
}

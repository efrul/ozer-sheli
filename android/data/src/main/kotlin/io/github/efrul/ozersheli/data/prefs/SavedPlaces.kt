package io.github.efrul.ozersheli.data.prefs

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import java.util.UUID

/** Where a saved place is, in degrees: arriving there or leaving it can start an automation (`trigger.place`). */
data class SavedPosition(val latitude: Double, val longitude: Double) {
    /** "latitude,longitude", as it is kept and as map apps take it. */
    override fun toString(): String = "$latitude,$longitude"

    companion object {
        /** [text] as "latitude,longitude", also with a space as map apps copy it; null for anything else. */
        fun parse(text: String): SavedPosition? {
            val parts = text.split(',')
            if (parts.size != 2) return null
            val latitude = parts[0].trim().toDoubleOrNull()?.takeIf { it in -90.0..90.0 } ?: return null
            val longitude = parts[1].trim().toDoubleOrNull()?.takeIf { it in -180.0..180.0 } ?: return null
            return SavedPosition(latitude, longitude)
        }
    }
}

/**
 * A place the user saved, for "נווט הביתה" and for automations that wait for arriving there. [HOME] and [WORK] are always
 * there and the app names them; the others the user adds, and names each.
 */
data class SavedPlace(
    /** [HOME], [WORK], or what an added place got when it was saved: it never changes, whatever the place is called. */
    val id: String,
    /** What the user calls an added place. */
    val name: String = "",
    /** As the user wrote it: it goes to a map app's search as it is. */
    val address: String? = null,
    /** Where it is, once it was saved while being there. */
    val position: SavedPosition? = null,
) {
    val isAdded: Boolean get() = id != HOME && id != WORK

    /** There is where to go: an address, or a position. */
    val isKnown: Boolean get() = address != null || position != null

    companion object {
        const val HOME = "home"
        const val WORK = "work"

        /** An id for a place that is added to [places]. */
        internal fun newId(places: List<SavedPlace>): String = generateSequence {
            UUID.randomUUID().toString().take(ID_LENGTH)
        }.first { id -> places.none { it.id == id } }

        private const val ID_LENGTH = 8
    }
}

/** The added places as the settings keep them: a JSON array, in the order they were added. */
internal object AddedPlaces {
    fun write(places: List<SavedPlace>): String = buildJsonArray {
        for (place in places) {
            add(
                buildJsonObject {
                    put("id", place.id)
                    put("name", place.name)
                    place.address?.let { put("address", it) }
                    place.position?.let { put("position", it.toString()) }
                },
            )
        }
    }.toString()

    /** What [write] wrote; a place that cannot be read is left out. */
    fun read(text: String?): List<SavedPlace> {
        val array = try {
            text?.let(Json::parseToJsonElement) as? JsonArray
        } catch (_: SerializationException) {
            null
        }
        return array.orEmpty().mapNotNull { item ->
            val place = item as? JsonObject ?: return@mapNotNull null
            SavedPlace(
                id = place.text("id") ?: return@mapNotNull null,
                name = place.text("name") ?: return@mapNotNull null,
                address = place.text("address"),
                position = place.text("position")?.let(SavedPosition::parse),
            )
        }
    }

    private fun JsonObject.text(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
}

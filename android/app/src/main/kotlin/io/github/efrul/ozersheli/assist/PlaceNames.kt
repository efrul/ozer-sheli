package io.github.efrul.ozersheli.assist

import io.github.efrul.ozersheli.builtins.PlacePosition
import io.github.efrul.ozersheli.builtins.Places
import io.github.efrul.ozersheli.builtins.SavedPlaces
import io.github.efrul.ozersheli.builtins.ShulNames
import io.github.efrul.ozersheli.data.model.Shul
import io.github.efrul.ozersheli.data.prefs.SavedPlace
import io.github.efrul.ozersheli.data.prefs.SavedPosition
import io.github.efrul.ozersheli.data.repo.HebrewText
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.EntityResolver
import io.github.efrul.ozersheli.engine.EntityValue
import io.github.efrul.ozersheli.nlu.SlotType
import io.github.efrul.ozersheli.platform.ContactsDirectory
import io.github.efrul.ozersheli.skills.KnownKind
import io.github.efrul.ozersheli.skills.KnownName

/** How the place is said: "הביתה", "לחדר כושר". */
val SavedPlace.words: Places.Words get() = Places.ALL[id] ?: Places.named(name)

/** What a map app looks for to find the place: its address as the user wrote it, or its position. */
val SavedPlace.where: String? get() = address ?: position?.toString()

/**
 * The place that [name] is: by its id, by what the user calls it ("סופר" is "הסופר"), or by another name of home and work
 * ("המשרד"). Null when it is none of them.
 */
fun List<SavedPlace>.called(name: String): SavedPlace? {
    val said = name.trim()
    val key = placeKey(said).ifEmpty { return null }
    return firstOrNull { it.id == said }
        ?: firstOrNull { it.isAdded && placeKey(it.name) == key }
        ?: Places.idOf(said)?.let { id -> firstOrNull { it.id == id } }
}

/** Compared as requests are: without the article of each word, so that "בית ספר" is also "בית הספר". */
private fun placeKey(name: String): String =
    HebrewText.normalize(name).split(' ').joinToString(" ") { HebrewText.stripArticle(it) }

/** Whether a place other than [id] is called [name], so that a request could not tell them apart. */
fun List<SavedPlace>.isTaken(name: String, id: String): Boolean {
    val key = placeKey(name).ifEmpty { return false }
    return any { it.id != id && placeKey(it.words.name) == key }
}

/** The added places as the packs' lists take them: "כשאני מגיע לסבתא" waits for one of them. */
fun List<SavedPlace>.names(): Map<KnownKind, List<KnownName>> =
    mapOf(KnownKind.PLACES to filter { it.isAdded }.map { KnownName(it.id, it.name) })

/**
 * Finds a saved place that a request named, so that every tool that takes a place takes it: "נווט לסבתא בגוגל מפות" looks
 * for her address, and still says "סבתא". A place that nothing was saved for is looked for by its name. `point` is there
 * when a position is all there is, also for one that was said or passed as coordinates: some apps take it another way.
 *
 * Then come the user's synagogues (ADR-0024), by the name alone or after "בית הכנסת", and then a contact by the [address]
 * on their card, or null: "נווט לדני" goes to where he lives.
 */
class PlaceResolver(
    private val address: suspend (String) -> String? = { null },
    private val shuls: suspend () -> List<Shul> = { emptyList() },
    private val places: suspend () -> List<SavedPlace>,
) : EntityResolver {
    override suspend fun resolve(type: SlotType, query: String, context: BuiltinContext): Map<String, Any?>? {
        if (type != SlotType.PLACE) return null
        SavedPosition.parse(query)?.let { return mapOf("point" to it.toString()) }
        val saved = places()
        // "לבית של דני", "לכתובת של סבתא": whose it is.
        val whose = query.trim().replace(HOME_OF, "")
        (saved.called(query) ?: saved.called(whose))?.let { return found(it.address, it.position) }
        val shul = shuls().firstOrNull { ShulNames.same(it.name, query) }
            ?: return address(whose)?.let { mapOf("contact" to true, EntityValue.WHERE to it) }
        val position = shul.latitude?.let { latitude -> shul.longitude?.let { SavedPosition(latitude, it) } }
        return found(shul.address?.ifBlank { null }, position)
    }

    private fun found(address: String?, position: SavedPosition?): Map<String, Any?>? {
        val where = address ?: position?.toString() ?: return null
        return buildMap {
            put("saved", true)
            put(EntityValue.WHERE, where)
            if (address == null) put("point", where)
            position?.let {
                put("lat", it.latitude)
                put("lon", it.longitude)
            }
        }
    }

    private companion object {
        val HOME_OF = Regex("^ה?(בית|כתובת) של ")
    }
}

/**
 * The address of the one contact that a request named, for [PlaceResolver]: the home, when there are others. Null for a
 * town or a site that has the same name as someone ("אילת"), of [towns], and when it could be the address of several.
 */
class ContactAddresses(private val contacts: ContactsDirectory, towns: () -> Set<String>) {
    private val towns by lazy { towns().mapTo(HashSet(), HebrewText::normalize) - FAMILY }

    suspend fun of(name: String): String? {
        if (HebrewText.normalize(name) in towns) return null
        val found = contacts.addresses(name)
        return found.firstOrNull()?.takeIf { first -> found.all { it.contactId == first.contactId } }?.address
    }

    private companion object {
        /** Whose home is a place in the lexicon too. */
        val FAMILY = listOf("סבתא", "סבא", "אמא", "אימא", "אבא", "הורים", "ההורים").map(HebrewText::normalize).toSet()
    }
}

/** The saved places for `trigger.place`: where each is, and how it is said. */
class PlacesToWaitFor(private val places: suspend () -> List<SavedPlace>) : SavedPlaces {
    override suspend fun position(place: String): PlacePosition? =
        find(place)?.position?.let { PlacePosition(it.latitude, it.longitude) }

    override suspend fun words(place: String): Places.Words? = find(place)?.words

    private suspend fun find(id: String): SavedPlace? = places().firstOrNull { it.id == id }
}

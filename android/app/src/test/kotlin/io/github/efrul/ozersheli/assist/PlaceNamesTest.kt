package io.github.efrul.ozersheli.assist

import io.github.efrul.ozersheli.data.model.Shul
import io.github.efrul.ozersheli.data.prefs.SavedPlace
import io.github.efrul.ozersheli.data.prefs.SavedPosition
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.EntityValue
import io.github.efrul.ozersheli.nlu.SlotType
import io.github.efrul.ozersheli.skills.KnownKind
import io.github.efrul.ozersheli.skills.KnownName
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

/** Which saved place a request names, and what a tool that takes a place gets for it. */
class PlaceNamesTest {
    private val home = SavedPlace(SavedPlace.HOME, address = "הרצל 10, ירושלים", position = SavedPosition(31.78, 35.21))
    private val work = SavedPlace(SavedPlace.WORK)
    private val shop = SavedPlace("1", "הסופר", position = SavedPosition(31.79, 35.2))
    private val school = SavedPlace("2", "בית ספר", address = "הגפן 3, חיפה")
    private val places = listOf(home, work, shop, school)
    private val context = BuiltinContext(LocalDateTime.of(2026, 12, 23, 9, 0))

    private suspend fun resolve(said: String, type: SlotType = SlotType.PLACE) =
        PlaceResolver { places }.resolve(type, said, context)

    @Test
    fun `a place is found by its id, its name, and the other names of home and work`() {
        assertEquals(shop, places.called("1"))
        assertEquals(shop, places.called("סופר"))
        assertEquals(shop, places.called(" הסופר "))
        assertEquals(school, places.called("בית הספר"))
        assertEquals(home, places.called("הבית שלי"))
        assertEquals(work, places.called("המשרד"))
        assertNull(places.called("הסופר של שוקי"))
        assertNull(places.called(" "))
        // What the user calls a place comes before another name of home.
        val flat = SavedPlace("3", "הדירה", address = "הזית 1, אילת")
        assertEquals(flat, (places + flat).called("דירה"))
    }

    @Test
    fun `two places do not have one name`() {
        assertTrue(places.isTaken("סופר", id = ""))
        assertTrue(places.isTaken("הבית", id = ""))
        assertTrue(places.isTaken("העבודה", id = "1"))
        assertFalse("its own name", places.isTaken("סופר", id = "1"))
        assertFalse(places.isTaken("הסופר של שוקי", id = ""))
        assertFalse(places.isTaken("", id = ""))
    }

    @Test
    fun `the lists of the packs take the places that were added`() {
        val names = listOf(KnownName("1", "הסופר"), KnownName("2", "בית ספר"))
        assertEquals(mapOf(KnownKind.PLACES to names), places.names())
    }

    @Test
    fun `a tool gets where the place is`() = runTest {
        val byAddress = resolve("בית הספר")
        assertEquals("הגפן 3, חיפה", byAddress?.get("where"))
        assertFalse("an address is searched for", "point" in byAddress.orEmpty())
        val byPosition = resolve("הסופר")
        assertEquals("31.79,35.2", byPosition?.get("where"))
        assertEquals("31.79,35.2", byPosition?.get("point"))
        assertEquals(31.79, byPosition?.get("lat"))
        assertEquals("הרצל 10, ירושלים", resolve("הבית")?.get("where"))
        assertNull("nothing was saved for it", resolve("העבודה"))
        assertNull(resolve("דיזנגוף סנטר"))
        assertNull("another kind of name", resolve("הסופר", SlotType.CONTACT))
        assertEquals(mapOf("point" to "31.77,35.23"), resolve("31.77,35.23"))
    }

    @Test
    fun `a synagogue of the user is a place too, after the saved places`() = runTest {
        val shuls = listOf(
            Shul(1, "אוהל משה", address = "הדקל 5, חולון", createdAt = 0, updatedAt = 0),
            Shul(2, "היכל שלום", createdAt = 0, updatedAt = 0, latitude = 31.5, longitude = 35.0),
            Shul(3, "הגדול", createdAt = 0, updatedAt = 0),
            Shul(4, "בית ספר", address = "אחרת", createdAt = 0, updatedAt = 0),
        )
        val resolver = PlaceResolver(shuls = { shuls }) { places }
        suspend fun at(said: String) = resolver.resolve(SlotType.PLACE, said, context)
        assertEquals("הדקל 5, חולון", at("בית הכנסת אוהל משה")?.get(EntityValue.WHERE))
        assertEquals("31.5,35.0", at("היכל שלום")?.get("point"))
        assertNull("looked for by its name", at("הגדול"))
        assertEquals("הגפן 3, חיפה", at("בית ספר")?.get(EntityValue.WHERE))
    }
}

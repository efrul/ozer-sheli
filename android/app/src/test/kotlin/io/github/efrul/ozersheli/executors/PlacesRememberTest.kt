package io.github.efrul.ozersheli.executors

import io.github.efrul.ozersheli.data.prefs.SavedPlace
import io.github.efrul.ozersheli.data.prefs.SavedPosition
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.platform.Fix
import io.github.efrul.ozersheli.platform.NoFix
import io.github.efrul.ozersheli.platform.PositionSource
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDateTime

/** `places.remember`: where the phone is now becomes the position of a place, and undo puts back what was there. */
class PlacesRememberTest {
    private val context = BuiltinContext(LocalDateTime.parse("2026-12-20T18:00"))
    private val places = mutableListOf(
        SavedPlace(SavedPlace.HOME, address = "הרצל 10, ירושלים"),
        SavedPlace(SavedPlace.WORK, position = SavedPosition(32.08, 34.78)),
        SavedPlace("1", "הסופר"),
    )
    private val positions get() = places.filter { it.position != null }.associate { it.id to it.position }
    private var result: PositionSource.Result = PositionSource.Result.Found(Fix(31.7780, 35.2354, 12f, 5_000))

    private val remember = PlacesRemember(
        position = object : PositionSource {
            override suspend fun current() = result
        },
        places = { places.toList() },
        save = { place ->
            val saved = if (place.id.isEmpty()) place.copy(id = "new") else place
            if (!places.removeIf { it.id == saved.id }) assertEquals("new", saved.id)
            saved.also(places::add)
        },
        remove = { id -> places.removeIf { it.id == id } },
    )

    @Test
    fun `the position now is saved for the place, with the words to say it`() = runTest {
        val home = remember.invoke(mapOf("place" to "home"), context)
        assertEquals(SavedPosition(31.7780, 35.2354), positions["home"])
        assertEquals("home", home.data["place"])
        assertEquals("הבית", home.data["label"])
        assertEquals(12L, home.data["accuracy"])
        assertEquals("שמרתי את המיקום הנוכחי בתור הבית.", home.data["text"])
        // Undo: there was no position for home before.
        checkNotNull(home.undo).invoke()
        assertNull(positions["home"])

        val work = remember.invoke(mapOf("place" to "work"), context)
        assertEquals("שמרתי את המיקום הנוכחי בתור העבודה.", work.data["text"])
        assertEquals(SavedPosition(31.7780, 35.2354), positions["work"])
        checkNotNull(work.undo).invoke()
        assertEquals("undo puts back the position before", SavedPosition(32.08, 34.78), positions["work"])
    }

    @Test
    fun `any other name is a new place`() = runTest {
        val here = SavedPosition(31.7780, 35.2354)
        val grandma = remember.invoke(mapOf("place" to "סבתא"), context)
        assertEquals("שמרתי את המיקום הנוכחי בתור סבתא.", grandma.data["text"])
        assertEquals(true, grandma.data["added"])
        assertEquals(SavedPlace("new", "סבתא", position = here), places.last())
        checkNotNull(grandma.undo).invoke()
        assertEquals("a place that is new is gone", setOf("home", "work", "1"), places.map { it.id }.toSet())
        // One that is there is found with and without its ה, and keeps the rest of what was saved for it.
        val shop = remember.invoke(mapOf("place" to "סופר"), context)
        assertEquals("1", shop.data["place"])
        assertEquals(false, shop.data["added"])
        val home = remember.invoke(mapOf("place" to "הבית שלי"), context)
        assertEquals("home", home.data["place"])
        assertEquals("הרצל 10, ירושלים", places.first { it.id == "home" }.address)
    }

    @Test
    fun `an old or rough position is not saved, since it may be somewhere else`() = runTest {
        result = PositionSource.Result.Found(Fix(31.7780, 35.2354, 12f, ageMillis = 30 * 60 * 1000L))
        assertEquals("no fresh position", remember.invoke(mapOf("place" to "home"), context).error)
        result = PositionSource.Result.Found(Fix(31.7780, 35.2354, 1_800f, ageMillis = 1_000))
        assertEquals("position not precise: 1800", remember.invoke(mapOf("place" to "home"), context).error)
        assertNull(positions["home"])
        // Without an accuracy it is saved: GPS that does not say is still GPS.
        result = PositionSource.Result.Found(Fix(31.7780, 35.2354, null, ageMillis = 1_000))
        assertNotNull(remember.invoke(mapOf("place" to "home"), context).undo)
    }

    @Test
    fun `no position, no access, or no place fails`() = runTest {
        result = PositionSource.Result.Missing(NoFix.PERMISSION)
        assertEquals(
            "permission android.permission.ACCESS_FINE_LOCATION",
            remember.invoke(mapOf("place" to "home"), context).error,
        )
        result = PositionSource.Result.Missing(NoFix.OFF)
        assertEquals("location off", remember.invoke(mapOf("place" to "home"), context).error)
        result = PositionSource.Result.Missing(NoFix.TIMEOUT)
        assertEquals("no position", remember.invoke(mapOf("place" to "home"), context).error)
        assertEquals("missing place", remember.invoke(emptyMap(), context).error)
        assertEquals(setOf("work"), positions.keys)
    }
}

package io.github.efrul.ozersheli.executors

import android.app.Application
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.data.prefs.SavedPlace
import io.github.efrul.ozersheli.data.prefs.SavedPosition
import io.github.efrul.ozersheli.engine.BuiltinContext
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.LocalDateTime

/** `places.saved`: where the places in the settings are, by their ids and by what the user calls them. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class PlacesSavedTest {
    private val context = BuiltinContext(LocalDateTime.parse("2026-12-18T08:00"))
    private val places = PlacesSaved {
        listOf(
            SavedPlace(SavedPlace.HOME, address = "הרצל 10, ירושלים"),
            SavedPlace(SavedPlace.WORK),
            SavedPlace("1", "סבתא", address = "הנביאים 5, חיפה", position = SavedPosition(32.81, 34.99)),
            SavedPlace("2", "הסופר", position = SavedPosition(31.78, 35.21)),
        )
    }

    @Test
    fun `a saved address, with the words to say it`() = runTest {
        val home = places.invoke(mapOf("place" to "home"), context)
        assertEquals("הרצל 10, ירושלים", home.data["address"])
        assertEquals("הבית", home.data["label"])
        assertEquals("הביתה", home.data["to"])
        assertEquals(
            "geo:0,0?q=%D7%94%D7%A8%D7%A6%D7%9C%2010%2C%20%D7%99%D7%A8%D7%95%D7%A9%D7%9C%D7%99%D7%9D",
            home.data["geo"],
        )
    }

    @Test
    fun `a place that was added, by its name`() = runTest {
        val grandma = places.invoke(mapOf("place" to "סבתא"), context)
        assertEquals("1", grandma.data["place"])
        assertEquals("הנביאים 5, חיפה", grandma.data["address"])
        assertEquals("לסבתא", grandma.data["to"])
        assertEquals(32.81, grandma.data["latitude"])
        // One that was saved while being there has no address: where it is does as well.
        val shop = places.invoke(mapOf("place" to "2"), context)
        assertEquals("31.78,35.21", shop.data["address"])
        assertEquals("אל הסופר", shop.data["to"])
        assertEquals("geo:0,0?q=31.78%2C35.21", shop.data["geo"])
        assertEquals(shop.data, places.invoke(mapOf("place" to "סופר"), context).data)
    }

    @Test
    fun `no address, or no such place, fails`() = runTest {
        assertEquals("places.saved: none", places.invoke(mapOf("place" to "work"), context).error)
        assertEquals("places.saved: unknown place 'gym'", places.invoke(mapOf("place" to "gym"), context).error)
        assertEquals("missing place", places.invoke(emptyMap(), context).error)
    }
}

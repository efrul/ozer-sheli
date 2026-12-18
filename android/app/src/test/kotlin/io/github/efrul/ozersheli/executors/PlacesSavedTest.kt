package io.github.efrul.ozersheli.executors

import android.app.Application
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.engine.BuiltinContext
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.LocalDateTime

/** `places.saved`: the home and work addresses from the settings. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class PlacesSavedTest {
    private val context = BuiltinContext(LocalDateTime.parse("2026-12-18T08:00"))
    private val places = PlacesSaved { mapOf("home" to " הרצל 10, ירושלים ", "work" to null) }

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
    fun `no address, or no such place, fails`() = runTest {
        assertEquals("places.saved: none", places.invoke(mapOf("place" to "work"), context).error)
        assertEquals("places.saved: unknown place 'gym'", places.invoke(mapOf("place" to "gym"), context).error)
        assertEquals("missing place", places.invoke(emptyMap(), context).error)
    }
}

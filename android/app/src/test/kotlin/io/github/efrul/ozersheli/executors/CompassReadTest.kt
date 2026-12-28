package io.github.efrul.ozersheli.executors

import android.Manifest
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.builtins.Locality
import io.github.efrul.ozersheli.builtins.ZmanimPlace
import io.github.efrul.ozersheli.builtins.ZmanimPlaces
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.platform.Compass
import io.github.efrul.ozersheli.platform.Fix
import io.github.efrul.ozersheli.platform.Heading
import io.github.efrul.ozersheli.platform.MissingAccess
import io.github.efrul.ozersheli.platform.NoFix
import io.github.efrul.ozersheli.platform.PositionSource
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDateTime

/** "לאיזה כיוון מתפללים" and "איפה הצפון" (`compass.read`). The declination is of Android's own model of the earth. */
@RunWith(AndroidJUnit4::class)
class CompassReadTest {
    private val now = BuiltinContext(LocalDateTime.parse("2026-12-28T15:00"))
    private val haifa = ZmanimPlace("haifa", "חיפה", 32.794, 34.9896)

    private fun at(latitude: Double, longitude: Double) = object : PositionSource {
        override suspend fun current() = PositionSource.Result.Found(Fix(latitude, longitude, 10f, 0))
    }

    private val towns =
        listOf(Locality("אילת", 29.55805, 34.94821, 52_000), Locality("חיפה", 32.81841, 34.9885, 285_000))

    private val nowhere = object : PositionSource {
        override suspend fun current() = PositionSource.Result.Missing(NoFix.PERMISSION)
    }

    private suspend fun ask(
        to: String?,
        heading: Heading?,
        position: PositionSource = nowhere,
        city: ZmanimPlace = haifa,
    ) = CompassRead({ heading }, position, { city }, { towns }).invoke(mapOf("to" to to), now)

    @Test
    fun `the way to Jerusalem from where the phone is, and how far to turn`() = runTest {
        // From Beer Sheva it is to the north-east; the phone points to the magnetic north.
        val said = ask("jerusalem", Heading(0.0, true), at(31.252, 34.791)).data
        assertEquals(36, said["bearing"])
        val turn = said["turn"] as Int
        assertTrue("about 5 degrees less than from the true north: $turn", turn in 29..33)
        assertEquals("ירושלים בצפון־מזרח, בערך 72 ק״מ מכאן. זה 30 מעלות ימינה מהכיוון של הטלפון.", said["text"])
    }

    @Test
    fun `without a position it is by the city of the zmanim, and near Jerusalem it asks for one`() = runTest {
        val said = ask("jerusalem", Heading(200.0, true)).data["text"].toString()
        assertTrue(said, said.startsWith("ירושלים בדרום, בערך 115 ק״מ מכאן (לפי חיפה)."))
        assertTrue(said, "שמאלה" in said)
        assertEquals(
            Manifest.permission.ACCESS_FINE_LOCATION,
            MissingAccess.permission(ask("jerusalem", Heading(0.0, true), city = ZmanimPlaces.JERUSALEM).error),
        )
    }

    @Test
    fun `a phone without a compass tells the wind, and one that is not sure says so`() = runTest {
        val blind = ask("jerusalem", null, at(31.252, 34.791)).data["text"]
        assertEquals("ירושלים בצפון־מזרח, בערך 72 ק״מ מכאן. אין בטלפון מצפן, ולכן רק לפי רוחות השמיים.", blind)
        assertEquals("compass.read: no_compass", ask("north", null).error)
        assertTrue("בצורת 8" in ask("north", Heading(0.0, false)).data["text"].toString())
    }

    @Test
    fun `the way to a town, and Jerusalem by its names`() = runTest {
        val here = at(32.0809, 34.7806)
        val haifa = ask("חיפה", Heading(0.0, true), here).data["text"].toString()
        assertTrue(haifa, haifa.startsWith("חיפה בצפון, בערך 84 ק״מ מכאן. "))
        assertEquals(ask("jerusalem", null, here).data["text"], ask("הכותל", null, here).data["text"])
        assertEquals("compass.read: unknown place", ask("אטלנטיס", Heading(0.0, true), here).error)
        // Its own city is too near to tell the way to it by.
        assertEquals(
            Manifest.permission.ACCESS_FINE_LOCATION,
            MissingAccess.permission(ask("חיפה", Heading(0.0, true)).error),
        )
    }

    @Test
    fun `the winds, and where the phone points`() = runTest {
        assertEquals("הצפון 85 מעלות שמאלה מהכיוון של הטלפון.", ask("north", Heading(80.0, true)).data["text"])
        assertEquals("הטלפון פונה עכשיו למזרח.", ask("east", Heading(85.0, true)).data["text"])
        assertEquals("הדרום בדיוק מאחור.", ask("south", Heading(355.0, true)).data["text"])
        assertTrue(ask(null, Heading(85.0, true)).data["text"].toString().startsWith("הטלפון פונה למזרח ("))
    }

    @Test
    fun `the way of the phone is of its top when it lies, and of its back when it is held up`() {
        // Rows are east, north and up; columns are the phone's right, top and front.
        val flatToEast = floatArrayOf(0f, 1f, 0f, -1f, 0f, 0f, 0f, 0f, 1f)
        assertEquals(90.0, Compass.degrees(flatToEast), 0.01)
        val upFacingSouth = floatArrayOf(-1f, 0f, 0f, 0f, 0f, 1f, 0f, 1f, 0f)
        assertEquals(180.0, Compass.degrees(upFacingSouth), 0.01)
    }
}

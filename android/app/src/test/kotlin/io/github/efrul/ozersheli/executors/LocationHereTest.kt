package io.github.efrul.ozersheli.executors

import android.Manifest
import android.app.Application
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.builtins.Locality
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.platform.Fix
import io.github.efrul.ozersheli.platform.MissingAccess
import io.github.efrul.ozersheli.platform.NoFix
import io.github.efrul.ozersheli.platform.PositionSource
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.LocalDateTime

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class LocationHereTest {
    private val context = BuiltinContext(LocalDateTime.parse("2026-12-18T10:00"))

    private val places = listOf(
        Locality("ירושלים", 31.76904, 35.21633, 971_800),
        Locality("מבשרת ציון", 31.80000, 35.15000, 25_000),
        Locality("צור הדסה", 31.71950, 35.09660, 9_000),
        Locality("אילת", 29.55805, 34.94821, 52_000),
    )

    private fun at(lat: Double, lon: Double, ageMillis: Long = 0) = object : PositionSource {
        override suspend fun current() = PositionSource.Result.Found(Fix(lat, lon, 12f, ageMillis))
    }

    private suspend fun text(source: PositionSource) =
        LocationHere(source) { places }.invoke(emptyMap(), context).data["text"]

    @Test
    fun `inside a city's reach it is the city, even with a smaller place nearer`() = runTest {
        // Ramot, in the north of Jerusalem: about 4 km from its center.
        assertEquals("המיקום: ירושלים.", text(at(31.8050, 35.1950)))
    }

    @Test
    fun `outside every place it is near the nearest one, or a distance from it`() = runTest {
        assertEquals("המיקום: ליד צור הדסה, בערך 3 ק״מ ממנו.", text(at(31.7120, 35.0650)))
        // In the Arava, far from every place on this short list.
        assertEquals("המיקום: בערך 49 ק״מ מאילת.", text(at(29.9970, 35.0250)))
    }

    @Test
    fun `an old position says so, and the map link carries the point`() = runTest {
        val result = LocationHere(at(31.76904, 35.21633, ageMillis = 25 * 60 * 1000L)) { places }
            .invoke(emptyMap(), context)
        assertEquals("המיקום: ירושלים.\nזה המיקום האחרון שנמצא, מלפני 25 דקות.", result.data["text"])
        assertEquals("geo:31.76904,35.21633?q=31.76904,35.21633", result.data["geo"])
        assertTrue(result.data["inside"] as Boolean)
    }

    @Test
    fun `no access asks for it, location off and no fix fail plainly`() = runTest {
        fun missing(why: NoFix) = object : PositionSource {
            override suspend fun current() = PositionSource.Result.Missing(why)
        }
        val denied = LocationHere(missing(NoFix.PERMISSION)) { places }.invoke(emptyMap(), context)
        assertFalse(denied.ok)
        assertEquals(Manifest.permission.ACCESS_FINE_LOCATION, MissingAccess.permission(denied.error))
        assertEquals("location off", LocationHere(missing(NoFix.OFF)) { places }.invoke(emptyMap(), context).error)
        assertFalse(LocationHere(missing(NoFix.TIMEOUT)) { places }.invoke(emptyMap(), context).ok)
    }
}

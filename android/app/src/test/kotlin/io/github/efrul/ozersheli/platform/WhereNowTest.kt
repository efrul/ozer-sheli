package io.github.efrul.ozersheli.platform

import android.Manifest
import io.github.efrul.ozersheli.builtins.PlacePosition
import io.github.efrul.ozersheli.builtins.Read
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Whether the phone is at a saved place: from a recent position, else from what the alerts last said. */
class WhereNowTest {
    private val home = PlacePosition(31.7780, 35.2354)

    private fun source(result: PositionSource.Result) = object : PositionSource {
        override suspend fun current() = result
    }

    private fun at(latitude: Double, minutes: Long = 1) =
        source(PositionSource.Result.Found(Fix(latitude, home.longitude, 20f, minutes * 60_000)))

    private fun missing(why: NoFix) = source(PositionSource.Result.Missing(why))

    @Test
    fun `a recent position says`() = runTest {
        assertEquals(Read.Value(true), WhereNow(at(home.latitude + 0.0005)).isAt("home", home, 150))
        // About 550 meters away, whatever an alert said before.
        assertEquals(Read.Value(false), WhereNow(at(home.latitude + 0.005)) { _, _ -> true }.isAt("home", home, 150))
        assertEquals(Read.Value(true), WhereNow(at(home.latitude + 0.005)).isAt("home", home, 1000))
    }

    @Test
    fun `without one the alerts say, and without them it is not known`() = runTest {
        assertEquals(Read.Value(true), WhereNow(at(0.0, minutes = 60)) { _, _ -> true }.isAt("home", home, 150))
        assertEquals(Read.Value(false), WhereNow(missing(NoFix.TIMEOUT)) { _, _ -> false }.isAt("home", home, 150))
        assertTrue(WhereNow(at(home.latitude, minutes = 60)).isAt("home", home, 150) is Read.Unknown)
        assertTrue(WhereNow(missing(NoFix.OFF)).isAt("home", home, 150) is Read.Unknown)
        assertEquals(
            Read.Denied(Manifest.permission.ACCESS_FINE_LOCATION),
            WhereNow(missing(NoFix.PERMISSION)).isAt("home", home, 150),
        )
    }
}

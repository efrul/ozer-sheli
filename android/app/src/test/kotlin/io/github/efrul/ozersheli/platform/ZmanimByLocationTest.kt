package io.github.efrul.ozersheli.platform

import android.Manifest
import android.app.Application
import android.location.Location
import android.location.LocationManager
import android.os.SystemClock
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.PlainApp
import io.github.efrul.ozersheli.builtins.ZmanimPlaces
import io.github.efrul.ozersheli.data.db.OzerDatabase
import io.github.efrul.ozersheli.data.prefs.ZmanimSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Clock
import java.time.Instant
import java.time.ZoneId

/** Zmanim "לפי המיקום" in settings: [AppGraph.zmanimPlaceFor] and [LocationReader.lastKnown]. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = PlainApp::class)
class ZmanimByLocationTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val clock = Clock.fixed(Instant.parse("2026-12-18T07:00:00Z"), ZoneId.of("Asia/Jerusalem"))
    private val graph = AppGraph(app, clock, OzerDatabase::inMemory)

    private val here = ZmanimSettings(ZmanimPlaces.HERE)

    private fun lastFoundAt(latitude: Double, longitude: Double) {
        val manager = app.getSystemService(LocationManager::class.java)
        shadowOf(manager).setLocationEnabled(true)
        shadowOf(manager).setProviderEnabled(LocationManager.GPS_PROVIDER, true)
        val location = Location(LocationManager.GPS_PROVIDER).apply {
            this.latitude = latitude
            this.longitude = longitude
            accuracy = 20f
            time = clock.millis()
            elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
        }
        shadowOf(manager).setLastKnownLocation(LocationManager.GPS_PROVIDER, location)
    }

    @Test
    fun `without access, by location is Jerusalem, and a city stays the city`() {
        lastFoundAt(32.7940, 34.9896)
        assertNull(graph.location.lastKnown())
        assertEquals(ZmanimPlaces.JERUSALEM, graph.zmanimPlaceFor(here))
        assertEquals("חיפה", graph.zmanimPlaceFor(ZmanimSettings("haifa")).name)
        assertEquals(ZmanimPlaces.JERUSALEM, graph.zmanimPlaceFor(ZmanimSettings()))
    }

    @Test
    fun `the height is the one that was written, or the city's, and by location the town's`() {
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        val haifa = ZmanimSettings("haifa")
        assertEquals(101.0, graph.zmanimPlaceFor(haifa).elevation, 0.0)
        assertEquals(300.0, graph.zmanimPlaceFor(haifa.copy(elevation = 300)).elevation, 0.0)
        assertTrue(graph.zmanimPlaceFor(haifa).byElevation)
        assertFalse(graph.zmanimPlaceFor(haifa.copy(byElevation = false)).byElevation)
        // Abu Ghosh, in the hills of Jerusalem. A height that was written for a city does not go with the phone.
        lastFoundAt(31.8060, 35.1100)
        val place = graph.zmanimPlaceFor(here.copy(elevation = 300))
        assertEquals("אבו גוש", place.name)
        assertEquals(707.0, place.elevation, 0.0)
    }

    @Test
    fun `by location is where the phone was last found, with that city's custom`() {
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        lastFoundAt(32.7940, 34.9896)
        val place = graph.zmanimPlaceFor(here)
        assertEquals(ZmanimPlaces.HERE, place.id)
        assertEquals("חיפה", place.name)
        assertEquals(30, place.candleLightingMinutes)
        assertEquals(clock.zone, place.zone)
    }

    @Test
    fun `approximate access is enough`() {
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_COARSE_LOCATION)
        val manager = app.getSystemService(LocationManager::class.java)
        shadowOf(manager).setLocationEnabled(true)
        shadowOf(manager).setProviderEnabled(LocationManager.NETWORK_PROVIDER, true)
        val location = Location(LocationManager.NETWORK_PROVIDER).apply {
            latitude = 31.2520
            longitude = 34.7915
            elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
        }
        shadowOf(manager).setLastKnownLocation(LocationManager.NETWORK_PROVIDER, location)
        assertEquals("באר שבע", graph.zmanimPlaceFor(here).name)
    }
}

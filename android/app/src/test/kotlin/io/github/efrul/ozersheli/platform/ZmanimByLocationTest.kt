package io.github.efrul.ozersheli.platform

import android.Manifest
import android.app.Application
import android.location.Location
import android.location.LocationManager
import android.os.SystemClock
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.builtins.ZmanimPlaces
import io.github.efrul.ozersheli.data.db.OzerDatabase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Clock
import java.time.Instant
import java.time.ZoneId

/** Zmanim "לפי המיקום" in settings: [AppGraph.zmanimPlaceFor] and [LocationReader.lastKnown]. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class ZmanimByLocationTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val clock = Clock.fixed(Instant.parse("2026-12-18T07:00:00Z"), ZoneId.of("Asia/Jerusalem"))
    private val graph = AppGraph(app, clock, OzerDatabase::inMemory)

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
        assertEquals(ZmanimPlaces.JERUSALEM, graph.zmanimPlaceFor(ZmanimPlaces.HERE))
        assertEquals("חיפה", graph.zmanimPlaceFor("haifa").name)
        assertEquals(ZmanimPlaces.JERUSALEM, graph.zmanimPlaceFor(null))
    }

    @Test
    fun `by location is where the phone was last found, with that city's custom`() {
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        lastFoundAt(32.7940, 34.9896)
        val place = graph.zmanimPlaceFor(ZmanimPlaces.HERE)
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
        assertEquals("באר שבע", graph.zmanimPlaceFor(ZmanimPlaces.HERE).name)
    }
}

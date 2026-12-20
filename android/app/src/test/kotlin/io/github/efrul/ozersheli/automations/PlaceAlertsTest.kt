package io.github.efrul.ozersheli.automations

import android.app.Application
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.location.LocationManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.platform.Fix
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The circles around saved places that automations wait for, and when Android's alert for one is an event. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class PlaceAlertsTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val store = PlacePresenceStore(app.getSharedPreferences("place_presence_test", Context.MODE_PRIVATE))

    /** Android's circles: they stay set when the process dies, and a reboot drops them all. */
    private class FakeGeofences : Geofences {
        val set = mutableListOf<Fence>()
        val removed = mutableListOf<String>()
        val watched = mutableSetOf<String>()
        var allowed = true

        override fun set(fence: Fence): Boolean {
            if (allowed) {
                set += fence
                watched += fence.key
            }
            return allowed
        }

        override fun isSet(fence: Fence) = fence.key in watched

        override fun remove(place: String, radius: Int) {
            removed += Fence.key(place, radius)
            watched -= Fence.key(place, radius)
        }

        fun reboot() = watched.clear()
    }

    private val geofences = FakeGeofences()
    private var position: Fix? = null
    private val alerts = alerts()

    // A new process, with what was kept.
    private fun alerts() = PlaceAlerts(flowOf(emptyList()), geofences, store) { position }

    private val home = Fence("home", 150, 31.7780, 35.2354)
    private val work = Fence("work", 150, 32.0853, 34.7818)

    // Where the phone is, found a minute ago.
    private val atHome = Fix(31.7781, 35.2355, 15f, 60_000)
    private val atWork = Fix(32.0853, 34.7818, 20f, 60_000)

    private fun armed(fence: Fence, state: String = "arrive") = mapOf(
        "watch" to "place",
        "place" to fence.place,
        "state" to state,
        "radius" to fence.radius.toLong(),
        "latitude" to fence.latitude,
        "longitude" to fence.longitude,
        "text" to "כשמגיעים",
    )

    private fun event(state: String) = mapOf("watch" to "place", "place" to "home", "state" to state, "radius" to 150L)

    private suspend fun PlaceAlerts.syncAndSettle(vararg fences: Fence) = settle(sync(fences.toSet()))

    @Test
    fun `armed answers name their circles`() {
        assertEquals(home, Fence.of(armed(home)))
        assertEquals("without a radius, the trigger's", home, Fence.of(armed(home) - "radius"))
        assertNull(Fence.of(armed(home) - "latitude"))
        assertNull(Fence.of(mapOf("watch" to "wifi", "state" to "connected")))
        assertEquals("home" to 150, Fence.parse("home:150"))
        assertNull(Fence.parse("home"))
    }

    @Test
    fun `arriving where the phone was not is an event, and Android's second "entered" is not`() = runTest {
        position = atWork
        assertEquals(setOf(home), alerts.sync(setOf(home)))
        assertEquals(listOf(home), geofences.set)
        alerts.settle(setOf(home))
        assertEquals(false, store.inside(home.key))
        assertEquals(event("arrive"), alerts.alert("home", 150, entering = true))
        assertNull(alerts.alert("home", 150, entering = true))
        assertEquals(event("leave"), alerts.alert("home", 150, entering = false))
        assertNull(alerts.alert("home", 150, entering = false))
    }

    @Test
    fun `setting a circle while the phone is in it is no arrival`() = runTest {
        position = atHome
        alerts.syncAndSettle(home)
        assertEquals(true, store.inside(home.key))
        assertNull("Android says entered when the circle is set", alerts.alert("home", 150, entering = true))
        assertEquals(event("leave"), alerts.alert("home", 150, entering = false))
    }

    @Test
    fun `a circle Android still watches is not set again when the process starts`() = runTest {
        position = atWork
        alerts.syncAndSettle(home)
        // The phone arrives home, and Android's alert starts the process again.
        position = atHome
        val again = alerts()
        assertEquals("nothing to work out", emptySet<Fence>(), again.sync(setOf(home)))
        assertEquals("set once: setting it again would say entered again", listOf(home), geofences.set)
        assertEquals(event("arrive"), again.alert("home", 150, entering = true))
    }

    @Test
    fun `an alert that came first is not undone by a position`() = runTest {
        val unsure = alerts.sync(setOf(home))
        // Android says entered as soon as the circle is set, before the position is found.
        assertNull(alerts.alert("home", 150, entering = true))
        position = atWork
        alerts.settle(unsure)
        assertEquals(true, store.inside(home.key))
        assertEquals(event("leave"), alerts.alert("home", 150, entering = false))
    }

    @Test
    fun `after a reboot what was known is a guess, until a position says`() = runTest {
        position = atHome
        alerts.syncAndSettle(home)
        // Turned off at home, and on again at work.
        geofences.reboot()
        position = atWork
        val booted = alerts()
        assertEquals(setOf(home), booted.sync(setOf(home)))
        assertEquals("set again", 2, geofences.set.size)
        booted.settle(setOf(home))
        assertEquals(false, store.inside(home.key))
        assertEquals(event("arrive"), booted.alert("home", 150, entering = true))
    }

    @Test
    fun `after a reboot with no position, the guess stays`() = runTest {
        position = atHome
        alerts.syncAndSettle(home)
        geofences.reboot()
        position = null
        val booted = alerts()
        booted.syncAndSettle(home)
        assertEquals(true, store.inside(home.key))
        assertNull("still at home: Android says entered again", booted.alert("home", 150, entering = true))
        assertEquals(event("leave"), booted.alert("home", 150, entering = false))
    }

    @Test
    fun `a new circle with no recent position is not known until the first alert`() = runTest {
        position = atWork.copy(ageMillis = 60 * 60 * 1000L)
        alerts.syncAndSettle(home)
        assertNull(store.inside(home.key))
        assertEquals("tried again with the next change", setOf(home), alerts.sync(setOf(home)))
        assertNull("the first alert only says where the phone is", alerts.alert("home", 150, entering = true))
        assertEquals(event("leave"), alerts.alert("home", 150, entering = false))
    }

    @Test
    fun `a place saved somewhere else starts over, and a circle no automation waits for is taken away`() = runTest {
        alerts.sync(setOf(home))
        store.setInside(home.key, true)
        alerts.sync(setOf(home.copy(latitude = 31.80)))
        assertNull("what was known was for the old place", store.inside(home.key))
        assertEquals("set again where it is now", 31.80, geofences.set.last().latitude, 0.0)
        alerts.sync(setOf(work))
        assertEquals(listOf("home:150"), geofences.removed)
        assertEquals(setOf("work:150"), store.registered())
        assertNull(store.presence("home:150"))
    }

    @Test
    fun `a circle that could not be set is set the next time`() {
        geofences.allowed = false
        alerts.sync(setOf(home))
        assertEquals(emptySet<String>(), store.registered())
        geofences.allowed = true
        alerts.sync(setOf(home))
        assertEquals(setOf("home:150"), store.registered())
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `the circles follow the automations`() = runTest(UnconfinedTestDispatcher()) {
        val watching = MutableStateFlow(listOf(armed(home)))
        position = atWork
        PlaceAlerts(watching, geofences, store) { position }.start(backgroundScope)
        assertEquals(listOf(home), geofences.set)
        assertEquals(false, store.inside(home.key))
        // Another automation for the same circle, or one that waits for something else, sets nothing new.
        watching.value = listOf(armed(home), armed(home, "leave"), mapOf("watch" to "wifi"))
        assertEquals(listOf(home), geofences.set)
        watching.value = listOf(armed(work))
        assertEquals(listOf(home, work), geofences.set)
        assertEquals(listOf("home:150"), geofences.removed)
        assertEquals(true, store.inside(work.key))
    }

    @Test
    fun `the alert's intent says the circle and whether the phone entered it`() {
        assertNull(PlaceEventReceiver.existingPendingIntent(app, "home", 150))
        val pending = PlaceEventReceiver.pendingIntent(app, "home", 150)
        val intent = shadowOf(pending).savedIntent
        assertEquals(ComponentName(app, PlaceEventReceiver::class.java), intent.component)
        assertTrue("Android adds to it", shadowOf(pending).flags and PendingIntent.FLAG_MUTABLE != 0)
        assertNull("not an alert until Android says whether the phone entered", PlaceEventReceiver.alert(intent))
        intent.putExtra(LocationManager.KEY_PROXIMITY_ENTERING, false)
        assertEquals(PlaceEventReceiver.Alert("home", 150, entering = false), PlaceEventReceiver.alert(intent))
        assertEquals(pending, PlaceEventReceiver.pendingIntent(app, "home", 150))
        assertEquals(pending, PlaceEventReceiver.existingPendingIntent(app, "home", 150))
        assertNotEquals(pending, PlaceEventReceiver.pendingIntent(app, "work", 150))
        assertNotEquals(pending, PlaceEventReceiver.pendingIntent(app, "home", 300))
    }

    @Test
    fun `Android's circle is set while its intent is there`() {
        val android = AndroidGeofences(app)
        assertFalse(android.isSet(home))
        PlaceEventReceiver.pendingIntent(app, "home", 150)
        assertTrue(android.isSet(home))
        android.remove("home", 150)
        assertFalse("taken away with its intent", android.isSet(home))
    }
}

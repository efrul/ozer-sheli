package io.github.efrul.ozersheli.ui.home

import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.PlainApp
import io.github.efrul.ozersheli.data.db.OzerDatabase
import io.github.efrul.ozersheli.screenshots.WidgetShots
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

/** What the dashboard shows is worked out in the background, and is whole from the first moment that it is there. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = PlainApp::class)
class HomeViewModelTest {
    private val main = Looper.getMainLooper().thread
    private val askedOnMain = AtomicInteger()

    /** The zmanim, the suggestions, "הבא בתור" and the calls of today all begin with the time. */
    private val clock = object : Clock() {
        override fun getZone(): ZoneId = WidgetShots.clock.zone

        override fun withZone(zone: ZoneId): Clock = WidgetShots.clock.withZone(zone)

        override fun instant(): Instant {
            if (Thread.currentThread() === main) askedOnMain.incrementAndGet()
            return WidgetShots.clock.instant()
        }
    }
    private val graph = AppGraph(ApplicationProvider.getApplicationContext(), clock, OzerDatabase::inMemory)
    private val vm = HomeViewModel(graph)
    private val scope = CoroutineScope(Dispatchers.Default)
    private val states = CopyOnWriteArrayList<HomeUiState>()

    @After
    fun tearDown() {
        scope.cancel()
        graph.appScope.cancel()
    }

    private fun await(what: String, expected: () -> Boolean) {
        val end = System.nanoTime() + 30_000_000_000
        while (!expected()) {
            assertTrue(what, System.nanoTime() < end)
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(20)
        }
    }

    @Test
    fun `it is worked out off the main thread, and has the state of the phone from the start`() {
        vm.state.onEach { states += it }.launchIn(scope)
        await("the dashboard") { states.any { !it.loading } }
        assertNotNull("the battery, with the rest", states.first { !it.loading }.device.battery)
        // The return to the dashboard.
        vm.refreshDevice()
        Thread.sleep(200)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("the time was asked for on the main thread", 0, askedOnMain.get())
    }
}

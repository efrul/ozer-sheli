package io.github.efrul.ozersheli.surfaces

import android.app.Application
import android.os.Looper
import android.service.quicksettings.Tile
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowTileService

/** The quick-settings tile that pauses and resumes all automations (docs/platform/automation.md §6). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class AutomationsTileServiceTest {
    private val paused = MutableStateFlow(false)
    private val scope = CoroutineScope(UnconfinedTestDispatcher())

    @Before
    fun setUp() {
        AutomationsTileService.switchForTest = AutomationsTileService.PauseSwitch(paused, { paused.value = it }, scope)
    }

    @After
    fun tearDown() {
        AutomationsTileService.switchForTest = null
        scope.cancel()
    }

    private fun tile(): AutomationsTileService =
        Robolectric.buildService(AutomationsTileService::class.java).create().get().also {
            it.onStartListening()
            idle()
        }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    @Test
    fun `the tile shows whether the automations run, and a tap pauses or resumes all of them`() {
        val service = tile()
        val qs = service.qsTile
        assertEquals(Tile.STATE_ACTIVE, qs.state)
        assertEquals("אוטומציות", qs.label)
        assertEquals("פעילות", qs.subtitle)
        assertEquals("פעילות", qs.stateDescription)

        service.onClick()
        idle()
        assertTrue(paused.value)
        assertEquals(Tile.STATE_INACTIVE, qs.state)
        assertEquals("מושהות", qs.subtitle)

        service.onClick()
        idle()
        assertFalse(paused.value)
        assertEquals(Tile.STATE_ACTIVE, qs.state)
    }

    @Test
    fun `the tile follows the switch while it is shown`() {
        val service = tile()
        paused.value = true
        idle()
        assertEquals("the switch on the automations screen", Tile.STATE_INACTIVE, service.qsTile.state)

        service.onStopListening()
        paused.value = false
        idle()
        assertEquals("not shown, not updated", Tile.STATE_INACTIVE, service.qsTile.state)
        service.onStartListening()
        idle()
        assertEquals(Tile.STATE_ACTIVE, service.qsTile.state)
    }

    @Test
    fun `on a locked phone pausing works at once, and resuming asks to unlock`() {
        val service = tile()
        val shadow = Shadow.extract<ShadowTileService>(service)
        shadow.setLocked(true)

        service.onClick()
        idle()
        assertTrue(paused.value)
        assertTrue("pausing does not ask to unlock", service.isLocked)

        service.onClick()
        idle()
        assertFalse("resuming asks to unlock, then resumes", service.isLocked)
        assertFalse(paused.value)
    }
}

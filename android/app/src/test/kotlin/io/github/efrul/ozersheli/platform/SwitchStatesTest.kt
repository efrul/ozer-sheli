package io.github.efrul.ozersheli.platform

import android.app.UiModeManager
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** Reading the phone's switches as they are now. */
@RunWith(RobolectricTestRunner::class)
class SwitchStatesTest {
    private val context get() = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val night get() = context.getSystemService(UiModeManager::class.java)

    /** From the trial of 2026-12-25: with a schedule of dark mode "מצב כהה" only opened the settings. */
    @Test
    fun `dark mode by the hours of the day is as the screen is now`() {
        val states = AndroidSwitchStates(context)
        night.nightMode = UiModeManager.MODE_NIGHT_AUTO
        RuntimeEnvironment.setQualifiers("+night")
        assertEquals(true, AndroidSwitchStates(context).isOn("dark_mode"))
        RuntimeEnvironment.setQualifiers("+notnight")
        assertEquals(false, AndroidSwitchStates(context).isOn("dark_mode"))
        assertTrue(states.isScheduled("dark_mode"))
        assertFalse(states.isScheduled("wifi"))

        night.nightMode = UiModeManager.MODE_NIGHT_YES
        assertEquals(true, states.isOn("dark_mode"))
        assertFalse(states.isScheduled("dark_mode"))
    }
}

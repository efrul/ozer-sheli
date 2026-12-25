package io.github.efrul.ozersheli.surfaces

import android.app.Activity
import android.app.Application
import android.app.KeyguardManager
import android.os.PowerManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

/** A key of the phone opens a note to dictate into while the screen is off (docs/platform/assistant.md §6.2). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class WakeActivityTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val keyguard = shadowOf(app.getSystemService(KeyguardManager::class.java))
    private val power = shadowOf(app.getSystemService(PowerManager::class.java))

    private fun phone(on: Boolean, locked: Boolean) {
        power.setIsInteractive(on)
        keyguard.setKeyguardLocked(locked)
    }

    @Test
    fun `it opens only over what nobody sees`() {
        fun opened(): String? {
            val note = Robolectric.buildActivity(Activity::class.java).setup().get()
            WakeActivity.over(note)
            return shadowOf(note).nextStartedActivity?.component?.className
        }
        phone(on = true, locked = false)
        assertNull(opened())
        phone(on = true, locked = true)
        assertEquals(WakeActivity::class.java.name, opened())
        phone(on = false, locked = false)
        assertEquals(WakeActivity::class.java.name, opened())
    }

    /** What is due within [ms] on the main thread. */
    private fun after(ms: Long) = shadowOf(app.mainLooper).idleFor(Duration.ofMillis(ms))

    @Test
    fun `it asks to unlock once the screen is on, and goes when it has an answer`() {
        phone(on = false, locked = true)
        val wake = Robolectric.buildActivity(WakeActivity::class.java).setup().get()
        after(1_000)
        assertFalse("it is what turns the screen on", wake.isFinishing)

        power.setIsInteractive(true)
        after(1_000)
        assertFalse("the phone is still locked", wake.isFinishing)
        keyguard.setKeyguardLocked(false)
        after(0)
        assertTrue(wake.isFinishing)
    }

    @Test
    fun `with nothing to unlock it only turns the screen on`() {
        phone(on = false, locked = false)
        val wake = Robolectric.buildActivity(WakeActivity::class.java).setup().get()
        after(1_000)
        assertFalse(wake.isFinishing)
        power.setIsInteractive(true)
        after(1_000)
        assertTrue(wake.isFinishing)
    }

    @Test
    fun `it does not stay over a phone whose screen stays off`() {
        phone(on = false, locked = true)
        val wake = Robolectric.buildActivity(WakeActivity::class.java).setup().get()
        after(10_000)
        assertTrue(wake.isFinishing)
    }
}

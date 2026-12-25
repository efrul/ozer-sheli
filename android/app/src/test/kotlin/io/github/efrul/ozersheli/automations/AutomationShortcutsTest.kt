package io.github.efrul.ozersheli.automations

import android.app.Application
import android.content.Intent
import android.content.pm.ShortcutManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.data.model.SavedAutomation
import io.github.efrul.ozersheli.designsystem.icon.ShortcutIcon
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** A shortcut on the home screen that runs an automation: the manual trigger (docs/platform/automation.md §3). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class AutomationShortcutsTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val shortcuts = app.getSystemService(ShortcutManager::class.java)

    private val morning = SavedAutomation(
        id = "a1",
        title = "כל יום ב-07:00: פנס: תדליק",
        plan = "{}",
        createdAt = 0,
        updatedAt = 0,
        name = "בוקר טוב",
    )

    @Test
    fun `the shortcut is named as the automation and runs it without opening the app`() {
        shadowOf(shortcuts).setIsRequestPinShortcutSupported(true)
        assertTrue(AutomationShortcuts.canPin(app))
        assertTrue(AutomationShortcuts.pin(app, morning, ShortcutIcon.SUN))

        val pinned = shortcuts.pinnedShortcuts.single()
        assertEquals("automation:a1", pinned.id)
        assertEquals("בוקר טוב", pinned.shortLabel)
        val intent = checkNotNull(pinned.intent)
        assertEquals(RunAutomationActivity::class.java.name, intent.component?.className)
        assertEquals(RunAutomationActivity.ACTION_RUN, intent.action)
        assertEquals("a1", intent.getStringExtra(RunAutomationActivity.EXTRA_ID))

        // Without a name, the automation in words.
        AutomationShortcuts.update(app, morning.copy(name = null))
        assertEquals("כל יום ב-07:00: פנס: תדליק", shortcuts.pinnedShortcuts.single().shortLabel)

        // A deleted automation's shortcut stays on the home screen, disabled (Robolectric does not mark it so).
        AutomationShortcuts.disable(app, "a1")
        assertEquals(1, shortcuts.pinnedShortcuts.size)
    }

    @Test
    fun `without pinned shortcuts in the launcher, none is offered`() {
        shadowOf(shortcuts).setIsRequestPinShortcutSupported(false)
        assertFalse(AutomationShortcuts.canPin(app))
        assertFalse(AutomationShortcuts.pin(app, morning, ShortcutIcon.SUN))
    }

    @Test
    fun `the shortcut's activity shows nothing and closes`() {
        val activity = Robolectric.buildActivity(
            RunAutomationActivity::class.java,
            RunAutomationActivity.intent(app, "a1"),
        )
            .create().get()
        assertTrue(activity.isFinishing)
        val other = Robolectric.buildActivity(
            RunAutomationActivity::class.java,
            Intent(Intent.ACTION_VIEW),
        ).create().get()
        assertTrue(other.isFinishing)
    }
}

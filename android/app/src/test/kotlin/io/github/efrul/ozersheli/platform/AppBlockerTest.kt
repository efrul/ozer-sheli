package io.github.efrul.ozersheli.platform

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Unihertz's "App blocker", which stops every app that is not excluded there (docs/platform/automation.md §2). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [33], application = Application::class)
class AppBlockerTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val blocker = ComponentName("com.agui.appblock", "com.agui.appblock.MainActivity")

    @Test
    fun `a phone that has it is known, and its own page opens`() {
        shadowOf(app.packageManager).run {
            addActivityIfNotPresent(blocker)
            addIntentFilterForActivity(blocker, IntentFilter(Intent.ACTION_MAIN))
        }

        assertTrue(SystemSettings.hasAppBlocker(app))
        assertTrue(SystemSettings.openAppBlocker(app))
        assertEquals(blocker, shadowOf(app).nextStartedActivity.component)
    }

    @Test
    fun `on another phone it is not offered, and the app's own page opens in its place`() {
        shadowOf(app).checkActivities(true)
        val details = ComponentName("com.android.settings", "com.android.settings.Details")
        shadowOf(app.packageManager).run {
            addActivityIfNotPresent(details)
            addIntentFilterForActivity(
                details,
                IntentFilter(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    addCategory(Intent.CATEGORY_DEFAULT)
                    addDataScheme("package")
                },
            )
        }

        assertFalse(SystemSettings.hasAppBlocker(app))
        assertTrue(SystemSettings.openAppBlocker(app))
        assertEquals(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            shadowOf(app).nextStartedActivity.action,
        )
    }
}

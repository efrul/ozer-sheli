package io.github.efrul.ozersheli.assist

import android.Manifest
import android.app.KeyguardManager
import android.content.Intent
import android.os.Looper
import android.os.PowerManager
import android.speech.RecognizerIntent
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.OzerApp
import io.github.efrul.ozersheli.widgets.WidgetIntents
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import java.time.Duration

/** The window that a headset opens, with the screen off and over the lock screen (the use review, U6). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = OzerApp::class)
class AssistActivityTest {
    private val app: OzerApp = ApplicationProvider.getApplicationContext()
    private val power = shadowOf(app.getSystemService(PowerManager::class.java))
    private val keyguard = shadowOf(app.getSystemService(KeyguardManager::class.java))

    @Before
    fun setUp() {
        shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO)
    }

    private fun open(action: String): ActivityController<AssistActivity> =
        Robolectric.buildActivity(AssistActivity::class.java, Intent(action)).create().start().resume()

    private fun pass(seconds: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(seconds))

    @Test
    fun `a headset's press turns the screen on, and the window stays while it does`() {
        for (action in AssistActivity.HEADSET_ACTIONS) {
            power.turnScreenOn(false)
            val window = open(action)
            assertTrue(action, shadowOf(window.get()).turnScreenOn)
            assertEquals(AssistantPhase.LISTENING, phase(window))

            // The phone is still asleep: Android stops the activity at once, and starts it again when the screen is on.
            window.pause().stop()
            assertFalse("$action: it closed within a tenth of a second", window.get().isFinishing)
            power.turnScreenOn(true)
            window.restart().resume()
            pass(seconds = 4)
            assertFalse(window.get().isFinishing)
            assertEquals("and it still listens", AssistantPhase.LISTENING, phase(window))

            // From here on it is a window like any other: what covers it closes it.
            window.pause().stop()
            assertTrue(window.get().isFinishing)
            window.destroy()
        }
    }

    @Test
    fun `a screen that does not turn on closes the window after a while`() {
        power.turnScreenOn(false)
        val window = open(Intent.ACTION_VOICE_COMMAND)
        window.pause().stop()
        pass(seconds = 4)
        assertTrue(window.get().isFinishing)
    }

    @Test
    fun `with the screen on a stop closes it at once, and nothing else turns the screen on`() {
        val window = open(Intent.ACTION_VOICE_COMMAND)
        assertFalse(shadowOf(window.get()).turnScreenOn)
        window.pause().stop()
        assertTrue(window.get().isFinishing)

        power.turnScreenOn(false)
        assertFalse(shadowOf(open(WidgetIntents.ACTION_OPEN_ASSISTANT).get()).turnScreenOn)
    }

    @Test
    fun `it is offered for the button of wired and Bluetooth headsets`() {
        assertEquals(
            setOf(
                "android.intent.action.VOICE_COMMAND",
                "android.speech.action.WEB_SEARCH",
                "android.speech.action.VOICE_SEARCH_HANDS_FREE",
            ),
            AssistActivity.HEADSET_ACTIONS,
        )
        assertEquals("android.speech.action.WEB_SEARCH", RecognizerIntent.ACTION_WEB_SEARCH)
        for (action in AssistActivity.HEADSET_ACTIONS) {
            val intent = Intent(action).addCategory(Intent.CATEGORY_DEFAULT)
            val activities = app.packageManager.queryIntentActivities(intent, 0).map { it.activityInfo.name }
            assertEquals(action, listOf(AssistActivity::class.java.name), activities)
        }
    }

    private fun phase(window: ActivityController<AssistActivity>) =
        ViewModelProvider(window.get())[AssistantViewModel::class.java].controller.state.value.phase
}

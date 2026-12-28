package io.github.efrul.ozersheli.assist

import android.Manifest
import android.app.Application
import android.app.KeyguardManager
import android.content.Intent
import android.os.Looper
import android.os.PowerManager
import android.speech.RecognizerIntent
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.OzerApp
import io.github.efrul.ozersheli.data.action.ActionCatalog
import io.github.efrul.ozersheli.engine.InputSource
import io.github.efrul.ozersheli.widgets.WidgetIntents
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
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

    @get:Rule
    val compose = createEmptyComposeRule()

    @Before
    fun setUp() {
        shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO)
    }

    private fun open(action: String): ActivityController<AssistActivity> =
        Robolectric.buildActivity(AssistActivity::class.java, Intent(action)).create().start().resume()

    private fun pass(seconds: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(seconds))

    @Test
    fun `a headset's press or a key of the phone turns the screen on, and the window stays while it does`() {
        for (action in AssistActivity.HEADSET_ACTIONS + WidgetIntents.ACTION_OPEN_ASSISTANT + Intent.ACTION_ASSIST) {
            power.turnScreenOn(false)
            val window = open(action)
            assertTrue(action, shadowOf(window.get()).turnScreenOn)
            // The settings, for one that listens by itself, are read first.
            compose.waitUntil(timeoutMillis = 10_000) {
                shadowOf(Looper.getMainLooper()).idle()
                phase(window) == AssistantPhase.LISTENING
            }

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

    /** An icon from before 0.6 on the home screen still opens this window first (the trial of 2026-12-27). */
    @Test
    fun `an action that opens a screen is not seen as the assistant on the way`() {
        val asked = WidgetIntents.runAction(app, ActionCatalog.ZMANIM)
        val window = Robolectric.buildActivity(AssistActivity::class.java, asked).setup()
        compose.waitUntil(timeoutMillis = 10_000) {
            shadowOf(Looper.getMainLooper()).idle()
            compose.onAllNodes(hasSetTextAction()).assertCountEquals(0)
            window.get().isFinishing
        }
        assertEquals(WidgetIntents.ACTION_OPEN_ZMANIM, shadowOf(app).nextStartedActivity.action)
    }

    @Test
    fun `with the screen on a stop closes it at once`() {
        val window = open(Intent.ACTION_VOICE_COMMAND)
        assertFalse(shadowOf(window.get()).turnScreenOn)
        window.pause().stop()
        assertTrue(window.get().isFinishing)
    }

    @Test
    fun `over the lock screen a private request unlocks the phone, and then it is answered`() {
        keyguard.setIsDeviceLocked(true)
        keyguard.setKeyguardLocked(true)
        val window = open(Intent.ACTION_VOICE_COMMAND).visible()
        controller(window).submitText("מה התזכורות שלי", InputSource.VOICE)
        answer(window) { it.actions == listOf(ResultAction.UNLOCK) }

        compose.onNodeWithText("פתיחת הנעילה").performClick()
        // The unlock screen comes instead of the window, which waits for it.
        window.pause().stop()
        assertFalse(window.get().isFinishing)
        window.restart().resume()
        // Android says that it was dismissed before it counts the phone as unlocked.
        keyguard.setKeyguardLocked(false)
        keyguard.setIsDeviceLocked(false)
        pass(seconds = 1)
        answer(window) { it.title?.startsWith("אין תזכורות") == true }
    }

    @Test
    fun `a second tap on the unlock button does not close the window under the unlock screen`() {
        keyguard.setIsDeviceLocked(true)
        keyguard.setKeyguardLocked(true)
        val window = open(Intent.ACTION_VOICE_COMMAND).visible()
        controller(window).submitText("מה התזכורות שלי", InputSource.VOICE)
        answer(window) { it.actions == listOf(ResultAction.UNLOCK) }

        // Android refuses a second request while the first is on, as if there were nothing to unlock.
        repeat(2) { compose.onNodeWithText("פתיחת הנעילה").performClick() }
        pass(seconds = 1)
        window.pause().stop()
        assertFalse(window.get().isFinishing)
        window.restart().resume()
        keyguard.setKeyguardLocked(false)
        keyguard.setIsDeviceLocked(false)
        pass(seconds = 1)
        answer(window) { it.title?.startsWith("אין תזכורות") == true }
    }

    @Test
    fun `a phone that stays locked keeps the card that asked`() {
        keyguard.setIsDeviceLocked(true)
        keyguard.setKeyguardLocked(true)
        val window = open(Intent.ACTION_VOICE_COMMAND).visible()
        controller(window).submitText("מה התזכורות שלי", InputSource.VOICE)
        answer(window) { it.actions == listOf(ResultAction.UNLOCK) }

        compose.onNodeWithText("פתיחת הנעילה").performClick()
        keyguard.setKeyguardLocked(true)
        pass(seconds = 2)
        assertFalse(window.get().isFinishing)
        compose.onNodeWithText("פתיחת הנעילה").assertIsDisplayed()
    }

    @Test
    fun `the window over the lock screen is the one of an open phone when the user's switch is on`() {
        keyguard.setIsDeviceLocked(true)
        keyguard.setKeyguardLocked(true)
        val torch = "פנס"
        suggestTorch(privateWhileLocked = true)
        val window = open(WidgetIntents.ACTION_OPEN_ASSISTANT).visible()
        compose.waitUntil(timeoutMillis = 60_000) {
            shadowOf(Looper.getMainLooper()).idle()
            compose.onAllNodesWithText(torch).fetchSemanticsNodes().isNotEmpty()
        }
        controller(window).submitText("מה התזכורות שלי", InputSource.VOICE)
        answer(window) { it.title?.startsWith("אין תזכורות") == true }
        window.pause().stop().destroy()

        // Off, as it is until the user turns it on: the suggested actions, which name people and reminders, are not shown.
        suggestTorch(privateWhileLocked = false)
        val held = open(WidgetIntents.ACTION_OPEN_ASSISTANT).visible()
        runBlocking { app.graph.suggestions.observe().first() }
        pass(seconds = 1)
        assertEquals(AssistantPhase.IDLE, phase(held))
        compose.onNodeWithText(torch).assertDoesNotExist()
        controller(held).submitText("מה התזכורות שלי", InputSource.VOICE)
        answer(held) { it.actions == listOf(ResultAction.UNLOCK) }
    }

    /** The settings of a window that opens without listening, and suggests the torch first whatever the hour is. */
    private fun suggestTorch(privateWhileLocked: Boolean) = runBlocking {
        app.graph.settings.setPrivateWhileLocked(privateWhileLocked)
        app.graph.settings.setAutoListen(false)
        app.graph.settings.setSuggestionPinned(ActionCatalog.TORCH, pinned = true)
    }

    /** From the trial of 2026-12-27: opened by a widget or a key, it never saw the screen it was over. */
    @Test
    fun `it goes off the screen for a look at what is under it, and comes back with the same conversation`() {
        val window = open(WidgetIntents.ACTION_OPEN_ASSISTANT)
        val cover = checkNotNull(app.graph.screenLook.cover)
        controller(window).startTyping("מה על המסך")
        var seen: String? = null
        window.get().lifecycleScope.launch { seen = cover.aside { "מה שמתחת" } }
        pass(seconds = 0)
        window.pause().stop()
        assertFalse("it only stepped aside", window.get().isFinishing)
        pass(seconds = 1)

        val back = shadowOf(window.get()).nextStartedActivity
        assertEquals(AssistActivity.MODE_BACK, back.getStringExtra(WidgetIntents.EXTRA_MODE))
        window.newIntent(back).restart().resume()
        pass(seconds = 3)
        assertEquals("מה שמתחת", seen)
        assertEquals("מה על המסך", controller(window).state.value.text)
        assertFalse(window.get().isFinishing)
        window.pause().stop()
        assertTrue("and then it is a window like any other", window.get().isFinishing)
        window.destroy()
        assertEquals(null, app.graph.screenLook.cover)
    }

    /** Android's own factory keeps the first application of the process, and here that is the one of an earlier test. */
    @Test
    fun `its assistant is the one of the application it runs in`() {
        ViewModelProvider.AndroidViewModelFactory.getInstance(Application())
        assertSame(app, model(open(Intent.ACTION_VOICE_COMMAND)).getApplication<Application>())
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

    private fun controller(window: ActivityController<AssistActivity>) = model(window).controller

    private fun model(window: ActivityController<AssistActivity>) =
        ViewModelProvider(window.get(), AssistantViewModel.Factory)[AssistantViewModel::class.java]

    private fun phase(window: ActivityController<AssistActivity>) = controller(window).state.value.phase

    /**
     * Waits for an answer that is [expected]. The engine is built, and reads the reminders, on threads of its own. What
     * they hand back to the main thread waits in its queue, which [compose] does not run while it waits.
     */
    private fun answer(window: ActivityController<AssistActivity>, expected: (ResultUi) -> Boolean) =
        compose.waitUntil(timeoutMillis = 60_000) {
            shadowOf(Looper.getMainLooper()).idle()
            controller(window).state.value.result?.let(expected) == true
        }
}

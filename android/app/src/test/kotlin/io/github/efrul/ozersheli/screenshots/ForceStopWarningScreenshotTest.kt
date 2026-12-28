package io.github.efrul.ozersheli.screenshots

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.ui.settings.SettingsActions
import io.github.efrul.ozersheli.ui.settings.SettingsScreen
import io.github.efrul.ozersheli.ui.settings.SettingsUiState
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The settings after the phone force-stopped the app (docs/design/screens.md §12): a warning above everything else. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [Shots.SDK], qualifiers = Shots.PHONE, application = Application::class)
class ForceStopWarningScreenshotTest {
    @get:Rule(order = 0)
    val device = ShotDevice()

    @get:Rule(order = 1)
    val compose = createComposeRule()

    private val stopped =
        SettingsUiState(
            loaded = true,
            forceStopped = true,
            isDefaultAssistant = true,
            micGranted = true,
            version = "0.4.0",
        )

    /** In the app the screen opens a moment before its state is read, and the warning has to be in view all the same. */
    @Test
    fun warning() {
        var state by mutableStateOf(SettingsUiState())
        compose.setThemed { SettingsScreen(state = state, actions = SettingsActions(), onBack = {}) }
        compose.runOnIdle { state = stopped }
        compose.onNodeWithText("תזכורות בסיכון").assertIsDisplayed()
        compose.captureRoot("settings_force_stopped")
    }

    /** What its button explains, and the button there that opens the app's page in the system settings. */
    @Test
    fun explanation() {
        var opened = false
        val actions = SettingsActions(onAppDetails = { opened = true })
        compose.setThemed { SettingsScreen(state = stopped, actions = actions, onBack = {}) }
        compose.onNodeWithText("איך מחריגים").performClick()
        compose.captureScreen("settings_force_stopped_how")

        compose.onNodeWithText("פרטי האפליקציה").performClick()
        assertTrue(opened)
        compose.onNodeWithText("איך מחריגים את גולם").assertDoesNotExist()
    }

    /** On a Unihertz the explanation names its "App blocker" and what to turn off there, with a button that opens it. */
    @Test
    @Config(qualifiers = Shots.MINI_PHONE_ZOOMED)
    fun appBlocker() {
        var opened = false
        val actions = SettingsActions(onAppBlocker = { opened = true })
        compose.setThemed {
            SettingsScreen(state = stopped.copy(appBlocker = true), actions = actions, onBack = {})
        }
        compose.onNodeWithText("איך מחריגים").performClick()
        compose.captureScreen("settings_force_stopped_blocker")
        compose.onNodeWithText("Background cleanup", substring = true).assertExists()
        // The words for a phone whose list is not known would only say again, and less, what is written above.
        compose.onNodeWithText("אפליקציות מוגנות", substring = true).assertDoesNotExist()

        compose.onNodeWithText("פתיחת App blocker").performClick()
        assertTrue(opened)
        compose.onNodeWithText("איך מחריגים את גולם").assertDoesNotExist()
    }

    /** "הסתרה" takes the warning away, and what it says stays as a row of the accesses, with the same explanation. */
    @Test
    fun hidden() {
        var state by mutableStateOf(stopped)
        val actions = SettingsActions(onHideStopWarning = { state = state.copy(stopWarningHidden = true) })
        compose.setThemed { SettingsScreen(state = state, actions = actions, onBack = {}) }
        compose.onNodeWithText("הסתרה").performClick()
        compose.onNodeWithText("תזכורות בסיכון").assertDoesNotExist()

        compose.onNodeWithText("הרשאות ופרטיות").performClick()
        compose.onNodeWithText("פעילות ברקע").performClick()
        compose.onNodeWithText("איך מחריגים את גולם").assertIsDisplayed()
        // There is no warning left that would go away.
        compose.onNodeWithText("האזהרה נעלמת", substring = true).assertDoesNotExist()
    }

    // The same, on the mini phone.

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneWarning() = warning()

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneExplanation() = explanation()
}

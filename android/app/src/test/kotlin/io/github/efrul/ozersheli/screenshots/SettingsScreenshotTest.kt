package io.github.efrul.ozersheli.screenshots

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.efrul.ozersheli.builtins.ZmanimPlaces
import io.github.efrul.ozersheli.ui.settings.SettingsActions
import io.github.efrul.ozersheli.ui.settings.SettingsScreen
import io.github.efrul.ozersheli.ui.settings.SettingsUiState
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Settings (docs/design/screens.md §12): the assistant role, speech, appearance, the city for zmanim and listening for
 * automations.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [Shots.SDK], qualifiers = Shots.PHONE, application = Application::class)
class SettingsScreenshotTest {
    @get:Rule(order = 0)
    val font = object : org.junit.rules.ExternalResource() {
        override fun before() {
            val small = android.content.res.Resources.getSystem().displayMetrics.densityDpi == 220
            if (small) org.robolectric.RuntimeEnvironment.setFontScale(1.31f)
        }
    }

    @get:Rule(order = 1)
    val compose = createComposeRule()

    @Test
    @Config(qualifiers = "he-rIL-ldrtl-w349dp-h597dp-220dpi")
    fun temporarySmallPhone() {
        compose.setContent {
            io.github.efrul.ozersheli.designsystem.theme.OzerTheme(dynamicColor = false) {
                SettingsScreen(state = FORCE_STOPPED, actions = SettingsActions(), onBack = {})
            }
        }
        val errors = mutableListOf<Throwable>()
        runCatching { compose.onRoot().captureRoboImage(Shots.path("tmp_small_card")) }.onFailure { errors += it }
        compose.onNodeWithText("איך מחריגים").performClick()
        compose.onNodeWithText("איך מחריגים את עוזר שלי").assertExists()
        runCatching { captureScreen("tmp_small_how") }.onFailure { errors += it }
        compose.onNode(hasText("האזהרה נעלמת", substring = true)).performScrollTo()
        runCatching { captureScreen("tmp_small_how_end") }.onFailure { errors += it }
        assertTrue("$errors", errors.isEmpty())
    }

    @Test
    fun settings() = compose.capture("settings") {
        SettingsScreen(
            state = SettingsUiState(
                isDefaultAssistant = true,
                micGranted = true,
                version = "0.1.0",
                builtinPacks = 13,
                zmanimCity = ZmanimPlaces.find("tel_aviv")!!,
            ),
            actions = SettingsActions(),
            onBack = {},
        )
    }

    /** The phone force-stopped the app: a warning above everything else (docs/design/screens.md §12). */
    @Test
    fun settingsForceStopped() {
        // As in the app, where the screen opens a moment before its state is read.
        var state by mutableStateOf(SettingsUiState())
        compose.setThemed { SettingsScreen(state = state, actions = SettingsActions(), onBack = {}) }
        compose.runOnIdle { state = FORCE_STOPPED }
        compose.onNodeWithText("תזכורות בסיכון").assertIsDisplayed()
        compose.onRoot().captureRoboImage(Shots.path("settings_force_stopped"))
    }

    /** What its button explains, and the button there that opens the app's page in the system settings. */
    @Test
    fun settingsForceStoppedHow() {
        var opened = false
        compose.setThemed {
            val actions = SettingsActions(onAppDetails = { opened = true })
            SettingsScreen(state = FORCE_STOPPED, actions = actions, onBack = {})
        }
        compose.onNodeWithText("איך מחריגים").performClick()
        compose.onNodeWithText("איך מחריגים את עוזר שלי").assertExists()
        captureScreen("settings_force_stopped_how")
        compose.onNodeWithText("פרטי האפליקציה").performClick()
        assertTrue(opened)
        compose.onNodeWithText("איך מחריגים את עוזר שלי").assertDoesNotExist()
    }

    /** "מקומות": the home address saved, and the work address being written in its dialog. */
    @Test
    fun settingsPlace() {
        compose.setThemed {
            SettingsScreen(
                state = SettingsUiState(
                    isDefaultAssistant = true,
                    micGranted = true,
                    version = "0.3.0",
                    homeAddress = "הרצל 10, ירושלים",
                ),
                actions = SettingsActions(),
                onBack = {},
            )
        }
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("העבודה"))
        compose.onNodeWithText("הרצל 10, ירושלים").assertExists()
        // The dialog's text field keeps a cursor ticking: the clock moves by hand from here on.
        compose.mainClock.autoAdvance = false
        compose.onNodeWithText("העבודה").performClick()
        compose.mainClock.advanceTimeBy(1_000)
        captureScreen("settings_place")
    }

    /**
     * "אוטומציות": listening to the phone while the app is closed, as it reads when Ozer Sheli is not the system's
     * assistant and so needs a notification to keep listening (docs/platform/automation.md §2).
     */
    @Test
    fun settingsListen() {
        compose.setThemed {
            SettingsScreen(
                state = SettingsUiState(isDefaultAssistant = false, micGranted = true, version = "0.4.0"),
                actions = SettingsActions(),
                onBack = {},
            )
        }
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("להאזין לטלפון גם כשהאפליקציה סגורה"))
        compose.onNodeWithText("בזמן ההאזנה מופיעה התראה קבועה", substring = true).assertExists()
        compose.onRoot().captureRoboImage(Shots.path("settings_listen"))
    }

    private companion object {
        val FORCE_STOPPED =
            SettingsUiState(forceStopped = true, isDefaultAssistant = true, micGranted = true, version = "0.4.0")
    }
}

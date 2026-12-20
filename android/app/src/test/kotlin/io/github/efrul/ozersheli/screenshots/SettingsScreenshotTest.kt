package io.github.efrul.ozersheli.screenshots

import android.app.Application
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.builtins.ZmanimPlaces
import io.github.efrul.ozersheli.ui.settings.SettingsActions
import io.github.efrul.ozersheli.ui.settings.SettingsScreen
import io.github.efrul.ozersheli.ui.settings.SettingsUiState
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
    val device = ShotDevice()

    @get:Rule(order = 1)
    val compose = createComposeRule()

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
        compose.captureScreen("settings_place")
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
        compose.captureRoot("settings_listen")
    }

    /** The end of the settings: a version reads from left to right, and not "beta.1-0.4.0" (the use review, U14). */
    @Test
    fun settingsAbout() {
        compose.setThemed {
            SettingsScreen(
                state = SettingsUiState(isDefaultAssistant = true, micGranted = true, version = "0.4.0-beta.1"),
                actions = SettingsActions(),
                onBack = {},
            )
        }
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("בלי אינטרנט"))
        compose.onNodeWithText("\u20660.4.0-beta.1\u2069").assertExists()
        compose.captureRoot("settings_about")
    }

    // The same, on the mini phone.

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneSettings() = settings()

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneSettingsPlace() = settingsPlace()

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneSettingsListen() = settingsListen()

    /**
     * The switches of "דיבור" that [settings] shows on a larger phone: listening after a question, and the sound and the
     * vibration of listening (the use review, U9 and U10).
     */
    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneSettingsListening() {
        compose.setThemed {
            SettingsScreen(
                state = SettingsUiState(isDefaultAssistant = true, micGranted = true, version = "0.4.0"),
                actions = SettingsActions(),
                onBack = {},
            )
        }
        // The first of the three goes to the top of the list, and the others follow it.
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("הקשבה אחרי שאלה"))
        compose.captureRoot("settings_listening")
    }

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneSettingsAbout() = settingsAbout()
}

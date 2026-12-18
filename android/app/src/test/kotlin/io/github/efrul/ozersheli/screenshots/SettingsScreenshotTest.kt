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

/** Settings (docs/design/screens.md §12): the assistant role, speech, appearance and the city for zmanim. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [Shots.SDK], qualifiers = Shots.PHONE, application = Application::class)
class SettingsScreenshotTest {
    @get:Rule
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
        captureScreen("settings_place")
    }
}

package io.github.efrul.ozersheli.screenshots

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.designsystem.theme.PresetId
import io.github.efrul.ozersheli.designsystem.theme.StylePresets
import io.github.efrul.ozersheli.ui.onboarding.OnboardingActions
import io.github.efrul.ozersheli.ui.onboarding.OnboardingScreen
import io.github.efrul.ozersheli.ui.onboarding.OnboardingStep
import io.github.efrul.ozersheli.ui.onboarding.OnboardingUiState
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The onboarding (docs/design/screens.md §11): its first step, a step half done, the styles, and the end. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [Shots.SDK], qualifiers = Shots.PHONE, application = Application::class)
class OnboardingScreenshotTest {
    @get:Rule(order = 0)
    val device = ShotDevice()

    @get:Rule(order = 1)
    val compose = createComposeRule()

    private val state = OnboardingUiState(micGranted = true, preset = PresetId.DYNAMIC, dynamicColor = false)

    private fun step(name: String, step: OnboardingStep, dark: Boolean = false) =
        compose.capture(name, preset = StylePresets.Dynamic, dark = dark) {
            OnboardingScreen(step = step, state = state.copy(dark = dark), actions = OnboardingActions())
        }

    @Test
    fun welcome() = step("onboarding_welcome", OnboardingStep.WELCOME)

    @Test
    fun access() = step("onboarding_access", OnboardingStep.ACCESS)

    @Test
    fun style() = step("onboarding_style", OnboardingStep.STYLE)

    @Test
    fun finishDark() = step("onboarding_finish_dark", OnboardingStep.FINISH, dark = true)

    /**
     * Every step on the mini phone, where the illustration gives its place to a small icon (U30): the buttons stay in
     * view, and so does every row to allow, whole, above them.
     */
    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhone() {
        var step by mutableStateOf(OnboardingStep.WELCOME)
        compose.setThemed(StylePresets.Dynamic) {
            OnboardingScreen(step = step, state = state, actions = OnboardingActions())
        }
        OnboardingStep.entries.forEach {
            step = it
            compose.captureRoot("onboarding_${it.name.lowercase()}")
            ROWS[it].orEmpty().forEach { row -> assertAboveButtons(row) }
        }
    }

    /** A phone that does not stop apps: no battery row, and the step does not speak of one. */
    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneWithoutBattery() {
        compose.setThemed(StylePresets.Dynamic) {
            OnboardingScreen(OnboardingStep.MORE, state.copy(batteryNeeded = false), OnboardingActions())
        }
        compose.captureRoot("onboarding_more_contacts")
        compose.onNodeWithText("פטור מחיסכון בסוללה").assertDoesNotExist()
        assertAboveButtons("אנשי קשר")
    }

    /** A Unihertz: its own list is what stops the app, so the step names what to turn off there and opens it. */
    @Test
    @Config(qualifiers = Shots.MINI_PHONE_ZOOMED)
    fun miniPhoneWithAppBlocker() {
        var opened = false
        val actions = OnboardingActions(onAppBlocker = { opened = true })
        compose.setThemed(StylePresets.Dynamic) {
            OnboardingScreen(OnboardingStep.MORE, state.copy(contactsGranted = true, appBlocker = true), actions)
        }
        compose.captureRoot("onboarding_more_blocker")
        compose.onNodeWithText("פטור מחיסכון בסוללה").assertDoesNotExist()
        assertAboveButtons("App blocker של הטלפון")
        compose.onNodeWithText("פתיחה").performClick()
        assertTrue(opened)
    }

    /** The row with [text] ends above the buttons at the bottom, so it is seen and reached without scrolling. */
    private fun assertAboveButtons(text: String) {
        // The last one: the assistant step's title has the same words as its row.
        val row = compose.onAllNodesWithText(text).fetchSemanticsNodes().last().boundsInRoot
        val buttons = compose.onNodeWithText("חזרה").fetchSemanticsNode().boundsInRoot
        assertTrue(
            "\"$text\" ends at ${row.bottom}, under the buttons at ${buttons.top}",
            row.bottom + 24 < buttons.top,
        )
    }

    private companion object {
        /** The rows each step asks to allow, which have to be in view on the mini phone. */
        val ROWS = mapOf(
            OnboardingStep.ASSISTANT to listOf("עוזר ברירת מחדל"),
            OnboardingStep.ACCESS to listOf("מיקרופון", "התראות"),
            OnboardingStep.MORE to listOf("אנשי קשר", "פטור מחיסכון בסוללה"),
        )
    }
}

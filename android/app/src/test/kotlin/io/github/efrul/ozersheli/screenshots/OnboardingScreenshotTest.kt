package io.github.efrul.ozersheli.screenshots

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.designsystem.theme.PresetId
import io.github.efrul.ozersheli.designsystem.theme.StylePresets
import io.github.efrul.ozersheli.ui.onboarding.OnboardingActions
import io.github.efrul.ozersheli.ui.onboarding.OnboardingScreen
import io.github.efrul.ozersheli.ui.onboarding.OnboardingStep
import io.github.efrul.ozersheli.ui.onboarding.OnboardingUiState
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

    /** Every step on the mini phone, where the buttons have to stay in view. */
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
        }
    }
}

package io.github.efrul.ozersheli.screenshots

import android.app.Application
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.data.action.Action
import io.github.efrul.ozersheli.data.action.ActionCatalog
import io.github.efrul.ozersheli.data.action.ActionDoes
import io.github.efrul.ozersheli.data.action.ShowWhen
import io.github.efrul.ozersheli.data.action.Switch
import io.github.efrul.ozersheli.data.prefs.HomeLayout
import io.github.efrul.ozersheli.data.prefs.HomeSection
import io.github.efrul.ozersheli.data.prefs.HomeStat
import io.github.efrul.ozersheli.data.suggest.SuggestionChoice
import io.github.efrul.ozersheli.data.suggest.SuggestionTiming
import io.github.efrul.ozersheli.platform.Access
import io.github.efrul.ozersheli.ui.home.HomeSetupActions
import io.github.efrul.ozersheli.ui.home.HomeSetupScreen
import io.github.efrul.ozersheli.ui.home.HomeSetupUiState
import io.github.efrul.ozersheli.ui.home.SuggestionRow
import io.github.efrul.ozersheli.ui.home.SuggestionsActions
import io.github.efrul.ozersheli.ui.home.SuggestionsScreen
import io.github.efrul.ozersheli.ui.home.SuggestionsUiState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalTime

/** "המסך הראשי" in the settings, and what is suggested in "מתאים לעכשיו" and when (docs/design/screens.md §1). */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [Shots.SDK], qualifiers = Shots.PHONE, application = Application::class)
class HomeSetupScreenshotTest {
    @get:Rule(order = 0)
    val device = ShotDevice()

    @get:Rule(order = 1)
    val compose = createComposeRule()

    private val setup = HomeSetupUiState(
        layout = HomeLayout(hidden = setOf(HomeSection.AUTOMATIONS)),
        quick = ActionCatalog.QUICK_DEFAULT.mapNotNull(ActionCatalog::find),
        stats = HomeStat.DEFAULT,
        loading = false,
    )

    private val evening = ShowWhen.Hours(LocalTime.of(19, 0), LocalTime.of(23, 0))
    private val stairs = Action("my:1", "אור למדרגות", "torch", ActionDoes.Toggle(Switch.TORCH, set = true))
    private val drive = Action("my:2", "לנווט הביתה", "navigation", ActionDoes.Say("תנווט הביתה"))

    private val rows = SampleData.suggestions.take(5).mapIndexed { index, suggestion ->
        val timing = if (index == 4) SuggestionTiming.Never else SuggestionTiming.Habits
        val choice = SuggestionChoice(suggestion.action, timing, suggestion.hint, byHabits = true, pinned = index == 1)
        SuggestionRow(choice, suggestion.hint)
    } + listOf(
        SuggestionRow(SuggestionChoice(stairs, SuggestionTiming.Condition(evening)), "בין 19:00 ל-23:00"),
        SuggestionRow(
            SuggestionChoice(drive, SuggestionTiming.Condition(ShowWhen.Car)),
            "כשמחוברים לרכב",
            missing = Access.BLUETOOTH,
        ),
    )

    private val suggestions = SuggestionsUiState(rows, more = ActionCatalog.all.take(9), tools = null, loading = false)

    @Test
    fun homeSetup() = compose.capture("home_setup") { HomeSetupScreen(setup, HomeSetupActions()) }

    @Test
    fun suggestions() {
        compose.setThemed { SuggestionsScreen(suggestions, SuggestionsActions()) }
        compose.captureRoot("suggestions")
        compose.onNodeWithText("אור למדרגות").performClick()
        compose.captureScreen("suggestions_when")
    }

    @Test
    fun newSuggestion() {
        compose.setThemed { SuggestionsScreen(suggestions, SuggestionsActions()) }
        compose.onNodeWithText("הצעה חדשה").performClick()
        compose.captureScreen("suggestions_new")
    }

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneHomeSetup() = homeSetup()

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneSuggestions() = suggestions()

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneNewSuggestion() = newSuggestion()
}

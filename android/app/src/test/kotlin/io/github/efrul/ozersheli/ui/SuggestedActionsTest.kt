package io.github.efrul.ozersheli.ui

import android.app.Application
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.assist.AssistantUiState
import io.github.efrul.ozersheli.data.action.Action
import io.github.efrul.ozersheli.data.action.ActionCatalog
import io.github.efrul.ozersheli.data.action.ActionDoes
import io.github.efrul.ozersheli.data.action.Switch
import io.github.efrul.ozersheli.data.action.SwitchState
import io.github.efrul.ozersheli.data.suggest.RankedSuggestion
import io.github.efrul.ozersheli.data.suggest.SuggestionRanker
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.designsystem.theme.StylePresets
import io.github.efrul.ozersheli.ui.home.HomeActions
import io.github.efrul.ozersheli.ui.home.HomeScreen
import io.github.efrul.ozersheli.ui.home.HomeUiState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.ZoneId
import java.time.ZonedDateTime

/** "מתאים לעכשיו" on the dashboard: a tap runs the action, a long press explains it and offers not to suggest it. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "he-rIL-ldrtl-w411dp-h891dp-xhdpi", application = Application::class)
class SuggestedActionsTest {
    @get:Rule
    val compose = createComposeRule()

    private val zone = ZoneId.of("Asia/Jerusalem")
    private val suggested = SuggestionRanker().rank(
        now = ZonedDateTime.of(2026, 12, 16, 8, 30, 0, 0, zone).toInstant(),
        zone = zone,
        history = emptyList(),
    )

    private val torchFirst = suggested.sortedByDescending { it.id == "torch" }

    private fun show(
        onRun: (RankedSuggestion) -> Unit = {},
        onHide: (RankedSuggestion) -> Unit = {},
        switches: Map<Switch, SwitchState> = emptyMap(),
        list: List<RankedSuggestion> = suggested,
        hidden: List<Action> = emptyList(),
        onUnhide: (String) -> Unit = {},
    ) = compose.setContent {
        OzerTheme(preset = StylePresets.Expressive, darkTheme = false, dynamicColor = false) {
            HomeScreen(
                state = HomeUiState(suggested = list, switches = switches, hiddenSuggestions = hidden, loading = false),
                assistant = AssistantUiState(),
                level = { 0f },
                actions = HomeActions(onSuggestion = onRun, onHideSuggestion = onHide, onUnhideSuggestion = onUnhide),
                onAssistantEvent = {},
            )
        }
    }

    @Test
    fun tapRunsTheAction() {
        var ran: RankedSuggestion? = null
        show(onRun = { ran = it })
        compose.onNodeWithText("סדר היום").performClick()
        assertEquals("agenda", ran?.id)
    }

    @Test
    fun longPressExplainsAndOffersNotToSuggest() {
        var hidden: RankedSuggestion? = null
        show(onHide = { hidden = it })
        compose.onNodeWithText("סדר היום").performTouchInput { longClick() }
        compose.onNodeWithText("למה זה מוצע?").assertIsDisplayed()
        // The reason is under the tile's name too (the design review, D16), and in the tooltip.
        compose.onAllNodesWithText("שעות הבוקר").assertCountEquals(2)
        compose.onNodeWithText("לא להציע").performClick()
        assertEquals("agenda", hidden?.id)
    }

    @Test
    fun nothingHiddenShowsNoHiddenButton() {
        show()
        compose.onAllNodesWithText("מוסתרות", substring = true).assertCountEquals(0)
    }

    @Test
    fun aHiddenSuggestionIsBroughtBack() {
        var back: String? = null
        show(hidden = listOf(ActionCatalog.find("agenda")!!), onUnhide = { back = it })
        compose.onNodeWithText("מוסתרות: 1").performClick()
        compose.onNodeWithText("הצעות מוסתרות").assertIsDisplayed()
        compose.onNodeWithText("להחזיר").performClick()
        assertEquals("agenda", back)
    }

    @Test
    fun aSwitchSaysItsStateInWords() {
        var ran: RankedSuggestion? = null
        show(onRun = { ran = it }, switches = mapOf(Switch.TORCH to SwitchState(on = true)), list = torchFirst)
        compose.onNodeWithText("דולק").assertIsDisplayed()
        compose.onNodeWithText("פנס").performClick()
        assertEquals(ActionDoes.Toggle(Switch.TORCH), ran?.action?.does)
    }

    @Test
    fun aSwitchWhoseStateIsUnknownDoesNotGuess() {
        show(switches = mapOf(Switch.TORCH to SwitchState(on = null)), list = torchFirst)
        compose.onAllNodesWithText("דולק").assertCountEquals(0)
        compose.onAllNodesWithText("כבוי").assertCountEquals(0)
    }
}

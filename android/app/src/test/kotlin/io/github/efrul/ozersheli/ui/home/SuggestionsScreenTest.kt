package io.github.efrul.ozersheli.ui.home

import android.app.Application
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.data.action.Action
import io.github.efrul.ozersheli.data.action.ActionCatalog
import io.github.efrul.ozersheli.data.action.ActionDoes
import io.github.efrul.ozersheli.data.action.ShowWhen
import io.github.efrul.ozersheli.data.action.Switch
import io.github.efrul.ozersheli.data.suggest.SuggestionChoice
import io.github.efrul.ozersheli.data.suggest.SuggestionTiming
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.designsystem.theme.StylePresets
import io.github.efrul.ozersheli.engine.AutomationTool
import io.github.efrul.ozersheli.engine.CallPreview
import io.github.efrul.ozersheli.platform.Access
import io.github.efrul.ozersheli.ui.common.LocalMessages
import io.github.efrul.ozersheli.ui.common.Messages
import io.github.efrul.ozersheli.ui.common.OzerSnackbarHost
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.LocalTime

/** What is suggested in "מתאים לעכשיו", and when: by habits, while a condition holds, or never (screens.md §1). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "he-rIL-ldrtl-w411dp-h891dp-xhdpi", application = Application::class)
class SuggestionsScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val evening = ShowWhen.Hours(LocalTime.of(19, 0), LocalTime.of(23, 0))
    private val stairs = Action("my:1", "אור למדרגות", "torch", ActionDoes.Toggle(Switch.TORCH, set = true))
    private val torch = SuggestionRow(
        SuggestionChoice(ActionCatalog.torch, SuggestionTiming.Habits, hint = "שעות הערב", byHabits = true),
        detail = "שעות הערב",
    )
    private val own = SuggestionRow(
        SuggestionChoice(stairs, SuggestionTiming.Condition(evening)),
        detail = "בין 19:00 ל-23:00",
    )
    private val tools = listOf("condition.time.between", "condition.headphones", "condition.car").map {
        AutomationTool(it, AutomationTool.Kind.CONDITION, it, null, emptyList(), emptyList())
    }

    private val changes = mutableListOf<Triple<String, SuggestionTiming, Boolean>>()

    private fun show(
        vararg rows: SuggestionRow,
        actions: SuggestionsActions = SuggestionsActions(),
        content: (@Composable () -> Unit) -> Unit = { compose.setContent(it) },
    ) {
        val state = SuggestionsUiState(rows.toList(), more = listOf(ActionCatalog.note), tools, loading = false)
        content {
            OzerTheme(preset = StylePresets.Expressive, darkTheme = false, dynamicColor = false) {
                SuggestionsScreen(
                    state = state,
                    actions = SuggestionsActions(
                        onTiming = { action, timing, byHabits -> changes += Triple(action.id, timing, byHabits) },
                        onEditAction = actions.onEditAction,
                        onNewAction = actions.onNewAction,
                        onGrant = actions.onGrant,
                        preview = { CallPreview(ok = true) },
                    ),
                )
            }
        }
    }

    private fun tap(text: String) = compose.onNodeWithText(text).assertIsDisplayed().performClick()

    @Test
    fun anActionIsSuggestedNoMore() {
        show(torch)
        compose.onNodeWithText("לפי מה שקורה").assertIsDisplayed()
        tap("פנס")
        tap("לא להציע")
        assertEquals(listOf(Triple(ActionCatalog.torch.id, SuggestionTiming.Never, true)), changes)
    }

    @Test
    fun aConditionIsPickedFromThoseOfAutomations() {
        show(torch)
        tap("פנס")
        tap("כשמתקיים תנאי")
        compose.onNodeWithText("מתי להציע: פנס").assertIsDisplayed()
        tap("אוזניות")
        val expected = Triple(ActionCatalog.torch.id, SuggestionTiming.Condition(ShowWhen.Headphones), true)
        assertEquals(listOf(expected), changes)
    }

    /** The user's own action is suggested only by its condition, so without one it leaves the list, with a way back. */
    @Test
    fun anActionOfTheUsersLeavesTheListAndComesBack() {
        show(own)
        compose.onNodeWithText("בין 19:00 ל-23:00").assertIsDisplayed()
        tap("אור למדרגות")
        compose.onNodeWithText("לפי מה שקורה").assertDoesNotExist()
        tap("לא להציע")
        compose.onNodeWithText("הפסקתי להציע: אור למדרגות").assertIsDisplayed()
        tap("ביטול")
        assertEquals(
            listOf(SuggestionTiming.Never, SuggestionTiming.Condition(evening)).map { Triple("my:1", it, false) },
            changes,
        )
    }

    @Test
    fun aNewSuggestionAsksWhatAndThenWhen() {
        show(torch)
        tap("הצעה חדשה")
        tap("פתק")
        compose.onNodeWithText("מתי להציע: פתק").assertIsDisplayed()
        tap("ברכב")
        assertEquals(
            listOf(Triple(ActionCatalog.NOTE, SuggestionTiming.Condition(ShowWhen.Car), false)),
            changes,
        )
    }

    @Test
    fun whatAConditionIsMissingIsAskedForUnderIt() {
        var asked: Access? = null
        show(own.copy(missing = Access.BLUETOOTH), actions = SuggestionsActions(onGrant = { asked = it }))
        tap("אישור")
        assertEquals(Access.BLUETOOTH, asked)
    }

    @Test
    fun anActionInQuickAccessSaysSo() {
        show(torch.copy(choice = torch.choice.copy(pinned = true)))
        compose.onNodeWithText("נמצאת ב\"גישה מהירה\"").assertIsDisplayed()
        tap("פנס")
        compose.onNodeWithText("הפעולה נמצאת ב\"גישה מהירה\", ולכן במסך הראשי היא לא מופיעה גם ב\"מתאים לעכשיו\".")
            .assertIsDisplayed()
    }

    @Test
    fun aConditionIsSaidAlsoOfAnActionInQuickAccess() {
        show(own.copy(choice = own.choice.copy(pinned = true)))
        compose.onNodeWithText("בין 19:00 ל-23:00 · נמצאת ב\"גישה מהירה\"").assertIsDisplayed()
    }

    @Test
    fun theConditionBeingChosenIsStillThereWhenThePhoneIsTurned() {
        val tester = StateRestorationTester(compose)
        show(torch, content = tester::setContent)
        tap("הצעה חדשה")
        tap("פתק")
        tester.emulateSavedInstanceStateRestore()
        compose.onNodeWithText("מתי להציע: פתק").assertIsDisplayed()
        tap("ברכב")
        assertEquals(
            listOf(Triple(ActionCatalog.NOTE, SuggestionTiming.Condition(ShowWhen.Car), false)),
            changes,
        )
    }

    /** "ביטול" is in the app's messages, over the screen that was opened next. */
    @Test
    fun aSuggestionComesBackAlsoAfterTheScreenWasLeft() {
        var left by mutableStateOf(false)
        show(own) { screen ->
            compose.setContent {
                val scope = rememberCoroutineScope()
                val messages = remember { Messages(scope) }
                CompositionLocalProvider(LocalMessages provides messages) { if (!left) screen() }
                OzerSnackbarHost(messages.host)
            }
        }
        tap("אור למדרגות")
        tap("לא להציע")
        left = true
        tap("ביטול")
        assertEquals(SuggestionTiming.Condition(evening), changes.last().second)
    }
}

package io.github.efrul.ozersheli.assist

import android.app.Application
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.designsystem.component.ChipItem
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.designsystem.theme.StylePresets
import io.github.efrul.ozersheli.engine.FollowUp
import io.github.efrul.ozersheli.engine.Response
import io.github.efrul.ozersheli.engine.ResultCard
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The result as a sheet (the design review, D20 and D25): a drag down or the handle's TalkBack action closes it, its
 * follow-up chips run, and after something was done the bar asks "עוד משהו?".
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "he-rIL-ldrtl-w411dp-h891dp-xhdpi", application = Application::class)
class AssistantSheetTest {
    @get:Rule
    val compose = createComposeRule()

    private val events = mutableListOf<AssistantEvent>()

    private val done = Response.Done(
        say = "כיוונתי תזכורת למחר ב־08:00.",
        card = ResultCard(title = "תזכורת · מחר 08:00", body = "לקנות חלב", toolId = "reminders.create"),
        undoable = true,
        followUps = listOf(FollowUp("להזכיר גם בערב", "להזכיר לי מחר בערב לקנות חלב", toolId = "reminders.create")),
    ).toResultUi("אחר…")

    private val create = listOf(
        ChipItem("רשימה", key = ChipKeys.NEW_LIST),
        ChipItem("תזכורת", key = ChipKeys.type("תזכורת ")),
        ChipItem("פתק", key = ChipKeys.type("פתק: ")),
    )

    private fun show(state: AssistantUiState) = compose.setContent {
        OzerTheme(preset = StylePresets.Expressive, darkTheme = false, dynamicColor = false) {
            AssistantOverlay(
                state = state,
                level = { 0f },
                suggestions = emptyList(),
                onEvent = { events += it },
                createItems = create,
            )
        }
    }

    private val result = AssistantUiState(phase = AssistantPhase.RESULT, result = done, heard = "תזכיר לי מחר בשמונה")

    @Test
    fun dragDownClosesTheSheet() {
        show(result)
        // A quick drag well past a third of the sheet.
        compose.onNodeWithText("כיוונתי תזכורת למחר ב־08:00").performTouchInput {
            swipeDown(startY = centerY, endY = centerY + 800f, durationMillis = 200)
        }
        compose.waitForIdle()
        assertEquals(listOf(AssistantEvent.Dismiss), events)
    }

    @Test
    fun aShortDragOfOneMoveClosesTheSheet() {
        // The drag is measured as it happens, so even a gesture of a single move is measured in full when it ends.
        show(result)
        compose.onNodeWithText("כיוונתי תזכורת למחר ב־08:00").performTouchInput {
            down(center)
            moveBy(Offset(0f, 700f))
            up()
        }
        compose.waitForIdle()
        assertEquals(listOf(AssistantEvent.Dismiss), events)
    }

    @Test
    fun dragUpOpensTheApp() {
        // docs/design/screens.md §3: "מעבר לאפליקציה: גרירה למעלה".
        show(result)
        compose.onNodeWithText("כיוונתי תזכורת למחר ב־08:00").performTouchInput {
            swipeUp(startY = centerY, endY = centerY - 400f, durationMillis = 200)
        }
        compose.waitForIdle()
        assertEquals(listOf(AssistantEvent.OpenApp), events)
    }

    @Test
    fun theHandleOpensTheAppAndClosesForTalkBack() {
        show(result)
        val handle = compose.onNodeWithContentDescription("ידית גרירה")
        handle.performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(listOf(AssistantEvent.OpenApp), events)
        val close = handle.fetchSemanticsNode().config[SemanticsActions.CustomActions].single { it.label == "סגירה" }
        close.action()
        assertEquals(listOf(AssistantEvent.OpenApp, AssistantEvent.Dismiss), events)
    }

    @Test
    fun theWindowHasAHandleWhileListeningToo() {
        // It used to show only when the window opened without listening.
        show(AssistantUiState(phase = AssistantPhase.LISTENING))
        compose.onNodeWithContentDescription("ידית גרירה").performClick()
        assertEquals(listOf(AssistantEvent.OpenApp), events)
    }

    @Test
    fun plusOpensTheCreateMenu() {
        show(AssistantUiState(createOpen = true))
        compose.onNodeWithText("פתק").assertIsDisplayed()
        compose.onNodeWithText("תזכורת").assertIsDisplayed()
        compose.onNodeWithText("רשימה").performClick()
        assertEquals(ChipKeys.NEW_LIST, (events.single() as AssistantEvent.Chip).chip.key)
    }

    @Test
    fun aTapOutsideClosesTheMenuBeforeTheWindow() {
        show(AssistantUiState(createOpen = true))
        compose.onRoot().performTouchInput { click(Offset(centerX, 40f)) }
        assertEquals(listOf(AssistantEvent.Plus), events)
    }

    @Test
    fun aFollowUpChipSendsItsRequest() {
        show(result)
        compose.onNodeWithText("להזכיר גם בערב").performClick()
        val chip = (events.single() as AssistantEvent.Chip).chip
        assertEquals(ChipKeys.say("להזכיר לי מחר בערב לקנות חלב"), chip.key)
    }

    @Test
    fun afterSomethingWasDoneTheBarAsksForMore() {
        show(result)
        compose.onNodeWithText("עוד משהו?").assertExists()
    }

    @Test
    fun aQuestionKeepsTheUsualBar() {
        val question = Response.NeedsInput("מתי להזכיר?", "when", listOf("מחר בבוקר")).toResultUi("אחר…")
        show(AssistantUiState(phase = AssistantPhase.RESULT, result = question))
        compose.onNodeWithText("מה לעשות?").assertExists()
    }
}

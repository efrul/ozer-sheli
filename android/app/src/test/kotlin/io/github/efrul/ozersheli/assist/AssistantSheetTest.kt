package io.github.efrul.ozersheli.assist

import android.app.Application
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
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
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.designsystem.component.ChipItem
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.designsystem.theme.StylePresets
import io.github.efrul.ozersheli.engine.FollowUp
import io.github.efrul.ozersheli.engine.Response
import io.github.efrul.ozersheli.engine.ResultCard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The result as a sheet (the design review, D20 and D25): a drag down or the handle's TalkBack action closes it, its
 * follow-up chips run, and after something was done the bar asks "עוד משהו?". A long answer scrolls inside it (the use
 * review, U5).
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

    /** An answer of many lines, with a button and a follow-up: far more than fits on the small phone. */
    private val long = AssistantUiState(
        phase = AssistantPhase.RESULT,
        heard = "מה הזמנים של היום",
        result = Response.Done(
            say = (1..20).joinToString("\n") { "זמן מספר $it" },
            card = ResultCard(title = "זמני היום", toolId = "zmanim.day"),
            undoable = true,
            followUps = listOf(FollowUp("הזמנים של מחר", "מה הזמנים של מחר", toolId = "zmanim.day")),
        ).toResultUi("אחר…"),
    )

    private val firstLine get() = compose.onNodeWithText("זמן מספר 1")
    private val lastLine get() = compose.onNodeWithText("זמן מספר 20")

    /** The part of the card that scrolls. */
    private val middle
        get() = compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange))

    private fun swipeTheMiddle(up: Boolean) {
        middle.performTouchInput { if (up) swipeUp(durationMillis = 300) else swipeDown(durationMillis = 300) }
        compose.waitForIdle()
    }

    /** All the way to an edge, as TalkBack scrolls: without a finger, which would move the sheet there. */
    private fun scrollTheMiddle(toTheEnd: Boolean) {
        middle.performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, if (toTheEnd) 10_000f else -10_000f) }
        compose.waitForIdle()
    }

    /** What the assistant heard from the card, without the sign that it is being read. */
    private val asked get() = events.filter { it != AssistantEvent.Reading }

    @Test
    @Config(qualifiers = SMALL_PHONE)
    fun aLongAnswerScrollsWhileTheRestStaysInSight() {
        // The use review, U5: the answer was cut, and a drag up opened the app instead of showing the rest of it.
        show(long)
        fun assertTheRestInSight() {
            compose.onNodeWithText("מה הזמנים של היום", substring = true).assertIsDisplayed()
            compose.onNodeWithText("ביטול").assertIsDisplayed()
            compose.onNodeWithText("הזמנים של מחר").assertIsDisplayed()
            compose.onNodeWithText("עוד משהו?").assertIsDisplayed()
        }
        firstLine.assertIsDisplayed()
        lastLine.assertIsNotDisplayed()
        assertTheRestInSight()

        swipeTheMiddle(up = true)
        firstLine.assertIsNotDisplayed()
        assertEquals("read, so it does not close by itself", AssistantEvent.Reading, events.first())
        assertEquals("the app did not open", emptyList<AssistantEvent>(), asked)

        scrollTheMiddle(toTheEnd = true)
        lastLine.assertIsDisplayed()
        assertTheRestInSight()
    }

    @Test
    @Config(qualifiers = SMALL_PHONE)
    fun theSheetMovesOnlyWhenTheAnswerIsAtItsEdge() {
        show(long)
        // From the end back towards the top: a scroll, and not a way to close the window.
        scrollTheMiddle(toTheEnd = true)
        swipeTheMiddle(up = false)
        assertEquals(emptyList<AssistantEvent>(), asked)

        // At the end there is nothing left to read, so a drag up opens the app, as from a short answer.
        scrollTheMiddle(toTheEnd = true)
        swipeTheMiddle(up = true)
        assertEquals(listOf(AssistantEvent.OpenApp), asked)

        // At the top a drag down closes the window.
        scrollTheMiddle(toTheEnd = false)
        swipeTheMiddle(up = false)
        assertEquals(listOf(AssistantEvent.OpenApp, AssistantEvent.Dismiss), asked)
    }

    @Test
    @Config(qualifiers = SMALL_PHONE)
    fun aDragThatReachesTheEndDoesNotGoOnToOpenTheApp() {
        show(long)
        scrollTheMiddle(toTheEnd = true)
        // A little back, and then one drag that is much longer than what is left to read.
        middle.performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, -40f) }
        compose.waitForIdle()
        swipeTheMiddle(up = true)
        lastLine.assertIsDisplayed()
        assertEquals(emptyList<AssistantEvent>(), asked)
    }

    @Test
    @Config(qualifiers = SMALL_PHONE)
    fun theBarKeepsItsHeightUnderALongAnswer() {
        // The use review, U14: the card took the whole window, and what was left for the bar was a thin strip.
        show(long)
        compose.onNodeWithContentDescription("דיבור").assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        val window = compose.onRoot().fetchSemanticsNode().size.height
        val card = compose.onNodeWithContentDescription("ידית גרירה").fetchSemanticsNode().boundsInRoot.top
        assertTrue("the app behind stays in sight: the card starts at $card of $window", card > window * 0.05f)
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

    private companion object {
        /** The phone the use review was written on (docs/design/README.md §6). */
        const val SMALL_PHONE = "he-rIL-ldrtl-w349dp-h597dp-220dpi"
    }
}

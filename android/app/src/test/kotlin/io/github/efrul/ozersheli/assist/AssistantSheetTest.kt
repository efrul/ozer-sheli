package io.github.efrul.ozersheli.assist

import android.app.Application
import android.view.View
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.WindowInsetsCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.designsystem.component.ChipItem
import io.github.efrul.ozersheli.designsystem.component.RisingSheet
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.designsystem.theme.StylePresets
import io.github.efrul.ozersheli.engine.FollowUp
import io.github.efrul.ozersheli.engine.Response
import io.github.efrul.ozersheli.engine.ResultCard
import io.github.efrul.ozersheli.screenshots.Shots
import io.github.efrul.ozersheli.stt.SpeechError
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The answer as a sheet (the design review, D20 and D25): a drag down closes it, its follow-up chips run, and after
 * something was done the bar asks "עוד משהו?". A long answer scrolls inside it (the use review, U5). A drag up or a tap on
 * its handle opens the app from the assistant's window, and in the app makes the sheet as high as the window.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "he-rIL-ldrtl-w411dp-h891dp-xhdpi", application = Application::class)
class AssistantSheetTest {
    @get:Rule
    val compose = createComposeRule()

    private val events = mutableListOf<AssistantEvent>()

    private val done = Response.Done(
        say = "כיוונתי תזכורת למחר ב־08:00.",
        card = ResultCard("תזכורת · מחר 08:00", "לקנות חלב", "reminders.create", done = true),
        undoable = true,
        followUps = listOf(FollowUp("להזכיר גם בערב", "להזכיר לי מחר בערב לקנות חלב", toolId = "reminders.create")),
    ).toResultUi("אחר…")

    private val create = listOf(
        ChipItem("רשימה", key = ChipKeys.CREATE_LIST),
        ChipItem("תזכורת", key = ChipKeys.CREATE_REMINDER),
        ChipItem("פתק", key = ChipKeys.CREATE_NOTE),
    )

    private fun show(state: AssistantUiState) = show { state }

    private var view: View? = null

    private fun show(state: () -> AssistantUiState) = compose.setContent {
        view = LocalView.current
        OzerTheme(preset = StylePresets.Expressive, darkTheme = false, dynamicColor = false) {
            AssistantOverlay(
                state = state(),
                level = { 0f },
                suggestions = emptyList(),
                onEvent = { events += it },
                createItems = create,
            )
        }
    }

    /** The sheet as a screen of the app shows it: there is nothing to open above it. */
    private fun showInApp(state: () -> AssistantUiState) = compose.setContent {
        OzerTheme(preset = StylePresets.Expressive, darkTheme = false, dynamicColor = false) {
            AnswerSheet(state = state(), onEvent = { events += it }, barHeight = { 160 })
        }
    }

    private val result = AssistantUiState(phase = AssistantPhase.RESULT, result = done, heard = "תזכיר לי מחר בשמונה")

    private val sheet get() = compose.onNode(SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, "תשובה"))
    private val handle get() = compose.onNodeWithContentDescription("ידית גרירה")

    private fun top() = sheet.top()

    private fun SemanticsNodeInteraction.top() = fetchSemanticsNode().boundsInRoot.top

    @Test
    fun `what has no more to say than that it was done says it once`() {
        val said = Response.Done("בוצע.", ResultCard("הגברה והנמכה", toolId = "volume.adjust", done = true))
        show(AssistantUiState(phase = AssistantPhase.RESULT, result = said.toResultUi("אחר…")))
        compose.onNodeWithText("בוצע", substring = true).assertIsDisplayed()
    }

    /** The sheet paints its own background, so it also has to choose what is written on it: black was lost in the dark. */
    @Test
    fun `what a sheet shows is in the color of its surface, in the dark too`() {
        var onSurface = Color.Unspecified
        var content = Color.Unspecified
        compose.setContent {
            OzerTheme(preset = StylePresets.Expressive, darkTheme = true, dynamicColor = false) {
                onSurface = MaterialTheme.colorScheme.onSurface
                RisingSheet(open = true, onDismiss = {}) { content = LocalContentColor.current }
            }
        }
        compose.waitForIdle()
        assertEquals(onSurface, content)
        assertTrue("light text in the dark", content.luminance() > 0.5f)
    }

    /**
     * A request that is sent closes the keyboard, and the answer is often there before it is gone. The sheet counted it,
     * rose too high, and then came down to its place (seen on the owner's phone, 2026-12-27).
     */
    @Test
    fun anAnswerRisesStraightToItsPlaceWhileTheKeyboardCloses() {
        show(result)
        compose.waitForIdle()
        val place = top()
        compose.runOnUiThread {
            val keyboard = WindowInsetsCompat.Builder().setInsets(
                WindowInsetsCompat.Type.ime(),
                Insets.of(0, 0, 0, 700),
            )
                .setVisible(WindowInsetsCompat.Type.ime(), true).build()
            view!!.rootView.dispatchApplyWindowInsets(keyboard.toWindowInsets()!!)
        }
        compose.waitForIdle()
        assertTrue("the bar stands on the keyboard", compose.onNodeWithText("עוד משהו?").top() < place + 200)
        assertEquals(place, top(), 1f)
    }

    @Test
    fun dragDownClosesTheSheet() {
        show(result)
        compose.onNodeWithText("לקנות חלב").performTouchInput {
            swipeDown(startY = centerY, endY = centerY + 500f, durationMillis = 200)
        }
        compose.waitForIdle()
        assertEquals(listOf(AssistantEvent.Dismiss), asked)
    }

    /** As the assistant of the phone does: from a window over another app, up is the app itself, with the same answer. */
    @Test
    fun aPullUpOnAnAnswerOpensTheApp() {
        show(result)
        compose.onNodeWithText("לקנות חלב").performTouchInput {
            swipeUp(startY = centerY, endY = centerY - 300f, durationMillis = 400)
        }
        compose.waitForIdle()
        assertEquals(listOf(AssistantEvent.OpenApp), asked)
    }

    @Test
    fun aTapOnTheHandleOfAnAnswerOpensTheApp() {
        show(result)
        handle.performClick()
        compose.waitForIdle()
        assertEquals(listOf(AssistantEvent.OpenApp), asked)
    }

    @Test
    fun aSheetThatIsPulledUpALittleGoesBack() {
        show(result)
        val low = top()
        compose.onNodeWithText("לקנות חלב").performTouchInput {
            down(center)
            // 40 of the 48 dp that it takes, and held there before the finger goes: no fling.
            repeat(8) { moveBy(Offset(0f, -10f), delayMillis = 60) }
            advanceEventTime(400)
            up()
        }
        compose.waitForIdle()
        assertEquals(low, top(), 2f)
        assertEquals(emptyList<AssistantEvent>(), asked)
    }

    @Test
    fun inTheAppADragUpOrATapOnTheHandleFillsTheWindow() {
        showInApp { result }
        val low = top()
        handle.performClick()
        compose.waitForIdle()
        val high = top()
        assertTrue("from $low to $high", low > 400f && high < 200f)
        // The same tap brings it back.
        handle.performClick()
        compose.waitForIdle()
        assertEquals(low, top(), 2f)

        compose.onNodeWithText("לקנות חלב").performTouchInput {
            swipeUp(startY = centerY, endY = centerY - 600f, durationMillis = 200)
        }
        compose.waitForIdle()
        assertEquals(high, top(), 2f)
        assertEquals(emptyList<AssistantEvent>(), asked)
    }

    /** A short answer after one that was pulled up to the whole window left most of it empty. */
    @Test
    fun theNextAnswerComesAtItsOwnHeight() {
        var state by mutableStateOf(result)
        showInApp { state }
        val low = top()
        handle.performClick()
        compose.waitForIdle()
        assertTrue("pulled up to ${top()}", top() < 200f)
        // While the next request is handled the answer before it stays as it was, with one handle.
        state = result.copy(phase = AssistantPhase.THINKING, text = "תזכיר לי מחר בתשע")
        compose.waitForIdle()
        assertTrue("still pulled up to ${top()}", top() < 200f)
        compose.onAllNodesWithContentDescription("ידית גרירה").assertCountEquals(1)
        state = result.copy(result = done.copy(title = "תזכורת · מחר 09:00"), heard = "תזכיר לי מחר בתשע")
        compose.waitForIdle()
        assertEquals(low, top(), 2f)
        handle.performClick()
        compose.waitForIdle()
        assertTrue("pulled up again to ${top()}", top() < 200f)
    }

    @Test
    fun theSheetIsAsWideAsTheWindow_andTheBarStaysOverIt() {
        show(result)
        val window = compose.onRoot().fetchSemanticsNode().size
        val bounds = sheet.fetchSemanticsNode().boundsInRoot
        assertEquals(window.width.toFloat(), bounds.width, 1f)
        assertEquals(window.height.toFloat(), bounds.bottom, 1f)
        val bar = compose.onNodeWithText("עוד משהו?").fetchSemanticsNode().boundsInRoot
        val undo = compose.onNodeWithText("ביטול").fetchSemanticsNode().boundsInRoot
        assertTrue("the buttons end above the bar", undo.bottom < bar.top)
    }

    /** "הרשאת מיקרופון" was cut to "הרשאת" in half of a small phone. */
    @Test
    @Config(qualifiers = Shots.MINI_PHONE, fontScale = 1.3f)
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun twoButtonsThatAreTooLongForALineAreOneOverTheOther() {
        fun top(label: String) = compose.onNodeWithText(label).fetchSemanticsNode().boundsInRoot.top
        var state by mutableStateOf(result)
        show { state }
        assertEquals("side by side", top("ביטול"), top("עריכה"), 1f)
        state = AssistantUiState(phase = AssistantPhase.RESULT, result = SpeechError.PERMISSION.toResultUi())
        compose.waitForIdle()
        assertTrue("one over the other", top("הרשאת מיקרופון") + 40f < top("הקלדה במקום"))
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

    /** The part of the sheet that scrolls. */
    private val middle
        get() = compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange))

    /** All the way to an edge, as TalkBack scrolls: without a finger, which would move the sheet there. */
    private fun scrollTheMiddle(toTheEnd: Boolean) {
        middle.performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, if (toTheEnd) 10_000f else -10_000f) }
        compose.waitForIdle()
    }

    /** What the assistant heard from the sheet, without the sign that it is being read. */
    private val asked get() = events.filter { it != AssistantEvent.Reading }

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun aLongAnswerIsReadToItsEnd() {
        // The use review, U5: the answer was cut, and a drag up opened the app instead of showing the rest of it.
        show(long)
        firstLine.assertIsDisplayed()
        lastLine.assertIsNotDisplayed()
        compose.onNodeWithText("עוד משהו?").assertIsDisplayed()
        middle.performTouchInput { swipeUp(durationMillis = 300) }
        compose.waitForIdle()
        assertEquals("read, so it does not close by itself", AssistantEvent.Reading, events.first())
        scrollTheMiddle(toTheEnd = true)
        lastLine.assertIsDisplayed()
        // The end of the answer stands above the bar, and not behind it.
        val chip = compose.onNodeWithText("הזמנים של מחר").fetchSemanticsNode().boundsInRoot
        val bar = compose.onNodeWithText("עוד משהו?").fetchSemanticsNode().boundsInRoot
        assertTrue("chip ends at ${chip.bottom}, bar starts at ${bar.top}", chip.bottom <= bar.top)
        assertEquals("the app did not open", emptyList<AssistantEvent>(), asked)
        // The sheet is the whole window by now, and its handle opens the app.
        handle.performClick()
        compose.waitForIdle()
        assertEquals(listOf(AssistantEvent.OpenApp), asked)
    }

    /** The handle is not part of what is read: up from it is the app, also when the answer does not all fit. */
    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun aPullUpOnTheHandleOfALongAnswerOpensTheApp() {
        show(long)
        handle.performTouchInput { swipeUp(startY = centerY, endY = centerY - 300f, durationMillis = 200) }
        compose.waitForIdle()
        assertEquals(listOf(AssistantEvent.OpenApp), asked)
    }

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun aScrollBackToTheTopDoesNotCloseTheSheet() {
        showInApp { long }
        handle.performClick()
        compose.waitForIdle()
        scrollTheMiddle(toTheEnd = true)
        middle.performTouchInput { swipeDown(durationMillis = 300) }
        compose.waitForIdle()
        assertEquals(emptyList<AssistantEvent>(), asked)
        assertTrue("still open", top() < compose.onRoot().fetchSemanticsNode().size.height * 0.5f)
    }

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun theBarKeepsItsHeightUnderALongAnswer() {
        // The use review, U14: the card took the whole window, and what was left for the bar was a thin strip.
        show(long)
        compose.onNodeWithContentDescription("דיבור").assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        val window = compose.onRoot().fetchSemanticsNode().size.height
        assertTrue("the app behind stays in sight: the sheet starts at ${top()} of $window", top() > window * 0.05f)
    }

    @Test
    fun theHandleClosesForTalkBack() {
        show(result)
        val close = handle.fetchSemanticsNode().config[SemanticsActions.CustomActions].single { it.label == "סגירה" }
        compose.runOnIdle { close.action() }
        compose.waitForIdle()
        assertEquals(listOf(AssistantEvent.Dismiss), asked)
    }

    @Test
    fun thePencilOpensTheRequestToBeFixed() {
        show(result)
        compose.onNodeWithContentDescription("עריכת הבקשה").performClick()
        assertEquals(listOf(AssistantEvent.Action(ResultAction.EDIT)), asked)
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
        assertEquals(ChipKeys.CREATE_LIST, (events.single() as AssistantEvent.Chip).chip.key)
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
        val chip = (asked.single() as AssistantEvent.Chip).chip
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

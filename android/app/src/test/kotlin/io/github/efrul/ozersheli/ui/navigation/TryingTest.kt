package io.github.efrul.ozersheli.ui.navigation

import android.app.Application
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.PlainApp
import io.github.efrul.ozersheli.actions.ActionPlans
import io.github.efrul.ozersheli.assist.AssistantPhase
import io.github.efrul.ozersheli.assist.ResultAction
import io.github.efrul.ozersheli.assist.newAssistantController
import io.github.efrul.ozersheli.data.action.Action
import io.github.efrul.ozersheli.data.action.ActionDoes
import io.github.efrul.ozersheli.data.db.OzerDatabase
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.designsystem.theme.StylePresets
import io.github.efrul.ozersheli.engine.PlanJson
import io.github.efrul.ozersheli.engine.PlanStep
import io.github.efrul.ozersheli.screenshots.Shots
import io.github.efrul.ozersheli.screenshots.WidgetShots
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * A request made from history (and from "מה אפשר לבקש", the same way) is answered over it, and closing the answer leads
 * back to it. It used to go to the dashboard first.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [Shots.SDK], qualifiers = Shots.PHONE, application = PlainApp::class)
class TryingTest {
    @get:Rule
    val compose = createComposeRule()

    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val graph = AppGraph(app, WidgetShots.clock, OzerDatabase::inMemory)
    private val scope = CoroutineScope(Dispatchers.Main)
    private val assistant = graph.newAssistantController(app, scope, withSpeech = false)
    private val links = ScreenLinks()
    private lateinit var back: OnBackPressedDispatcher

    private val history get() = compose.onNodeWithText("היסטוריה")
    private val dashboard get() = compose.onNodeWithText("מה לעשות?")
    private val phase get() = assistant.state.value.phase

    @After
    fun close() {
        scope.cancel()
        graph.appScope.cancel()
    }

    /** History with one request in it, open on that request: as a link opens it, or [fromDashboard]. */
    private fun openHistory(fromDashboard: Boolean = false) {
        if (!fromDashboard) links.open(HistoryRoute)
        runBlocking { graph.history.record("כמה זה 7 כפול 8", "typed", "done", toolId = "calc.math") }
        compose.setContent {
            back = checkNotNull(LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
            OzerTheme(preset = StylePresets.Expressive, darkTheme = false, dynamicColor = false) {
                OzerNavHost(graph, assistant, links)
            }
        }
        if (fromDashboard) {
            compose.onNodeWithContentDescription("היסטוריה").performSemanticsAction(SemanticsActions.OnClick)
        }
        await("כמה זה 7 כפול 8", 10_000)
        compose.onNodeWithText("כמה זה 7 כפול 8").performClick()
    }

    private fun await(text: String, millis: Long) = compose.waitUntil(millis) {
        compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
    }

    @Test
    fun `its answer is over the screen it was made from, and closing it leads back there`() {
        openHistory()
        compose.onNodeWithText("להריץ שוב").performClick()
        // The packs are loaded with the first request.
        await("56", 60_000)
        compose.onAllNodesWithText("56", substring = true).onFirst().assertIsDisplayed()
        history.assertIsDisplayed()
        compose.runOnIdle { assertTrue("the answer can be seen", assistant.inSight) }

        compose.runOnIdle { back.onBackPressed() }
        compose.runOnIdle { assertEquals(AssistantPhase.IDLE, phase) }
        history.assertIsDisplayed()
        // The answer itself is now in the history, but its sheet is gone.
        compose.onNodeWithContentDescription("ידית גרירה").assertDoesNotExist()
        compose.runOnIdle { assertFalse("nothing is over the history now", assistant.inSight) }

        compose.runOnIdle { back.onBackPressed() }
        dashboard.assertIsDisplayed()
        compose.runOnIdle { assertTrue("the dashboard again", assistant.inSight) }
    }

    @Test
    fun `the dashboard that is kept under the history does not answer too`() {
        openHistory(fromDashboard = true)
        dashboard.assertDoesNotExist()
        compose.onNodeWithText("להריץ שוב").performClick()
        await("56", 60_000)
        // Also in what is composed and not seen.
        compose.onAllNodesWithContentDescription("ידית גרירה", useUnmergedTree = true).assertCountEquals(1)
        compose.runOnIdle { assertTrue("the answer can be seen", assistant.inSight) }

        compose.runOnIdle { back.onBackPressed() }
        compose.runOnIdle { assertEquals(AssistantPhase.IDLE, phase) }
        history.assertIsDisplayed()
        compose.runOnIdle { back.onBackPressed() }
        dashboard.assertIsDisplayed()
        compose.onNodeWithContentDescription("ידית גרירה", useUnmergedTree = true).assertDoesNotExist()
        compose.runOnIdle { assertTrue("the dashboard again", assistant.inSight) }
    }

    @Test
    fun `a screen that the request opens leads back to where it was made`() {
        openHistory()
        compose.onNodeWithText("לתקן").performClick()
        compose.runOnIdle { assertEquals(AssistantPhase.TYPING, phase) }
        // "תפתחו את הפתקים": the tool opens the screen with an intent, which reaches the host as a link.
        compose.runOnIdle { links.open(NotesRoute) }
        compose.onNodeWithContentDescription("חיפוש בפתקים וברשימות").assertIsDisplayed()
        compose.runOnIdle { assertEquals("the assistant is not over it", AssistantPhase.IDLE, phase) }
        compose.runOnIdle { back.onBackPressed() }
        history.assertIsDisplayed()
    }

    @Test
    fun `plus opens a screen from there too`() {
        openHistory()
        compose.onNodeWithText("לתקן").performClick()
        compose.runOnIdle { assistant.onPlus() }
        compose.onNodeWithText("תזכורת").performClick()
        compose.onNodeWithContentDescription("על מה להזכיר?").assertExists()
        compose.runOnIdle { assertEquals(AssistantPhase.IDLE, phase) }
    }

    /** "ניסיון" on the page of a personal action: its steps are not saved, and ask here to be approved. */
    @Test
    fun `an action is tried over its page, and asks there first`() {
        val steps = listOf("7*8", "9*9").mapIndexed { i, sum ->
            PlanStep("s${i + 1}", "calc.evaluate", mapOf("expression" to JsonPrimitive(sum))) to "חישוב $sum"
        }
        val does = ActionDoes.RunPlan(PlanJson.encode(ActionPlans.of(steps, askFirst = true)))
        val id = runBlocking { graph.personalActions.save(Action("", "חשבונות", "star", does)) }
        links.open(ActionEditRoute(id))
        compose.setContent {
            OzerTheme(preset = StylePresets.Expressive, darkTheme = false, dynamicColor = false) {
                OzerNavHost(graph, assistant, links)
            }
        }
        await("הרצה עכשיו", 10_000)
        compose.onNodeWithText("הרצה עכשיו").performClick()
        await("חישוב 7*8, ואז חישוב 9*9", 60_000)
        compose.runOnIdle { assistant.onAction(ResultAction.CONFIRM) }
        await("81", 10_000)
        compose.onNodeWithText("מה יקרה").assertExists()
    }
}

package io.github.efrul.ozersheli.ui.navigation

import android.app.Application
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.PlainApp
import io.github.efrul.ozersheli.assist.newAssistantController
import io.github.efrul.ozersheli.data.db.OzerDatabase
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.designsystem.theme.StylePresets
import io.github.efrul.ozersheli.screenshots.Shots
import io.github.efrul.ozersheli.screenshots.WidgetShots
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.Duration

/**
 * A tap on a notification or on a widget while something is being edited: the editor asks about what was not saved, as
 * "back" does, and only then does the screen of the tap open (docs/design/screens.md §1).
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [Shots.SDK], qualifiers = Shots.PHONE, application = PlainApp::class)
class EditorLinksTest {
    @get:Rule
    val compose = createComposeRule()

    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val graph = AppGraph(app, WidgetShots.clock, OzerDatabase::inMemory)
    private val scope = CoroutineScope(Dispatchers.Main)
    private val assistant = graph.newAssistantController(app, scope, withSpeech = false)
    private val links = ScreenLinks()
    private lateinit var back: OnBackPressedDispatcher

    private val notes get() = compose.onNodeWithContentDescription("חיפוש בפתקים וברשימות")
    private val dashboard get() = compose.onNodeWithText("מה לעשות?")

    @After
    fun close() {
        scope.cancel()
        graph.appScope.cancel()
    }

    private fun start(route: Any) {
        links.open(route)
        compose.setContent {
            back = checkNotNull(LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
            OzerTheme(preset = StylePresets.Expressive, darkTheme = false, dynamicColor = false) {
                OzerNavHost(graph, assistant, links)
            }
        }
    }

    private fun awaitText(text: String) = compose.waitUntil("\"$text\" is on the screen", WAIT_MS) {
        compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()
    }

    private fun awaitNotes() = compose.waitUntil("the notes are open", WAIT_MS) {
        compose.waitForIdle()
        compose.onAllNodes(hasContentDescription("חיפוש בפתקים וברשימות")).fetchSemanticsNodes().isNotEmpty()
    }

    private fun tapNotification() = compose.runOnIdle { links.open(NotesRoute) }

    private fun answer(text: String) = compose.onNode(hasText(text) and hasAnyAncestor(isDialog())).performClick()

    private fun events() = runBlocking {
        val now = graph.clock.instant()
        graph.events.between(now - Duration.ofDays(2), now + Duration.ofDays(2)).map { it.title }
    }

    private fun startEvent() {
        start(EventRoute())
        awaitText("שמירה")
        compose.onAllNodes(hasSetTextAction())[0].performTextReplacement("פגישה עם דני")
        tapNotification()
        compose.onNodeWithText("לשמור את האירוע?").assertIsDisplayed()
        notes.assertDoesNotExist()
    }

    @Test
    fun `an event that is not saved is asked about, and then the screen opens`() {
        startEvent()
        answer("לא לשמור")
        awaitNotes()
        assertEquals(emptyList<String>(), events())
        compose.runOnIdle { back.onBackPressed() }
        dashboard.assertIsDisplayed()
    }

    @Test
    fun `an event is saved before the screen opens`() {
        startEvent()
        answer("שמירה")
        awaitNotes()
        assertEquals(listOf("פגישה עם דני"), events())
    }

    @Test
    fun `an editor with nothing to lose makes way at once`() {
        start(EventRoute())
        awaitText("שמירה")
        tapNotification()
        compose.onNodeWithText("לשמור את האירוע?").assertDoesNotExist()
        notes.assertIsDisplayed()
    }

    @Test
    fun `an action that stays open forgets the tap`() {
        start(ActionEditRoute())
        staysThenLeaves()
    }

    @Test
    fun `an automation that stays open forgets the tap`() {
        start(AutomationEditRoute())
        staysThenLeaves()
    }

    /** With only a name neither can be saved, so the question is whether to stay. */
    private fun staysThenLeaves() {
        compose.waitUntil("the page is open", WAIT_MS) {
            compose.onAllNodes(hasContentDescription(NAME)).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithContentDescription(NAME).performTextReplacement("לילה טוב")
        tapNotification()
        awaitText("לצאת בלי לשמור?")
        answer("להישאר")
        notes.assertDoesNotExist()
        compose.onNodeWithContentDescription(NAME).assertIsDisplayed()

        // Left later, for itself: the tap of before does not open anything.
        compose.runOnIdle { links.moved("another screen") }
        notes.assertDoesNotExist()

        tapNotification()
        answer("יציאה")
        awaitNotes()
        compose.onNodeWithContentDescription(NAME).assertDoesNotExist()
    }

    private companion object {
        const val WAIT_MS = 15_000L
        const val NAME = "שם, לא חובה"
    }
}

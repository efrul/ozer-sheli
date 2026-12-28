package io.github.efrul.ozersheli.ui.lists

import android.app.Application
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.PlainApp
import io.github.efrul.ozersheli.assist.newAssistantController
import io.github.efrul.ozersheli.data.db.OzerDatabase
import io.github.efrul.ozersheli.screenshots.Shots
import io.github.efrul.ozersheli.screenshots.WidgetShots
import io.github.efrul.ozersheli.screenshots.setThemed
import io.github.efrul.ozersheli.ui.navigation.ListRoute
import io.github.efrul.ozersheli.ui.navigation.ListsRoute
import io.github.efrul.ozersheli.ui.navigation.OzerNavHost
import io.github.efrul.ozersheli.ui.navigation.ScreenLinks
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The way between the lists, which are among the notes, and the page of one of them, in the app with its own data. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [Shots.SDK], qualifiers = Shots.PHONE, application = PlainApp::class)
class ListDestinationTest {
    @get:Rule
    val compose = createComposeRule()

    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val graph = AppGraph(app, WidgetShots.clock, OzerDatabase::inMemory)
    private val scope = CoroutineScope(Dispatchers.Main)
    private lateinit var back: OnBackPressedDispatcher

    @After
    fun close() {
        scope.cancel()
        graph.appScope.cancel()
    }

    private fun list(name: String, vararg items: String): Long = runBlocking {
        graph.lists.findOrCreate(name).first.id.also { graph.lists.addItems(it, items.toList()) }
    }

    private fun items(list: Long) = runBlocking { graph.lists.get(list)?.sortedItems?.map { it.text to it.done } }

    private fun open(route: Any) = compose.setThemed {
        back = checkNotNull(LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
        OzerNavHost(
            graph,
            graph.newAssistantController(app, scope, withSpeech = false),
            ScreenLinks().apply { open(route) },
        )
    }

    private fun waitFor(text: String) =
        compose.waitUntil(10_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

    /** Only the page of a list has a row that adds to it. */
    private fun waitForThePage() = compose.waitUntil(10_000) {
        compose.onAllNodesWithContentDescription("פריט חדש").fetchSemanticsNodes().isNotEmpty()
    }

    private fun goBack() = compose.runOnUiThread { back.onBackPressed() }

    /** The screen of them all, on its lists: only there is a pill for them. */
    private fun isOnLists() {
        waitFor("הכול")
        compose.onNodeWithText("רשימות").assertIsSelected()
    }

    @Test
    fun `a card opens the page of its list, and back leads to the lists`() {
        list("עבודה", "לשלוח דוח")
        list("קניות", "חלב", "לחם")
        open(ListsRoute())
        waitFor("קניות")
        isOnLists()
        compose.onNodeWithText("קניות").performClick()
        waitForThePage()
        compose.onNodeWithText("לחם").assertExists()
        compose.onNodeWithText("לשלוח דוח").assertDoesNotExist()
        goBack()
        waitFor("לשלוח דוח")
        isOnLists()
    }

    @Test
    fun `a list that is deleted on its page leads to the rest of them`() {
        list("עבודה", "לשלוח דוח")
        val shopping = list("קניות", "חלב")
        open(ListsRoute())
        waitFor("קניות")
        compose.onNodeWithText("קניות").performClick()
        waitForThePage()
        compose.onNodeWithContentDescription("עוד אפשרויות").performClick()
        compose.onNodeWithText("מחיקה").performClick()
        waitFor("לשלוח דוח")
        isOnLists()
        compose.onNodeWithText("קניות").assertDoesNotExist()
        // It is in the trash, and "ביטול" brings it back from there.
        assertEquals(listOf(shopping), runBlocking { graph.notes.trashed.first().map { it.id } })
        compose.onNodeWithText("ביטול").performClick()
        waitFor("קניות")
        assertEquals(listOf("חלב" to false), items(shopping))
    }

    @Test
    fun `a list that is gone leads to the lists, and back does not return to it`() {
        list("עבודה", "לשלוח דוח")
        open(ListRoute(77))
        waitFor("לשלוח דוח")
        isOnLists()
        goBack()
        compose.waitForIdle()
        // Nothing is left under it: this is the dashboard, which has an "הכול" of its own once it is filled.
        assertFalse(back.hasEnabledCallbacks())
    }

    @Test
    fun `a new list opens to be filled, and back leads to it among the others`() {
        open(ListsRoute(create = true))
        waitFor("שמירה")
        compose.onNode(hasSetTextAction() and hasAnyAncestor(isDialog())).performTextInput("ציוד לטיול")
        compose.onNodeWithText("שמירה").performClick()
        waitForThePage()
        compose.onNodeWithText("ציוד לטיול").assertExists()
        // The first ends the typing, which the page opened with.
        goBack()
        compose.onNodeWithContentDescription("פריט חדש").assertIsNotFocused()
        goBack()
        isOnLists()
        compose.onNodeWithText("ציוד לטיול").assertExists()
        compose.onNodeWithText("שמירה").assertDoesNotExist()
    }

    @Test
    fun `a new list is one of its own beside one that it starts like, with the name that was typed`() {
        val shopping = list("קניות", "חלב")
        open(ListsRoute(create = true))
        waitFor("שמירה")
        compose.onNode(hasSetTextAction() and hasAnyAncestor(isDialog())).performTextInput("קניות להורים")
        compose.onNodeWithText("שמירה").performClick()
        waitForThePage()
        assertEquals(listOf("קניות", "קניות להורים"), runBlocking { graph.lists.allLists().map { it.name } })
        assertEquals(listOf("חלב" to false), items(shopping))
    }

    @Test
    fun `what was cleared is put back also after the page was left`() {
        val shopping = list("קניות", "חלב", "לחם")
        runBlocking { graph.lists.setDone(checkNotNull(graph.lists.get(shopping)).items.first().id, true) }
        val before = items(shopping)
        open(ListsRoute())
        waitFor("קניות")
        compose.onNodeWithText("קניות").performClick()
        waitForThePage()
        compose.onNodeWithText("ניקוי המסומנים").performClick()
        waitFor("ביטול")
        assertEquals(listOf("לחם" to false), items(shopping))
        goBack()
        waitFor("הכול")
        compose.onNodeWithText("ביטול").performClick()
        compose.waitUntil(10_000) { items(shopping) == before }
    }
}

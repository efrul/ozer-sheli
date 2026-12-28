package io.github.efrul.ozersheli.ui.home

import android.app.Application
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.assist.AssistantUiState
import io.github.efrul.ozersheli.data.prefs.HomeSection
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.designsystem.theme.StylePresets
import io.github.efrul.ozersheli.screenshots.SampleData
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * "פתקים ורשימות" on the dashboard: one part for both, whose cards are those of their screen (screens.md §1). A list is
 * checked and added to from here.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "he-rIL-ldrtl-w411dp-h1600dp-xhdpi", application = Application::class)
class HomeNotesTest {
    @get:Rule
    val compose = createComposeRule()

    private val did = mutableListOf<String>()

    private fun show(state: HomeUiState) = compose.setContent {
        OzerTheme(preset = StylePresets.Expressive, darkTheme = false, dynamicColor = false) {
            HomeScreen(
                state = state.copy(layout = homeOf(HomeSection.NOTES_AND_LISTS), loading = false),
                assistant = AssistantUiState(),
                level = { 0f },
                actions = HomeActions(
                    onOpenNote = { did += "open $it" },
                    onAddToList = { did += "add to $it" },
                    onCheckRow = { did += "check ${it.text}" },
                    onOpenNotes = { did += "all" },
                    onNewNote = { did += "new note" },
                    onNewList = { did += "new list" },
                ),
                onAssistantEvent = {},
            )
        }
    }

    private val some = HomeUiState(notes = SampleData.lists.take(2) + SampleData.notes[1], noteItems = SampleData.rows)

    @Test
    fun notesAndListsAreInOnePart() {
        show(some)
        compose.onAllNodesWithText("פתקים ורשימות").assertCountEquals(1)
        compose.onNodeWithText("קניות").assertExists()
        compose.onNodeWithText(SampleData.notes[1].title).assertExists()
        compose.onNodeWithText("פתק חדש").performScrollTo().performClick()
        compose.onNodeWithText("רשימה חדשה").performClick()
        assertEquals(listOf("new note", "new list"), did)
    }

    @Test
    fun aListIsCheckedAndAddedToInItsCard_andOpensLikeANote() {
        show(some)
        compose.onNode(isToggleable() and hasContentDescription("קפה")).performClick()
        compose.onNodeWithContentDescription("הוספה לקניות").performClick()
        compose.onNodeWithText("קניות").performClick()
        compose.onNodeWithText(SampleData.notes[1].title).performClick()
        assertEquals(listOf("check קפה", "add to 101", "open 101", "open 2"), did)
    }

    @Test
    fun aCardShowsTheOpenItemsFirst_andHowManyMore() {
        val rows = SampleData.rows.getValue(101).map { it.copy(done = it.text == "חלב") }
        show(some.copy(noteItems = mapOf(101L to rows)))
        val at = listOf("לחם מחמצת", "קפה", "ביצים").map {
            compose.onNode(isToggleable() and hasContentDescription(it, substring = true))
                .fetchSemanticsNode().positionInRoot.y
        }
        assertEquals(at.sorted(), at)
        compose.onNode(isToggleable() and hasContentDescription("2 חלב")).assertDoesNotExist()
        compose.onNodeWithText("ועוד 2", useUnmergedTree = true).assertExists()
    }
}

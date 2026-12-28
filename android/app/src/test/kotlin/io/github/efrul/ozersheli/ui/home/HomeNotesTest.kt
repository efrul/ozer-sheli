package io.github.efrul.ozersheli.ui.home

import android.app.Application
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.assist.AssistantUiState
import io.github.efrul.ozersheli.data.prefs.HomeSection
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.designsystem.theme.StylePresets
import io.github.efrul.ozersheli.screenshots.SampleData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * "פתקים ורשימות" on the dashboard: a line for each, that says what there is and not what is written in it (screens.md
 * §1).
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
    fun notesAndListsAreInOnePart_oneUnderTheOther() {
        show(some)
        compose.onAllNodesWithText("פתקים ורשימות").assertCountEquals(1)
        compose.onNodeWithContentDescription("פתק חדש").performClick()
        compose.onNodeWithContentDescription("רשימה חדשה").performClick()
        compose.onNodeWithText("קניות").performClick()
        compose.onNodeWithText(SampleData.notes[1].title).performClick()
        assertEquals(listOf("new note", "new list", "open 101", "open 2"), did)
        val at = listOf("קניות", SampleData.notes[1].title).map { compose.onNodeWithText(it).fetchSemanticsNode() }
        assertEquals("they start at one side", 1, at.map { it.boundsInRoot.right }.distinct().size)
        assertTrue("each has a line of its own", at[0].boundsInRoot.bottom <= at[1].boundsInRoot.top)
    }

    @Test
    fun aListSaysHowManyAreLeft_andIsAddedToFromHere() {
        show(some)
        val left = SampleData.rows.getValue(101).count { !it.done }
        compose.onNodeWithText("נשארו $left").assertExists()
        compose.onNodeWithContentDescription("הוספה לקניות").performClick()
        assertEquals(listOf("add to 101"), did)
        // What is in it is on its own screen.
        compose.onAllNodes(isToggleable()).assertCountEquals(0)
        compose.onAllNodesWithText("קפה", substring = true, useUnmergedTree = true).assertCountEquals(0)
    }

    @Test
    fun aListWithAllChecked_andAnEmptyOne() {
        val rows = SampleData.rows.getValue(101).map { it.copy(done = true) }
        show(some.copy(noteItems = mapOf(101L to rows)))
        compose.onNodeWithText("הכול מסומן").assertExists()
        compose.onNodeWithText("ריקה").assertExists()
    }

    @Test
    fun aNoteWithNoName_isKnownByItsFirstLine() {
        val note = SampleData.notes[1].copy(title = "", body = "\nלהביא מטרייה\nוגם כובע")
        show(some.copy(notes = listOf(note)))
        compose.onNodeWithText("להביא מטרייה").assertExists()
        compose.onAllNodesWithText("כובע", substring = true).assertCountEquals(0)
    }

    @Test
    fun withNoNotes_itSaysHowToMakeOne() {
        show(HomeUiState())
        compose.onNodeWithText("אין עדיין פתקים", substring = true).assertExists()
        compose.onNodeWithContentDescription("פתק חדש").performClick()
        assertEquals(listOf("new note"), did)
    }
}

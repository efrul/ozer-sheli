package io.github.efrul.ozersheli.ui.notes

import android.app.Application
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.data.model.Note
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.designsystem.theme.StylePresets
import io.github.efrul.ozersheli.screenshots.Shots
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.LocalDateTime
import java.time.ZoneId

/** Choosing several notes, and what is done with them, among all notes and in the trash (docs/design/screens.md §4). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [Shots.SDK], qualifiers = Shots.PHONE, application = Application::class)
class NotesScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val calls = mutableListOf<String>()
    private var filter by mutableStateOf<NotesFilter>(NotesFilter.All)
    private var query by mutableStateOf("")
    private var listening by mutableStateOf(false)
    private lateinit var back: OnBackPressedDispatcher

    private val actions = object : NotesActions {
        private fun List<Note>.titles() = joinToString("+") { it.title }

        override fun pin(notes: List<Note>, pinned: Boolean) {
            calls += "pin ${notes.titles()} $pinned"
        }

        override fun color(notes: List<Note>, color: String?) {
            calls += "color ${notes.titles()} $color"
        }

        override fun label(notes: List<Note>, label: String, on: Boolean) {
            calls += "label ${notes.titles()} $label $on"
        }

        override fun archive(notes: List<Note>, on: Boolean) {
            calls += "archive ${notes.titles()} $on"
        }

        override fun delete(notes: List<Note>) {
            calls += "delete ${notes.titles()}"
        }

        override fun takeOut(notes: List<Note>) {
            calls += "take out ${notes.titles()}"
        }

        override fun deleteForever(notes: List<Note>) {
            calls += "for good ${notes.titles()}"
        }

        override fun emptyTrash() {
            calls += "empty"
        }
    }

    private fun note(id: Long, title: String) = Note(id = id, title = title, body = "", createdAt = 0, updatedAt = 0)

    private fun open(shown: NotesFilter = NotesFilter.All) {
        filter = shown
        val notes = listOf(note(1, "קוד לשער"), note(2, "רעיונות"), note(3, "חניה"))
        compose.setContent {
            back = checkNotNull(LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
            OzerTheme(preset = StylePresets.Expressive, darkTheme = false, dynamicColor = false) {
                NotesScreen(
                    state = NotesUiState.build(
                        notes = notes,
                        query = query,
                        filter = filter,
                        asList = false,
                        labels = mapOf(1L to listOf("בית")),
                        archived = listOf(note(7, "חשבון החשמל").copy(archivedAt = 1)),
                        trashed = listOf(note(8, "חשבון המים").copy(deletedAt = 1)),
                    ),
                    onQueryChange = { query = it },
                    onOpen = { calls += "open ${it.title}" },
                    onNew = {},
                    onBack = { calls += "back" },
                    actions = actions,
                    allLabels = listOf("בית", "עבודה"),
                    onFilter = { filter = it },
                    listening = listening,
                    onStopListening = {
                        listening = false
                        query = ""
                    },
                    now = LocalDateTime.of(2026, 12, 16, 8, 30),
                    zone = ZoneId.of("Asia/Jerusalem"),
                )
            }
        }
    }

    private fun goBack() {
        compose.runOnIdle { back.onBackPressed() }
        compose.waitForIdle()
    }

    /** From the trial of 2026-12-25: "back" while the search listened left the notes altogether. */
    @Test
    fun `back goes from a search and from a pill to all the notes, and only then out`() {
        open()
        listening = true
        query = "קוד"
        compose.waitForIdle()
        // What is heard is written in the search, and the microphone can be stopped.
        compose.onNodeWithText("קוד").assertExists()
        tool("עצירת ההאזנה").assertExists()
        goBack()
        assertEquals(false to "", listening to query)

        query = "רעיונות"
        compose.waitForIdle()
        compose.onNodeWithText("חניה").assertDoesNotExist()
        goBack()
        compose.onNodeWithText("חניה").assertExists()

        filter = NotesFilter.Trash
        compose.waitForIdle()
        tool("חזרה").performClick()
        assertEquals(NotesFilter.All, filter)
        assertEquals(emptyList<String>(), calls)
        tool("חזרה").performClick()
        assertEquals(listOf("back"), calls)
    }

    @Test
    fun `back closes the colors before the choice of notes`() {
        open()
        choose("קוד לשער")
        tool("צבע").performClick()
        compose.waitForIdle()
        tool("צבע: צהוב").assertExists()
        goBack()
        tool("צבע: צהוב").assertDoesNotExist()
        compose.onNodeWithText("אחד נבחר").assertExists()
    }

    private fun choose(first: String, vararg more: String) {
        compose.onNodeWithText(first).performTouchInput { longClick() }
        more.forEach { compose.onNodeWithText(it).performClick() }
    }

    private fun tool(name: String) = compose.onNodeWithContentDescription(name)

    @Test
    fun `a tap opens a note, and after a long press it chooses`() {
        open()
        compose.onNodeWithText("חניה").performClick()
        assertEquals(listOf("open חניה"), calls)
        choose("קוד לשער", "חניה", "רעיונות", "רעיונות")
        compose.onNodeWithText("2 נבחרו").assertExists()
        tool("העברה לארכיון").performClick()
        assertEquals("archive קוד לשער+חניה true", calls.last())
        // What was chosen was dealt with: the screen is as it was.
        compose.onNodeWithText("2 נבחרו").assertDoesNotExist()
        tool("פתק חדש").assertExists()
    }

    @Test
    fun `each tool does its thing to all that are chosen`() {
        open()
        choose("קוד לשער", "חניה")
        tool("הצמדה").performClick()
        choose("קוד לשער", "חניה")
        tool("צבע").performClick()
        tool("צבע: כחול").performClick()
        choose("רעיונות")
        tool("מחיקה").performClick()
        assertEquals(
            listOf("pin קוד לשער+חניה true", "color קוד לשער+חניה blue", "delete רעיונות"),
            calls,
        )
    }

    @Test
    fun `labels are put on all of them, and a new one too`() {
        open()
        choose("קוד לשער", "חניה")
        tool("תוויות").performClick()
        // Only one of them has it: the check is between.
        val home = compose.onNode(isToggleable() and hasText("בית") and hasAnyAncestor(isDialog()))
        home.assert(SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, ToggleableState.Indeterminate))
        home.performClick()
        compose.onNodeWithContentDescription("תווית חדשה").performTextInput("חשוב")
        compose.onNodeWithContentDescription("תווית חדשה").performImeAction()
        assertEquals(listOf("label קוד לשער+חניה בית true", "label קוד לשער+חניה חשוב true"), calls)
    }

    @Test
    fun `in the trash they are taken out, or deleted for good after a question`() {
        open(NotesFilter.Trash)
        tool("פתק חדש").assertDoesNotExist()
        choose("חשבון המים")
        tool("שחזור").performClick()
        choose("חשבון המים")
        tool("מחיקה לגמרי").performClick()
        assertEquals("nothing before the answer", listOf("take out חשבון המים"), calls)
        compose.onNode(hasText("מחיקה לגמרי") and hasAnyAncestor(isDialog())).performClick()
        assertEquals(listOf("take out חשבון המים", "for good חשבון המים"), calls)
        compose.onNodeWithText("ריקון").performClick()
        compose.onNodeWithText("לרוקן את האשפה?").assertExists()
        compose.onNode(hasText("מחיקה לגמרי") and hasAnyAncestor(isDialog())).performClick()
        assertEquals("empty", calls.last())
    }

    @Test
    fun `in the archive a note is taken out of it`() {
        open(NotesFilter.Archived)
        choose("חשבון החשמל")
        tool("הצמדה").assertDoesNotExist()
        tool("הוצאה מהארכיון").performClick()
        assertEquals(listOf("archive חשבון החשמל false"), calls)
    }
}

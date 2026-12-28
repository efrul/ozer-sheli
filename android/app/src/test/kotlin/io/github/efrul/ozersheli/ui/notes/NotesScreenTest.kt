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
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.data.model.Note
import io.github.efrul.ozersheli.data.model.NoteItem
import io.github.efrul.ozersheli.data.model.NoteWithItems
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.designsystem.theme.StylePresets
import io.github.efrul.ozersheli.screenshots.SampleData
import io.github.efrul.ozersheli.screenshots.Shots
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * The notes and the lists in one screen: opening them, choosing several and what is done with them, among all of them and
 * in the trash (docs/design/screens.md §4).
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [Shots.SDK], qualifiers = Shots.PHONE, application = Application::class)
class NotesScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val calls = mutableListOf<String>()
    private var filter by mutableStateOf<NotesFilter>(NotesFilter.All)
    private var query by mutableStateOf("")

    /** The rows of the notes, which are checklists once they have any. */
    private var rows by mutableStateOf(emptyList<NoteItem>())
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

        override fun check(row: NoteItem, done: Boolean) {
            calls += "check ${row.text} $done"
        }
    }

    private fun note(id: Long, title: String) = Note(id = id, title = title, body = "", createdAt = 0, updatedAt = 0)

    private fun Note.withRows() = copy(checklist = rows.any { it.noteId == id })

    private fun open(
        shown: NotesFilter = NotesFilter.All,
        lists: List<NoteWithItems> = emptyList(),
        home: NotesFilter = NotesFilter.All,
        creating: Boolean = false,
    ) {
        filter = shown
        val notes = listOf(note(1, "קוד לשער"), note(2, "רעיונות"), note(3, "חניה"))
        compose.setContent {
            back = checkNotNull(LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
            OzerTheme(preset = StylePresets.Expressive, darkTheme = false, dynamicColor = false) {
                NotesScreen(
                    state = NotesUiState.build(
                        notes = notes.map { it.withRows() } + lists.map { it.note },
                        query = query,
                        filter = filter,
                        asList = false,
                        labels = mapOf(1L to listOf("בית")),
                        archived = listOf(note(7, "חשבון החשמל").copy(archivedAt = 1)),
                        trashed = listOf(note(8, "חשבון המים").copy(deletedAt = 1).withRows()),
                        items = rows.groupBy { it.noteId } + lists.associate { it.note.id to it.items },
                    ),
                    onQueryChange = { query = it },
                    onOpen = { calls += "open ${it.title}" },
                    onNew = { calls += "new note" },
                    onBack = { calls += "back" },
                    onAdd = { calls += "add to ${it.title}" },
                    onNewList = { calls += "new list $it" },
                    startCreating = creating,
                    home = home,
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

    private val lists = listOf(SampleData.shopping) + SampleData.otherLists

    @Test
    fun `a list is a card among the notes, which opens, is added to and is checked`() {
        open(lists = lists)
        compose.onNodeWithText("רעיונות").assertExists()
        compose.onNodeWithText("קניות").performClick()
        tool("הוספה לקניות").performClick()
        box("קפה").performClick()
        assertEquals(listOf("open קניות", "add to קניות", "check קפה true"), calls)
    }

    /** From the trial of 2026-12-27: the whole row was a check box, and a tap that was to open the list checked an item. */
    @Test
    fun `beside its box, a row of a card opens the list or the note`() {
        rows = listOf(NoteItem(id = 1, noteId = 1, text = "בצל"))
        open(lists = lists)
        compose.onNodeWithText("קפה", useUnmergedTree = true).performClick()
        compose.onNodeWithText("בצל", useUnmergedTree = true).performClick()
        assertEquals(listOf("open קניות", "open קוד לשער"), calls)
        box("קפה").assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
    }

    @Test
    fun `a row that is checked in its card goes under the others there, and none comes in its place`() {
        val texts = listOf("א1", "א2", "א3", "א4", "א5", "א6", "א7")
        rows = texts.mapIndexed { i, text -> NoteItem(id = i + 1L, noteId = 1, text = text, position = i) }
        open()
        rows = rows.map { it.copy(done = it.id == 2L) }
        compose.waitForIdle()
        val shown = listOf("א1", "א3", "א4", "א5", "א2").map { box(it).fetchSemanticsNode().positionInRoot.y }
        assertEquals(shown.sorted(), shown)
        box("א6").assertDoesNotExist()
        compose.onNodeWithText("ועוד 2", useUnmergedTree = true).assertExists()
        rows = rows.map { it.copy(done = true) }
        compose.waitForIdle()
        compose.onNodeWithText("ועוד 2 מסומנים", useUnmergedTree = true).assertExists()
    }

    @Test
    fun `a row of a checklist is checked in its card too, but not in the trash`() {
        rows =
            listOf(NoteItem(id = 1, noteId = 1, text = "בצל", done = true), NoteItem(id = 2, noteId = 1, text = "שום"))
        open()
        box("שום").performClick()
        box("בצל").performClick()
        assertEquals(listOf("check שום true", "check בצל false"), calls)
        // A long press on a box chooses the note, and then a tap on it is a tap on the note.
        box("שום").performTouchInput { longClick() }
        compose.onNodeWithText("אחד נבחר").assertExists()
        compose.onNodeWithText("בצל", useUnmergedTree = true).performClick()
        compose.onNodeWithText("אחד נבחר").assertDoesNotExist()
        assertEquals(2, calls.size)

        calls.clear()
        rows = listOf(NoteItem(id = 3, noteId = 8, text = "ארנונה"))
        filter = NotesFilter.Trash
        compose.waitForIdle()
        compose.onNodeWithText("ארנונה", useUnmergedTree = true).performClick()
        assertEquals(listOf("open חשבון המים"), calls)
    }

    @Test
    fun `plus makes a note or a list, and by a pill only what it is about`() {
        open(lists = lists)
        tool("פתק או רשימה").performClick()
        compose.onNodeWithText("פתק חדש").performClick()
        tool("פתק או רשימה").performClick()
        compose.onNodeWithText("רשימה חדשה").performClick()
        compose.onNode(hasSetTextAction() and hasAnyAncestor(isDialog())).performTextInput("ציוד לטיול")
        compose.onNodeWithText("שמירה").performClick()
        assertEquals(listOf("new note", "new list ציוד לטיול"), calls)

        compose.onNodeWithText("פתקים").performClick()
        compose.onNodeWithText("קניות").assertDoesNotExist()
        tool("פתק חדש").performClick()
        assertEquals("new note", calls.last())
        filter = NotesFilter.Lists
        compose.waitForIdle()
        compose.onNodeWithText("רעיונות").assertDoesNotExist()
        tool("רשימה חדשה").performClick()
        compose.onNode(hasSetTextAction() and hasAnyAncestor(isDialog())).assertExists()
    }

    /** The page beside this one is that of the pill beside it. */
    @Test
    fun `a swipe to the side goes from one pill to the one beside it`() {
        open(lists = lists)
        compose.onRoot().performTouchInput { swipeRight() }
        compose.waitForIdle()
        assertEquals(NotesFilter.Lists, filter)
        assertEquals(true to false, isSeen("קניות") to isSeen("רעיונות"))
        compose.onNode(hasText("רשימות") and hasClickAction()).assertIsSelected()
        compose.onRoot().performTouchInput { swipeRight() }
        compose.waitForIdle()
        assertEquals(NotesFilter.Notes, filter)
        repeat(2) {
            compose.onRoot().performTouchInput { swipeLeft() }
            compose.waitForIdle()
        }
        assertEquals("and back", NotesFilter.All, filter)
        compose.onRoot().performTouchInput { swipeLeft() }
        compose.waitForIdle()
        assertEquals("nothing is before all of them", NotesFilter.All, filter)

        // A pill that is far brings its own page, and those on the way are not chosen.
        compose.onNodeWithText("אשפה").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(NotesFilter.Trash, filter)
        assertTrue(isSeen("חשבון המים"))
        assertEquals("nothing was opened or checked", emptyList<String>(), calls)
    }

    @Test
    fun `while cards are chosen the page stays, and so it does when a pill is added before it`() {
        open(NotesFilter.Trash, lists)
        choose("חשבון המים")
        compose.onRoot().performTouchInput { swipeLeft() }
        compose.waitForIdle()
        assertEquals(NotesFilter.Trash, filter)
        compose.onNodeWithText("אחד נבחר").assertExists()
        goBack()
        query = "חשבון"
        compose.waitForIdle()
        assertEquals(NotesFilter.Trash, filter)
        assertTrue(isSeen("חשבון המים"))
    }

    @Test
    fun `opened on the lists, back goes out of them, and from the notes back to them`() {
        open(NotesFilter.Lists, lists, home = NotesFilter.Lists)
        compose.onNodeWithText("הכול").performClick()
        compose.onNodeWithText("רעיונות").assertExists()
        goBack()
        assertEquals(NotesFilter.Lists, filter)
        assertEquals(emptyList<String>(), calls)
        tool("חזרה").performClick()
        assertEquals(listOf("back"), calls)
    }

    @Test
    fun `a new list is asked for at once when that is what was opened`() {
        open(NotesFilter.Lists, home = NotesFilter.Lists, creating = true)
        compose.onNodeWithText("אין עדיין רשימות").assertExists()
        compose.onNode(hasSetTextAction() and hasAnyAncestor(isDialog())).assertIsFocused().performTextInput("קניות")
        compose.onNodeWithText("שמירה").performClick()
        assertEquals(listOf("new list קניות"), calls)
    }

    /** A list was another thing than a note, without a color, labels or an archive, and deleting it was for good. */
    @Test
    fun `lists and notes are chosen together, and what is done to notes is done to lists`() {
        open(lists = lists)
        fun chosen(does: () -> Unit) {
            choose("משימות לבית", "חניה")
            compose.onNodeWithText("2 נבחרו").assertExists()
            does()
        }
        chosen { tool("הצמדה").performClick() }
        chosen {
            tool("צבע").performClick()
            tool("צבע: כחול").performClick()
        }
        chosen {
            tool("תוויות").performClick()
            compose.onNode(isToggleable() and hasText("עבודה") and hasAnyAncestor(isDialog())).performClick()
            goBack()
        }
        chosenEnds()
        chosen { tool("העברה לארכיון").performClick() }
        chosen { tool("מחיקה").performClick() }
        val both = "חניה+משימות לבית"
        assertEquals(
            listOf(
                "pin $both true",
                "color $both blue",
                "label $both עבודה true",
                "archive $both true",
                "delete $both",
            ),
            calls,
        )
        compose.onNodeWithText("2 נבחרו").assertDoesNotExist()
    }

    private fun chosenEnds() {
        if (compose.onAllNodesWithText("2 נבחרו").fetchSemanticsNodes().isNotEmpty()) goBack()
    }

    @Test
    fun `while cards are chosen a tap on an item of a list chooses the list`() {
        open(lists = lists)
        choose("חניה")
        compose.onNodeWithText("קפה", useUnmergedTree = true).performClick()
        compose.onNodeWithText("2 נבחרו").assertExists()
        tool("הוספה לקניות").assertDoesNotExist()
        assertEquals(emptyList<String>(), calls)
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

    /** Whether [text] is on the page that is seen: the one beside it may be ready too. */
    private fun isSeen(text: String): Boolean {
        val all = compose.onAllNodesWithText(text)
        return all.fetchSemanticsNodes().indices.any { all[it].isDisplayed() }
    }

    private fun choose(first: String, vararg more: String) {
        compose.onNodeWithText(first).performTouchInput { longClick() }
        more.forEach { compose.onNodeWithText(it).performClick() }
    }

    /** The check box of a row in a card, which is called by its text. */
    private fun box(text: String) = compose.onNode(isToggleable() and hasContentDescription(text))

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
        tool("פתק או רשימה").assertExists()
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
        listOf("פתק חדש", "פתק או רשימה").forEach { tool(it).assertDoesNotExist() }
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

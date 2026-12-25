package io.github.efrul.ozersheli.screenshots

import android.app.Application
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.data.model.Note
import io.github.efrul.ozersheli.data.model.NoteItem
import io.github.efrul.ozersheli.data.model.Reminder
import io.github.efrul.ozersheli.data.model.TaskListWithItems
import io.github.efrul.ozersheli.designsystem.theme.StylePresets
import io.github.efrul.ozersheli.stt.SpeechEvent
import io.github.efrul.ozersheli.stt.SpeechPort
import io.github.efrul.ozersheli.ui.common.Dictation
import io.github.efrul.ozersheli.ui.common.DictationHost
import io.github.efrul.ozersheli.ui.lists.DRAG_HANDLE_TAG
import io.github.efrul.ozersheli.ui.lists.ListActions
import io.github.efrul.ozersheli.ui.lists.ListScreen
import io.github.efrul.ozersheli.ui.lists.ListUiState
import io.github.efrul.ozersheli.ui.lists.QUANTITY_TAG
import io.github.efrul.ozersheli.ui.notes.NoteDraft
import io.github.efrul.ozersheli.ui.notes.NoteEditorActions
import io.github.efrul.ozersheli.ui.notes.NoteEditorScreen
import io.github.efrul.ozersheli.ui.notes.NotesFilter
import io.github.efrul.ozersheli.ui.notes.NotesScreen
import io.github.efrul.ozersheli.ui.notes.NotesUiState
import io.github.efrul.ozersheli.ui.notes.Written
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Notes and lists (docs/design/screens.md §5–6). */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [Shots.SDK], qualifiers = Shots.PHONE, application = Application::class)
class NotesListsScreenshotTest {
    @get:Rule(order = 0)
    val device = ShotDevice()

    @get:Rule(order = 1)
    val compose = createComposeRule()

    @Test
    fun notes() = compose.capture("notes") {
        NotesScreen(
            state = notesState(asList = false),
            onQueryChange = {},
            onOpen = {},
            onNew = {},
            onBack = {},
            now = SampleData.now,
            zone = SampleData.zone,
        )
    }

    /** The list layout, chosen in the top bar (the design review, D30). */
    @Test
    fun notesList() = compose.capture("notes_list") {
        NotesScreen(
            state = notesState(asList = true),
            onQueryChange = {},
            onOpen = {},
            onNew = {},
            onBack = {},
            now = SampleData.now,
            zone = SampleData.zone,
        )
    }

    @Test
    fun notesDark() = compose.capture("notes_dark", preset = StylePresets.Calm, dark = true) {
        NotesScreen(
            state = notesState(asList = false),
            onQueryChange = {},
            onOpen = {},
            onNew = {},
            onBack = {},
            now = SampleData.now,
            zone = SampleData.zone,
        )
    }

    /** Choosing several: a long press on one and a tap on another; the colors open over the tools. */
    @Test
    fun notesChosen() {
        compose.setThemed { Notes(NotesFilter.Notes) }
        compose.onNodeWithText("שקשוקה").performTouchInput { longClick() }
        compose.onNodeWithText(SampleData.notes[0].title).performClick()
        compose.captureScreen("notes_chosen")
        compose.onNodeWithContentDescription("צבע").performClick()
        compose.captureScreen("notes_chosen_color")
    }

    /** The labels of the chosen notes: a full check for one that all of them have, a dash for one that some have. */
    @Test
    fun notesChosenLabels() {
        compose.setThemed { Notes(NotesFilter.Notes) }
        compose.onNodeWithText("שקשוקה").performTouchInput { longClick() }
        compose.onNodeWithText(SampleData.notes[0].title).performClick()
        compose.onNodeWithContentDescription("תוויות").performClick()
        compose.captureScreen("notes_labels")
    }

    @Test
    fun notesTrash() = compose.capture("notes_trash") { Notes(NotesFilter.Trash) }

    /** A search looks in the archive as well, and says so. */
    @Test
    fun notesFoundInArchive() = compose.capture("notes_archive_found") { Notes(NotesFilter.All, query = "חשבון") }

    @Composable
    private fun Notes(filter: NotesFilter, query: String = "") = NotesScreen(
        state = notesState(asList = false, filter = filter, query = query),
        onQueryChange = {},
        onOpen = {},
        onNew = {},
        onBack = {},
        allLabels = listOf("בית", "מתכונים", "עבודה"),
        now = SampleData.now,
        zone = SampleData.zone,
    )

    /** The lists alone: a card for each, checked in place, and the notes that are checklists. */
    @Test
    fun lists() = compose.capture("lists") { Notes(NotesFilter.Lists) }

    /** "+" makes a note or a list. */
    @Test
    fun notesAdd() {
        compose.setThemed { Notes(NotesFilter.All) }
        compose.onNodeWithContentDescription("פתק או רשימה").performClick()
        compose.captureScreen("notes_add")
    }

    /** Choosing a list and a note: what can be done to both. */
    @Test
    fun notesAndListsChosen() {
        compose.setThemed { Notes(NotesFilter.All) }
        compose.onNodeWithText("קניות").performTouchInput { longClick() }
        compose.onNodeWithText(SampleData.notes[0].title).performClick()
        compose.captureScreen("notes_and_lists_chosen")
    }

    /** The page of a list; the tools float over its end. */
    @Test
    fun shoppingList() = compose.capture("list_shopping") { Lists() }

    /** Adding by voice (the design review, D27): what is heard is in the row that adds. */
    @Test
    fun shoppingListListening() = compose.capture("list_shopping_listening") { Lists(heard = "חלב, ביצים ולחם") }

    /** Setting quantities: "−" and "+" at the end of every open row. */
    @Test
    fun shoppingListQuantities() {
        compose.setThemed { Lists() }
        compose.onNodeWithContentDescription("שינוי כמויות").performClick()
        compose.captureScreen("list_quantities")
    }

    /** A row that is dragged is lifted over the others, and they are in the shapes of their new places. */
    @Test
    fun shoppingListDragged() {
        compose.setThemed { Lists() }
        compose.onAllNodesWithTag(DRAG_HANDLE_TAG, useUnmergedTree = true).onFirst().performTouchInput { down(center) }
        repeat(6) {
            compose.onRoot().performTouchInput { moveBy(Offset(0f, 14.dp.toPx())) }
            compose.waitForIdle()
        }
        compose.captureRoot("list_drag")
        compose.onRoot().performTouchInput { up() }
    }

    /** Choosing several: a long press on one, and a tap on another. */
    @Test
    fun shoppingListChosen() {
        compose.setThemed { Lists() }
        compose.onNodeWithText("חלב").performTouchInput { longClick() }
        compose.onNodeWithText("קפה").performClick()
        compose.captureScreen("list_chosen")
    }

    /** A tap on "×2" changes the name and the quantity. */
    @Test
    fun shoppingListItem() {
        compose.setThemed { Lists() }
        compose.onAllNodesWithTag(QUANTITY_TAG, useUnmergedTree = true)[1].performClick()
        compose.captureScreen("list_item")
    }

    @Test
    fun listWithNothing() = compose.capture("list_empty") {
        val empty = TaskListWithItems(SampleData.shopping.list, emptyList())
        ListScreen(ListUiState(empty, loading = false), ListActions())
    }

    @Composable
    private fun Lists(heard: String? = null) {
        val dictation: Dictation = remember { dictation(heard) }
        val state = ListUiState(SampleData.shopping, SampleData.otherLists.map { it.list }, loading = false)
        ListScreen(state, ListActions(), dictation = DictationHost(dictation, toggle = {}))
    }

    private fun dictation(heard: String?): Dictation {
        val dictation = Dictation(Hearing(heard.orEmpty()), onText = {})
        if (heard != null) dictation.listen()
        return dictation
    }

    /** Has heard [words], and goes on listening. */
    private class Hearing(private val words: String) : SpeechPort {
        override fun start(biasing: List<String>, onEvent: (SpeechEvent) -> Unit) = onEvent(SpeechEvent.Partial(words))

        override fun stop() = Unit

        override fun cancel() = Unit

        override fun release() = Unit
    }

    // The same, on the mini phone, and the note editor.

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneNotes() = notes()

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneNotesChosen() = notesChosen()

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneNotesAdd() = notesAdd()

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneNotesChosenLabels() = notesChosenLabels()

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneNotesTrash() = notesTrash()

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneShoppingListQuantities() = shoppingListQuantities()

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneShoppingListChosen() = shoppingListChosen()

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneShoppingListItem() = shoppingListItem()

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneNoteEditor() = compose.capture("note_editor") {
        val note = SampleData.notes[1]
        NoteEditorScreen(
            draft = NoteDraft(note.id, note.title, note.body, note.color, note.pinned, loaded = true),
            actions = NoEditorActions,
            now = SampleData.now,
            zone = SampleData.zone,
        )
    }

    /** While it is dictated into: the words are in the note itself, marked, with the bars of the voice after them. */
    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneNoteEditorDictating() = compose.capture("note_editor_dictating") {
        val note = SampleData.notes[1]
        NoteEditorScreen(
            draft = NoteDraft(note.id, note.title, note.body, note.color, note.pinned, loaded = true),
            actions = NoEditorActions,
            now = SampleData.now,
            zone = SampleData.zone,
            heard = "ולבדוק גם מה עם השלט של",
            level = { 0.7f },
        )
    }

    /** A new note, before the first word. */
    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneNoteEditorListening() = compose.capture("note_editor_listening") {
        NoteEditorScreen(
            draft = NoteDraft(loaded = true),
            actions = NoEditorActions,
            now = SampleData.now,
            zone = SampleData.zone,
            heard = "",
            level = { 0.3f },
        )
    }

    /** A checklist with a reminder and two labels (docs/design/screens.md §4). */
    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneNoteEditorChecklist() = compose.capture("note_editor_checklist") {
        NoteEditorScreen(
            draft = NoteDraft(
                id = CHECKLIST.id,
                title = CHECKLIST.title,
                color = CHECKLIST.color,
                loaded = true,
                checklist = true,
                items = ITEMS,
                labels = listOf("ארוחת ערב", "מתכונים"),
                reminder = REMINDER,
            ),
            actions = NoEditorActions,
            now = SampleData.now,
            zone = SampleData.zone,
            labelsInUse = listOf("מתכונים", "עבודה"),
        )
    }

    /** The tools over a note keep its color: their bar a step lighter than the note, and what is on in it deeper. */
    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneNoteEditorTools() {
        compose.capture("note_editor_tools") { ColoredNote("orange") }
    }

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneNoteEditorToolsDark() {
        compose.capture("note_editor_tools_dark", dark = true) { ColoredNote("orange") }
    }

    /** While a row is written in: "✓", what takes changes back, and a cross on that row. */
    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneNoteEditorWriting() {
        compose.setThemed { ColoredNote("orange", before = Written(CHECKLIST.title, checklist = true)) }
        compose.mainClock.autoAdvance = false
        compose.onNodeWithText("4 ביצים").performClick()
        compose.mainClock.advanceTimeBy(1_000)
        compose.captureRoot("note_editor_writing")
    }

    /** A note in the trash is only read. */
    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneNoteEditorTrashed() = compose.capture("note_editor_trashed") { ColoredNote("orange", trashed = true) }

    @Composable
    private fun ColoredNote(color: String?, trashed: Boolean = false, before: Written? = null) = NoteEditorScreen(
        draft = NoteDraft(
            id = CHECKLIST.id,
            title = CHECKLIST.title,
            color = color,
            loaded = true,
            checklist = true,
            items = ITEMS,
            labels = listOf("מתכונים"),
            trashed = trashed,
            before = before,
        ),
        actions = NoEditorActions,
        now = SampleData.now,
        zone = SampleData.zone,
    )

    /** Filtered by a label: its chip is selected, and only its notes show. */
    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneNotesByLabel() = compose.capture("notes_by_label") {
        NotesScreen(
            state = notesState(asList = false, filter = NotesFilter.Label("מתכונים")),
            onQueryChange = {},
            onOpen = {},
            onNew = {},
            onBack = {},
            now = SampleData.now,
            zone = SampleData.zone,
        )
    }

    /** The notes and the lists of the sample, and a checklist with a reminder; labels on two of the notes. */
    private fun notesState(asList: Boolean, filter: NotesFilter = NotesFilter.All, query: String = "") =
        NotesUiState.build(
            SampleData.notes + CHECKLIST,
            query = query,
            filter = filter,
            asList = asList,
            items = mapOf(CHECKLIST.id to ITEMS),
            labels = mapOf(CHECKLIST.id to listOf("מתכונים"), 4L to listOf("מתכונים")),
            pending = listOf(REMINDER),
            archived = listOf(BILL),
            trashed = listOf(OLD, BILL.copy(id = 22, title = "מידות של הווילון", body = "רוחב 180, גובה 240")),
            lists = listOf(SampleData.shopping) + SampleData.otherLists,
        )

    private object NoEditorActions : NoteEditorActions {
        override fun change(transform: (NoteDraft) -> NoteDraft) = Unit
    }

    private companion object {
        val CHECKLIST = Note(
            id = 20,
            title = "שקשוקה",
            body = "",
            color = "orange",
            checklist = true,
            reminderId = 9,
            createdAt = 0,
            updatedAt = 0,
        )
        val BILL = Note(
            id = 21,
            title = "חשבון החשמל",
            body = "מספר החוזה בתיקייה הכחולה",
            color = "blue",
            archivedAt = 1,
            createdAt = 0,
            updatedAt = 0,
        )
        val OLD =
            Note(id = 23, title = "", body = "לבדוק מתי הספרייה פתוחה", createdAt = 0, updatedAt = 0, deletedAt = 1)
        val REMINDER = Reminder(
            id = 9,
            text = CHECKLIST.title,
            triggerAt = SampleData.now.plusDays(1).withHour(17).withMinute(30)
                .atZone(SampleData.zone).toInstant().toEpochMilli(),
            createdAt = 0,
        )
        val ITEMS = listOf(
            NoteItem(id = 1, noteId = 20, text = "6 עגבניות", position = 0),
            NoteItem(id = 2, noteId = 20, text = "4 ביצים", position = 1),
            NoteItem(id = 3, noteId = 20, text = "בצל ושום", position = 2),
            NoteItem(id = 4, noteId = 20, text = "פלפל אדום", done = true, position = 3),
        )
    }

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneLists() = lists()

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneShoppingList() = shoppingList()

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneShoppingListListening() = shoppingListListening()
}

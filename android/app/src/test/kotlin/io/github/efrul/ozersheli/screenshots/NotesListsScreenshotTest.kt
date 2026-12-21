package io.github.efrul.ozersheli.screenshots

import android.app.Application
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.data.model.Note
import io.github.efrul.ozersheli.data.model.NoteItem
import io.github.efrul.ozersheli.data.model.Reminder
import io.github.efrul.ozersheli.data.model.ReminderRepeat
import io.github.efrul.ozersheli.designsystem.component.CommandBarState
import io.github.efrul.ozersheli.designsystem.theme.StylePresets
import io.github.efrul.ozersheli.ui.lists.ListAddUi
import io.github.efrul.ozersheli.ui.lists.ListDetailScreen
import io.github.efrul.ozersheli.ui.lists.ListDetailUiState
import io.github.efrul.ozersheli.ui.lists.ListsScreen
import io.github.efrul.ozersheli.ui.lists.ListsUiState
import io.github.efrul.ozersheli.ui.notes.NoteDraft
import io.github.efrul.ozersheli.ui.notes.NoteEditorActions
import io.github.efrul.ozersheli.ui.notes.NoteEditorScreen
import io.github.efrul.ozersheli.ui.notes.NotesFilter
import io.github.efrul.ozersheli.ui.notes.NotesScreen
import io.github.efrul.ozersheli.ui.notes.NotesUiState
import io.github.efrul.ozersheli.ui.reminders.ReminderDraft
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDateTime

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
        )
    }

    @Test
    fun lists() = compose.capture("lists") {
        ListsScreen(
            state = ListsUiState(lists = SampleData.lists, loading = false, items = SampleData.listItems),
            onOpen = {},
            onCreate = {},
            onBack = {},
        )
    }

    @Test
    fun shoppingList() = compose.capture("list_shopping") {
        ListDetailScreen(
            state = ListDetailUiState(list = SampleData.shopping, loading = false),
            add = ListAddUi(),
            onAddEvent = {},
            onToggle = {},
            onRemove = {},
            onClearDone = {},
            onRename = {},
            onPin = {},
            onDelete = {},
            onBack = {},
        )
    }

    /** Adding by voice (the design review, D27): the pill listens and shows what it hears. */
    @Test
    fun shoppingListListening() = compose.capture("list_shopping_listening") {
        ListDetailScreen(
            state = ListDetailUiState(list = SampleData.shopping, loading = false),
            add = ListAddUi(bar = CommandBarState.LISTENING, text = "חלב, ביצים ולחם"),
            onAddEvent = {},
            onToggle = {},
            onRemove = {},
            onClearDone = {},
            onRename = {},
            onPin = {},
            onDelete = {},
            onBack = {},
            level = { 0.5f },
        )
    }

    // The same, on the mini phone, and the note editor.

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneNotes() = notes()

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
                reminder = Reminder(
                    id = 9,
                    text = CHECKLIST.title,
                    triggerAt = SampleData.now.plusDays(1).withHour(17).withMinute(30)
                        .atZone(SampleData.zone).toInstant().toEpochMilli(),
                    createdAt = 0,
                ),
            ),
            actions = NoEditorActions,
            now = SampleData.now,
            zone = SampleData.zone,
            labelsInUse = listOf("מתכונים", "עבודה"),
        )
    }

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
        )
    }

    /** The notes of the sample, and a checklist with a reminder; labels on two of them. */
    private fun notesState(asList: Boolean, filter: NotesFilter = NotesFilter.All) = NotesUiState.build(
        SampleData.notes + CHECKLIST,
        query = "",
        filter = filter,
        asList = asList,
        items = mapOf(CHECKLIST.id to ITEMS),
        labels = mapOf(CHECKLIST.id to listOf("מתכונים"), 4L to listOf("מתכונים")),
    )

    private object NoEditorActions : NoteEditorActions {
        override fun change(transform: (NoteDraft) -> NoteDraft) = Unit

        override fun setChecklist(on: Boolean) = Unit

        override fun addItem(text: String) = Unit

        override fun updateItem(item: NoteItem) = Unit

        override fun deleteItem(item: NoteItem) = Unit

        override fun addLabel(label: String) = Unit

        override fun removeLabel(label: String) = Unit

        override fun setReminder(draft: ReminderDraft) = Unit

        override fun removeReminder() = Unit

        override fun dictate() = Unit

        override fun delete() = Unit

        override fun back() = Unit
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

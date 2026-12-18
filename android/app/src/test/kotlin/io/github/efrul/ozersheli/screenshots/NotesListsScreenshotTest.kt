package io.github.efrul.ozersheli.screenshots

import android.app.Application
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.designsystem.component.CommandBarState
import io.github.efrul.ozersheli.designsystem.theme.StylePresets
import io.github.efrul.ozersheli.ui.lists.ListAddUi
import io.github.efrul.ozersheli.ui.lists.ListDetailScreen
import io.github.efrul.ozersheli.ui.lists.ListDetailUiState
import io.github.efrul.ozersheli.ui.lists.ListsScreen
import io.github.efrul.ozersheli.ui.lists.ListsUiState
import io.github.efrul.ozersheli.ui.notes.NotesFilter
import io.github.efrul.ozersheli.ui.notes.NotesScreen
import io.github.efrul.ozersheli.ui.notes.NotesUiState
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
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun notes() = compose.capture("notes") {
        NotesScreen(
            state = NotesUiState.build(SampleData.notes, query = "", filter = NotesFilter.All, asList = false),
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
            state = NotesUiState.build(SampleData.notes, query = "", filter = NotesFilter.All, asList = true),
            onQueryChange = {},
            onOpen = {},
            onNew = {},
            onBack = {},
        )
    }

    @Test
    fun notesDark() = compose.capture("notes_dark", preset = StylePresets.Calm, dark = true) {
        NotesScreen(
            state = NotesUiState.build(SampleData.notes, query = "", filter = NotesFilter.All, asList = false),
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
}

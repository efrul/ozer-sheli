package io.github.efrul.ozersheli.ui.notes

import android.app.Application
import android.view.View
import android.view.inputmethod.EditorInfo
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextInputSelection
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.data.model.NoteItem
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.designsystem.theme.StylePresets
import io.github.efrul.ozersheli.screenshots.Shots
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * The rows of a checklist as they are written: the writing goes from one to the other and never ends by itself, since
 * then the keyboard would close and open again under the fingers (docs/design/screens.md §4).
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [Shots.SDK], qualifiers = Shots.PHONE, application = Application::class)
class NoteRowsTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var view: View
    private var draft by mutableStateOf(NoteDraft())
    private val calls = mutableListOf<String>()

    private val actions = object : NoteEditorActions {
        override fun change(transform: (NoteDraft) -> NoteDraft) {
            draft = transform(draft)
        }

        override fun undo(writing: Boolean) {
            calls += "undo $writing"
        }

        override fun save() {
            calls += "save"
        }
    }

    private val add get() = compose.onNodeWithContentDescription("פריט חדש")

    private fun texts() = draft.open.map { it.text }

    private fun row(text: String): SemanticsNodeInteraction = compose.onNodeWithText(text)

    private fun open(vararg rows: String, checked: Set<Int> = emptySet()) {
        draft = NoteDraft(
            id = 1,
            loaded = true,
            title = "לטיול",
            checklist = true,
            items = rows.mapIndexed { i, text ->
                NoteItem(id = i + 1L, noteId = 1, text = text, position = i, done = i in checked)
            },
        )
        compose.setContent {
            view = LocalView.current
            OzerTheme(preset = StylePresets.Expressive, darkTheme = false, dynamicColor = false) {
                NoteEditorScreen(
                    draft = draft,
                    actions = actions,
                    now = LocalDateTime.of(2026, 12, 16, 8, 30),
                    zone = ZoneId.of("Asia/Jerusalem"),
                )
            }
        }
    }

    private fun write(row: String, at: Int) {
        row(row).performClick()
        row(row).performTextInputSelection(TextRange(at))
        compose.waitForIdle()
    }

    @Test
    fun `Enter in the middle of a row starts another with what is after it`() {
        open("מים ולחם", "פירות")
        write("מים ולחם", at = 4)
        row("מים ולחם").performTextInput("\n")
        compose.waitForIdle()
        assertEquals(listOf("מים ", "ולחם", "פירות"), texts())
        row("ולחם").assertIsFocused()
        // It goes on where the cursor was: before what moved.
        row("ולחם").performTextInput("חלב ")
        assertEquals(listOf("מים ", "חלב ולחם", "פירות"), texts())
        assertEquals("the writing did not end", emptyList<String>(), calls)
    }

    @Test
    fun `delete at the start of a row joins it to the one before, as a key and as a keyboard says it`() {
        open("מים", "לחם", "פירות")
        write("לחם", at = 0)
        row("לחם").performKeyInput { pressKey(Key.Backspace) }
        compose.waitForIdle()
        assertEquals(listOf("מיםלחם", "פירות"), texts())
        row("מיםלחם").assertIsFocused()
        row("מיםלחם").performTextInput(" ו")
        assertEquals("the cursor is between them", listOf("מים ולחם", "פירות"), texts())

        write("פירות", at = 0)
        compose.runOnIdle {
            checkNotNull(view.onCreateInputConnection(EditorInfo())).deleteSurroundingText(1, 0)
        }
        compose.waitForIdle()
        assertEquals(listOf("מים ולחםפירות"), texts())
        assertEquals(emptyList<String>(), calls)
    }

    @Test
    fun `delete in the first row, or after a letter, is an ordinary delete`() {
        open("מים", "לחם")
        write("מים", at = 0)
        row("מים").performKeyInput { pressKey(Key.Backspace) }
        write("לחם", at = 3)
        row("לחם").performKeyInput { pressKey(Key.Backspace) }
        compose.waitForIdle()
        assertEquals(listOf("מים", "לח"), texts())
    }

    @Test
    fun `delete in the empty row that adds goes back to the last row`() {
        open("מים", "לחם")
        add.performClick()
        add.performKeyInput { pressKey(Key.Backspace) }
        compose.waitForIdle()
        row("לחם").assertIsFocused()
        row("לחם").performTextInput(" שחור")
        assertEquals(listOf("מים", "לחם שחור"), texts())
        assertEquals(emptyList<String>(), calls)
    }

    @Test
    fun `the cross takes out the row that is written in, and the writing goes on in the one before`() {
        open("מים", "לחם", "פירות")
        row("לחם").performClick()
        compose.onNodeWithContentDescription("מחיקת \"לחם\"").performClick()
        compose.waitForIdle()
        assertEquals(listOf("מים", "פירות"), texts())
        row("מים").assertIsFocused()
        // Out of the first, on to the one after it, and out of the last, to the row that adds.
        compose.onNodeWithContentDescription("מחיקת \"מים\"").performClick()
        compose.waitForIdle()
        row("פירות").assertIsFocused()
        compose.onNodeWithContentDescription("מחיקת \"פירות\"").performClick()
        compose.waitForIdle()
        add.assertIsFocused()
        assertEquals(emptyList<String>(), calls)
    }

    @Test
    fun `a row is dragged to another place by its handle`() {
        open("מים", "לחם", "פירות")
        val handle = compose.onAllNodesWithTag(NOTE_ROW_HANDLE_TAG, useUnmergedTree = true)[0]
        handle.performTouchInput { down(center) }
        repeat(8) {
            compose.onRoot().performTouchInput { moveBy(Offset(0f, 16.dp.toPx())) }
            compose.waitForIdle()
        }
        compose.onRoot().performTouchInput { up() }
        compose.waitForIdle()
        assertEquals(listOf("לחם", "פירות", "מים"), texts())
    }

    @Test
    fun `undo stands in the top bar while something is written`() {
        open("מים")
        compose.onNodeWithContentDescription("ביטול השינוי האחרון").assertDoesNotExist()
        compose.runOnIdle { draft = draft.copy(before = Written("לטיול", checklist = true)) }
        row("מים").performClick()
        compose.onNodeWithContentDescription("ביטול השינוי האחרון").performClick()
        assertEquals(listOf("undo true"), calls)
        row("מים").assertIsFocused()
    }

    @Test
    fun `a checked row stays in its place, and they are cleared together`() {
        open("מים", "לחם", "פירות")
        compose.onNode(isToggleable() and hasContentDescription("לחם")).performClick()
        assertEquals(listOf("מים", "לחם", "פירות"), draft.items.map { it.text })
        assertTrue(draft.items[1].done)
        val tops = listOf("מים", "לחם", "פירות").map { row(it).fetchSemanticsNode().positionInRoot.y }
        assertEquals("where it was", tops.sorted(), tops)
        compose.onNodeWithText("סומנו (1)").assertExists()
        compose.onNodeWithText("ניקוי המסומנים").performClick()
        assertEquals(listOf("מים", "פירות"), draft.items.map { it.text })
        compose.onNodeWithText("סומנו (1)").assertDoesNotExist()
        assertNull(draft.writeIn)
    }
}

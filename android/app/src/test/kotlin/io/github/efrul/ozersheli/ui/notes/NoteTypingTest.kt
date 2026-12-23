package io.github.efrul.ozersheli.ui.notes

import android.app.Application
import android.view.View
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.data.model.NoteItem
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.designsystem.theme.StylePresets
import io.github.efrul.ozersheli.screenshots.Shots
import io.github.efrul.ozersheli.ui.reminders.ReminderDraft
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.math.abs

/**
 * Writing in a note that is longer than the screen: what was tapped stays in sight when the keyboard comes up, and one
 * "back" ends the writing, keeps it and stays in the note (docs/design/screens.md §4).
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [Shots.SDK], qualifiers = Shots.SMALL_PHONE, application = Application::class)
class NoteTypingTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var view: View
    private lateinit var back: OnBackPressedDispatcher
    private var draft by mutableStateOf(NoteDraft())
    private val calls = mutableListOf<String>()

    private val actions = object : NoteEditorActions {
        override fun change(transform: (NoteDraft) -> NoteDraft) {
            draft = transform(draft)
        }

        override fun setChecklist(on: Boolean) = Unit

        override fun addItem(text: String) {
            draft = draft.copy(items = draft.items + NoteItem(id = draft.items.size + 1L, noteId = 1, text = text))
        }

        override fun updateItem(item: NoteItem) {
            draft = draft.copy(items = draft.items.map { if (it.id == item.id) item else it })
        }

        override fun deleteItem(item: NoteItem) = Unit

        override fun addLabel(label: String) = Unit

        override fun removeLabel(label: String) = Unit

        override fun setReminder(draft: ReminderDraft) = Unit

        override fun removeReminder() = Unit

        override fun dictate() = Unit

        override fun delete() = Unit

        override fun save() {
            calls += "save"
        }

        override fun back() {
            calls += "back"
        }
    }

    private val text get() = compose.onNodeWithContentDescription("טקסט")
    private val done get() = compose.onNodeWithContentDescription("סיום העריכה")

    private fun open(note: NoteDraft) {
        draft = note
        compose.setContent {
            view = LocalView.current
            back = checkNotNull(LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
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

    /**
     * The keyboard over the lower part of the screen, as the system reports it; nothing closes it. With [visible] false
     * it takes the room, and the screen was not told yet that it is there.
     */
    private fun keyboard(up: Boolean, visible: Boolean = up) {
        compose.runOnUiThread {
            val height = if (up) with(compose.density) { KEYBOARD.roundToPx() } else 0
            val insets = WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, height))
                .setVisible(WindowInsetsCompat.Type.ime(), visible)
                .build()
            ViewCompat.dispatchApplyWindowInsets(view, insets)
        }
        compose.waitForIdle()
    }

    private fun scrolled(): Float = compose.onNode(hasScrollAction()).fetchSemanticsNode()
        .config[SemanticsProperties.VerticalScrollAxisRange].value()

    /** Where the keyboard begins, from the top of the screen. */
    private fun above(): Float = view.height - with(compose.density) { KEYBOARD.toPx() }

    private fun SemanticsNodeInteraction.top(): Float = fetchSemanticsNode().positionInRoot.y

    private fun backOnce() = compose.runOnIdle { back.onBackPressed() }

    @Test
    fun `a line that was tapped low in a long note is over the keyboard`() {
        open(NoteDraft(id = 1, loaded = true, title = "שיר", body = (1..60).joinToString("\n") { "שורה $it" }))
        compose.onNode(hasScrollAction()).performTouchInput {
            swipe(
                Offset(centerX, height * 0.7f),
                Offset(
                    centerX,
                    height * 0.1f,
                ),
                1_000,
            )
        }
        compose.waitForIdle()
        val before = scrolled()
        assertTrue("$before", before > 300f)

        // A line under where the keyboard is about to be. A place in a node is from the top of what is seen of it.
        val at = view.height * 0.8f - text.top()
        val seen = text.fetchSemanticsNode().boundsInRoot.top
        text.performTouchInput { click(Offset(centerX, view.height * 0.8f - seen)) }
        compose.waitForIdle()
        text.assertIsFocused()
        assertTrue("the tap itself moves nothing: $before, ${scrolled()}", abs(scrolled() - before) < 60f)

        keyboard(true)
        assertTrue("the line at ${text.top() + at} is over ${above()}", text.top() + at < above())
        assertTrue("and under the top bar", text.top() + at > with(compose.density) { 56.dp.toPx() })
        text.performTextInput("כאן")
        compose.waitForIdle()
        assertTrue(draft.body, draft.body.lines().size == 60 && "כאן" in draft.body)
        assertTrue("still in sight", text.top() + at < above())
    }

    @Test
    fun `a row that was tapped low in a long checklist is over the keyboard`() {
        val items = (1..30).map { NoteItem(id = it.toLong(), noteId = 1, text = "פריט $it", position = it) }
        open(NoteDraft(id = 1, loaded = true, title = "לטיול", checklist = true, items = items))
        compose.onNodeWithText("פריט 12").performScrollTo()
        val row = compose.onNodeWithText("פריט 12")
        assertTrue("low on the screen: ${row.top()}, ${above()}", row.top() > above())
        compose.onNodeWithContentDescription("צבע").assertExists()

        row.performClick()
        keyboard(true)
        row.assertIsFocused()
        assertTrue("${row.top()} is over ${above()}", row.top() + row.fetchSemanticsNode().size.height < above())
        compose.onNodeWithContentDescription("צבע").assertDoesNotExist()
    }

    @Test
    fun `the tools never go up with the keyboard`() {
        open(NoteDraft(id = 1, loaded = true, title = "שיר", body = "שורה"))
        val tool = compose.onNodeWithContentDescription("צבע")
        val top = tool.top()
        text.performClick()
        // A slow phone draws this for a moment: the room is taken, and the tools are still shown.
        keyboard(true, visible = false)
        assertEquals("where they were", top, tool.top(), 1f)
        keyboard(true)
        tool.assertDoesNotExist()
        keyboard(false)
        assertEquals("and there again", top, tool.top(), 1f)
    }

    @Test
    fun `the row that adds stays over the keyboard as rows are added`() {
        open(NoteDraft(id = 1, loaded = true, title = "לטיול", checklist = true))
        val add = compose.onNodeWithContentDescription("פריט חדש")
        add.performClick()
        keyboard(true)
        for (item in 1..12) {
            add.performTextInput("פריט $item")
            add.performImeAction()
            compose.waitForIdle()
            assertEquals(item, draft.items.size)
            add.assertIsFocused()
            assertTrue(
                "$item: ${add.top()} is over ${above()}",
                add.top() + add.fetchSemanticsNode().size.height < above(),
            )
        }
    }

    @Test
    fun `what is left in the row that adds is not lost when the writing ends`() {
        open(NoteDraft(id = 1, loaded = true, title = "לטיול", checklist = true))
        val add = compose.onNodeWithContentDescription("פריט חדש")
        add.performClick()
        keyboard(true)
        add.performTextInput("מים")
        backOnce()
        compose.waitForIdle()
        assertEquals(listOf("מים"), draft.items.map { it.text })
    }

    @Test
    fun `one back ends the writing and stays, and the next one leaves`() {
        open(NoteDraft(id = 1, loaded = true, title = "שיר", body = "שורה"))
        assertFalse("nothing to end", back.hasEnabledCallbacks())
        text.performClick()
        keyboard(true)
        done.assertExists()

        backOnce()
        text.assertIsNotFocused()
        assertEquals(listOf("save"), calls)
        done.assertDoesNotExist()
        // The screen has nothing more to do with a "back": it goes to the navigation, which leaves the note.
        compose.runOnIdle { assertFalse(back.hasEnabledCallbacks()) }
    }

    @Test
    fun `the check in place of the arrow, and a keyboard that closes by itself, end it too`() {
        open(NoteDraft(id = 1, loaded = true, title = "שיר", body = "שורה"))
        text.performClick()
        keyboard(true)
        done.performClick()
        text.assertIsNotFocused()
        assertEquals(listOf("save"), calls)
        keyboard(false)

        text.performClick()
        keyboard(true)
        keyboard(false)
        text.assertIsNotFocused()
        assertEquals(listOf("save", "save"), calls)
        compose.runOnIdle { assertFalse(back.hasEnabledCallbacks()) }
        compose.onNodeWithContentDescription("חזרה").performClick()
        assertEquals(listOf("save", "save", "back"), calls)
    }

    private companion object {
        val KEYBOARD = 280.dp
    }
}

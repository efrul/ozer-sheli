package io.github.efrul.ozersheli.ui.notes

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.data.model.NoteItem
import io.github.efrul.ozersheli.screenshots.Shots
import io.github.efrul.ozersheli.screenshots.setThemed
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.LocalDateTime
import java.time.ZoneId

/** Dictating into a note, from the trial of 2026-12-25: the words are written in the note, where they stay, in sight. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [Shots.SDK], qualifiers = Shots.SMALL_PHONE, application = Application::class)
class NoteDictationTest {
    @get:Rule
    val compose = createComposeRule()

    private var draft by mutableStateOf(NoteDraft())
    private var heard by mutableStateOf<String?>(null)

    private fun open(note: NoteDraft) {
        draft = note
        compose.setThemed {
            NoteEditorScreen(
                draft = draft,
                actions = object : NoteEditorActions {
                    override fun change(transform: (NoteDraft) -> NoteDraft) {
                        draft = transform(draft)
                    }
                },
                now = LocalDateTime.of(2026, 12, 25, 10, 0),
                zone = ZoneId.of("Asia/Jerusalem"),
                heard = heard,
            )
        }
    }

    private fun say(words: String?) {
        heard = words
        compose.waitForIdle()
    }

    private fun SemanticsNodeInteraction.top() = fetchSemanticsNode().positionInRoot.y

    private fun SemanticsNodeInteraction.bottom() = top() + fetchSemanticsNode().size.height

    @Test
    fun `an empty note is written in from its first line`() {
        open(NoteDraft(loaded = true))
        val first = compose.onNodeWithContentDescription("טקסט").top()
        say("")
        assertEquals(first, compose.onNodeWithText("בהקשבה…").top(), 1f)
        say("להביא את המפתחות")
        assertEquals(first, compose.onNodeWithText("להביא את המפתחות").top(), 1f)
        // And there it stays when the dictation ends.
        draft = draft.copy(body = "להביא את המפתחות")
        say(null)
        assertEquals(first, compose.onNodeWithText("להביא את המפתחות").top(), 1f)
    }

    @Test
    fun `a long note goes along with what is said`() {
        open(NoteDraft(id = 1, loaded = true, title = "שיר", body = (1..60).joinToString("\n") { "שורה $it" }))
        val tools = compose.onNodeWithContentDescription("צבע")

        // The words are at the end of the text, which ends in sight, over the tools.
        fun end() = compose.onNodeWithText(heard.orEmpty().ifEmpty { "בהקשבה…" }).bottom()
        say("")
        assertTrue("${end()} is over ${tools.top()}", end() < tools.top())
        val before = end()
        say((1..40).joinToString(" ") { "עוד משפט" })
        assertTrue("${end()} is over ${tools.top()}", end() < tools.top())
        assertEquals("the end stays where it was read", before, end(), 60f)
    }

    @Test
    fun `in a checklist the words are in the row that adds`() {
        val items = (1..30).map { NoteItem(id = it.toLong(), noteId = 1, text = "פריט $it", position = it) }
        open(NoteDraft(id = 1, loaded = true, checklist = true, items = items))
        say("חלב")
        val row = compose.onNodeWithText("חלב")
        assertTrue(row.bottom() < compose.onNodeWithContentDescription("הוספת פריט").top())
        assertTrue(row.top() > compose.onNodeWithText("פריט 30").top())
    }
}

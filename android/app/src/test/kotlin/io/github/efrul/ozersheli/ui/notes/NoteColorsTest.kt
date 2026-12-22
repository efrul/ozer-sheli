package io.github.efrul.ozersheli.ui.notes

import android.app.Application
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.data.model.NoteItem
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.designsystem.theme.StylePresets
import io.github.efrul.ozersheli.ui.reminders.ReminderDraft
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.LocalDateTime
import java.time.ZoneId

/** Note colors have Hebrew names: TalkBack read the editor's colors as "צבע: yellow". */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "he-rIL-ldrtl-w411dp-h891dp-xhdpi", application = Application::class)
class NoteColorsTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun everyColorHasItsOwnName() {
        val names = NotesUiState.NOTE_COLORS.map(::noteColorName)
        assertEquals(names.size, names.toSet().size)
        names.forEach { assertNotEquals(R.string.note_color_neutral, it) }
        assertEquals(R.string.note_color_neutral, noteColorName(null))
    }

    @Test
    fun theEditorReadsColorsInHebrew() {
        compose.setContent {
            OzerTheme(preset = StylePresets.Expressive, darkTheme = false, dynamicColor = false) {
                NoteEditorScreen(
                    draft = NoteDraft(loaded = true),
                    actions = object : NoteEditorActions {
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

                        override fun save() = Unit

                        override fun back() = Unit
                    },
                    now = LocalDateTime.of(2026, 12, 16, 8, 30),
                    zone = ZoneId.of("Asia/Jerusalem"),
                )
            }
        }
        compose.onNodeWithContentDescription("צבע: צהוב").assertDoesNotExist()
        compose.onNodeWithContentDescription("צבע").performClick()
        compose.onNodeWithContentDescription("צבע: צהוב").assertExists()
        compose.onNodeWithContentDescription("צבע: גוון ראשי").assertExists()
    }
}

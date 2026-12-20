package io.github.efrul.ozersheli.screenshots

import android.app.Application
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.data.model.ReminderRepeat
import io.github.efrul.ozersheli.ui.reminders.ReminderDraft
import io.github.efrul.ozersheli.ui.reminders.ReminderEditorDialog
import io.github.efrul.ozersheli.ui.reminders.ReminderTab
import io.github.efrul.ozersheli.ui.reminders.RemindersScreen
import io.github.efrul.ozersheli.ui.reminders.RemindersUiState
import io.github.efrul.ozersheli.ui.reminders.RemindersViewModel
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Reminders (docs/design/screens.md §5) on the mini phone: the list, the dialog that creates and edits one, and the
 * pickers that it opens.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [Shots.SDK], qualifiers = Shots.MINI_PHONE, application = Application::class)
class RemindersScreenshotTest {
    @get:Rule(order = 0)
    val device = ShotDevice()

    @get:Rule(order = 1)
    val compose = createComposeRule()

    private val state = RemindersUiState(
        groups = RemindersViewModel.group(
            ReminderTab.TODAY,
            pending = SampleData.reminders,
            done = emptyList(),
            now = SampleData.now,
            zone = SampleData.zone,
            tomorrow = "מחר",
        ),
        loading = false,
    )

    @Test
    fun reminders() = compose.capture("reminders") { Reminders() }

    /** Editing a reminder that repeats. */
    @Test
    fun editor() {
        edit()
        compose.captureScreen("reminder_editor")
    }

    @Test
    fun editorTime() {
        edit()
        tap("17:30")
        compose.captureScreen("reminder_editor_time")
    }

    @Test
    fun editorDate() {
        edit()
        tap("תאריך אחר")
        compose.captureScreen("reminder_editor_date")
    }

    private fun edit() {
        // The dialog's text field keeps a cursor ticking, so the clock moves by hand.
        compose.mainClock.autoAdvance = false
        compose.setThemed {
            Reminders()
            ReminderEditorDialog(
                initial = ReminderDraft(
                    id = 2,
                    text = "להתקשר לסבתא",
                    date = SampleData.now.toLocalDate(),
                    time = SampleData.now.toLocalTime().withHour(17).withMinute(30),
                    repeat = ReminderRepeat.WEEKLY,
                ),
                now = SampleData.now,
                onSave = {},
                onDismiss = {},
            )
        }
        compose.mainClock.advanceTimeBy(1_000)
    }

    /** Taps [text] in the dialog, which is the last window: the list under it has the reminder's time too. */
    private fun tap(text: String) {
        compose.onAllNodesWithText(text).onLast().performClick()
        compose.mainClock.advanceTimeBy(1_000)
    }

    @Composable
    private fun Reminders() = RemindersScreen(
        state = state,
        onTab = {},
        onToggle = {},
        onEdit = {},
        onDelete = {},
        onNew = {},
        onAllowNotifications = {},
        onBack = {},
    )
}

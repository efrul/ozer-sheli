package io.github.efrul.ozersheli.screenshots

import android.app.Application
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.builtins.HebrewYearly
import io.github.efrul.ozersheli.data.model.Reminder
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
import java.time.LocalDateTime
import java.time.LocalTime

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

    /** Editing a reminder that repeats: the dialog is taller than the screen, so its end is reached by scrolling. */
    @Test
    fun editor() {
        edit()
        compose.captureScreen("reminder_editor")
        compose.onNodeWithText("כל חודש").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun editorTime() {
        edit()
        // In the dialog, which is the last window: the list under it has the reminder's time too.
        compose.onAllNodesWithText("17:30").onLast().performClick()
        compose.captureScreen("reminder_editor_time")
    }

    @Test
    fun editorDate() {
        // The calendar marks the real today, so it is opened on a month that is over.
        edit(now = SampleData.now.minusYears(1))
        compose.onNodeWithText("תאריך אחר").performClick()
        compose.captureScreen("reminder_editor_date")
    }

    /**
     * A saved yearly Hebrew reminder on 14 Adar, in both Adars of a leap year, opened on its next time, 14 Adar I: the
     * date it was saved on with its answer ("כל שנה בי״ד באדר, בשני האדרים"), the question about the Adar of a leap
     * year, and the priority (docs/design/screens.md §5). Scrolled to its end.
     */
    @Test
    fun editorHebrewYearly() {
        compose.setThemed {
            Reminders()
            ReminderEditorDialog(
                initial = ReminderDraft(
                    id = 3,
                    text = "יום הולדת לסבתא",
                    date = HebrewYearly.dates(14, HebrewYearly.ADAR, HebrewYearly.BOTH_ADARS, 5787).first(),
                    time = LocalTime.of(9, 0),
                    repeat = ReminderRepeat.HEBREW_YEARLY,
                    priority = Reminder.PRIORITY_HIGH,
                    hebrewRule = HebrewYearly.BOTH_ADARS,
                    hebrewDay = 14,
                    hebrewMonth = HebrewYearly.ADAR,
                ),
                now = SampleData.now,
                onSave = {},
                onDismiss = {},
            )
        }
        compose.onNodeWithText("כל שנה בי״ד באדר, בשני האדרים").assertExists()
        compose.onNodeWithText("בשניהם").performScrollTo().assertIsDisplayed()
        compose.captureScreen("reminder_editor_hebrew")
    }

    private fun edit(now: LocalDateTime = SampleData.now) = compose.setThemed {
        Reminders()
        ReminderEditorDialog(
            initial = ReminderDraft(
                id = 2,
                text = "להתקשר לסבתא",
                date = now.toLocalDate(),
                time = LocalTime.of(17, 30),
                repeat = ReminderRepeat.WEEKLY,
            ),
            now = now,
            onSave = {},
            onDismiss = {},
        )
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

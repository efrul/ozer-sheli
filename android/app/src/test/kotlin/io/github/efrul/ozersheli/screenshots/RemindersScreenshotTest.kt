package io.github.efrul.ozersheli.screenshots

import android.app.Application
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeUp
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.builtins.HebrewYearly
import io.github.efrul.ozersheli.data.model.AlertStyle
import io.github.efrul.ozersheli.data.model.Reminder
import io.github.efrul.ozersheli.data.model.ReminderRepeat
import io.github.efrul.ozersheli.ui.reminders.ReminderDraft
import io.github.efrul.ozersheli.ui.reminders.ReminderEditorDialog
import io.github.efrul.ozersheli.ui.reminders.ReminderTab
import io.github.efrul.ozersheli.ui.reminders.RemindersScreen
import io.github.efrul.ozersheli.ui.reminders.RemindersUiState
import io.github.efrul.ozersheli.ui.reminders.RemindersViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate
import java.time.LocalTime

/**
 * Reminders (docs/design/screens.md §5) on the mini phone: the list and its tabs, the dialog that creates and edits
 * one, and the pickers that it opens.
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
        groups = ReminderTab.entries.associateWith { tab ->
            RemindersViewModel.group(
                tab,
                pending = SampleData.reminders,
                done = emptyList(),
                now = SampleData.now,
                zone = SampleData.zone,
                tomorrow = "מחר",
            )
        },
        loading = false,
    )

    @Test
    fun reminders() = compose.capture("reminders") { Reminders() }

    /** Nothing yet, and no notifications: what can be said is read whole, above the button. */
    @Test
    @Config(qualifiers = Shots.MINI_PHONE_ZOOMED)
    fun nothingUnderTheCard() {
        compose.setThemed { Reminders(RemindersUiState(notificationsAllowed = false, loading = false)) }
        val hint = compose.onNodeWithText("אפשר ליצור תזכורת כאן", substring = true)
        // As far as a finger goes: a scroll to the text would stop once it is on the screen, under the button.
        compose.onRoot().performTouchInput { swipeUp(startY = bottom * 0.8f, endY = top) }
        compose.captureRoot("reminders_empty")
        val end = hint.fetchSemanticsNode().boundsInRoot.bottom
        val button = compose.onNodeWithText("תזכורת חדשה", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.top
        assertTrue("the hint ends at $end, under the button at $button", end <= button)
    }

    /** The tabs are side by side: a swipe goes between them, as does a tap on one. */
    @Test
    fun aSwipeGoesBetweenTheTabs() {
        compose.setThemed { Reminders() }
        compose.onNodeWithText("להתקשר לסבתא").assertIsDisplayed()
        compose.onRoot().performTouchInput { swipeRight() }
        compose.onNodeWithText("מתוכננות").assertIsSelected()
        compose.onNodeWithText("לשלם את חשבון החשמל").assertIsDisplayed()
        compose.onNodeWithText("להתקשר לסבתא").assertIsNotDisplayed()
        compose.captureRoot("reminders_planned")

        compose.onNodeWithText("בוצעו").performClick()
        compose.onNodeWithText("אין עדיין תזכורות שבוצעו").assertIsDisplayed()
        compose.onRoot().performTouchInput { swipeLeft() }
        compose.onNodeWithText("מתוכננות").assertIsSelected()
    }

    /** Editing a reminder that repeats, over the whole screen; its end is reached by scrolling. */
    @Test
    fun editor() {
        edit()
        compose.captureScreen("reminder_editor")
        compose.onNode(editorList()).performScrollToNode(hasText("גבוהה"))
        compose.onNodeWithText("גבוהה").assertIsDisplayed()
    }

    /** "איך להתריע": the way of the settings first, and then the four ways. */
    @Test
    fun editorAlertStyle() {
        val saved = mutableListOf<ReminderDraft>()
        edit(onSave = saved::add)
        compose.onNode(editorList()).performScrollToNode(hasText("כמו בהגדרות: עם צליל"))
        compose.onNodeWithText("כמו בהגדרות: עם צליל").performScrollTo().performClick()
        compose.captureScreen("reminder_editor_alert")
        compose.onNodeWithText("במסך מלא, עם צלצול").performClick()
        compose.onNodeWithText("במסך מלא, עם צלצול").assertIsDisplayed()
        compose.onNodeWithText("שמירה").performClick()
        assertEquals(AlertStyle.FULL, saved.single().alertStyle)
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
        val saved = mutableListOf<ReminderDraft>()
        edit(onSave = saved::add)
        // By the Hebrew calendar first, as the settings say from the start.
        compose.onNodeWithText("יום רביעי, ו׳ בטבת תשפ״ז").performClick()
        compose.captureScreen("reminder_editor_date")
        // The time is asked for right after the day.
        compose.onNodeWithContentDescription("20 בדצמבר", substring = true).performClick()
        compose.onNodeWithText("אישור").performClick()
        compose.onNodeWithText("באיזו שעה?").assertIsDisplayed()
        compose.onNodeWithText("אישור").performClick()
        compose.onNodeWithText("שמירה").performClick()
        assertEquals(LocalDate.of(2026, 12, 20), saved.single().date)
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

    /** The list of the editor, and not of the screen under it. */
    private fun editorList() = hasScrollToNodeAction() and hasAnyAncestor(isDialog())

    private fun edit(onSave: (ReminderDraft) -> Unit = {}) = compose.setThemed {
        val now = SampleData.now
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
            onSave = onSave,
            onDismiss = {},
        )
    }

    @Composable
    private fun Reminders(state: RemindersUiState = this.state) = RemindersScreen(
        state = state,
        onToggle = {},
        onEdit = {},
        onDelete = {},
        onNew = {},
        onAllowNotifications = {},
        onBack = {},
    )
}

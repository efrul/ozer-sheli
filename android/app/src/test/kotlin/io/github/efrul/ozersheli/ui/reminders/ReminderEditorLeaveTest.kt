package io.github.efrul.ozersheli.ui.reminders

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.designsystem.theme.StylePresets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import java.time.LocalDateTime

/** Leaving the editor of a reminder does not lose what was written, and neither does turning the phone over. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "he-rIL-ldrtl-w411dp-h891dp-xhdpi", application = Application::class)
class ReminderEditorLeaveTest {
    @get:Rule
    val compose = createComposeRule()

    private val now = LocalDateTime.of(2026, 12, 16, 8, 30)
    private val saved = mutableListOf<ReminderDraft>()
    private var left = 0

    private val field get() = compose.onNode(hasSetTextAction())
    private val question get() = compose.onNodeWithText("לשמור את התזכורת?")

    private fun start(draft: ReminderDraft) = compose.setContent {
        OzerTheme(preset = StylePresets.Expressive, darkTheme = false, dynamicColor = false) {
            ReminderEditorDialog(draft, now, onSave = { saved += it }, onDismiss = { left++ })
        }
    }

    @Suppress("DEPRECATION")
    private fun back() = compose.runOnIdle { ShadowDialog.getLatestDialog().onBackPressed() }

    private fun close() = compose.onNodeWithContentDescription("ביטול").performClick()

    @Test
    fun nothingIsAskedWhenNothingChanged() {
        start(ReminderDraft.new(now).copy(id = 7, text = "להתקשר לדני"))
        close()
        compose.runOnIdle { assertEquals(1, left) }
    }

    @Test
    fun closingAsksWhetherToSaveWhatWasWritten() {
        start(ReminderDraft.new(now).copy(id = 7, text = "להתקשר לדני"))
        field.performTextReplacement("להתקשר לרותי")
        close()
        question.assertIsDisplayed()
        compose.runOnIdle { assertEquals(0, left) }
        compose.onNodeWithText("לא לשמור").performClick()
        compose.runOnIdle {
            assertEquals(1, left)
            assertEquals(emptyList<ReminderDraft>(), saved)
        }
    }

    @Test
    fun theBackGestureAsksToo() {
        start(ReminderDraft.new(now))
        field.performTextReplacement("לקנות חלב")
        back()
        compose.runOnIdle { assertEquals("the first one ends the writing", 0, left) }
        question.assertDoesNotExist()
        back()
        question.assertIsDisplayed()
        compose.runOnIdle { assertEquals(0, left) }
    }

    @Test
    fun whatWasWrittenStaysWhenTheScreenIsMadeAgain() {
        // Without its dialog, whose state the phone keeps by the window.
        val tester = StateRestorationTester(compose)
        tester.setContent {
            OzerTheme(preset = StylePresets.Expressive, darkTheme = false, dynamicColor = false) {
                ReminderEditor(ReminderDraft.new(now), now, onSave = { saved += it }, onClose = { left++ })
            }
        }
        field.performTextReplacement("לקנות חלב")
        tester.emulateSavedInstanceStateRestore()
        compose.onNodeWithText("לקנות חלב").assertIsDisplayed()
        compose.onNodeWithText("שמירה").performClick()
        compose.runOnIdle { assertEquals("לקנות חלב", saved.single().text) }
        assertNull(saved.single().hebrewRule)
    }
}

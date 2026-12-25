package io.github.efrul.ozersheli.ui.common

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.LocalTime

/** From when until when is one question: the end is asked for at once after the start, without another tap. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "iw-rIL-w349dp-h597dp-220dpi", application = Application::class)
class HoursDialogTest {
    @get:Rule
    val compose = createComposeRule()

    private var from by mutableStateOf(LocalTime.of(17, 0))
    private val ends = mutableListOf<LocalTime>()
    private var closed = 0

    private fun show(start: Boolean) = compose.setContent {
        HoursDialog(
            start = start,
            from = from,
            to = LocalTime.of(22, 0),
            onFrom = { from = it },
            onTo = { ends += it },
            onDismiss = { closed++ },
        )
    }

    @Test
    fun theEndFollowsTheStart() {
        show(start = true)
        compose.onNodeWithText("שעת התחלה").assertIsDisplayed()
        compose.onNodeWithText("אישור").performClick()
        compose.onNodeWithText("התחלה ב-17:00, ומתי הסיום?").assertIsDisplayed()
        assertEquals("nothing is chosen for the user", emptyList<LocalTime>(), ends)
        compose.onNodeWithText("אישור").performClick()
        assertEquals(listOf(LocalTime.of(22, 0)), ends)
        assertEquals(0, closed)
    }

    @Test
    fun theEndAloneCanBeChanged() {
        show(start = false)
        compose.onNodeWithText("התחלה ב-17:00, ומתי הסיום?").assertIsDisplayed()
        compose.onNodeWithText("ביטול").performClick()
        assertEquals(1, closed)
    }
}

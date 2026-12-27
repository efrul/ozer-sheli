package io.github.efrul.ozersheli.screenshots

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.engine.Meaning
import io.github.efrul.ozersheli.engine.Understood
import io.github.efrul.ozersheli.ui.understanding.CheckMark
import io.github.efrul.ozersheli.ui.understanding.CheckMiss
import io.github.efrul.ozersheli.ui.understanding.CheckResult
import io.github.efrul.ozersheli.ui.understanding.CheckState
import io.github.efrul.ozersheli.ui.understanding.UnderstandingScreen
import io.github.efrul.ozersheli.ui.understanding.UnderstandingUiState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** "בדיקת ההבנה" (docs/design/screens.md §9): what a request means, and the built-in test. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [Shots.SDK], qualifiers = Shots.PHONE, application = Application::class)
class UnderstandingScreenshotTest {
    @get:Rule(order = 0)
    val device = ShotDevice()

    @get:Rule(order = 1)
    val compose = createComposeRule()

    private val typed = ArrayList<String>()
    private var stopped = false

    private fun show(state: UnderstandingUiState) = compose.setThemed {
        UnderstandingScreen(state, onText = typed::add, onCheck = {}, onStop = { stopped = true }, onBack = {})
    }

    private fun meaning(does: Meaning.Does, vararg said: String) = Meaning(
        does,
        said.map {
            Understood("a.b", it, 1.0)
        },
    )

    private val result = CheckResult(
        counts = mapOf(CheckMark.RIGHT to 687, CheckMark.ASKED to 21, CheckMark.MISSED to 12, CheckMark.WRONG to 3),
        usualMillis = 14,
        longMillis = 61,
        misses = listOf(
            CheckMiss(
                "תרשמו שמחר אין חוג",
                CheckMark.WRONG,
                "פתק חדש",
                meaning(Meaning.Does.RUN, "תזכורת: מחר, אין חוג"),
            ),
            CheckMiss("מה דעתך על הסרט", CheckMark.WRONG, null, meaning(Meaning.Does.RUN, "חיפוש ברשת: הסרט")),
            CheckMiss("שיהיה פה קצת יותר שקט", CheckMark.MISSED, "עוצמת הקול", meaning(Meaning.Does.ASK)),
            CheckMiss(
                "אני צריכה לקום בשש",
                CheckMark.ASKED,
                "שעון מעורר",
                meaning(Meaning.Does.ASK, "שעון מעורר: 06:00", "תזכורת חדשה"),
            ),
        ),
    )

    @Test
    fun typed() {
        val meaning = meaning(Meaning.Does.ASK, "שעון מעורר: 06:00", "תזכורת חדשה")
        show(UnderstandingUiState("אני צריכה לקום בשש", meaning))
        compose.captureRoot("understanding_typed")
    }

    @Test
    fun result() {
        show(UnderstandingUiState(check = CheckState.Done(result)))
        compose.captureRoot("understanding")
        compose.onNodeWithText("95%").assertIsDisplayed()
        // A tap shows what would be done with it, as if it were typed.
        compose.onNodeWithText("תרשמו שמחר אין חוג").performClick()
        assertEquals(listOf("תרשמו שמחר אין חוג"), typed)
    }

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneRunning() {
        show(
            UnderstandingUiState(
                "תזכיר לי מחר בשמונה לקנות חלב",
                meaning(Meaning.Does.RUN, "תזכורת: מחר ב-08:00, לקנות חלב"),
                CheckState.Running(312, 723),
            ),
        )
        compose.captureRoot("understanding_running")
        compose.onNodeWithText("עצירה").performClick()
        assertEquals(true, stopped)
    }
}

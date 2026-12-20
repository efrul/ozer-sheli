package io.github.efrul.ozersheli.screenshots

import android.app.Application
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.ui.history.HistoryActions
import io.github.efrul.ozersheli.ui.history.HistoryGroup
import io.github.efrul.ozersheli.ui.history.HistoryOutcome
import io.github.efrul.ozersheli.ui.history.HistoryRow
import io.github.efrul.ozersheli.ui.history.HistoryScreen
import io.github.efrul.ozersheli.ui.history.HistoryUiState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** History (docs/design/screens.md §13): requests by day, how each was understood, and a row's actions. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [Shots.SDK], qualifiers = Shots.PHONE, application = Application::class)
class HistoryScreenshotTest {
    @get:Rule(order = 0)
    val device = ShotDevice()

    @get:Rule(order = 1)
    val compose = createComposeRule()

    private val state = HistoryUiState(
        groups = listOf(
            HistoryGroup(
                "היום",
                listOf(
                    HistoryRow(
                        1,
                        "תזכיר לי מחר בשמונה לקנות חלב",
                        "תזכורת: מחר ב-08:00, לקנות חלב",
                        "כיוונתי תזכורת למחר ב-08:00: לקנות חלב.",
                        "08:30",
                        HistoryOutcome.DONE,
                    ),
                    HistoryRow(2, "מתי השקיעה", "זמני היום: שקיעה", "שקיעה ב-16:38", "08:12", HistoryOutcome.DONE),
                    HistoryRow(3, "תתקשר לדני", "התקשרות: דני", "להתקשר לדני כהן?", "07:55", HistoryOutcome.ASKED),
                ),
            ),
            HistoryGroup(
                "אתמול",
                listOf(
                    HistoryRow(4, "בלה בלה", null, "לא הבנתי.", "21:40", HistoryOutcome.NOT_UNDERSTOOD),
                    HistoryRow(
                        5,
                        "מה יש לי מחר ביומן",
                        "יומן: מחר",
                        "כדי לקרוא את היומן צריך גישה אליו.",
                        "20:05",
                        HistoryOutcome.FAILED,
                    ),
                ),
            ),
        ),
        loading = false,
    )

    @Test
    fun history() = compose.capture("history") {
        HistoryScreen(state = state, actions = HistoryActions(), initiallyOpen = 1)
    }

    @Test
    fun historyEmpty() = compose.capture("history_empty") {
        HistoryScreen(state = HistoryUiState(loading = false), actions = HistoryActions())
    }

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneHistory() = history()
}

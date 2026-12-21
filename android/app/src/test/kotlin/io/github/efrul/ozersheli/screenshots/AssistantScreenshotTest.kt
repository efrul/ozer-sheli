package io.github.efrul.ozersheli.screenshots

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.assist.AssistantOverlay
import io.github.efrul.ozersheli.assist.AssistantPhase
import io.github.efrul.ozersheli.assist.AssistantUiState
import io.github.efrul.ozersheli.assist.toChips
import io.github.efrul.ozersheli.assist.toResultUi
import io.github.efrul.ozersheli.designsystem.component.ChipItem
import io.github.efrul.ozersheli.designsystem.theme.StylePresets
import io.github.efrul.ozersheli.engine.FollowUp
import io.github.efrul.ozersheli.engine.Response
import io.github.efrul.ozersheli.engine.ResultCard
import io.github.efrul.ozersheli.engine.Suggestion
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The assistant window (docs/design/screens.md §2–3) over an app: opening, listening, a result, "did you mean". A result
 * shows the request it answers, spoken or typed, above it.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [Shots.SDK], qualifiers = Shots.PHONE, application = Application::class)
class AssistantScreenshotTest {
    @get:Rule(order = 0)
    val device = ShotDevice()

    @get:Rule(order = 1)
    val compose = createComposeRule()

    private fun overlay(
        name: String,
        state: AssistantUiState,
        dark: Boolean = false,
        suggestions: List<ChipItem> = emptyList(),
    ) = compose.capture(name, preset = StylePresets.Expressive, dark = dark) {
        // Stands in for the app below the translucent assistant window.
        Box(
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
        ) {
            AssistantOverlay(state = state, level = { 0.55f }, suggestions = suggestions, onEvent = {})
        }
    }

    /** Opened by tap: the pill with the suggested actions above it, ranked on the device (screens.md §3). */
    @Test
    fun idle() = overlay("assistant_idle", AssistantUiState(), suggestions = SampleData.suggestions.toChips())

    @Test
    fun listening() = overlay(
        "assistant_listening",
        AssistantUiState(phase = AssistantPhase.LISTENING, text = "תזכיר לי מחר בשמונה"),
    )

    @Test
    fun result() = overlay(
        "assistant_result",
        AssistantUiState(
            phase = AssistantPhase.RESULT,
            text = "תזכיר לי מחר בשמונה לקנות חלב",
            heard = "תזכיר לי מחר בשמונה לקנות חלב",
            heardByVoice = true,
            result = Response.Done(
                say = "כיוונתי תזכורת למחר ב־08:00.",
                card = ResultCard(
                    title = "תזכורת · מחר 08:00",
                    body = "לקנות חלב",
                    toolId = "reminders.add",
                    icon = "alarm",
                    actions = listOf("open"),
                ),
                undoable = true,
                // As core.reminders offers it for a reminder before the evening.
                followUps = listOf(
                    FollowUp("להזכיר גם בערב", "להזכיר לי מחר בערב לקנות חלב", toolId = "reminders.create"),
                ),
            ).toResultUi(OTHER),
        ),
    )

    /** A long answer: a short title, then a line for each other part (screens.md §3). */
    @Test
    fun resultLines() = overlay(
        "assistant_result_lines",
        AssistantUiState(
            phase = AssistantPhase.RESULT,
            text = "בוקר טוב",
            heard = "בוקר טוב",
            heardByVoice = true,
            result = Response.Done(
                say = "בוקר טוב! היום ח׳ בטבת תשפ״ז, פרשת ויגש. סוף זמן קריאת שמע לפי המג״א: 08:25, ולפי הגר״א: " +
                    "09:04. יש תזכורת אחת: היום 18:00 לקנות חלב. הסוללה ב-76%.",
                card = ResultCard(title = "בוקר טוב", toolId = "assistant.morning", icon = "assistant"),
                // As core.assistant offers them after the morning summary.
                followUps = listOf(
                    FollowUp("התזכורות של היום", "אילו תזכורות יש לי היום", toolId = "reminders.list"),
                    FollowUp("הדף היומי", "מה הדף היומי", toolId = "hebcal.daf_yomi"),
                ),
            ).toResultUi(OTHER),
        ),
    )

    /** A request that needs a permission not yet granted: the card asks for it (screens.md §2, item 7). */
    @Test
    fun access() = overlay(
        "assistant_access",
        AssistantUiState(
            phase = AssistantPhase.RESULT,
            text = "מה יש לי מחר ביומן",
            heard = "מה יש לי מחר ביומן",
            heardByVoice = true,
            result = Response.Failed(
                say = "כדי לקרוא את היומן צריך גישה אליו.",
                reason = "permission android.permission.READ_CALENDAR",
            ).toResultUi(OTHER),
        ),
    )

    @Test
    fun resultDark() = overlay(
        "assistant_result_dark",
        AssistantUiState(
            phase = AssistantPhase.RESULT,
            text = "תדליק את הפנס",
            heard = "תדליק את הפנס",
            result = Response.Done(
                say = "הדלקתי את הפנס.",
                card = ResultCard(title = "פנס · דלוק", toolId = "device.torch", icon = "torch"),
                undoable = true,
            ).toResultUi(OTHER),
        ),
        dark = true,
    )

    @Test
    fun didYouMean() = overlay(
        "assistant_did_you_mean",
        AssistantUiState(
            phase = AssistantPhase.RESULT,
            text = "חלב",
            heard = "חלב",
            result = Response.DidYouMean(
                options = listOf(
                    Suggestion("להוסיף חלב לרשימת הקניות", "lists.add", "להוסיף חלב לרשימת הקניות"),
                    Suggestion("לכתוב פתק: חלב", "notes.add", "פתק חלב"),
                    Suggestion("לכוון תזכורת: חלב", "reminders.add", "תזכורת חלב"),
                ),
            ).toResultUi(OTHER),
        ),
    )

    // The same, on the mini phone.

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneIdle() = idle()

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneListening() = listening()

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneResult() = result()

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneResultLines() = resultLines()

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneAccess() = access()

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneDidYouMean() = didYouMean()

    private companion object {
        const val OTHER = "אחר…"
    }
}

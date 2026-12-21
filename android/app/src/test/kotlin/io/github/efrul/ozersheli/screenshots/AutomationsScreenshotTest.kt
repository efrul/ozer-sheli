package io.github.efrul.ozersheli.screenshots

import android.app.Application
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.ui.automations.AutomationActions
import io.github.efrul.ozersheli.ui.automations.AutomationCard
import io.github.efrul.ozersheli.ui.automations.AutomationDetailUiState
import io.github.efrul.ozersheli.ui.automations.AutomationRunsScreen
import io.github.efrul.ozersheli.ui.automations.AutomationRunsUiState
import io.github.efrul.ozersheli.ui.automations.AutomationScreen
import io.github.efrul.ozersheli.ui.automations.AutomationsActions
import io.github.efrul.ozersheli.ui.automations.AutomationsScreen
import io.github.efrul.ozersheli.ui.automations.AutomationsUiState
import io.github.efrul.ozersheli.ui.automations.RunRow
import io.github.efrul.ozersheli.ui.automations.RunTone
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The automations (docs/design/screens.md §7): the list as in the sketch, paused, empty, an automation's page and the
 * log of runs.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [Shots.SDK], qualifiers = Shots.PHONE, application = Application::class)
class AutomationsScreenshotTest {
    @get:Rule(order = 0)
    val device = ShotDevice()

    @get:Rule(order = 1)
    val compose = createComposeRule()

    private val cards = listOf(
        AutomationCard(
            id = "home",
            title = "הגעה הביתה",
            whenText = "כשמגיעים הביתה",
            ifText = "רק אחרי 17:00",
            thenText = "הפעלתי וויי-פיי, ואז תזכורת חדשה: לקחת כביסה",
            icon = OzerIcons.Home,
            enabled = true,
            status = "רצה לאחרונה אתמול ב-18:42",
        ),
        AutomationCard(
            id = "night",
            title = "כל יום ב-23:00",
            whenText = null,
            ifText = null,
            thenText = "נא לא להפריע, ואז בהירות 30%",
            icon = OzerIcons.Schedule,
            enabled = true,
            status = "רצה לאחרונה אתמול ב-23:00",
        ),
        AutomationCard(
            id = "shabbat",
            title = "כניסת שבת",
            whenText = "30 דקות לפני הדלקת נרות",
            ifText = null,
            thenText = "תזכורת חדשה: להדליק נרות, ואז מצב שקט",
            icon = OzerIcons.Candle,
            enabled = true,
            status = "רצה לאחרונה ביום שישי ב-15:35",
        ),
        AutomationCard(
            id = "charge",
            title = "טעינה בלילה",
            whenText = "כשמחברים למטען",
            ifText = "רק בין 22:00 ל-06:00",
            thenText = "נא לא להפריע",
            icon = OzerIcons.Battery,
            enabled = false,
            status = "כבויה",
        ),
    )

    private val list = AutomationsUiState(cards = cards, loading = false)

    private val runs = listOf(
        RunRow(1, null, "ran", RunTone.RAN, "אתמול ב-18:42", "הפעלתי וויי-פיי. כיוונתי תזכורת: לקחת כביסה."),
        RunRow(2, null, "conditions_not_met", RunTone.SKIPPED, "ביום שישי ב-13:10", "עוד לא 17:00."),
        RunRow(3, null, "manual", RunTone.MANUAL, "ביום חמישי ב-20:05", null),
        RunRow(4, null, "failed", RunTone.FAILED, "ב-12 בדצמבר ב-18:30", null),
    )

    private val page = AutomationDetailUiState(
        id = "home",
        name = "הגעה הביתה",
        whenText = "כשמגיעים הביתה",
        ifText = "רק אחרי 17:00",
        steps = listOf("הפעלתי וויי-פיי", "תזכורת חדשה: לקחת כביסה"),
        title = "כשמגיעים הביתה, רק אחרי 17:00: הפעלתי וויי-פיי, ואז תזכורת חדשה: לקחת כביסה",
        icon = OzerIcons.Home,
        enabled = true,
        lastRun = "רצה לאחרונה אתמול ב-18:42",
        waitsFor = "כשמגיעים הביתה",
        runs = runs,
        loading = false,
        canPin = true,
    )

    @Test
    fun automations() = compose.capture("automations") {
        AutomationsScreen(state = list, actions = AutomationsActions())
    }

    @Test
    fun automationsDark() = compose.capture("automations_dark", dark = true) {
        AutomationsScreen(state = list, actions = AutomationsActions())
    }

    @Test
    fun automationsPaused() = compose.capture("automations_paused") {
        AutomationsScreen(state = list.copy(paused = true), actions = AutomationsActions())
    }

    @Test
    fun automationsEmpty() = compose.capture("automations_empty") {
        AutomationsScreen(state = AutomationsUiState(loading = false), actions = AutomationsActions())
    }

    @Test
    fun automation() = compose.capture("automation") {
        AutomationScreen(state = page, actions = AutomationActions())
    }

    @Test
    fun automationRuns() = compose.capture("automation_runs") {
        val log = runs.mapIndexed { i, run -> run.copy(automation = listOf("הגעה הביתה", "כל יום ב-23:00")[i % 2]) }
        AutomationRunsScreen(state = AutomationRunsUiState(runs = log, loading = false), onBack = {})
    }

    // The same, on the mini phone.

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneAutomations() = automations()

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneAutomation() = automation()

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneAutomationRuns() = automationRuns()
}

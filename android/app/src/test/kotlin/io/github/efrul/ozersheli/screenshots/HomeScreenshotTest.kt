package io.github.efrul.ozersheli.screenshots

import android.app.Application
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.assist.AssistantUiState
import io.github.efrul.ozersheli.assist.createMenuItems
import io.github.efrul.ozersheli.data.action.Action
import io.github.efrul.ozersheli.data.action.ActionCatalog
import io.github.efrul.ozersheli.data.action.ActionDoes
import io.github.efrul.ozersheli.data.action.Switch
import io.github.efrul.ozersheli.data.action.SwitchState
import io.github.efrul.ozersheli.data.prefs.HomeLayout
import io.github.efrul.ozersheli.data.prefs.HomeSection
import io.github.efrul.ozersheli.data.prefs.HomeStat
import io.github.efrul.ozersheli.data.prefs.HomeZmanChip
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.designsystem.theme.StylePreset
import io.github.efrul.ozersheli.designsystem.theme.StylePresets
import io.github.efrul.ozersheli.platform.BatteryStatus
import io.github.efrul.ozersheli.platform.CalendarEntry
import io.github.efrul.ozersheli.platform.HebrewDates
import io.github.efrul.ozersheli.ui.about.Change
import io.github.efrul.ozersheli.ui.automations.AutomationCard
import io.github.efrul.ozersheli.ui.home.DeviceSnapshot
import io.github.efrul.ozersheli.ui.home.HomeActions
import io.github.efrul.ozersheli.ui.home.HomeScreen
import io.github.efrul.ozersheli.ui.home.HomeUiState
import io.github.efrul.ozersheli.ui.home.ZmanChip
import io.github.efrul.ozersheli.ui.home.homeOf
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The dashboard (docs/design/screens.md §1) in light and dark, and in the presets that differ most. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [Shots.SDK], qualifiers = Shots.PHONE, application = Application::class)
class HomeScreenshotTest {
    @get:Rule(order = 0)
    val device = ShotDevice()

    @get:Rule(order = 1)
    val compose = createComposeRule()

    private val words = HebrewDates.DayWords(today = "היום", tomorrow = "מחר", yesterday = "אתמול")

    private val state = HomeUiState.build(
        now = SampleData.now,
        zone = SampleData.zone,
        words = words,
        reminders = SampleData.reminders,
        notes = SampleData.lists.take(1) + SampleData.notes.take(1) + SampleData.lists[1] + SampleData.notes.drop(1),
        noteItems = SampleData.rows,
        device = DeviceSnapshot(
            battery = BatteryStatus(percent = 78, charging = false),
            storageUsedPercent = 62,
            nextAlarm = "06:45",
            nextAlarmAt = SampleData.now.plusDays(1).withHour(6).withMinute(45),
            isDefaultAssistant = true,
        ),
        // The day's next zman at 08:30 in Jerusalem: midday.
        zmanChip = ZmanChip.of(
            HomeZmanChip.NEXT,
            HebrewDates.dayInfo(SampleData.now, SampleData.zone),
            SampleData.now,
            words,
        ) { null },
    ).copy(
        // "גישה מהירה" as on a new install, and "מתאים לעכשיו" without what is in it (U19).
        quick = ActionCatalog.QUICK_DEFAULT.mapNotNull(ActionCatalog::find),
        suggested = SampleData.suggestions.filter { it.id !in ActionCatalog.QUICK_DEFAULT }
            .take(HomeUiState.SUGGESTED_LIMIT),
        // The torch is on: its tile is filled and says so (ADR-0019).
        switches = mapOf(Switch.TORCH to SwitchState(on = true)),
    )

    private val automations = listOf(
        AutomationCard(
            "home",
            "הגעה הביתה",
            "כשמגיעים הביתה",
            "הפעלתי וויי-פיי",
            OzerIcons.Home,
            true,
            "רצה לאחרונה אתמול ב-18:42",
        ),
        AutomationCard(
            "night",
            "כל יום ב-23:00",
            null,
            "נא לא להפריע",
            OzerIcons.Schedule,
            true,
            "רצה לאחרונה אתמול ב-23:00",
        ),
        AutomationCard("charge", "טעינה בלילה", "כשמחברים למטען", "", OzerIcons.Battery, false, "כבויה"),
    )

    private fun home(
        name: String,
        preset: StylePreset,
        dark: Boolean,
        state: HomeUiState = this.state,
        fontScale: Float? = null,
        plusOpen: Boolean = false,
    ) = compose.capture(name, preset = preset, dark = dark, fontScale = fontScale) {
        // As in the app: no chips over the bar, since the suggested actions are the tiles; "+" opens the create menu.
        HomeScreen(
            state = state,
            assistant = AssistantUiState(createOpen = plusOpen),
            level = { 0f },
            actions = HomeActions(),
            onAssistantEvent = {},
            createItems = createMenuItems(LocalContext.current),
        )
    }

    @Test
    fun dynamicLight() = home("home_dynamic_light", StylePresets.Dynamic, dark = false)

    @Test
    fun expressiveLight() = home("home_expressive_light", StylePresets.Expressive, dark = false)

    @Test
    fun expressiveDark() = home("home_expressive_dark", StylePresets.Expressive, dark = true)

    @Test
    fun calmLight() = home("home_calm_light", StylePresets.Calm, dark = false)

    @Test
    fun highContrastLight() = home("home_high_contrast_light", StylePresets.HighContrast, dark = false)

    @Test
    fun highContrastDark() = home("home_high_contrast_dark", StylePresets.HighContrast, dark = true)

    /** "+" open: the create menu over the dimmed dashboard (the sketch's FAB menu), and "+" filled and turned to "×". */
    @Test
    fun plusOpen() = home("home_plus_open", StylePresets.Expressive, dark = false, plusOpen = true)

    /** "הבא בתור" with a meeting from the calendar that starts in 20 minutes, ahead of the reminders. */
    @Test
    fun nextUpCalendar() {
        val start = SampleData.now.withHour(8).withMinute(50)
        val meeting = CalendarEntry(
            title = "ישיבת צוות",
            start = start,
            end = start.plusHours(1),
            eventId = 1,
            beginMillis = start.atZone(SampleData.zone).toInstant().toEpochMilli(),
            endMillis = start.plusHours(1).atZone(SampleData.zone).toInstant().toEpochMilli(),
        )
        val upcoming = HomeUiState.upcoming(
            SampleData.now,
            SampleData.zone,
            words,
            SampleData.reminders,
            alarm = state.device.nextAlarmAt,
            events = listOf(meeting),
        )
        home("home_next_up_calendar", StylePresets.Expressive, dark = false, state = state.copy(upcoming = upcoming))
    }

    /** "נתונים" alone, with a word for a value (the daf) beside numbers, and then its "עריכה" (U20). */
    private fun stats(name: String) {
        val stats = state.copy(
            layout = homeOf(HomeSection.STATS),
            stats = listOf(HomeStat.SCREEN_TIME, HomeStat.MISSED_CALLS, HomeStat.REMINDERS_TODAY, HomeStat.DAF_YOMI),
            dafYomi = "בבא מציעא קי״ט",
            device = state.device.copy(missedCallsToday = 2, screenMinutesToday = 52),
        )
        home(name, StylePresets.Expressive, dark = false, state = stats)
        compose.onNodeWithText("עריכה").performClick()
        compose.captureScreen("${name}_edit")
    }

    @Test
    fun statsTiles() = stats("home_stats")

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneStatsTiles() = stats("home_stats")

    /**
     * "מתאים לעכשיו" and "גישה מהירה" at the top, as in the sketch `home-next`: the torch is on, a filled tile that says
     * "דולק", and Bluetooth, which the app can't switch without root, says "פותח הגדרות" (ADR-0019, U19).
     */
    @Test
    fun switchOn() = home(
        "home_switch_on",
        StylePresets.Expressive,
        dark = false,
        state = state.copy(
            layout = homeOf(HomeSection.SUGGESTED, HomeSection.QUICK, HomeSection.STATS),
            switches = mapOf(
                Switch.TORCH to SwitchState(on = true),
                Switch.BLUETOOTH to SwitchState(on = false, opensSettings = true),
            ),
        ),
    )

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneSwitchOn() = switchOn()

    /** "עריכה" of "גישה מהירה": what is in it, to drag and to take out, and what can be added. */
    @Test
    fun quickPanel() {
        val quick = state.copy(
            layout = homeOf(HomeSection.QUICK),
            quick = state.quick.take(3) + stairs,
            personal = listOf(stairs, Action("my:2", "להתקשר לאמא", "call", ActionDoes.Say("תתקשר לאמא"))),
        )
        compose.setThemed {
            HomeScreen(quick, AssistantUiState(), { 0f }, HomeActions(), onAssistantEvent = {})
        }
        compose.onNodeWithText("עריכה").performClick()
        compose.captureScreen("home_quick_edit")
    }

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneQuickPanel() = quickPanel()

    private val stairs = Action("my:1", "אור למדרגות", "torch", ActionDoes.Toggle(Switch.TORCH, set = true))

    /** "סידור המסך הראשי": a section held long opens it, and is dragged over the others (screens.md §1). */
    @Test
    fun arrange() {
        val order = HomeSection.entries
        compose.setThemed {
            HomeScreen(
                state.copy(layout = HomeLayout(order, hidden = setOf(HomeSection.AUTOMATIONS))),
                AssistantUiState(),
                { 0f },
                HomeActions(),
                onAssistantEvent = {},
            )
        }
        compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange))
            .performScrollToKey("upcoming")
        compose.onNodeWithText("הבא בתור").performTouchInput {
            down(center)
            advanceEventTime(viewConfiguration.longPressTimeoutMillis + 100)
            move()
        }
        compose.waitForIdle()
        repeat(4) {
            compose.onRoot().performTouchInput { moveBy(Offset(0f, 20.dp.toPx())) }
            compose.waitForIdle()
        }
        compose.captureScreen("home_arrange_drag")
        compose.onRoot().performTouchInput { up() }
        compose.captureScreen("home_arrange")
    }

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneArrange() = arrange()

    @Test
    fun welcome() = home("home_welcome", StylePresets.Dynamic, dark = false, state = state.copy(showWelcome = true))

    /** After an update, a notice that names what it brought ("מה חדש"). */
    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneWhatsNew() {
        val changes = listOf("ארכיון ואשפה בפתקים", "אייקונים במסך הבית של הטלפון", "מקומות נוספים").map {
            Change(it, "")
        }
        home("home_whats_new", StylePresets.Dynamic, dark = false, state = state.copy(whatsNew = changes))
        compose.onNodeWithText("ארכיון ואשפה בפתקים, אייקונים במסך הבית של הטלפון, ועוד שינוי אחד.").assertIsDisplayed()
    }

    @Test
    fun largeFont() = home("home_font_130", StylePresets.Expressive, dark = false, fontScale = 1.3f)

    @Test
    @Config(qualifiers = Shots.SMALL_PHONE)
    fun smallPhone() = home("home_small_phone", StylePresets.Expressive, dark = false)

    /** The dashboard on the mini phone: what it opens with, and the sections below the fold. */
    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhone() {
        home("home", StylePresets.Dynamic, dark = false, state = state.copy(automations = automations))
        listOf("notes_and_lists", "automations").forEach { section ->
            compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange))
                .performScrollToKey(section)
            compose.captureRoot("home_$section")
        }
    }

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhonePlusOpen() = home("home_plus_open", StylePresets.Dynamic, dark = false, plusOpen = true)

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneWelcome() = welcome()

    /**
     * "אוטומציות" (the end of the sketch's `home-long.png`), moved up so that it is on the first screen: the
     * badge, and a card for each automation with its switch; the one that is off says so.
     */
    @Test
    fun automations() = home(
        "home_automations",
        StylePresets.Expressive,
        dark = false,
        state = state.copy(
            layout = homeOf(HomeSection.AUTOMATIONS, HomeSection.UPCOMING),
            automations = automations,
        ),
    )

    /** Before the app is the default assistant, the dashboard asks for it first. */
    @Test
    fun notDefaultAssistant() = home(
        "home_not_default_assistant",
        StylePresets.Calm,
        dark = true,
        state = state.copy(device = state.device.copy(isDefaultAssistant = false)),
    )
}

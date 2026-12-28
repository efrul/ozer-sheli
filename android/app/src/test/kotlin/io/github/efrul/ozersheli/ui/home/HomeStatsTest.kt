package io.github.efrul.ozersheli.ui.home

import android.app.Application
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.assist.AssistantUiState
import io.github.efrul.ozersheli.data.model.Reminder
import io.github.efrul.ozersheli.data.prefs.HomeSection
import io.github.efrul.ozersheli.data.prefs.HomeStat
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.designsystem.theme.StylePresets
import io.github.efrul.ozersheli.platform.HebrewDates
import io.github.efrul.ozersheli.screenshots.SampleData
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.LocalDateTime
import java.time.ZoneId

/** "נתונים" (U20): tiles that open their source, and "עריכה" that chooses them. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "he-rIL-ldrtl-w411dp-h891dp-xhdpi", application = Application::class)
class HomeStatsTest {
    @get:Rule
    val compose = createComposeRule()

    private val stats = listOf(HomeStat.BATTERY, HomeStat.MISSED_CALLS, HomeStat.LIST_ITEMS, HomeStat.DAF_YOMI)

    private fun show(state: HomeUiState, actions: HomeActions) = compose.setContent {
        OzerTheme(preset = StylePresets.Expressive, darkTheme = false, dynamicColor = false) {
            HomeScreen(
                state = state,
                assistant = AssistantUiState(),
                level = { 0f },
                actions = actions,
                onAssistantEvent = {},
            )
        }
    }

    @Test
    fun aTileOpensItsSourceAndEditChoosesThem() {
        val opened = mutableListOf<HomeStat>()
        val saved = mutableListOf<List<HomeStat>>()
        show(
            HomeUiState(
                loading = false,
                layout = homeOf(HomeSection.STATS),
                stats = stats,
                openListItems = 7,
                dafYomi = "ערכין כ״ט",
                device = DeviceSnapshot(missedCallsToday = null),
            ),
            HomeActions(onStat = { opened += it }, onSetStats = { saved += it }),
        )
        compose.onNodeWithText("ערכין כ״ט").assertExists()
        compose.onNodeWithText("פריטים ברשימות").performClick()
        compose.onNodeWithText("שיחות שלא נענו").performClick()
        assertEquals(listOf(HomeStat.LIST_ITEMS, HomeStat.MISSED_CALLS), opened)

        compose.onNodeWithText("עריכה").performClick()
        compose.onNodeWithContentDescription("הסרה של הדף היומי").performClick()
        compose.onNodeWithText("אחסון בשימוש").performScrollTo().performClick()
        // Each change is saved at once, and goes on from the one before it.
        assertEquals(
            listOf(
                listOf(HomeStat.BATTERY, HomeStat.MISSED_CALLS, HomeStat.LIST_ITEMS),
                listOf(HomeStat.BATTERY, HomeStat.MISSED_CALLS, HomeStat.LIST_ITEMS, HomeStat.STORAGE),
            ),
            saved,
        )
    }

    @Test
    fun screenTimeIsInMinutesThenInHours() {
        show(
            HomeUiState(
                loading = false,
                layout = homeOf(HomeSection.STATS),
                stats = listOf(HomeStat.SCREEN_TIME, HomeStat.BATTERY, HomeStat.STORAGE, HomeStat.NOTES),
                device = DeviceSnapshot(screenMinutesToday = 134),
            ),
            HomeActions(),
        )
        compose.onNodeWithText("2:14 שע׳").assertExists()
        compose.onNodeWithText("זמן מסך היום").assertExists()
    }

    @Test
    fun remindersTodayCountsOnlyToday() {
        val zone = ZoneId.of("Asia/Jerusalem")
        val now = LocalDateTime.of(2026, 12, 16, 8, 30)
        fun at(time: LocalDateTime, id: Long) =
            Reminder(id = id, text = "תזכורת", triggerAt = time.atZone(zone).toInstant().toEpochMilli(), createdAt = 0)
        val state = HomeUiState.build(
            now = now,
            zone = zone,
            words = HebrewDates.DayWords(today = "היום", tomorrow = "מחר", yesterday = "אתמול"),
            reminders = listOf(at(now.withHour(9), 1), at(now.withHour(21), 2), at(now.plusDays(1), 3)),
            notes = emptyList(),
            device = DeviceSnapshot(),
        )
        assertEquals(2, state.remindersToday)
        assertEquals(3, state.pendingReminders)
    }

    /** A list is a note with rows, and each is counted as what it is. */
    @Test
    fun notesAndOpenItemsAreCountedApart() {
        val state = HomeUiState.build(
            now = SampleData.now,
            zone = SampleData.zone,
            words = HebrewDates.DayWords(today = "היום", tomorrow = "מחר", yesterday = "אתמול"),
            reminders = emptyList(),
            notes = SampleData.notes + SampleData.lists,
            noteItems = SampleData.rows,
            device = DeviceSnapshot(),
        )
        assertEquals(SampleData.notes.size, state.notesCount)
        assertEquals(9, state.openListItems)
    }
}

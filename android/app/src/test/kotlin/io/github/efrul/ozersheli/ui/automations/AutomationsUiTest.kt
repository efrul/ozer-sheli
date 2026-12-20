package io.github.efrul.ozersheli.ui.automations

import android.app.Application
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.data.model.AutomationRunEntry
import io.github.efrul.ozersheli.data.model.SavedAutomation
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** The automation screens' state (docs/design/screens.md §7): cards, an automation's blocks, and runs in words. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class AutomationsUiTest {
    private val zone = ZoneId.of("Asia/Jerusalem")

    /** Sunday 20 December 2026, 10:00 in Jerusalem. */
    private val now = Instant.parse("2026-12-20T08:00:00Z")
    private val today = LocalDate.of(2026, 12, 20)
    private val strings = AutomationStrings()

    private fun at(local: String): Long = LocalDateTime.parse(local).atZone(zone).toInstant().toEpochMilli()

    private fun automation(
        id: String = "a1",
        name: String? = null,
        enabled: Boolean = true,
        lastRunAt: Long? = null,
        nextAt: Long? = null,
        nextText: String? = null,
        nextData: String? = null,
        parts: Boolean = true,
        triggerTool: String? = "trigger.time.at",
    ) = SavedAutomation(
        id = id,
        title = "כל יום ב-07:00, לא בסופי שבוע: תזכורת חדשה: לקנות חלב, ואז הפעלתי את הפנס",
        plan = "{}",
        enabled = enabled,
        lastRunAt = lastRunAt,
        nextAt = nextAt,
        nextText = nextText,
        nextData = nextData,
        createdAt = 0,
        updatedAt = 0,
        whenText = "כל יום ב-07:00".takeIf { parts },
        ifText = "לא בסופי שבוע".takeIf { parts },
        thenText = "תזכורת חדשה: לקנות חלב, ואז הפעלתי את הפנס".takeIf { parts },
        triggerTool = triggerTool.takeIf { parts },
        name = name,
    )

    @Test
    fun aMomentIsSaidAsADayAndATime() {
        fun moment(local: String) = strings.moment(Instant.ofEpochMilli(at(local)), today, zone)
        assertEquals("היום ב-07:00", moment("2026-12-20T07:00"))
        assertEquals("מחר ב-07:00", moment("2026-12-21T07:00"))
        assertEquals("אתמול ב-18:42", moment("2026-12-19T18:42"))
        assertEquals("ביום שישי ב-15:35", moment("2026-12-18T15:35"))
        assertEquals("ביום חמישי ב-09:00", moment("2026-12-24T09:00"))
        assertEquals("ב-12 בדצמבר ב-15:35", moment("2026-12-12T15:35"))
    }

    @Test
    fun aCardWithoutANameLeadsWithWhenItFires() {
        val card = AutomationsUiState.card(automation(lastRunAt = at("2026-12-19T18:42")), now, zone, strings)
        assertEquals("כל יום ב-07:00", card.title)
        assertNull("the title already says when", card.whenText)
        assertEquals("לא בסופי שבוע", card.ifText)
        assertEquals("תזכורת חדשה: לקנות חלב, ואז הפעלתי את הפנס", card.thenText)
        assertEquals("רצה לאחרונה אתמול ב-18:42", card.status)
        assertEquals(OzerIcons.Schedule, card.icon)
    }

    @Test
    fun aNamedCardSaysWhenItFiresUnderItsName() {
        val card = AutomationsUiState.card(automation(name = "בוקר"), now, zone, strings)
        assertEquals("בוקר", card.title)
        assertEquals("כל יום ב-07:00", card.whenText)
    }

    @Test
    fun theStatusSaysOffThenTheLastRunThenTheNextOne() {
        val last = at("2026-12-19T18:42")
        val next = at("2026-12-21T07:00")
        fun status(a: SavedAutomation) = AutomationsUiState.card(a, now, zone, strings).status
        assertEquals("כבויה", status(automation(enabled = false, lastRunAt = last, nextAt = next)))
        assertEquals("רצה לאחרונה אתמול ב-18:42", status(automation(lastRunAt = last, nextAt = next)))
        assertEquals("בפעם הבאה: מחר ב-07:00", status(automation(nextAt = next)))
        assertEquals("עוד לא רצה", status(automation(nextText = "כשמחברים אוזניות")))
    }

    @Test
    fun anAutomationSavedBeforeItsPartsSaysEverythingInItsTitle() {
        val old = automation(parts = false)
        val card = AutomationsUiState.card(old, now, zone, strings)
        assertEquals(old.title, card.title)
        assertEquals("", card.thenText)
        val named = AutomationsUiState.card(old.copy(name = "חלב"), now, zone, strings)
        assertEquals("חלב", named.title)
        assertEquals(old.title, named.thenText)
        assertEquals(OzerIcons.Bolt, named.icon)
    }

    @Test
    fun theDashboardLineSaysWhatTheTitleDoesNot() {
        fun brief(a: SavedAutomation) = AutomationsUiState.card(a, now, zone, strings).brief
        assertEquals("תזכורת חדשה: לקנות חלב, ואז הפעלתי את הפנס", brief(automation()))
        assertEquals("כל יום ב-07:00", brief(automation(name = "בוקר")))
        assertEquals("כבויה", brief(automation(name = "בוקר", enabled = false)))
        assertEquals("עוד לא רצה", brief(automation(parts = false)))
    }

    @Test
    fun theIconFollowsTheTrigger() {
        fun icon(tool: String, data: String? = null) =
            AutomationsUiState.icon(automation(triggerTool = tool, nextData = data))
        assertEquals(OzerIcons.Candle, icon("trigger.zmanim"))
        assertEquals(OzerIcons.Battery, icon("trigger.charging"))
        assertEquals(OzerIcons.Volume, icon("trigger.headphones"))
        assertEquals(OzerIcons.Home, icon("trigger.place.arrive", """{"place":"home"}"""))
        assertEquals(OzerIcons.Work, icon("trigger.place.leave", """{"place":"work"}"""))
        assertEquals(OzerIcons.Bolt, icon("trigger.something.new"))
    }

    @Test
    fun theScreenCountsTheActiveAndTheOffOnes() {
        val state = AutomationsUiState.build(
            listOf(automation("a1"), automation("a2", enabled = false), automation("a3")),
            paused = true,
            now = now,
            zone = zone,
            strings = strings,
        )
        assertEquals(2, state.active)
        assertEquals(1, state.off)
        assertTrue(state.paused)
        assertEquals(listOf("a1", "a2", "a3"), state.cards.map { it.id })
    }

    @Test
    fun anAutomationsPageSplitsItsStepsAndSaysWhatItWaitsFor() {
        val runs = listOf(
            AutomationRunEntry(1, "a1", at("2026-12-20T07:00"), "ran", say = "רשמתי תזכורת"),
            AutomationRunEntry(2, "a1", at("2026-12-19T07:00"), "conditions_not_met", say = " "),
            AutomationRunEntry(3, "a1", at("2026-12-18T07:00"), "failed", error = "Torch unavailable"),
            AutomationRunEntry(4, "a1", at("2026-12-17T07:00"), "manual"),
        )
        val state = AutomationDetailUiState.build(
            automation(lastRunAt = at("2026-12-20T07:00"), nextAt = at("2026-12-21T07:00")),
            runs,
            now,
            zone,
            strings,
        )
        assertEquals(listOf("תזכורת חדשה: לקנות חלב", "הפעלתי את הפנס"), state.steps)
        assertEquals("רצה לאחרונה היום ב-07:00", state.lastRun)
        assertEquals("בפעם הבאה: מחר ב-07:00", state.nextRun)
        assertNull(state.waitsFor)
        assertEquals(listOf(RunTone.RAN, RunTone.SKIPPED, RunTone.FAILED, RunTone.MANUAL), state.runs.map { it.tone })
        assertEquals(listOf("רשמתי תזכורת", null, null, null), state.runs.map { it.said })
        assertEquals("היום ב-07:00", state.runs.first().time)

        val headphones = automation(nextText = "כשמחברים אוזניות")
        val event = AutomationDetailUiState.build(headphones, emptyList(), now, zone, strings)
        assertEquals("כשמחברים אוזניות", event.waitsFor)
        val off = AutomationDetailUiState.build(
            automation(enabled = false, nextAt = at("2026-12-21T07:00"), nextText = "כל יום ב-07:00"),
            emptyList(),
            now,
            zone,
            strings,
        )
        assertNull("an automation that is off does not run next", off.nextRun)
        assertNull(off.waitsFor)
    }

    @Test
    fun aDeletedAutomationIsGone() {
        val state = AutomationDetailUiState.build(null, emptyList(), now, zone, strings)
        assertTrue(state.gone)
    }

    @Test
    fun theLogNamesTheAutomationOfEachRun() {
        val state = AutomationRunsUiState.build(
            runs = listOf(
                AutomationRunEntry(1, "a1", at("2026-12-20T07:00"), "ran"),
                AutomationRunEntry(2, "a2", at("2026-12-20T06:00"), "ran"),
                AutomationRunEntry(3, "gone", at("2026-12-20T05:00"), "ran"),
            ),
            automations = listOf(automation("a1", name = "בוקר"), automation("a2")),
            now = now,
            zone = zone,
            strings = strings,
        )
        assertEquals(listOf("בוקר", "כל יום ב-07:00", null), state.runs.map { it.automation })
    }
}

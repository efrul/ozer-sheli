package io.github.efrul.ozersheli.ui.automations

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.data.model.AutomationRunEntry
import io.github.efrul.ozersheli.data.model.SavedAutomation
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.engine.Plan
import io.github.efrul.ozersheli.engine.PlanCall
import io.github.efrul.ozersheli.engine.PlanJson
import io.github.efrul.ozersheli.engine.PlanKind
import io.github.efrul.ozersheli.engine.PlanStep
import io.github.efrul.ozersheli.platform.Access
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** The automation screens' state (docs/design/screens.md §7): cards, and runs in words. */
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

    private val pieces = AutomationPieces { id, args ->
        ApplicationProvider.getApplicationContext<Application>().getString(id, *args)
    }

    private fun card(automation: SavedAutomation, paused: Boolean = false, allowed: (Access) -> Boolean = { true }) =
        AutomationsUiState.card(automation, paused, now, zone, strings, pieces, allowed)

    /** An automation with a plan: silent mode and a reminder, when [trigger] fires. */
    private fun planned(id: String, trigger: PlanCall, nextAt: Long? = null) = automation(
        id = id,
        nextAt = nextAt,
        triggerTool = trigger.call,
    ).copy(
        plan = PlanJson.encode(
            Plan(
                steps = listOf(
                    PlanStep("s1", "ringer.set", mapOf("mode" to JsonPrimitive("silent"))),
                    PlanStep("s2", "reminders.create", mapOf("text" to JsonPrimitive("לקנות חלב"))),
                ),
                kind = PlanKind.AUTOMATION,
                trigger = trigger,
            ),
        ),
    )

    @Test
    fun aCardWithoutANameLeadsWithWhenItFires() {
        val card = card(automation(lastRunAt = at("2026-12-19T18:42")))
        assertEquals("כל יום ב-07:00", card.title)
        assertNull("the title already says when", card.whenText)
        assertEquals("תזכורת חדשה: לקנות חלב, הפעלתי את הפנס", card.thenText)
        assertEquals("רצה אתמול ב-18:42", card.status)
        assertEquals(OzerIcons.Schedule, card.icon)
    }

    @Test
    fun aNamedCardSaysWhenItFiresUnderItsName() {
        val card = card(automation(name = "בוקר"))
        assertEquals("בוקר", card.title)
        assertEquals("כל יום ב-07:00", card.whenText)
    }

    /** What it will do is said as something to do, from the plan, and not in the words of the engine. */
    @Test
    fun aCardSaysWhatItDoesFromItsPlan() {
        val headphones = PlanCall("trigger.headphones", mapOf("state" to JsonPrimitive("connected")))
        val saved = planned("a1", headphones).copy(whenText = "בכל פעם שמחברים אוזניות")
        val card = card(saved)
        assertEquals("כשמחברים אוזניות", card.title)
        assertEquals("לעבור למצב שקט, תזכורת: לקנות חלב", card.thenText)
        assertEquals(OzerIcons.Headphones, card.icon)
    }

    @Test
    fun aReminderSaysWhenItComes() {
        fun said(time: JsonElement?): String {
            val args = mapOf("text" to JsonPrimitive("לשלם"), "when" to time).filterValues { it != null }
            val step = PlanStep("s1", "reminders.create", args.mapValues { it.value!! })
            return pieces.step(step, "תזכורת חדשה: לשלם, ב-5 בינואר ב-9:00").text
        }
        assertEquals("תזכורת: לשלם", said(null))
        assertEquals("תזכורת: לשלם", said(JsonPrimitive("{now}")))
        val hour = JsonObject(mapOf("said" to JsonPrimitive("בעוד שעה")))
        assertEquals("תזכורת בעוד שעה: לשלם", said(hour))
        assertEquals("תזכורת חדשה: לשלם, ב-5 בינואר ב-9:00", said(JsonPrimitive("2027-01-05T09:00")))
    }

    @Test
    fun aCardSaysWhatItLacks_whileItIsOn() {
        val time = PlanCall("trigger.time.at", mapOf("time" to JsonPrimitive("23:00")))
        val lacks = { access: Access -> access != Access.DO_NOT_DISTURB }
        assertEquals(Access.DO_NOT_DISTURB, card(planned("a1", time), allowed = lacks).missing)
        assertNull(card(planned("a1", time)).missing)
        assertNull("off, it lacks nothing", card(planned("a1", time).copy(enabled = false), allowed = lacks).missing)
        assertEquals("a night hour has a moon", OzerIcons.Moon, card(planned("a1", time)).icon)

        // Its question is a notification: without them it would never run, and nothing would say why.
        val silent = { access: Access -> access != Access.NOTIFICATIONS }
        val ringer = Plan(
            steps = listOf(PlanStep("s1", "ringer.set", mapOf("mode" to JsonPrimitive("silent")))),
            kind = PlanKind.AUTOMATION,
            trigger = time,
        )
        val quiet = planned("a1", time).copy(plan = PlanJson.encode(ringer))
        assertNull(card(quiet, allowed = silent).missing)
        assertEquals(Access.NOTIFICATIONS, card(quiet.copy(askFirst = true), allowed = silent).missing)
    }

    @Test
    fun theStatusSaysOffThenTheNextRunThenTheLastOne() {
        val last = at("2026-12-19T18:42")
        val next = at("2026-12-21T07:00")
        assertEquals("כבויה", card(automation(enabled = false, lastRunAt = last, nextAt = next)).status)
        assertEquals("תרוץ מחר ב-07:00", card(automation(lastRunAt = last, nextAt = next)).status)
        assertEquals("רצה אתמול ב-18:42", card(automation(lastRunAt = last)).status)
        assertEquals("עוד לא רצה", card(automation(nextText = "כשמחברים אוזניות")).status)
        assertEquals(
            "paused, it does not run next",
            "רצה אתמול ב-18:42",
            card(automation(lastRunAt = last, nextAt = next), paused = true).status,
        )
    }

    @Test
    fun anAutomationSavedBeforeItsPartsSaysEverythingInItsTitle() {
        val old = automation(parts = false)
        val card = card(old)
        assertEquals(old.title, card.title)
        assertEquals("", card.thenText)
        val named = card(old.copy(name = "חלב"))
        assertEquals("חלב", named.title)
        assertEquals(old.title, named.thenText)
        assertEquals(OzerIcons.Bolt, named.icon)
    }

    @Test
    fun theDashboardLineSaysWhatTheTitleDoesNot() {
        fun brief(a: SavedAutomation) = card(a).brief
        assertEquals("תזכורת חדשה: לקנות חלב, הפעלתי את הפנס", brief(automation()))
        assertEquals("כל יום ב-07:00", brief(automation(name = "בוקר")))
        assertEquals("כבויה", brief(automation(name = "בוקר", enabled = false)))
        assertEquals("עוד לא רצה", brief(automation(parts = false)))
    }

    @Test
    fun theIconFollowsTheTrigger() {
        fun icon(tool: String, vararg args: Pair<String, String>) =
            AutomationPieces.triggerIcon(PlanCall(tool, args.associate { (k, v) -> k to JsonPrimitive(v) }))
        assertEquals(OzerIcons.Candle, icon("trigger.zmanim", "event" to "candle_lighting"))
        assertEquals(OzerIcons.Sun, icon("trigger.zmanim", "event" to "sunrise"))
        assertEquals(OzerIcons.Charging, icon("trigger.charging"))
        assertEquals(OzerIcons.Headphones, icon("trigger.headphones"))
        assertEquals(OzerIcons.Home, icon("trigger.place.arrive", "place" to "home"))
        assertEquals(OzerIcons.Work, icon("trigger.place.arrive", "place" to "work"))
        assertEquals(OzerIcons.Door, icon("trigger.place.leave", "place" to "work"))
        assertEquals(OzerIcons.Bolt, icon("trigger.something.new"))
    }

    @Test
    fun theOneThatRunsNextStandsOut_unlessAllArePaused() {
        val time = PlanCall("trigger.time.at", mapOf("time" to JsonPrimitive("07:00")))
        val saved = listOf(
            planned("a1", time, nextAt = at("2026-12-22T07:00")),
            planned("a2", time, nextAt = at("2026-12-21T07:00")),
            planned("a3", time, nextAt = at("2026-12-20T12:00")).copy(enabled = false),
        )
        fun state(paused: Boolean) = AutomationsUiState.build(saved, paused, now, zone, strings, pieces)
        assertEquals(listOf(false, true, false), state(paused = false).cards.map { it.next })
        assertEquals(setOf("trigger.time.at"), state(paused = false).triggers)
        assertTrue(state(paused = true).cards.none { it.next })
        assertTrue(state(paused = true).paused)
    }

    /** The user's own commands are a list of their own, called by their words, which nothing pauses. */
    @Test
    fun commandsAreApartFromWhatComesByItself() {
        val said = PlanCall(
            "trigger.said",
            mapOf("phrase" to JsonPrimitive("לילה טוב"), "also" to JsonPrimitive("הולכים לישון")),
        )
        val time = PlanCall("trigger.time.at", mapOf("time" to JsonPrimitive("07:00")))
        val saved = listOf(
            planned("c1", said).copy(lastRunAt = at("2026-12-19T23:10")),
            planned("a1", time, nextAt = at("2026-12-22T07:00")),
        )
        val state = AutomationsUiState.build(saved, paused = true, now, zone, strings, pieces)
        assertEquals(listOf("a1"), state.cards.map { it.id })
        val command = state.commands.single()
        assertEquals("לילה טוב", command.title)
        assertEquals("לעבור למצב שקט, תזכורת: לקנות חלב", command.thenText)
        assertEquals("רצה אתמול ב-23:10", command.status)
        assertEquals(OzerIcons.Voice, command.icon)
        assertFalse(command.next)
        assertEquals(setOf("trigger.said", "trigger.time.at"), state.triggers)
    }

    @Test
    fun aRunSaysHowItEnded() {
        val runs = listOf(
            AutomationRunEntry(1, "a1", at("2026-12-20T07:00"), "ran", say = "רשמתי תזכורת"),
            AutomationRunEntry(2, "a1", at("2026-12-19T07:00"), "conditions_not_met", say = " "),
            AutomationRunEntry(3, "a1", at("2026-12-18T07:00"), "failed", error = "Torch unavailable"),
            AutomationRunEntry(4, "a1", at("2026-12-17T07:00"), "manual"),
        ).map { RunRow.of(it, null, now, zone, strings) }
        assertEquals(listOf(RunTone.RAN, RunTone.SKIPPED, RunTone.FAILED, RunTone.MANUAL), runs.map { it.tone })
        assertEquals(listOf("רשמתי תזכורת", null, null, null), runs.map { it.said })
        assertEquals("היום ב-07:00", runs.first().time)
        assertEquals("07:00", runs.first().hour)
    }

    @Test
    fun theLogGoesByDay_andNamesTheAutomationOfEachRun() {
        val days = RunDay.of(
            runs = listOf(
                AutomationRunEntry(1, "a1", at("2026-12-20T07:00"), "ran"),
                AutomationRunEntry(2, "a2", at("2026-12-20T06:00"), "ran"),
                AutomationRunEntry(3, "gone", at("2026-12-19T05:00"), "ran"),
            ),
            automations = listOf(automation("a1", name = "בוקר"), automation("a2")),
            now = now,
            zone = zone,
            strings = strings,
        )
        assertEquals(listOf("היום", "אתמול"), days.map { it.title })
        assertEquals(listOf("בוקר", "כל יום ב-07:00"), days.first().runs.map { it.automation })
        assertNull(days.last().runs.single().automation)
    }
}

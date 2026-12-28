package io.github.efrul.ozersheli.screenshots

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.builtins.TriggerZmanim
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.engine.AutomationTool
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.CallPreview
import io.github.efrul.ozersheli.engine.ConditionNode
import io.github.efrul.ozersheli.engine.PlanCall
import io.github.efrul.ozersheli.engine.PlanStep
import io.github.efrul.ozersheli.platform.Access
import io.github.efrul.ozersheli.ui.automations.AutomationActions
import io.github.efrul.ozersheli.ui.automations.AutomationCard
import io.github.efrul.ozersheli.ui.automations.AutomationPage
import io.github.efrul.ozersheli.ui.automations.AutomationScreen
import io.github.efrul.ozersheli.ui.automations.AutomationsActions
import io.github.efrul.ozersheli.ui.automations.AutomationsExtras
import io.github.efrul.ozersheli.ui.automations.AutomationsScreen
import io.github.efrul.ozersheli.ui.automations.AutomationsUiState
import io.github.efrul.ozersheli.ui.automations.DoRow
import io.github.efrul.ozersheli.ui.automations.EndRow
import io.github.efrul.ozersheli.ui.automations.IfRow
import io.github.efrul.ozersheli.ui.automations.Piece
import io.github.efrul.ozersheli.ui.automations.RunDay
import io.github.efrul.ozersheli.ui.automations.RunRow
import io.github.efrul.ozersheli.ui.automations.RunTone
import io.github.efrul.ozersheli.ui.automations.WhenRow
import io.github.efrul.ozersheli.ui.common.AddBarUi
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDateTime

/**
 * The automations (docs/design/screens.md §7): the list, paused, empty, what ran lately; and the page of one, with its
 * pickers.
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
            thenText = "להדליק וויפי, תזכורת: לקחת כביסה",
            icon = OzerIcons.Home,
            enabled = true,
            status = "רצה אתמול ב-18:42",
        ),
        AutomationCard(
            id = "night",
            title = "כל יום ב-23:00",
            whenText = null,
            thenText = "בהירות 30%, לכבות בלוטות׳",
            icon = OzerIcons.Moon,
            enabled = true,
            status = "תרוץ היום ב-23:00",
            next = true,
        ),
        AutomationCard(
            id = "shabbat",
            title = "כניסת שבת",
            whenText = "חצי שעה לפני הדלקת הנרות",
            thenText = "תזכורת: לכבות את הדוד, לעבור למצב שקט",
            icon = OzerIcons.Candle,
            enabled = true,
            status = "תרוץ ביום שישי ב-15:35",
            missing = Access.DO_NOT_DISTURB,
        ),
        AutomationCard(
            id = "drive",
            title = "נסיעה",
            whenText = "כשנכנסים לרכב",
            thenText = "להדליק בלוטות׳",
            icon = OzerIcons.Car,
            enabled = false,
            status = "כבויה",
        ),
    )

    private val list = AutomationsUiState(
        cards = cards,
        triggers = setOf("trigger.place.arrive", "trigger.time.at", "trigger.zmanim", "trigger.car"),
        loading = false,
    )

    private val commands = listOf(
        AutomationCard(
            id = "night-said",
            title = "לילה טוב",
            whenText = null,
            thenText = "לעבור למצב שקט, בהירות 10%, לכבות פנס",
            icon = OzerIcons.Voice,
            enabled = true,
            status = "רצה אתמול ב-23:10",
        ),
        AutomationCard(
            id = "leaving",
            title = "אנחנו יוצאים",
            whenText = null,
            thenText = "לכבות וויפי, ניווט לעבודה",
            icon = OzerIcons.Voice,
            enabled = true,
            status = "עוד לא רצה",
        ),
    )

    private val runs = listOf(
        RunRow(1, null, "ran", RunTone.RAN, "אתמול ב-18:42", "18:42", "הדלקתי וויפי. הזכרתי: לקחת כביסה."),
        RunRow(2, null, "conditions_not_met", RunTone.SKIPPED, "ביום שישי ב-13:10", "13:10", null),
        RunRow(3, null, "manual", RunTone.MANUAL, "ביום חמישי ב-20:05", "20:05", null),
        RunRow(4, null, "failed", RunTone.FAILED, "ב-12 בדצמבר ב-18:30", "18:30", null),
    )

    private fun step(id: String, icon: Int, text: String, access: Access? = null) =
        DoRow(PlanStep(id, "x"), Piece(icon, text), missing = access)

    private val page = AutomationPage(
        loading = false,
        saved = true,
        name = "הגעה הביתה",
        status = "רצה אתמול ב-18:42",
        trigger = WhenRow(PlanCall("trigger.place.arrive"), Piece(OzerIcons.Home, "כשמגיעים הביתה")),
        conditions = listOf(
            IfRow(
                ConditionNode.Call(PlanCall("condition.time.between")),
                Piece(OzerIcons.Schedule, "בין 17:00 ל-22:00"),
                holds = false,
                opposite = "לא בין 17:00 ל-22:00",
            ),
        ),
        steps = listOf(
            step("s1", OzerIcons.Wifi, "להדליק וויפי").copy(opensPanel = true),
            step("s2", OzerIcons.DoNotDisturb, "לעבור למצב שקט", Access.DO_NOT_DISTURB),
            step("s3", OzerIcons.Reminder, "תזכורת: לקחת כביסה"),
        ),
        end = EndRow("כשיוצאים מהבית", stays = listOf("תזכורת: לקחת כביסה"), restore = true),
        runs = runs,
        tools = listOf("trigger.time.at", "trigger.zmanim", "trigger.headphones", "trigger.battery.below").map {
            AutomationTool(it, AutomationTool.Kind.TRIGGER, it, null, emptyList(), emptyList())
        },
    )

    /** A command: the ways to say it stand in the place of its name and of "מתי". */
    private val command = AutomationPage(
        loading = false,
        saved = true,
        status = "רצה אתמול ב-23:10",
        trigger = WhenRow(PlanCall("trigger.said"), Piece(OzerIcons.Voice, "")),
        command = true,
        phrases = listOf("לילה טוב", "הולכים לישון"),
        steps = listOf(
            step("s1", OzerIcons.DoNotDisturb, "לעבור למצב שקט"),
            step("s2", OzerIcons.Brightness, "בהירות 10%"),
        ),
        runs = runs.take(2),
    )

    private fun list(name: String, state: AutomationsUiState, dark: Boolean = false) =
        compose.capture(name, dark = dark) { AutomationsScreen(state, AutomationsActions(), AddBarUi(), {}) }

    @Test
    fun automations() = list("automations", list)

    @Test
    fun automationsDark() = list("automations_dark", list, dark = true)

    @Test
    fun automationsPaused() = list("automations_paused", list.copy(paused = true))

    @Test
    fun automationsEmpty() = list("automations_empty", AutomationsUiState(loading = false))

    @Test
    fun automationsWithCommands() = list("automations_commands", list.copy(commands = commands, paused = true))

    /** "+" asks what to put together; each of the two has a page of its own. */
    @Test
    fun plusAsksWhichOfTheTwo() {
        val opened = mutableListOf<String>()
        compose.setThemed {
            AutomationsScreen(
                state = list,
                actions = AutomationsActions(
                    onNew = { opened += "automation" },
                    onNewCommand = { opened += "command" },
                ),
                add = AddBarUi(),
                onAddEvent = {},
            )
        }
        compose.onNodeWithContentDescription("הוספה, צעד אחר צעד").performClick()
        compose.captureScreen("automations_new")
        compose.onNodeWithText("פקודה").performClick()
        compose.onNodeWithContentDescription("הוספה, צעד אחר צעד").performClick()
        compose.onNodeWithText("אוטומציה").performClick()
        assertEquals(listOf("command", "automation"), opened)
    }

    /** "השהיית האוטומציות" and background listening are in the menu, since the settings have no page of automations. */
    @Test
    fun theMenuPausesAll_andOpensBackgroundListening() {
        var paused: Boolean? = null
        var listening: Boolean? = null
        compose.setThemed {
            AutomationsScreen(
                state = list,
                actions = AutomationsActions(onPause = { paused = it }, onListen = { listening = it }),
                add = AddBarUi(),
                onAddEvent = {},
                extras = AutomationsExtras(assistant = true),
            )
        }
        compose.onNodeWithContentDescription("אפשרויות נוספות").performClick()
        compose.onNodeWithText("השהיית האוטומציות").performClick()
        assertEquals(true, paused)
        compose.onNodeWithContentDescription("אפשרויות נוספות").performClick()
        compose.onNodeWithText("האזנה ברקע").performClick()
        compose.captureScreen("automations_listening")
        compose.onNodeWithText("להאזין לטלפון גם כשהאפליקציה סגורה").performClick()
        assertEquals(true, listening)
    }

    @Test
    fun automationRuns() {
        val names = listOf("הגעה הביתה", "כל יום ב-23:00")
        val named = runs.mapIndexed { i, run -> run.copy(automation = names[i % 2]) }
        val days = listOf(RunDay("אתמול", named.take(2)), RunDay("ביום חמישי", named.drop(2)))
        compose.setThemed {
            AutomationsScreen(list, AutomationsActions(), AddBarUi(), {}, extras = AutomationsExtras(history = days))
        }
        compose.onNodeWithContentDescription("מה רץ לאחרונה").performClick()
        compose.captureScreen("automation_runs")
    }

    @Test
    fun automation() = compose.capture("automation") { AutomationScreen(page, page.name, AutomationActions()) }

    @Test
    fun automationNew() = compose.capture("automation_new") {
        AutomationScreen(AutomationPage(loading = false), "", AutomationActions())
    }

    @Test
    fun command() = compose.capture("command") {
        AutomationScreen(command, "", AutomationActions(), ways = command.phrases + "")
    }

    /** One that was said and not understood to its end: what was not is there to be said another way. */
    @Test
    fun commandNotUnderstood() {
        val said = mutableListOf<String>()
        val new = AutomationPage(
            loading = false,
            trigger = command.trigger,
            command = true,
            note = "„לילה” היא כבר בקשה: לעבור למצב לילה. הפקודה תבוא במקומה",
            unclear = "תבשלו לי מרק",
        )
        compose.setThemed {
            AutomationScreen(
                new,
                "",
                AutomationActions(onWords = { _, words -> said.add(words).let { false } }),
                ways = listOf("לילה", ""),
            )
        }
        compose.captureRoot("command_unclear")
        compose.onNodeWithText("לא הבנתי: „תבשלו לי מרק”").performScrollTo().performClick()
        compose.onNodeWithText("תבשלו לי מרק").assertIsDisplayed()
        compose.captureScreen("command_unclear_do")
        compose.onNodeWithContentDescription("הוספה").performClick()
        assertEquals(listOf("תבשלו לי מרק"), said)
    }

    /** "מתי?": the tiles, and a time with its days, which says when it comes. */
    @Test
    fun automationWhen() {
        val picked = mutableListOf<PlanCall>()
        compose.setThemed {
            AutomationScreen(
                // Without its steps: the missing access of one has an "אישור" of its own.
                page.copy(trigger = null, steps = emptyList()),
                page.name,
                AutomationActions(
                    onTrigger = { picked += it },
                    preview = {
                        CallPreview(ok = true, data = mapOf("text" to "כל יום ב-07:00", "nextText" to "מחר ב-07:00"))
                    },
                ),
            )
        }
        compose.onNodeWithText("זמן, מקום או חיבור").performClick()
        compose.captureScreen("automation_when")
        compose.onNodeWithText("שעה קבועה").performClick()
        compose.onNodeWithContentDescription("יום שבת").performClick()
        compose.captureScreen("automation_when_time")
        compose.onNodeWithText("אישור").performClick()
        val call = picked.single()
        assertEquals("trigger.time.at", call.call)
        assertEquals("[1,2,3,4,5,6]", call.args["days"].toString())
    }

    /** By one of the day's times: all of them, with the hour of each, then a ready while before it, or any other. */
    @Test
    fun automationWhenZman() {
        val picked = mutableListOf<PlanCall>()
        compose.setThemed {
            AutomationScreen(
                page.copy(trigger = null, steps = emptyList()),
                page.name,
                AutomationActions(
                    onTrigger = { picked += it },
                    preview = { call -> zmanPreview(call) },
                ),
            )
        }
        compose.onNodeWithText("זמן, מקום או חיבור").performClick()
        compose.onNodeWithText("זמני היום").performClick()
        compose.captureScreen("automation_when_zmanim")
        compose.onNodeWithText("הדלקת נרות").performClick()
        compose.onNodeWithText("זמן אחר…").performClick()
        compose.captureScreen("automation_when_other")
        compose.onNodeWithText("45").performTextReplacement("40")
        compose.onAllNodesWithText("אישור").onLast().performClick()
        // The chosen time takes the place of "זמן אחר…", and opens it again.
        compose.onNodeWithText("40 דקות לפני").assertIsSelected().performClick()
        compose.onNodeWithText("40").performTextReplacement("25")
        compose.onNodeWithText("שעות").performClick()
        compose.onNodeWithText("אפשר עד 24 שעות.").assertIsDisplayed()
        compose.onAllNodesWithText("אישור").onLast().assertIsNotEnabled()
        compose.captureScreen("automation_when_too_far")
        compose.onNodeWithText("25").performTextReplacement("2")
        compose.onNodeWithText("אחרי").performClick()
        compose.onAllNodesWithText("אישור").onLast().performClick()
        compose.onNodeWithText("שעתיים אחרי").assertIsSelected()
        compose.captureScreen("automation_when_zman")
        compose.onNodeWithText("אישור").performClick()
        val call = picked.single()
        assertEquals("trigger.zmanim", call.call)
        assertEquals(mapOf("event" to "candle_lighting", "after" to "7200"), call.args.mapValues { it.value.text() })
    }

    /** As the engine answers: the trigger itself says when it comes. */
    private suspend fun zmanPreview(call: PlanCall): CallPreview {
        val args = call.args.mapValues { (_, value) -> value.text() }
        val result = TriggerZmanim().invoke(args, BuiltinContext(LocalDateTime.of(2026, 12, 22, 10, 0)))
        return CallPreview(result.ok, result.data)
    }

    /** One that was saved, or said: its time is on the form, also when it is not one of the ready ones. */
    @Test
    fun aSavedTimeAfterAZmanIsOnTheForm() {
        val saved = PlanCall(
            "trigger.zmanim",
            mapOf(
                "event" to JsonPrimitive("havdalah"),
                "after" to JsonPrimitive("PT20M"),
                "days" to JsonArray(listOf(JsonPrimitive(7))),
            ),
        )
        val picked = mutableListOf<PlanCall>()
        compose.setThemed {
            AutomationScreen(
                page.copy(trigger = page.trigger?.copy(call = saved), steps = emptyList()),
                page.name,
                AutomationActions(onTrigger = { picked += it }, preview = { CallPreview(ok = true) }),
            )
        }
        compose.onNodeWithText(page.trigger!!.piece.text).performClick()
        compose.onNodeWithText("20 דקות אחרי").assertIsSelected()
        compose.onNodeWithText("שעה לפני").performClick()
        // "חזרה" is to all the times, and another one keeps how long before it.
        compose.onAllNodesWithContentDescription("חזרה").onLast().performClick()
        compose.onNodeWithText("צאת שבת או חג").assertIsDisplayed().performClick()
        compose.onNodeWithText("שעה לפני").performClick()
        // An hour is opened as minutes, to be changed a little.
        compose.onNodeWithText("זמן אחר…").performClick()
        compose.onNodeWithText("60").assertIsDisplayed()
        compose.onNodeWithText("ביטול").performClick()
        compose.onNodeWithText("אישור").performClick()
        assertEquals(
            mapOf("event" to "havdalah", "before" to "3600", "days" to "[7]"),
            picked.single().args.mapValues { it.value.text() },
        )
    }

    private fun JsonElement.text() = (this as? JsonPrimitive)?.content ?: toString()

    /** Leaving with changes asks; "שמירה" takes the place of "הרצה עכשיו" as soon as there is one. */
    @Test
    fun leavingAChangedAutomationAsks() {
        val done = mutableListOf<String>()
        compose.setThemed {
            AutomationScreen(
                page.copy(changed = true),
                page.name,
                AutomationActions(onBack = { done += "back" }, onSave = { done += "save $it" }),
            )
        }
        assertTrue(compose.onAllNodesWithText("הרצה עכשיו").fetchSemanticsNodes().isEmpty())
        compose.onNodeWithContentDescription("חזרה").performClick()
        compose.onNodeWithText("לשמור את השינויים?").assertIsDisplayed()
        compose.onNodeWithText("לא לשמור").performClick()
        assertEquals(listOf("back"), done)
    }

    // The same, on the mini phone.

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneAutomations() = automations()

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneAutomation() {
        automation()
        compose.onNodeWithText("להחזיר למה שהיה").performScrollTo()
        compose.captureRoot("automation_end")
    }

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneAutomationWhen() = automationWhen()

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneAutomationWhenZman() = automationWhenZman()

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneAutomationRuns() = automationRuns()

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneAutomationsWithCommands() = automationsWithCommands()

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhonePlus() = plusAsksWhichOfTheTwo()

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneCommand() = command()

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneCommandNotUnderstood() = commandNotUnderstood()

    /** A step was removed: it can come back, and the rest can be tried before it is saved. */
    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneStepRemoved() {
        val now = command.copy(steps = command.steps.drop(1), changed = true)
        compose.setThemed {
            AutomationScreen(
                now.copy(removed = command.steps.first().piece.text),
                "",
                AutomationActions(),
                ways = command.phrases + "",
            )
        }
        compose.captureRoot("command_step_removed")
    }
}

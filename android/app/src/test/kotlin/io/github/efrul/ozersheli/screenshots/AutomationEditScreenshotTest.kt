package io.github.efrul.ozersheli.screenshots

import android.app.Application
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.data.model.SavedAutomation
import io.github.efrul.ozersheli.engine.AutomationEnd
import io.github.efrul.ozersheli.engine.AutomationParam
import io.github.efrul.ozersheli.engine.AutomationTool
import io.github.efrul.ozersheli.engine.PlanStep
import io.github.efrul.ozersheli.ui.automations.AutomationDraft
import io.github.efrul.ozersheli.ui.automations.AutomationEditActions
import io.github.efrul.ozersheli.ui.automations.AutomationEditScreen
import io.github.efrul.ozersheli.ui.automations.ChosenCondition
import io.github.efrul.ozersheli.ui.automations.ChosenTrigger
import io.github.efrul.ozersheli.ui.automations.DraftStep
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The manual automation editor (U18, sketches `auto-when` and `auto-then`): headphones that connect turn on the torch
 * and quiet mode; and "מה מפעיל?" with a trigger of each group.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [Shots.SDK], qualifiers = Shots.PHONE, application = Application::class)
class AutomationEditScreenshotTest {
    @get:Rule(order = 0)
    val device = ShotDevice()

    @get:Rule(order = 1)
    val compose = createComposeRule()

    private fun tool(id: String, name: String, vararg tags: String, params: List<AutomationParam> = emptyList()) =
        AutomationTool(id, AutomationTool.Kind.TRIGGER, name, null, tags.toList(), params)

    private val state = AutomationParam(
        "state",
        "enum",
        required = false,
        ask = null,
        suggest = emptyList(),
        choices = listOf(AutomationParam.Choice("connected", "מחבר"), AutomationParam.Choice("disconnected", "מנתק")),
    )

    private val headphones =
        tool("trigger.headphones", "כשמחברים או מנתקים אוזניות", "headphones", params = listOf(state))

    private val triggers = listOf(
        tool("trigger.time.at", "בשעה מסוימת", "time"),
        tool("trigger.zmanim", "בזמן מזמני היום", "shabbat"),
        tool("trigger.place.arrive", "כשמגיעים הביתה או לעבודה", "place"),
        tool("trigger.place.leave", "כשיוצאים מהבית או מהעבודה", "place"),
        headphones,
        tool("trigger.car", "כשנכנסים לרכב או יוצאים ממנו", "car"),
        tool("trigger.battery.below", "כשהסוללה יורדת", "battery"),
        tool("trigger.battery.full", "כשהסוללה מתמלאת", "battery"),
    )

    private val draft = AutomationDraft(
        triggers = triggers,
        trigger = ChosenTrigger(headphones, mapOf("state" to JsonPrimitive("connected")), "כשמחברים אוזניות"),
        choiceTexts = mapOf("connected" to "כשמחברים אוזניות", "disconnected" to "כשמנתקים אוזניות"),
        conditionTools = listOf(
            AutomationTool(
                "condition.charging",
                AutomationTool.Kind.CONDITION,
                "בזמן טעינה",
                null,
                emptyList(),
                emptyList(),
            ),
        ),
        conditions = listOf(
            ChosenCondition(
                AutomationTool(
                    "condition.time.between",
                    AutomationTool.Kind.CONDITION,
                    "בין שעות",
                    null,
                    emptyList(),
                    emptyList(),
                ),
                text = "בלילה",
                holds = false,
                checked = true,
            ),
        ),
        end = AutomationEnd(
            "כשמנתקים אוזניות",
            emptyMap(),
            restorable = listOf("s1", "s2"),
            notRestorable = emptyList(),
        ),
        onEnd = SavedAutomation.END_RESTORE,
        steps = listOf(
            DraftStep(PlanStep("s1", "torch.set"), "פנס: הדלקה"),
            DraftStep(PlanStep("s2", "dnd.set"), "מצב שקט (תדליק)"),
        ),
    )

    @Test
    fun editor() = compose.capture("automation_edit") { AutomationEditScreen(draft, AutomationEditActions()) }

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneEditor() {
        editor()
        // "בסיום" (U42), below the fold on this phone.
        compose.onNodeWithText("יחזרו למה שהיו", substring = true).performScrollTo()
        compose.captureRoot("automation_edit_end")
    }

    @Test
    fun whatTriggers() {
        compose.setThemed { AutomationEditScreen(AutomationDraft(triggers = triggers), AutomationEditActions()) }
        compose.onNodeWithText("בחירת מה מפעיל").performClick()
        compose.captureScreen("automation_edit_when")
    }

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneWhatTriggers() = whatTriggers()
}

package io.github.efrul.ozersheli.ui.automations

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.engine.AutomationTool
import io.github.efrul.ozersheli.engine.CallPreview
import io.github.efrul.ozersheli.engine.PlanCall
import io.github.efrul.ozersheli.screenshots.Shots
import io.github.efrul.ozersheli.screenshots.setThemed
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * A picker that is opened right after the app started, before the packs were read (seen on a slow phone: the page has its
 * words at once, and "מתי?" came up empty and stayed on the tiles, also for a time that was already chosen).
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [Shots.SDK], qualifiers = Shots.MINI_PHONE, application = Application::class)
class AutomationPickersTest {
    @get:Rule
    val compose = createComposeRule()

    private val loaded = listOf("trigger.time.at", "trigger.zmanim", "trigger.headphones", "trigger.charging").map {
        AutomationTool(
            it,
            AutomationTool.Kind.TRIGGER,
            name = it,
            icon = null,
            tags = emptyList(),
            params = emptyList(),
        )
    }
    private val beforeCandles = PlanCall(
        "trigger.zmanim",
        mapOf("event" to JsonPrimitive("candle_lighting"), "before" to JsonPrimitive(3_600)),
    )

    private var tools by mutableStateOf<List<AutomationTool>?>(null)
    private var picked: PlanCall? = null

    private fun open(current: PlanCall?) = compose.setThemed {
        WhenPanel(
            tools = tools,
            current = current,
            preview = { CallPreview(ok = true, data = mapOf("text" to "שעה לפני הדלקת הנרות")) },
            onPick = { picked = it },
            onDismiss = {},
        )
    }

    private fun waiting() = compose.onNode(hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate))

    @Test
    fun thePanelSaysThatTheTilesAreOnTheirWay() {
        open(current = null)
        compose.mainClock.advanceTimeBy(1_000)
        compose.onNodeWithText("מתי?").assertIsDisplayed()
        waiting().assertIsDisplayed()
        tools = loaded
        waiting().assertDoesNotExist()
        listOf("שעה קבועה", "זמני היום", "אוזניות", "מטען").forEach { compose.onNodeWithText(it).assertIsDisplayed() }
    }

    @Test
    fun theOneBeingChangedOpensOnceTheTilesAreThere() {
        open(current = beforeCandles)
        compose.mainClock.advanceTimeBy(1_000)
        waiting().assertIsDisplayed()
        tools = loaded
        compose.onNodeWithText("הדלקת נרות").assertIsDisplayed()
        compose.onNodeWithText("שעה לפני").assertIsSelected()
        compose.onNodeWithText("חצי שעה לפני").performClick()
        compose.onNodeWithText("אישור").performClick()
        assertEquals(beforeCandles.args + ("before" to JsonPrimitive(1_800)), picked?.args)
    }
}

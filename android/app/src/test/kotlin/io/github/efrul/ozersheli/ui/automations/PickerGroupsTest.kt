package io.github.efrul.ozersheli.ui.automations

import android.app.Application
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.PlainApp
import io.github.efrul.ozersheli.data.action.Action
import io.github.efrul.ozersheli.data.action.ActionDoes
import io.github.efrul.ozersheli.data.db.OzerDatabase
import io.github.efrul.ozersheli.engine.PlanCall
import io.github.efrul.ozersheli.screenshots.ShotDevice
import io.github.efrul.ozersheli.screenshots.Shots
import io.github.efrul.ozersheli.screenshots.WidgetShots
import io.github.efrul.ozersheli.screenshots.captureScreen
import io.github.efrul.ozersheli.screenshots.setThemed
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** "מתי?" and "רק אם" with every trigger and condition of the app's packs, in their groups. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [Shots.SDK], qualifiers = Shots.PHONE, application = PlainApp::class)
class PickerGroupsTest {
    @get:Rule(order = 0)
    val device = ShotDevice()

    @get:Rule(order = 1)
    val compose = createComposeRule()

    private val tools = runBlocking {
        AppGraph(ApplicationProvider.getApplicationContext<Application>(), WidgetShots.clock, OzerDatabase::inMemory)
            .engine.automationTools()
    }

    @Test
    fun whenItHappens() {
        compose.setThemed { WhenPanel(tools, current = null, preview = { null }, onPick = {}, onDismiss = {}) }
        compose.captureScreen("automation_when_all")
        end()
        compose.onNodeWithText("התקנת אפליקציה").assertExists()
        compose.captureScreen("automation_when_all_end")
    }

    @Test
    fun onlyIf() {
        compose.setThemed { IfPanel(tools, current = null, preview = { null }, onPick = {}, onDismiss = {}) }
        compose.captureScreen("automation_if_all")
    }

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun onlyIf_onTheMiniPhone() = onlyIf()

    /** The user's own actions are the last ones, each with its icon. */
    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun whatToDo_andThePersonalActions() {
        val mine = listOf(
            Action("a1", "יוצאים מהבית", "navigation", ActionDoes.Say("")),
            Action("a2", "לילה טוב", "alarms", ActionDoes.Say("")),
        )
        compose.setThemed {
            DoPanel(onPick = {
            }, onWords = { false }, onDismiss = {}, trigger = PlanCall("trigger.message"), mine = mine)
        }
        end()
        compose.onNodeWithText("הפעולות שלי").assertExists()
        compose.captureScreen("automation_do_mine")
    }

    private fun end() = compose.onNode(hasScrollAction())
        .performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 10_000f) }
}

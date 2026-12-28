package io.github.efrul.ozersheli.ui.automations

import android.app.Application
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.assist.newAssistantController
import io.github.efrul.ozersheli.data.action.ActionDoes
import io.github.efrul.ozersheli.data.db.OzerDatabase
import io.github.efrul.ozersheli.engine.PlanJson
import io.github.efrul.ozersheli.screenshots.Shots
import io.github.efrul.ozersheli.screenshots.WidgetShots
import io.github.efrul.ozersheli.screenshots.setThemed
import io.github.efrul.ozersheli.ui.navigation.ActionEditRoute
import io.github.efrul.ozersheli.ui.navigation.AutomationEditRoute
import io.github.efrul.ozersheli.ui.navigation.OzerNavHost
import io.github.efrul.ozersheli.ui.navigation.ScreenLinks
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * An automation from its empty page to what it did, only by touch, in the app with its own packs, engine and data:
 * the other tests of these screens check the page, the pickers and the engine each by itself.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [Shots.SDK], qualifiers = Shots.PHONE, application = Application::class)
class AutomationFlowTest {
    @get:Rule
    val compose = createComposeRule()

    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val graph = AppGraph(app, WidgetShots.clock, OzerDatabase::inMemory)
    private val scope = CoroutineScope(Dispatchers.Main)
    private val links = ScreenLinks()

    @After
    fun close() {
        scope.cancel()
        graph.appScope.cancel()
    }

    private fun open(route: Any) = compose.setThemed {
        OzerNavHost(
            graph,
            graph.newAssistantController(app, scope, withSpeech = false),
            links.apply { open(route) },
        )
    }

    private fun waitFor(text: String) = compose.waitUntil("\"$text\" is on the screen", WAIT_MS) {
        compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()
    }

    /** Taps what says [text], the one on top where a sheet covers another. */
    private fun tap(text: String) {
        waitFor(text)
        compose.onAllNodes(hasText(text)).onLast().performClick()
        compose.waitForIdle()
    }

    private fun write(field: String, text: String) {
        compose.waitUntil(WAIT_MS) {
            compose.onAllNodes(hasContentDescription(field)).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onAllNodes(hasContentDescription(field)).onLast().performTextReplacement(text)
    }

    private fun notes() = runBlocking { graph.notes.notes.first() }.map { "${it.title} ${it.body}".trim() }

    @Test
    fun `an automation is built by touch, saved and run`() {
        open(AutomationEditRoute())
        waitFor("זמן, מקום או חיבור")
        compose.onNode(hasText("שמירה")).assertIsNotEnabled()
        tap("זמן, מקום או חיבור")
        tap("מטען")
        tap("מחברים")
        waitFor("כשמחברים את הטלפון לטעינה")
        tap("פעולה")
        tap("פתק")
        write("מה לרשום?", "מחר בשמונה לחניה 14")
        tap("אישור")
        waitFor("פתק: מחר בשמונה לחניה 14")
        tap("תנאי")
        tap("בין שעות")
        tap("אישור")
        compose.waitUntil(WAIT_MS) {
            compose.onAllNodes(hasText("בין", substring = true)).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNode(hasText("שמירה")).assertIsEnabled()
        tap("שמירה")
        compose.waitUntil(WAIT_MS) { runBlocking { graph.automations.all() }.isNotEmpty() }

        val saved = runBlocking { graph.automations.all() }.single()
        val plan = PlanJson.parse(saved.plan)
        assertEquals("trigger.charging", plan.trigger?.call)
        assertEquals(listOf("notes.create"), plan.steps.map { it.call })
        assertEquals(emptyList<String>(), notes())

        // Back on the list, its card leads to its page, and there it is run once, whatever its condition says.
        compose.waitUntil("the page is closed", WAIT_MS) {
            compose.onAllNodes(hasText("שמירה")).fetchSemanticsNodes().isEmpty()
        }
        tap("כשמחברים את הטלפון לטעינה")
        tap("הרצה עכשיו")
        compose.waitUntil(WAIT_MS) { notes().isNotEmpty() }
        assertEquals("the words of a note are not read as a time", listOf("מחר בשמונה לחניה 14"), notes())
    }

    /** The steps of an action are kept in their order, and "להפעיל לבד" makes an automation of them. */
    @Test
    fun `an action with steps is built by touch, and then runs by itself`() {
        open(ActionEditRoute())
        tap("פעולה")
        tap("פתק")
        write("מה לרשום?", "יצאתי")
        tap("אישור")
        waitFor("פתק: יצאתי")
        tap("פעולה")
        tap("טיימר")
        tap("5 דקות")
        waitFor("טיימר: 5 דקות")
        tap("פעולה")
        tap("שיחה")
        write("למי להתקשר?", "סבתא")
        tap("אישור")
        waitFor("להתקשר לסבתא")
        tap("שמירה")
        compose.waitUntil(WAIT_MS) { runBlocking { graph.personalActions.all() }.isNotEmpty() }
        val action = runBlocking { graph.personalActions.all() }.single()
        val steps = PlanJson.parse((action.does as ActionDoes.RunPlan).plan).steps
        assertEquals(listOf("notes.create", "timer.set", "phone.call"), steps.map { it.call })

        compose.runOnUiThread { links.open(ActionEditRoute(action.id)) }
        compose.waitUntil(WAIT_MS) {
            compose.onAllNodes(hasContentDescription("אפשרויות נוספות")).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNode(hasContentDescription("אפשרויות נוספות")).performClick()
        tap("להפעיל לבד")
        tap("זמן, מקום או חיבור")
        tap("אוזניות")
        tap("מחברים")
        waitFor("כשמחברים אוזניות")
        listOf("פתק: יצאתי", "טיימר: 5 דקות", "להתקשר לסבתא").forEach(::waitFor)
        tap("שמירה")
        compose.waitUntil(WAIT_MS) { runBlocking { graph.automations.all() }.isNotEmpty() }
        val plan = PlanJson.parse(runBlocking { graph.automations.all() }.single().plan)
        assertEquals("trigger.headphones", plan.trigger?.call)
        assertEquals(steps.map { it.call to it.args }, plan.steps.map { it.call to it.args })
    }

    private companion object {
        const val WAIT_MS = 15_000L
    }
}

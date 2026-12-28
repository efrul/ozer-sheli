package io.github.efrul.ozersheli.ui.automations

import android.app.Application
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.PlainApp
import io.github.efrul.ozersheli.assist.newAssistantController
import io.github.efrul.ozersheli.data.action.Action
import io.github.efrul.ozersheli.data.action.ActionDoes
import io.github.efrul.ozersheli.data.db.OzerDatabase
import io.github.efrul.ozersheli.engine.Plan
import io.github.efrul.ozersheli.engine.PlanJson
import io.github.efrul.ozersheli.engine.PlanStep
import io.github.efrul.ozersheli.screenshots.Shots
import io.github.efrul.ozersheli.screenshots.WidgetShots
import io.github.efrul.ozersheli.screenshots.setThemed
import io.github.efrul.ozersheli.ui.navigation.ActionEditRoute
import io.github.efrul.ozersheli.ui.navigation.AutomationEditRoute
import io.github.efrul.ozersheli.ui.navigation.HomeRoute
import io.github.efrul.ozersheli.ui.navigation.OzerNavHost
import io.github.efrul.ozersheli.ui.navigation.ScreenLinks
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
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
@Config(sdk = [Shots.SDK], qualifiers = Shots.PHONE, application = PlainApp::class)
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

    private val assistant by lazy { graph.newAssistantController(app, scope, withSpeech = false) }

    private fun open(route: Any) = compose.setThemed {
        OzerNavHost(graph, assistant, links.apply { open(route) })
    }

    private fun waitFor(text: String) = compose.waitUntil("\"$text\" is on the screen", WAIT_MS) {
        compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()
    }

    /** Taps what says [text] once it can be, also below the fold: the one on top where a sheet covers another. */
    private fun tap(text: String) {
        val button = hasText(text) and hasClickAction() and isEnabled()
        compose.waitUntil("\"$text\" can be tapped", WAIT_MS) {
            compose.onAllNodes(button).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onAllNodes(button).onLast().performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
    }

    private fun write(field: String, text: String) {
        compose.waitUntil(WAIT_MS) {
            compose.onAllNodes(hasContentDescription(field)).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onAllNodes(hasContentDescription(field)).onLast().performTextReplacement(text)
    }

    /** Waits until [done], and lets the main thread go on meanwhile: what is saved from a page comes back to it. */
    private fun until(what: String, done: suspend () -> Boolean) = compose.waitUntil(what, WAIT_MS) {
        compose.waitForIdle()
        runBlocking { done() }
    }

    /** The one that [all] has, once it was saved. */
    private fun <T> saved(all: suspend () -> List<T>): T {
        until("it is saved") { all().isNotEmpty() }
        return runBlocking { all() }.single()
    }

    private suspend fun notes() = graph.notes.notes.first().map { "${it.title} ${it.body}".trim() }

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

        val saved = saved { graph.automations.all() }
        val plan = PlanJson.parse(saved.plan)
        assertEquals("trigger.charging", plan.trigger?.call)
        assertEquals(listOf("notes.create"), plan.steps.map { it.call })
        assertEquals(emptyList<String>(), runBlocking { notes() })

        // Back on the list, its card leads to its page, and there it is run once, whatever its condition says.
        compose.waitUntil("the page is closed", WAIT_MS) {
            compose.onAllNodes(hasText("שמירה")).fetchSemanticsNodes().isEmpty()
        }
        tap("כשמחברים את הטלפון לטעינה")
        tap("הרצה עכשיו")
        until("the note is written") { notes().isNotEmpty() }
        assertEquals(
            "the words of a note are not read as a time",
            listOf("מחר בשמונה לחניה 14"),
            runBlocking {
                notes()
            },
        )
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
        tap("אישור")
        waitFor("טיימר: 5 דקות")
        tap("פעולה")
        tap("שיחה")
        write("למי להתקשר?", "סבתא")
        tap("אישור")
        waitFor("להתקשר לסבתא")
        tap("שמירה")
        val action = saved { graph.personalActions.all() }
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
        val plan = PlanJson.parse(saved { graph.automations.all() }.plan)
        assertEquals("trigger.headphones", plan.trigger?.call)
        assertEquals(steps.map { it.call to it.args }, plan.steps.map { it.call to it.args })
    }

    /** "הפעולות שלי" in "מה לעשות?": a tap adds the steps of one, among the others and with ids of their own. */
    @Test
    fun `an automation does what a personal action does`() {
        val steps = listOf("בוקר טוב", "לילה טוב").mapIndexed { i, text ->
            PlanStep("s${i + 1}", "notes.create", mapOf("text" to JsonPrimitive(text)))
        }
        runBlocking {
            val action = Action("", "שני פתקים", "notes", ActionDoes.RunPlan(PlanJson.encode(Plan(steps))))
            graph.personalActions.save(action)
            // One that asks each time has nobody to ask.
            val asks = PlanStep("s1", "notes.create", emptyMap())
            graph.personalActions.save(
                Action("", "פתק חדש שלי", "notes", ActionDoes.RunPlan(PlanJson.encode(Plan(listOf(asks))))),
            )
        }
        open(AutomationEditRoute())
        tap("פעולה")
        tap("עוצמה")
        tap("70%")
        tap("אישור")
        waitFor("עוצמה 70%")
        tap("פעולה")
        waitFor("שני פתקים")
        compose.onAllNodes(hasText("פתק חדש שלי")).assertCountEquals(0)
        tap("שני פתקים")
        waitFor("פתק: לילה טוב")
        tap("זמן, מקום או חיבור")
        tap("אוזניות")
        tap("מחברים")
        tap("שמירה")
        val plan = PlanJson.parse(saved { graph.automations.all() }.plan)
        assertEquals(listOf("volume.set", "notes.create", "notes.create"), plan.steps.map { it.call })
        assertEquals(listOf("s1", "s2", "s3"), plan.steps.map { it.id })
    }

    /** "עריכה" on "לשמור אוטומציה?" opens what was understood. */
    @Test
    fun `an automation that was asked for is changed before it is saved`() {
        open(HomeRoute)
        compose.waitForIdle()
        compose.runOnUiThread { assistant.submitText("כשמחברים אוזניות תדליק את הפנס ואז תרשום פתק אוזניות") }
        waitFor("אישור")
        tap("עריכה")
        waitFor("כשמחברים אוזניות")
        waitFor("פתק: אוזניות")
        assertEquals(emptyList<Any>(), runBlocking { graph.automations.all() })
        tap("פעולה")
        tap("עוצמה")
        tap("40%")
        tap("אישור")
        waitFor("עוצמה 40%")
        tap("שמירה")
        val plan = PlanJson.parse(saved { graph.automations.all() }.plan)
        assertEquals(listOf("torch.set", "notes.create", "volume.set"), plan.steps.map { it.call })
    }

    /** What was removed comes back with "ביטול", and "ניסיון" does the steps without saving anything. */
    @Test
    fun `a step is put back, and all of them are tried before the page is saved`() {
        open(AutomationEditRoute())
        for (text in listOf("ראשון", "שני")) {
            tap("פעולה")
            tap("פתק")
            write("מה לרשום?", text)
            tap("אישור")
            waitFor("פתק: $text")
        }
        compose.onNode(hasContentDescription("הסרה: פתק: ראשון")).performClick()
        waitFor("הסרתי את „פתק: ראשון”")
        compose.onAllNodes(hasText("פתק: ראשון")).assertCountEquals(0)
        tap("ביטול")
        waitFor("פתק: ראשון")
        compose.onAllNodes(hasText("הסרתי את „פתק: ראשון”")).assertCountEquals(0)

        tap("ניסיון")
        until("both notes are written") { notes().size == 2 }
        assertEquals(setOf("ראשון", "שני"), runBlocking { notes() }.toSet())
        assertEquals(emptyList<Any>(), runBlocking { graph.automations.all() })
    }

    private companion object {
        const val WAIT_MS = 15_000L
    }
}

package io.github.efrul.ozersheli.ui.automations

import android.app.Application
import android.content.pm.PackageInfo
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.PlainApp
import io.github.efrul.ozersheli.automations.SaidCommands
import io.github.efrul.ozersheli.data.db.OzerDatabase
import io.github.efrul.ozersheli.data.model.SavedAutomation
import io.github.efrul.ozersheli.engine.PlanCall
import io.github.efrul.ozersheli.engine.PlanJson
import io.github.efrul.ozersheli.engine.PlanStep
import io.github.efrul.ozersheli.engine.RepeatOption
import io.github.efrul.ozersheli.engine.Request
import io.github.efrul.ozersheli.engine.Response
import io.github.efrul.ozersheli.screenshots.WidgetShots
import io.github.efrul.ozersheli.ui.navigation.AutomationEditRoute
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * The page of a command of the user's own (docs/design/screens.md §7) with the real packs and engine: put together by
 * hand, from what was said as far as it was understood, and one that was saved and is changed.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = PlainApp::class)
class CommandPageTest {
    private companion object {
        const val WAIT_MS = 10_000L
        const val STEP_MS = 10L
    }

    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val database = OzerDatabase.inMemory(app)
    private val graph = AppGraph(app, WidgetShots.clock, { database })
    private val scope = CoroutineScope(Dispatchers.Default)
    private val torch = PlanStep("", "torch.set", mapOf("state" to JsonPrimitive("on")))

    @After
    fun stop() = scope.cancel()

    private fun page(id: String? = null, sentence: String? = null, command: String? = null) =
        AutomationPageViewModel(graph, id, sentence, command).also { vm ->
            scope.launch { vm.state.collect {} }
            idleUntil { !vm.state.value.loading && !vm.state.value.tools.isNullOrEmpty() }
        }

    private fun idleUntil(done: () -> Boolean) {
        val until = System.currentTimeMillis() + WAIT_MS
        while (!done() && System.currentTimeMillis() < until) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(STEP_MS)
        }
        assertTrue("it took too long", done())
    }

    /** Saves the page, and what it says when it closes. */
    private fun saved(vm: AutomationPageViewModel): Pair<SavedAutomation, String> {
        var said: String? = null
        scope.launch { said = vm.done.first() }
        vm.save()
        idleUntil { said != null }
        return runBlocking { graph.automations.all() }.last() to said!!
    }

    private fun AutomationPageViewModel.steps() = state.value.steps.map { it.piece.text }

    @Test
    fun aCommandIsPutTogetherFromItsWordsAndWhatItDoes() {
        val vm = page(command = "")
        assertTrue(vm.state.value.command)
        assertFalse("nothing else to go back to", vm.state.value.wasAutomation)
        assertEquals("one empty field", listOf(""), vm.ways)

        vm.setWay(0, "לילה טוב")
        assertEquals("another way is offered once there is one", listOf("לילה טוב", ""), vm.ways)
        vm.setWay(1, "הולכים לישון!")
        assertEquals(listOf("לילה טוב", "הולכים לישון!", ""), vm.ways)
        vm.setStep(null, torch)
        idleUntil { vm.state.value.complete }

        val (command, said) = saved(vm)
        assertEquals("שמרתי. אפשר לנסות: „לילה טוב”.", said)
        assertTrue(SaidCommands.isCommand(command))
        assertEquals("without the marks", listOf("לילה טוב", "הולכים לישון"), SaidCommands.phrases(command))
        assertNull("its words are its name", command.name)
        assertEquals("להדליק פנס", command.thenText)
        assertEquals(RepeatOption.Always, PlanJson.parse(command.plan).options.repeat)
    }

    @Test
    fun whatWasSaidFillsThePage() {
        val vm = page(command = "לילה טוב תכבה את הפנס ותעבור למצב שקט")
        idleUntil { vm.state.value.complete }
        assertEquals(listOf("לילה טוב", ""), vm.ways)
        assertEquals(listOf("לכבות פנס", "לעבור למצב שקט"), vm.steps())
        assertNull(vm.state.value.unclear)
    }

    /** "כשאני אומר לילה טוב תבשלו מרק": the words are known, and what to do is left on the page to be said again. */
    @Test
    fun whatIsNotUnderstoodStaysOnThePageUntilSomethingIsAdded() {
        val vm = page(command = "לילה טוב תבשלו לי מרק עדשים")
        assertEquals(listOf("לילה טוב", ""), vm.ways)
        assertEquals("תבשלו לי מרק עדשים", vm.state.value.unclear)
        assertFalse(vm.state.value.complete)
        assertFalse(runBlocking { vm.setWords(null, "תבשלו מרק") })
        assertEquals("תבשלו לי מרק עדשים", vm.state.value.unclear)
        assertTrue(runBlocking { vm.setWords(null, "תזכיר לי לבשל מרק") })
        idleUntil { vm.state.value.unclear == null && vm.state.value.complete }
    }

    /** A number that was said in two breaths, on its way through the page. */
    @Test
    fun aNumberSaidInPartsIsSavedWhole() {
        shadowOf(app.packageManager).installPackage(PackageInfo().apply { packageName = "ari.moovidos.com" })
        val words = "כשאני אומר שלום בית תחייג לתחנה שתיים אחד שמונה. שש שבע"
        val asked = runBlocking { graph.engine.handle(Request(words)) } as Response.NeedsConfirmation
        val vm = AutomationPageViewModel(graph, null, null, null, null, asked.token).also { vm ->
            scope.launch { vm.state.collect {} }
            idleUntil { !vm.state.value.loading && vm.state.value.complete }
        }
        val (command, _) = saved(vm)
        assertEquals(JsonPrimitive(21867), PlanJson.parse(command.plan).steps.single().args["code"])
    }

    @Test
    fun wordsAloneAreTheWordsOfTheCommand() {
        val vm = page(command = "שלום בית")
        assertEquals(listOf("שלום בית", ""), vm.ways)
        assertNull(vm.state.value.unclear)
        assertTrue(vm.steps().isEmpty())
    }

    /** What is worth knowing about the words comes a moment after they were typed, and goes with them. */
    @Test
    fun thePageSaysWhenTheWordsAreAlreadyTaken() {
        val first = page(command = "לילה טוב תכבה את הפנס")
        idleUntil { first.state.value.complete }
        saved(first)

        val vm = page(command = "")
        vm.setWay(0, "לילה טוב")
        idleUntil { vm.state.value.note != null }
        assertTrue(vm.state.value.note, vm.state.value.note!!.startsWith("יש כבר פקודה עם המילים „לילה טוב”"))
        vm.setWay(0, "שקט")
        idleUntil { vm.state.value.note?.contains("בקשה") == true }
        assertEquals("„שקט” היא כבר בקשה: לעבור למצב שקט. הפקודה תבוא במקומה", vm.state.value.note)
        vm.setWay(0, "שקט ושלווה בבית")
        idleUntil { vm.state.value.note == null }
    }

    @Test
    fun aSavedCommandIsChanged() {
        val first = page(command = "לילה טוב תכבה את הפנס")
        idleUntil { first.state.value.complete }
        val (command, _) = saved(first)

        val vm = page(command.id)
        val state = { vm.state.value }
        assertEquals(listOf("לילה טוב", ""), vm.ways)
        assertEquals(listOf("לילה טוב"), state().phrases)
        assertFalse(state().changed)
        assertNull("its own words are not taken", state().note)
        vm.setWay(1, "  הלכנו לישון.  ")
        vm.setAskFirst(true)
        idleUntil { state().changed && state().askFirst }
        vm.save()
        idleUntil { !state().changed }
        assertEquals("as they were saved", listOf("לילה טוב", "הלכנו לישון", ""), vm.ways)
        assertEquals(listOf("לילה טוב", "הלכנו לישון"), state().phrases)

        val now = runBlocking { graph.automations.all() }.single()
        assertEquals(listOf("לילה טוב", "הלכנו לישון"), SaidCommands.phrases(now))
        assertTrue(now.askFirst)
        assertNull(now.name)
    }

    /** "אומרים לעוזר" is one of the tiles of "מתי?", and a time or a place can be picked again. */
    @Test
    fun anAutomationBecomesACommandAndBack() {
        val first = page(sentence = "כשמחברים אוזניות תדליק את הפנס")
        first.rename("אוזניות")
        first.setNotify(false)
        idleUntil { first.state.value.complete && !first.state.value.notify }
        val (automation, _) = saved(first)
        assertFalse("told only when it fails", automation.notifyAfterRun)

        val vm = page(automation.id)
        assertNull(vm.ways)
        assertFalse(vm.state.value.notify)
        vm.setTrigger(PlanCall(SaidCommands.TOOL))
        vm.setWay(0, "מוזיקה עכשיו")
        idleUntil { vm.state.value.command && vm.state.value.wasAutomation }
        vm.setTrigger(PlanCall("trigger.headphones", mapOf("state" to JsonPrimitive("disconnected"))))
        idleUntil { !vm.state.value.command }
        assertNull(vm.ways)
        assertEquals("כשמנתקים אוזניות", vm.state.value.trigger?.piece?.text)
        assertEquals("the name comes back with it", "אוזניות", vm.name)

        vm.setTrigger(PlanCall(SaidCommands.TOOL))
        assertEquals("what was typed is still there", listOf("מוזיקה עכשיו", ""), vm.ways)
        idleUntil { vm.state.value.command }
        vm.save()
        idleUntil { !vm.state.value.changed }
        val now = runBlocking { graph.automations.all() }.single()
        assertEquals(automation.id, now.id)
        assertTrue(SaidCommands.isCommand(now))
        assertNull("a command is called by its words", now.name)
        assertFalse("what it does not show stays as it was", now.notifyAfterRun)
    }

    @Test
    fun withoutWordsItIsNotSaved() {
        val vm = page(command = "")
        vm.setStep(null, torch)
        vm.setWay(0, " ?! ")
        idleUntil { vm.state.value.complete }
        vm.save()
        idleUntil { !vm.state.value.saving }
        assertTrue(runBlocking { graph.automations.all() }.isEmpty())
    }

    /** The bar at the bottom of the automations takes both: each opens on the page that fits it. */
    @Test
    fun whatIsTypedInTheListOpensThePageThatFits() {
        val vm = AutomationsViewModel(graph)
        fun page(text: String) = runBlocking { vm.pageFor(text) }
        val command = "כשאני אומר לילה טוב תכבה את הפנס"
        assertEquals(AutomationEditRoute(idea = command), page(command))
        assertEquals(AutomationEditRoute(command = "לילה טוב"), page("כשאני אומר לילה טוב"))
        assertEquals(AutomationEditRoute(command = ""), page("פקודה חדשה"))
        val time = "כל יום בשבע תדליק את הפנס"
        assertEquals(AutomationEditRoute(idea = time), page(time))
        assertNull("a request is not an automation", page("תדליק את הפנס"))
        assertNull(page("כשיהיה לי זמן"))
    }
}

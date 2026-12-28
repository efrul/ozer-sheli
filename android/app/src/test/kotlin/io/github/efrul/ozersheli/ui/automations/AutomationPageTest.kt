package io.github.efrul.ozersheli.ui.automations

import android.Manifest
import android.app.Application
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.PlainApp
import io.github.efrul.ozersheli.actions.ActionPlans
import io.github.efrul.ozersheli.data.action.Action
import io.github.efrul.ozersheli.data.action.ActionDoes
import io.github.efrul.ozersheli.data.db.OzerDatabase
import io.github.efrul.ozersheli.data.model.SavedAutomation
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.engine.AutomationCheck
import io.github.efrul.ozersheli.engine.ConditionNode
import io.github.efrul.ozersheli.engine.Plan
import io.github.efrul.ozersheli.engine.PlanCall
import io.github.efrul.ozersheli.engine.PlanJson
import io.github.efrul.ozersheli.engine.PlanKind
import io.github.efrul.ozersheli.engine.PlanStep
import io.github.efrul.ozersheli.engine.RepeatOption
import io.github.efrul.ozersheli.platform.Access
import io.github.efrul.ozersheli.screenshots.WidgetShots
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch

/**
 * The page of an automation (U18, docs/design/screens.md §7) with the real packs and engine: one put together from the
 * tiles, one from a sentence or an idea, and one that was saved and is changed.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = PlainApp::class)
class AutomationPageTest {
    private companion object {
        const val WAIT_MS = 10_000L
        const val STEP_MS = 10L
        val EVERY_DAY = JsonArray((1..7).map { JsonPrimitive(it) })
    }

    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val database = OzerDatabase.inMemory(app)
    private val graph = AppGraph(app, WidgetShots.clock, { database })
    private val scope = CoroutineScope(Dispatchers.Default)

    @After
    fun stop() = scope.cancel()

    private fun page(id: String? = null, sentence: String? = null) =
        AutomationPageViewModel(graph, id, sentence).also { vm ->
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

    private fun call(tool: String, vararg args: Pair<String, String>) =
        PlanCall(tool, args.associate { (name, value) -> name to JsonPrimitive(value) })

    /** Saves the page, and what it says when it closes. */
    private fun saved(vm: AutomationPageViewModel): Pair<SavedAutomation, String> {
        var said: String? = null
        scope.launch { said = vm.done.first() }
        vm.save()
        idleUntil { said != null }
        return runBlocking { graph.automations.all() }.first() to said!!
    }

    private val headphones = call("trigger.headphones", "state" to "connected")
    private val torch = PlanStep("", "torch.set", mapOf("state" to JsonPrimitive("on")))

    @Test
    fun everyTileOfThePickersIsAToolOfThePacks() = runBlocking {
        val tools = graph.engine.automationTools()
        val ids = tools.map { it.id }.toSet()
        val tiles = (AutomationTiles.triggers(tools) + AutomationTiles.conditions(tools)).flatMap { it.tiles }
        assertEquals("not under a tool's name, but in words of the app", emptyList<String>(), named(tiles))
        tiles.flatMap { tile -> (tile.opens as? Opens.Options)?.options.orEmpty() }.forEach { option ->
            assertTrue(option.call.call, option.call.call in ids)
            // A place says itself once its position was saved.
            if (".place." !in option.call.call) {
                assertNotNull("${option.call}", graph.engine.describe(option.call))
            }
        }
        assertTrue("no actions", tools.none { it.id == "torch.set" })
    }

    /** The [tiles] that have no look of their own here: a new tool of the app's packs should get one. */
    private fun named(tiles: List<PartTile>) = tiles.map { it.label.text }.filter { it.isNotEmpty() }

    @Test
    fun aRequestInWordsIsOneStepOrNone() = runBlocking {
        assertEquals("torch.set", graph.engine.step("תדליק את הפנס")?.step?.call)
        assertNull("a value is missing", graph.engine.step("תזכיר לי"))
        assertNull("not understood", graph.engine.step("בלה בלה"))
        // A reminder without a time is for when the automation runs.
        val reminder = graph.engine.step("תזכיר לי לקחת כביסה")?.step
        assertEquals("reminders.create", reminder?.call)
        assertEquals(JsonPrimitive("{now}"), reminder?.args?.get("when"))
    }

    @Test
    fun anAutomationIsPutTogetherAndSaved() {
        val vm = page()
        assertFalse(vm.state.value.complete)
        vm.setTrigger(headphones)
        idleUntil { vm.state.value.trigger != null }
        assertEquals("כשמחברים אוזניות", vm.state.value.trigger?.piece?.text)
        assertEquals(OzerIcons.Headphones, vm.state.value.trigger?.piece?.icon)

        assertFalse("a value is missing", runBlocking { vm.setWords(null, "תזכיר לי") })
        vm.setStep(null, torch)
        assertTrue(runBlocking { vm.setWords(null, "מצב שקט") })
        idleUntil { vm.state.value.steps.size == 2 }
        assertEquals(listOf("s1", "s2"), vm.state.value.steps.map { it.step.id })
        assertEquals(listOf("להדליק פנס", "לעבור למצב שקט"), vm.state.value.steps.map { it.piece.text })
        assertEquals("silent mode needs an access", Access.DO_NOT_DISTURB, vm.state.value.steps[1].missing)
        assertTrue(vm.state.value.complete)

        vm.rename("מוזיקה ")
        val (automation, said) = saved(vm)
        assertEquals("trigger.headphones", automation.triggerTool)
        assertEquals("מוזיקה", automation.name)
        assertEquals("להדליק פנס, ואז לעבור למצב שקט", automation.thenText)
        assertEquals("שמרתי. כדי שזה יקרה חסרה הרשאה: נא לא להפריע.", said)
    }

    /** A time on every day is a rule: built by hand it used to run once and end. */
    @Test
    fun aTimeOnDaysOfTheWeekRepeats_andOneWithoutThemIsOnce() {
        val vm = page()
        vm.setTrigger(PlanCall("trigger.time.at", mapOf("time" to JsonPrimitive("07:00"), "days" to EVERY_DAY)))
        vm.setStep(null, torch)
        idleUntil { vm.state.value.complete }
        assertEquals("כל יום ב-07:00", vm.state.value.trigger?.piece?.text)
        val (every, said) = saved(vm)
        assertEquals(RepeatOption.Always, PlanJson.parse(every.plan).options.repeat)
        assertEquals("שמרתי. תרוץ מחר ב-07:00.", said)

        val once = page()
        once.setTrigger(call("trigger.time.at", "time" to "07:00"))
        once.setStep(null, torch)
        idleUntil { once.state.value.complete }
        assertEquals("פעם אחת, ב-07:00", once.state.value.trigger?.piece?.text)
    }

    /** The page is still seen, and can be tapped, while it fades out. */
    @Test
    fun aSecondTapOnSaveDoesNotSaveAnother() {
        val vm = page(sentence = "כשמחברים אוזניות תדליק את הפנס")
        idleUntil { vm.state.value.complete }
        saved(vm)
        idleUntil { !vm.state.value.saving }
        vm.save()
        repeat(30) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(STEP_MS)
        }
        assertEquals(1, runBlocking { graph.automations.all() }.size)
    }

    @Test
    fun withoutStepsItCannotBeSaved() = runBlocking {
        val plan = Plan(steps = emptyList(), kind = PlanKind.AUTOMATION, trigger = PlanCall("trigger.battery.full"))
        assertTrue(graph.engine.check(plan, emptyList()) is AutomationCheck.Failed)
    }

    /** "רק אם" (U43): a condition says whether it holds now, can be turned over, and is saved with the automation. */
    @Test
    fun aConditionSaysWhetherItHoldsNow_andIsTurnedOver() {
        val vm = page()
        vm.setTrigger(PlanCall("trigger.battery.full"))
        vm.setStep(null, torch)
        vm.setCondition(null, ConditionNode.Call(PlanCall("condition.is_shabbat")))
        idleUntil { vm.state.value.conditions.size == 1 }
        val shabbat = vm.state.value.conditions.single()
        assertEquals("בשבת או בחג", shabbat.piece.text)
        assertEquals("a Wednesday", false, shabbat.holds)
        assertEquals("לא בשבת או בחג", shabbat.opposite)

        vm.setCondition(0, ConditionNode.Not(shabbat.node))
        idleUntil { vm.state.value.conditions.single().piece.text == "לא בשבת או בחג" }
        assertEquals(true, vm.state.value.conditions.single().holds)
        vm.setCondition(null, ConditionNode.Call(PlanCall("condition.charging")))
        idleUntil { vm.state.value.conditions.size == 2 }
        val (automation, _) = saved(vm)
        assertEquals("רק בזמן טעינה, לא בשבת או בחג", automation.ifText)

        // Its page shows the same two again.
        val again = page(automation.id)
        assertEquals(2, again.state.value.conditions.size)
        assertFalse(again.state.value.changed)
    }

    /** A saved automation is changed on its own page, and keeps its id and name. */
    @Test
    fun aSavedAutomationIsChanged() {
        val first = page(sentence = "כשמחברים אוזניות תדליק את הפנס")
        idleUntil { first.state.value.complete }
        first.rename("אוזניות")
        val (automation, _) = saved(first)

        val vm = page(automation.id)
        val state = { vm.state.value }
        assertEquals("אוזניות", vm.name)
        assertTrue(state().saved)
        assertFalse("as it was saved", state().changed)
        vm.setStep(0, PlanStep("", "volume.set", mapOf("level" to JsonPrimitive(40))))
        vm.setTrigger(call("trigger.headphones", "state" to "disconnected"))
        idleUntil { state().changed && state().trigger?.piece?.text == "כשמנתקים אוזניות" }
        assertEquals(listOf("עוצמה 40%"), state().steps.map { it.piece.text })
        vm.save()
        idleUntil { !state().changed }

        val now = runBlocking { graph.automations.all() }.single()
        assertEquals(automation.id, now.id)
        assertEquals("אוזניות", now.name)
        assertEquals("עוצמה 40%", now.thenText)
        assertEquals("disconnected", PlanJson.parse(now.plan).trigger?.args?.text("state"))
    }

    /**
     * A page that opens while the engine is still being built has the words the automation was saved with. Each look
     * again, as on coming back to the screen, used to leave its rows empty until the engine was ready.
     */
    @Test
    fun beforeTheEngineIsReady_thePageHasTheWordsItWasSavedWith() {
        val first = page(sentence = "כשמחברים אוזניות תדליק את הפנס")
        first.setCondition(null, ConditionNode.Not(ConditionNode.Call(PlanCall("condition.is_shabbat"))))
        idleUntil { first.state.value.complete && first.state.value.conditions.size == 1 }
        val (automation, _) = saved(first)

        val ready = CountDownLatch(1)
        val starting = object : AppGraph(app, WidgetShots.clock, { database }) {
            override fun createEngine() = ready.await().let { super.createEngine() }
        }
        val vm = AutomationPageViewModel(starting, automation.id)
        val seen = CopyOnWriteArrayList<AutomationPage>()
        scope.launch { vm.state.collect { seen += it } }
        fun words() = vm.state.value.run {
            listOfNotNull(trigger?.piece?.text) + conditions.map { it.piece.text } + steps.map { it.piece.text }
        }
        val whole = listOf("כשמחברים אוזניות", "לא בשבת או בחג", "להדליק פנס")
        idleUntil { words() == whole }
        assertNull("whether it holds is the engine's to say", vm.state.value.conditions.single().holds)
        assertEquals("בשבת או בחג", vm.state.value.conditions.single().opposite)
        assertNull("the pickers know that they have to wait", vm.state.value.tools)
        repeat(3) {
            vm.refresh()
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(50)
        }
        assertEquals(whole, words())
        vm.removeCondition(0)
        idleUntil { words() == listOf("כשמחברים אוזניות", "להדליק פנס") }
        vm.setCondition(null, first.state.value.conditions.single().node)

        ready.countDown()
        idleUntil { vm.state.value.conditions.singleOrNull()?.holds == true && vm.state.value.end != null }
        idleUntil { !vm.state.value.tools.isNullOrEmpty() }
        assertEquals(whole, words())
        assertFalse(vm.state.value.changed)
        val empty = seen.filter { !it.loading && (it.trigger?.piece?.text.isNullOrBlank() || it.steps.isEmpty()) }
        assertEquals("no row was ever empty", emptyList<AutomationPage>(), empty)
        assertTrue(seen.flatMap { it.conditions }.all { it.piece.text == "לא בשבת או בחג" })
    }

    /** One that voice saved as once stays so as long as its trigger is not changed. */
    @Test
    fun howItRepeatsIsKept() {
        val vm = page(sentence = "מחר בשמונה בבוקר תדליק את הפנס")
        idleUntil { vm.state.value.complete }
        assertTrue(vm.state.value.trigger!!.piece.text, vm.state.value.trigger!!.piece.text.startsWith("פעם אחת, "))
        val (automation, _) = saved(vm)
        assertEquals(RepeatOption.Once, PlanJson.parse(automation.plan).options.repeat)
        val again = page(automation.id)
        again.setStep(null, PlanStep("", "ringer.set", mapOf("mode" to JsonPrimitive("vibrate"))))
        idleUntil { again.state.value.changed }
        again.save()
        idleUntil { !again.state.value.changed }
        val now = runBlocking { graph.automations.all() }.single()
        assertEquals(RepeatOption.Once, PlanJson.parse(now.plan).options.repeat)
        assertEquals(2, PlanJson.parse(now.plan).steps.size)
    }

    /** Every ready idea (U44) is understood as an automation, says what its row says, and fills the page. */
    @Test
    fun everyIdeaFillsThePage() {
        AutomationIdea.entries.forEach { idea ->
            val sentence = app.getString(idea.sentence)
            val vm = page(sentence = sentence)
            idleUntil { vm.state.value.complete }
            assertEquals(sentence, idea.trigger, vm.state.value.trigger?.call?.call)
            assertFalse("a command from the start has no time to go back to", vm.state.value.wasAutomation)
            assertEquals(sentence, app.getString(idea.does), vm.state.value.steps.joinToString(", ") { it.piece.text })
            assertEquals(sentence, idea.icon, vm.state.value.trigger?.piece?.icon)
        }
    }

    /** A place without a position says so, and its row offers to save it. */
    @Test
    fun aPlaceThatWasNotSavedSaysSo() {
        val vm = page(sentence = "כשמגיעים הביתה תדליק את הוויפי")
        idleUntil { vm.state.value.complete }
        val trigger = vm.state.value.trigger!!
        assertEquals("כשמגיעים הביתה", trigger.piece.text)
        assertEquals("home", trigger.place?.id)
        assertNotNull(trigger.problem)
        assertTrue("Wi-Fi opens a panel here", vm.state.value.steps.single().opensPanel)
    }

    /** A reminder at a place is of the next time there, and the page says so and keeps it. */
    @Test
    fun aReminderAtAPlaceIsOfTheNextTime() {
        val once = page(sentence = "תזכירו לי כשאגיע הביתה לקנות חלב")
        idleUntil { once.state.value.complete }
        assertEquals("פעם אחת, כשמגיעים הביתה", once.state.value.trigger!!.piece.text)
        val always = page(sentence = "תזכירו לי בכל פעם שאני מגיע הביתה לקנות חלב")
        idleUntil { always.state.value.complete }
        assertEquals("כשמגיעים הביתה", always.state.value.trigger!!.piece.text)
    }

    /** "בסיום" (U42): a trigger with an end offers it, one without does not, and "להחזיר למה שהיה" is saved. */
    @Test
    fun anEndIsOfferedAndSaved() {
        val vm = page()
        vm.setTrigger(PlanCall("trigger.battery.full"))
        vm.setStep(null, torch)
        idleUntil { vm.state.value.complete }
        assertNull("a full battery has no end", vm.state.value.end)

        vm.setTrigger(headphones)
        idleUntil { vm.state.value.end != null }
        assertEquals("כשמנתקים אוזניות", vm.state.value.end?.text)
        assertTrue(runBlocking { vm.setWords(null, "תזכיר לי לקחת כביסה") })
        idleUntil { vm.state.value.steps.size == 2 }
        assertEquals(listOf("תזכורת: לקחת כביסה"), vm.state.value.end?.stays)
        vm.setRestore(true)
        idleUntil { vm.state.value.end?.restore == true }
        assertEquals(SavedAutomation.END_RESTORE, saved(vm).first.onEnd)
    }

    /** What puts back at the end does so also when the page was saved before the engine said what the end is. */
    @Test
    fun theEndIsKeptWhenThePageIsSavedBeforeTheEngineIsReady() {
        val first = page(sentence = "כל יום מ-23:00 עד 7:00 תדליק את הפנס")
        idleUntil { first.state.value.complete && first.state.value.end != null }
        val (automation, _) = saved(first)
        assertEquals(SavedAutomation.END_RESTORE, automation.onEnd)

        val ready = CountDownLatch(1)
        val starting = object : AppGraph(app, WidgetShots.clock, { database }) {
            override fun createEngine() = ready.await().let { super.createEngine() }
        }
        val vm = AutomationPageViewModel(starting, automation.id)
        scope.launch { vm.state.collect {} }
        idleUntil { vm.state.value.steps.isNotEmpty() }
        vm.rename("לילה")
        vm.save()
        ready.countDown()
        val now = { runBlocking { graph.automations.all() }.single() }
        idleUntil { now().name == "לילה" }
        assertEquals(SavedAutomation.END_RESTORE, now().onEnd)
    }

    @Test
    fun oneThatAsksFirstSaysThatNotificationsAreOff_untilTheyAreAllowed() {
        val vm = page(sentence = "כשמחברים אוזניות תשאל אותי אם להדליק את הפנס")
        idleUntil { vm.state.value.askFirst && vm.state.value.askMissing == Access.NOTIFICATIONS }
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        vm.refresh()
        idleUntil { vm.state.value.askMissing == null }
        assertTrue(saved(vm).first.askFirst)
        shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        assertFalse(vm.setAskFirst(true))
        assertTrue("nothing to ask of", vm.setAskFirst(false))
    }

    @Test
    fun stepsAreMoved_andKeepTheirIds() {
        val vm = page(sentence = "כשמחברים אוזניות תדליק את הפנס")
        assertTrue(runBlocking { vm.setWords(null, "תזכיר לי לקחת כביסה") })
        idleUntil { vm.state.value.steps.size == 2 }
        vm.moveSteps(vm.state.value.steps.map { it.step.id }.reversed())
        idleUntil { vm.state.value.steps.first().piece.text == "תזכורת: לקחת כביסה" }
        val plan = PlanJson.parse(saved(vm).first.plan)
        assertEquals(listOf("reminders.create", "torch.set"), plan.steps.map { it.call })
        assertEquals("another step may use the answer of one", 2, plan.steps.map { it.id }.toSet().size)
    }

    /** "להפעיל לבד": a new automation does what a personal action does, and waits only for its "מתי". */
    @Test
    fun aPersonalActionIsMadeToRunByItself() {
        val work = PlanStep("s2", "navigate.home", mapOf("place" to JsonPrimitive("work")))
        val steps = listOf(torch.copy(id = "s1") to "להדליק פנס", work to "ניווט (לעבודה)")
        val does = ActionDoes.RunPlan(PlanJson.encode(ActionPlans.of(steps, askFirst = false)))
        val action = runBlocking { graph.personalActions.save(Action("", "יוצאים", "home", does)) }
        val request = runBlocking {
            graph.personalActions.save(Action("", "ערב", "moon", ActionDoes.Say("תבשלו לי מרק")))
        }
        fun of(id: String) = AutomationPageViewModel(graph, action = id).also { vm ->
            scope.launch { vm.state.collect {} }
            idleUntil { !vm.state.value.loading }
        }
        val vm = of(action)
        assertEquals("יוצאים", vm.name)
        assertEquals(listOf("להדליק פנס", "לנווט לעבודה"), vm.state.value.steps.map { it.piece.text })
        assertNull(vm.state.value.trigger)
        assertEquals("what is not a step waits to be put in words", "תבשלו לי מרק", of(request).state.value.unclear)
    }

    @Test
    fun aDeletedAutomationIsGone() {
        val first = page(sentence = "כשמחברים אוזניות תדליק את הפנס")
        idleUntil { first.state.value.complete }
        val vm = page(saved(first).first.id)
        runBlocking { graph.automationManager.delete(graph.automations.all().single().id) }
        idleUntil { vm.state.value.gone }
    }
}

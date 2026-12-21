package io.github.efrul.ozersheli.ui.automations

import android.app.Application
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.data.db.OzerDatabase
import io.github.efrul.ozersheli.data.model.SavedAutomation
import io.github.efrul.ozersheli.engine.AutomationCheck
import io.github.efrul.ozersheli.engine.Plan
import io.github.efrul.ozersheli.engine.PlanCall
import io.github.efrul.ozersheli.engine.PlanKind
import io.github.efrul.ozersheli.screenshots.WidgetShots
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * The manual automation editor (U18) with the real packs and engine: "מה מפעיל?" from the packs' triggers, a step
 * from words without running it, and saving through the automations' manager.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class AutomationEditTest {
    private companion object {
        const val WAIT_MS = 10_000L
        const val STEP_MS = 20L
    }

    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val graph = AppGraph(app, WidgetShots.clock, OzerDatabase::inMemory)

    private fun idleUntil(done: () -> Boolean) {
        val until = System.currentTimeMillis() + WAIT_MS
        while (!done() && System.currentTimeMillis() < until) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(STEP_MS)
        }
    }

    @Test
    fun theTriggersComeFromThePacksInTheirGroups() = runBlocking {
        val tools = graph.engine.automationTools()
        val headphones = tools.single { it.id == "trigger.headphones" }
        assertEquals(TriggerGroup.CONNECTION, TriggerGroup.of(headphones))
        assertEquals(listOf("connected", "disconnected"), headphones.params.single().choices.map { it.id })
        assertEquals(TriggerGroup.TIME, TriggerGroup.of(tools.single { it.id == "trigger.time.at" }))
        assertEquals(TriggerGroup.PLACE, TriggerGroup.of(tools.single { it.id == "trigger.place.arrive" }))
        assertTrue("conditions too", tools.any { it.id == "condition.headphones" })
        assertTrue("no actions", tools.none { it.id == "torch.set" })
    }

    @Test
    fun aRequestInWordsIsOneStepOrNone() = runBlocking {
        val torch = graph.engine.step("תדליק את הפנס")
        assertEquals("torch.set", torch?.step?.call)
        assertNull("a value is missing", graph.engine.step("תזכיר לי"))
        assertNull("not understood", graph.engine.step("בלה בלה"))
    }

    @Test
    fun aTriggerSaysItself() = runBlocking {
        val text = graph.engine.describe(PlanCall("trigger.headphones", mapOf("state" to JsonPrimitive("connected"))))
        assertTrue(text, text!!.contains("אוזניות"))
    }

    @Test
    fun anAutomationIsBuiltAndSaved() {
        val vm = AutomationEditViewModel(graph)
        idleUntil { vm.state.value.triggers.isNotEmpty() }
        val headphones = vm.state.value.triggers.single { it.id == "trigger.headphones" }
        vm.chooseTrigger(headphones)
        idleUntil { vm.state.value.choiceTexts.size == 2 }
        assertTrue(vm.state.value.choiceTexts["connected"]!!.contains("אוזניות"))
        vm.setValue("state", JsonPrimitive("connected"))
        assertTrue("an optional value is not needed", vm.state.value.trigger!!.complete)

        vm.addRequest("תזכיר לי", notUnderstood = "לא")
        idleUntil { vm.state.value.problem != null }
        assertEquals("לא", vm.state.value.problem)
        vm.addSwitch("torch", on = true, said = "הדלקה")
        vm.addRequest("מצב שקט", notUnderstood = "לא")
        idleUntil { vm.state.value.steps.size == 2 }
        assertEquals(listOf("s1", "s2"), vm.state.value.steps.map { it.step.id })
        assertEquals("פנס: הדלקה", vm.state.value.steps.first().summary)
        assertTrue(vm.state.value.canSave)

        vm.save(failed = "נכשל")
        idleUntil { vm.state.value.done || vm.state.value.problem != null }
        assertNull(vm.state.value.problem)
        val saved = runBlocking { graph.automations.all() }.single()
        assertEquals("trigger.headphones", saved.triggerTool)
        assertNotNull(saved.whenText)
        assertTrue(saved.thenText, saved.thenText!!.startsWith("פנס: הדלקה"))
    }

    @Test
    fun withoutStepsItCannotBeSaved() = runBlocking {
        val plan = Plan(steps = emptyList(), kind = PlanKind.AUTOMATION, trigger = PlanCall("trigger.battery.full"))
        assertTrue(graph.engine.check(plan, emptyList()) is AutomationCheck.Failed)
    }

    /** "אם" (U43): a condition says whether it holds now, is saved with the automation, and a step can be tried. */
    @Test
    fun aConditionSaysWhetherItHoldsNowAndIsSaved() {
        val vm = AutomationEditViewModel(graph)
        idleUntil { vm.state.value.conditionTools.isNotEmpty() }
        vm.chooseTrigger(vm.state.value.triggers.single { it.id == "trigger.battery.full" })
        vm.addCondition(vm.state.value.conditionTools.single { it.id == "condition.charging" })
        idleUntil { vm.state.value.conditions.single().checked }
        val condition = vm.state.value.conditions.single()
        assertTrue("it says itself", condition.text != null)
        assertTrue("held or not, it was checked", condition.checked)

        vm.addSwitch("torch", on = false, said = "כיבוי")
        vm.tryStep(0)
        idleUntil { vm.state.value.tried != null }
        assertNotNull("ניסיון says what it did", vm.state.value.tried)

        vm.save(failed = "נכשל")
        idleUntil { vm.state.value.done || vm.state.value.problem != null }
        assertNull(vm.state.value.problem)
        val saved = runBlocking { graph.automations.all() }.single()
        assertTrue(saved.plan, saved.plan.contains("condition.charging"))
        assertNotNull(saved.ifText)
    }

    /** Every ready idea (U44) is understood as an automation, and fills the editor with its parts. */
    @Test
    fun everyIdeaFillsTheEditor() {
        AutomationIdea.entries.forEach { idea ->
            val sentence = app.getString(idea.sentence)
            val parts = runBlocking { graph.engine.draft(sentence) }
            assertNotNull(sentence, parts?.trigger)
            assertTrue(sentence, parts!!.steps.isNotEmpty())
        }
        val vm = AutomationEditViewModel(graph, app.getString(AutomationIdea.HOME.sentence))
        idleUntil { vm.state.value.trigger?.text != null && vm.state.value.steps.isNotEmpty() }
        assertEquals("trigger.place.arrive", vm.state.value.trigger?.tool?.id)
        assertEquals(listOf("setting.switch"), vm.state.value.steps.map { it.step.call })
    }

    /** "בסיום" (U42): a trigger with an end offers it, one without does not, and "להחזיר למה שהיה" is saved. */
    @Test
    fun anEndIsOfferedAndSaved() {
        val vm = AutomationEditViewModel(graph)
        idleUntil { vm.state.value.triggers.isNotEmpty() }
        vm.chooseTrigger(vm.state.value.triggers.single { it.id == "trigger.battery.full" })
        vm.addSwitch("torch", on = true, said = "הדלקה")
        idleUntil { vm.state.value.steps.isNotEmpty() && vm.state.value.trigger?.text != null }
        assertNull("a full battery has no end", vm.state.value.end)

        vm.chooseTrigger(vm.state.value.triggers.single { it.id == "trigger.headphones" })
        vm.setValue("state", JsonPrimitive("connected"))
        idleUntil { vm.state.value.end != null }
        val end = vm.state.value.end!!
        assertEquals(listOf("s1"), end.restorable)
        vm.setOnEnd(SavedAutomation.END_RESTORE)

        vm.save(failed = "נכשל")
        idleUntil { vm.state.value.done || vm.state.value.problem != null }
        assertNull(vm.state.value.problem)
        assertEquals(SavedAutomation.END_RESTORE, runBlocking { graph.automations.all() }.single().onEnd)
    }
}

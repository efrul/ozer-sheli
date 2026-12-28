package io.github.efrul.ozersheli.ui.actions

import android.app.Application
import android.content.ComponentName
import android.content.pm.PackageManager
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.PlainApp
import io.github.efrul.ozersheli.actions.ActionPlaces
import io.github.efrul.ozersheli.actions.ActionPlans
import io.github.efrul.ozersheli.data.action.Action
import io.github.efrul.ozersheli.data.action.ActionCatalog
import io.github.efrul.ozersheli.data.action.ActionDoes
import io.github.efrul.ozersheli.data.action.AppScreen
import io.github.efrul.ozersheli.data.action.ShowWhen
import io.github.efrul.ozersheli.data.action.Switch
import io.github.efrul.ozersheli.data.db.OzerDatabase
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.designsystem.icon.ShortcutIcon
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.designsystem.theme.StylePresets
import io.github.efrul.ozersheli.engine.PlanStep
import io.github.efrul.ozersheli.screenshots.WidgetShots
import io.github.efrul.ozersheli.ui.automations.AutomationPageViewModel
import io.github.efrul.ozersheli.ui.automations.Piece
import io.github.efrul.ozersheli.ui.automations.STEP_HANDLE_TAG
import io.github.efrul.ozersheli.ui.automations.StepLine
import io.github.efrul.ozersheli.ui.automations.StepRowActions
import io.github.efrul.ozersheli.ui.automations.StepRows
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The editor of a personal action (U17): choose what it does, name it, save it into "גישה מהירה". */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "he-rIL-ldrtl-w411dp-h891dp-xhdpi", application = PlainApp::class)
class ActionEditTest {
    private companion object {
        const val WAIT_MS = 10_000L
        const val STEP_MS = 20L
    }

    @get:Rule
    val compose = createComposeRule()

    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val graph = AppGraph(app, WidgetShots.clock, OzerDatabase::inMemory)

    @Test
    fun aNewActionIsSavedIntoQuickAccess() {
        runBlocking { graph.settings.setQuickActions(ActionCatalog.QUICK_DEFAULT) }
        val vm = ActionEditViewModel(graph, null)
        compose.setContent {
            OzerTheme(preset = StylePresets.Expressive, darkTheme = false, dynamicColor = false) {
                val draft by vm.state.collectAsStateWithLifecycle()
                ActionEditScreen(
                    draft,
                    ActionEditActions(
                        onName = vm::setName,
                        onAdd = vm::canAdd,
                        onChoose = vm::choose,
                        onSwitchMode = vm::setSwitchMode,
                        onSave = vm::save,
                    ),
                )
            }
        }
        compose.onNodeWithText("שמירה").assertIsNotEnabled()
        compose.onNodeWithText("פעולה").performClick()
        compose.onNodeWithText("פעולות מוכנות").performClick()
        compose.onNodeWithText("פנס").performClick()
        compose.onNodeWithText("הדלקה").performClick()
        // It is called by what it does, until it is given a name.
        assertEquals("להדליק פנס", vm.state.value.name)
        compose.onNode(hasSetTextAction()).performTextReplacement("אור למדרגות")
        compose.onNodeWithText("שמירה").assertIsEnabled()
        compose.onNodeWithText("שמירה").performClick()
        // The database answers on a thread of its own, and hands back to the main thread, which only an idle runs.
        val until = System.currentTimeMillis() + WAIT_MS
        while (!vm.state.value.done && System.currentTimeMillis() < until) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(STEP_MS)
        }
        assertTrue("the editor closes after saving", vm.state.value.done)

        val saved = runBlocking { graph.personalActions.all() }.single()
        assertEquals("אור למדרגות", saved.label)
        assertEquals(ActionDoes.Toggle(Switch.TORCH, set = true), saved.does)
        val quick = runBlocking { graph.settings.quickActions.first() }
        assertEquals(ActionCatalog.QUICK_DEFAULT + saved.id, quick)
    }

    /** It has an icon that fits it, until one is chosen; that one stays with it whatever its name becomes. */
    @Test
    fun anIconFitsWhatItDoesUntilOneIsChosen() {
        val vm = ActionEditViewModel(graph, null)
        compose.setContent {
            OzerTheme(preset = StylePresets.Expressive, darkTheme = false, dynamicColor = false) {
                val draft by vm.state.collectAsStateWithLifecycle()
                ActionEditScreen(draft, ActionEditActions(onIcon = vm::setIcon))
            }
        }
        runBlocking { vm.setWords(null, "תנווט הביתה") }
        assertEquals(ShortcutIcon.HOME, vm.state.value.drawn)
        runBlocking { vm.choose(0, ActionCatalog.find("torch")!!) }
        assertEquals(ShortcutIcon.TORCH, vm.state.value.drawn)
        compose.onNodeWithContentDescription("אייקון: פנס. החלפה").performClick()
        compose.onNodeWithContentDescription("בית").performClick()
        compose.onNodeWithContentDescription("אייקון: בית. החלפה").assertExists()
        vm.setInQuick(false)
        vm.save()
        idleUntil { vm.state.value.done }
        val saved = runBlocking { graph.personalActions.all() }.single()
        assertEquals("home", saved.icon)

        // Opened again it is known as a choice, and what fits by itself is not.
        val again = ActionEditViewModel(graph, saved.id)
        idleUntil { again.state.value.loaded }
        assertEquals(ShortcutIcon.HOME, again.state.value.edit.icon)
        runBlocking { graph.personalActions.save(saved.copy(icon = "torch")) }
        val fitting = ActionEditViewModel(graph, saved.id)
        idleUntil { fitting.state.value.loaded }
        assertEquals(null, fitting.state.value.edit.icon)
        assertEquals(ShortcutIcon.TORCH, fitting.state.value.drawn)
    }

    /** "מתי להציע" reaches the engine as plan conditions, checked by the tools of automations in the real packs. */
    @Test
    fun aConditionIsCheckedByTheEngine() = runBlocking {
        val now = java.time.LocalTime.now(graph.clock)
        val around = ShowWhen.Hours(now.minusHours(1), now.plusHours(1))
        val later = ShowWhen.Hours(now.plusHours(2), now.plusHours(3))
        assertEquals(true, graph.engine.holds(ActionPlans.conditions(around)!!))
        assertEquals(false, graph.engine.holds(ActionPlans.conditions(later)!!))
        assertEquals(null, ActionPlans.conditions(ShowWhen.Always))
    }

    /** "מתי להציע": any condition of the automations, in words, with ✕ that takes it out. */
    @Test
    fun aConditionIsPickedFromThoseOfAutomationsAndTakenOut() {
        val vm = ActionEditViewModel(graph, null)
        compose.setContent {
            OzerTheme(preset = StylePresets.Expressive, darkTheme = false, dynamicColor = false) {
                val draft by vm.state.collectAsStateWithLifecycle()
                val tools by vm.tools.collectAsStateWithLifecycle()
                ActionEditScreen(
                    draft = draft,
                    tools = tools,
                    actions = ActionEditActions(onShowWhen = vm::setShowWhen, preview = vm::preview),
                )
            }
        }
        compose.onNodeWithText("לא להציע").performScrollTo().performClick()
        // The conditions are of the real packs, read on a thread of their own.
        compose.waitUntil(WAIT_MS) {
            compose.onAllNodesWithText("אוזניות").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("אוזניות").performClick()
        assertEquals(ShowWhen.Headphones, vm.state.value.edit.showWhen)
        idleUntil { vm.state.value.condition != null }
        compose.onNodeWithText("לא להציע").assertDoesNotExist()
        compose.onNodeWithText(vm.state.value.condition!!.text).assertExists()
        compose.onNodeWithContentDescription("הסרת התנאי").performClick()
        assertEquals(ShowWhen.Always, vm.state.value.edit.showWhen)
        idleUntil { vm.state.value.condition == null }
        compose.onNodeWithText("לא להציע").assertExists()
    }

    /** An action that was hidden ("לא להציע") and then got a condition is suggested again. */
    @Test
    fun aConditionBringsBackWhatWasHidden() {
        val id = runBlocking {
            graph.personalActions.save(Action("", "אור", "torch", ActionDoes.Toggle(Switch.TORCH)), ShowWhen.Always)
        }
        runBlocking { graph.settings.hideSuggestion(id) }
        val vm = ActionEditViewModel(graph, id)
        idleUntil { vm.state.value.loaded }
        vm.setShowWhen(ShowWhen.Headphones)
        vm.save()
        idleUntil { !vm.state.value.changed && !vm.state.value.saving }
        assertFalse("the page of a saved one stays", vm.state.value.done)
        assertFalse(id in runBlocking { graph.settings.hiddenSuggestions.first() })
        assertEquals(ShowWhen.Headphones, runBlocking { graph.personalActions.showWhenOf(id) })
    }

    private fun page(id: String? = null) =
        ActionEditViewModel(graph, id).also { vm -> idleUntil { vm.state.value.loaded } }

    private fun ActionEditViewModel.rows() = state.value.lines.map { it.piece.text }

    private val quiet = PlanStep("", "ringer.set", mapOf("mode" to JsonPrimitive("silent")))

    /** The page is still seen, and can be tapped, while it fades out. */
    @Test
    fun aSecondTapOnSaveDoesNotSaveAnother() {
        val vm = page()
        runBlocking { vm.setStep(null, quiet) }
        vm.save()
        idleUntil { vm.state.value.done }
        vm.save()
        repeat(20) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(STEP_MS)
        }
        assertEquals(1, runBlocking { graph.personalActions.all() }.size)
    }

    /** Steps are one plan, which asks first when that was chosen, and says then what it is about to do. */
    @Test
    fun severalStepsAreSavedAsAPlan_andChangedLater() {
        val vm = page()
        runBlocking { vm.setStep(null, quiet) }
        runBlocking { assertTrue(vm.setWords(null, "תזכיר לי לקחת כביסה")) }
        vm.setAskFirst(true)
        assertEquals(listOf("לעבור למצב שקט", "תזכורת: לקחת כביסה"), vm.rows())
        assertEquals("לעבור למצב שקט, תזכורת: לקחת כביסה", vm.state.value.name)
        vm.save()
        idleUntil { vm.state.value.done }
        val saved = runBlocking { graph.personalActions.all() }.single()
        val plan = ActionPlans.parse((saved.does as ActionDoes.RunPlan).plan)!!
        assertEquals(listOf("ringer.set", "reminders.create"), plan.steps.map { it.call })
        assertEquals("לעבור למצב שקט, ואז תזכורת: לקחת כביסה", ActionPlans.about(plan))

        val again = page(saved.id)
        assertEquals("it has no name of its own", "", again.state.value.edit.name)
        assertFalse(again.state.value.changed)
        assertTrue(again.state.value.edit.askFirst)
        again.move(again.state.value.lines.map { it.key }.reversed())
        assertEquals(listOf("תזכורת: לקחת כביסה", "לעבור למצב שקט"), again.rows())
        assertTrue(again.state.value.changed)
        again.save()
        idleUntil { !again.state.value.changed }
        val moved = runBlocking { graph.personalActions.get(saved.id) }!!
        assertEquals("תזכורת: לקחת כביסה, לעבור למצב שקט", moved.label)
    }

    /** A switch alone stays one, so that its tile shows whether it is on; with something after it, it is a step. */
    @Test
    fun aSwitchIsAStepOnlyAmongOthers() {
        val vm = page()
        runBlocking { vm.choose(null, ActionCatalog.torch) }
        vm.setSwitchMode(true)
        assertEquals(ActionDoes.Toggle(Switch.TORCH, set = true), vm.state.value.does())
        runBlocking { vm.setStep(null, quiet) }
        assertEquals(listOf("להדליק פנס", "לעבור למצב שקט"), vm.rows())
        vm.remove(1)
        assertEquals("לעבור למצב שקט", vm.state.value.removed?.words)
        vm.putBack()
        assertEquals(2, vm.state.value.lines.size)
        assertNull(vm.state.value.removed)
        vm.remove(1)
        assertEquals(ActionDoes.Toggle(Switch.TORCH, set = true), vm.state.value.does())
        // One that was picked as a step is the same switch.
        vm.remove(0)
        runBlocking { vm.setStep(null, PlanStep("", "torch.set", mapOf("state" to JsonPrimitive("off")))) }
        assertEquals(ActionDoes.Toggle(Switch.TORCH, set = false), vm.state.value.does())
    }

    /** A request joins others only when it is one step; alone it can be anything, and stays in its words. */
    @Test
    fun aRequestIsAStepOnlyWhenItIsUnderstoodAsOne() = runBlocking {
        val vm = page()
        assertTrue(vm.setWords(null, "תבשלו לי מרק"))
        assertEquals(ActionDoes.Say("תבשלו לי מרק"), vm.state.value.does())
        assertFalse("nothing can come after it", vm.canAdd())
        assertTrue(vm.setWords(0, "תדליק את הפנס"))
        assertTrue(vm.canAdd())
        vm.setStep(null, quiet)
        assertEquals(listOf("להדליק פנס", "לעבור למצב שקט"), vm.rows())
        assertFalse(vm.setWords(null, "תבשלו לי מרק"))
        // Neither can what opens a screen be put among steps.
        vm.choose(null, ActionCatalog.note)
        assertEquals(2, vm.rows().size)
        assertFalse(ActionEdit(parts = listOf(ActionPart.Whole(ActionCatalog.note.does))).goesOn)
    }

    /** "לשאול בכל פעם": a step may lack what the assistant asks for. An automation has nobody to ask, and wants it said. */
    @Test
    fun aStepMayAskEachTime() {
        val vm = page()
        runBlocking { vm.setStep(null, quiet) }
        assertTrue(runBlocking { vm.setWords(null, "תרשום פתק") })
        assertEquals(listOf("לעבור למצב שקט", "פתק"), vm.rows())
        assertEquals("העוזר ישאל: מה לרשום?", vm.state.value.lines.last().detail)
        vm.save()
        idleUntil { vm.state.value.done }
        val id = runBlocking { graph.personalActions.all() }.single().id
        val again = page(id)
        assertFalse(again.state.value.changed)
        assertEquals("העוזר ישאל: מה לרשום?", again.state.value.lines.last().detail)

        val automation = AutomationPageViewModel(graph, action = id)
        val watching = CoroutineScope(Dispatchers.Main).launch { automation.state.collect {} }
        idleUntil { !automation.state.value.loading && automation.state.value.unclear != null }
        assertEquals("פתק", automation.state.value.unclear)
        assertEquals(listOf("לעבור למצב שקט"), automation.state.value.steps.map { it.piece.text })
        watching.cancel()
    }

    /** Leaving asks only when something would be lost, and offers to save only what can be. */
    @Test
    fun leavingWithChangesAsks() {
        val done = mutableListOf<String>()
        var draft by mutableStateOf(ActionDraft(loaded = true))
        compose.setContent {
            OzerTheme(preset = StylePresets.Expressive, darkTheme = false, dynamicColor = false) {
                ActionEditScreen(
                    draft,
                    ActionEditActions(onClose = {
                        done += "closed"
                    }, onSave = { done += "save $it" }),
                )
            }
        }
        val back = compose.onNodeWithContentDescription("חזרה")
        back.performClick()
        assertEquals(listOf("closed"), done)
        draft = draft.copy(edit = ActionEdit(name = "ערב"))
        back.performClick()
        compose.onNodeWithText("לצאת בלי לשמור?").assertExists()
        compose.onNodeWithText("להישאר").performClick()
        draft = draft.copy(edit = ActionEdit(parts = listOf(ActionPart.Whole(ActionCatalog.torch.does))))
        back.performClick()
        compose.onNodeWithText("לשמור את הפעולה?").assertExists()
        // The dialog's, over the one at the top.
        compose.onAllNodesWithText("שמירה")[1].performClick()
        assertEquals(listOf("closed", "save true"), done)
    }

    /** The dots at the start of a step drag it to another place. */
    @Test
    fun aStepIsDraggedByItsDots() {
        val lines = listOf("א", "ב", "ג").map { StepLine(it, Piece(OzerIcons.Bolt, "צעד $it")) }
        var saved by mutableStateOf(lines)
        compose.setContent {
            OzerTheme(preset = StylePresets.Expressive, darkTheme = false, dynamicColor = false) {
                StepRows(saved, StepRowActions(onMove = { ids -> saved = saved.sortedBy { ids.indexOf(it.key) } }))
            }
        }
        compose.onNodeWithTag(STEP_HANDLE_TAG + "א", useUnmergedTree = true).performTouchInput { down(center) }
        repeat(8) {
            compose.onRoot().performTouchInput { moveBy(Offset(0f, 20.dp.toPx())) }
            compose.waitForIdle()
        }
        compose.onRoot().performTouchInput { up() }
        compose.waitForIdle()
        assertEquals(listOf("ב", "ג", "א"), saved.map { it.key })
    }

    private fun idleUntil(done: () -> Boolean) {
        val until = System.currentTimeMillis() + WAIT_MS
        while (!done() && System.currentTimeMillis() < until) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(STEP_MS)
        }
    }

    private fun tileEnabled(slot: Int): Boolean = app.packageManager.getComponentEnabledSetting(
        ComponentName(app, ActionPlaces.TILES[slot]),
    ) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED

    /** "הגדרות מהירות" (U45): saving puts it on the first free tile, which is then listed; deleting frees it. */
    @Test
    fun aTileIsTakenOnSavingAndFreedOnDeleting() {
        val first = ActionEditViewModel(graph, null)
        idleUntil { first.state.value.loaded }
        runBlocking { first.choose(null, ActionCatalog.find("torch")!!) }
        first.setName("פנס במדרגות")
        first.setInTile(true)
        first.save()
        idleUntil { first.state.value.done }
        val id = runBlocking { graph.personalActions.all() }.single().id
        assertEquals(listOf(id, null, null), runBlocking { graph.settings.actionTiles.first() })
        assertTrue(tileEnabled(0))
        assertFalse(tileEnabled(1))

        val again = ActionEditViewModel(graph, id)
        idleUntil { again.state.value.loaded }
        assertTrue("it says it is on a tile", again.state.value.edit.inTile)
        again.delete()
        idleUntil { again.state.value.done }
        assertEquals(listOf<String?>(null, null, null), runBlocking { graph.settings.actionTiles.first() })
        assertFalse(tileEnabled(0))
    }

    /** A screen does not open from a tile, and three taken tiles leave none for a fourth. */
    @Test
    fun aTileIsNotOfferedForAScreenOrWhenAllAreTaken() {
        assertFalse(ActionEdit(parts = listOf(ActionPart.Whole(ActionDoes.OpenScreen(AppScreen.NEW_NOTE)))).canTile)
        runBlocking { graph.settings.setActionTiles(listOf("my:a", "my:b", "my:c")) }
        val vm = ActionEditViewModel(graph, null)
        idleUntil { vm.state.value.tilesFull }
        assertTrue(vm.state.value.tilesFull)
    }
}

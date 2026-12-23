package io.github.efrul.ozersheli.ui.actions

import android.app.Application
import android.content.ComponentName
import android.content.pm.PackageManager
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.actions.ActionPlaces
import io.github.efrul.ozersheli.actions.ActionPlans
import io.github.efrul.ozersheli.data.action.Action
import io.github.efrul.ozersheli.data.action.ActionCatalog
import io.github.efrul.ozersheli.data.action.ActionDoes
import io.github.efrul.ozersheli.data.action.AppScreen
import io.github.efrul.ozersheli.data.action.ShowWhen
import io.github.efrul.ozersheli.data.action.Switch
import io.github.efrul.ozersheli.data.db.OzerDatabase
import io.github.efrul.ozersheli.designsystem.icon.ShortcutIcon
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.designsystem.theme.StylePresets
import io.github.efrul.ozersheli.screenshots.WidgetShots
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The editor of a personal action (U17): choose what it does, name it, save it into "גישה מהירה". */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "he-rIL-ldrtl-w411dp-h891dp-xhdpi", application = Application::class)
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
    fun saidWithItsNameItOpensWithTheNameAndTheRequest() {
        // "כשאני אומר שלום בית תתקשר לנועה" (U57): understanding skipped "שלום", the request still has it.
        graph.lastRequestText = "כשאני אומר שלום בית תתקשר לנועה"
        val draft = ActionEditViewModel(graph, null, said = "בית תתקשר לנועה").state.value
        assertEquals("שלום בית", draft.name)
        assertEquals(ActionDoes.Say("תתקשר לנועה"), draft.does)
        assertTrue(draft.canSave)
    }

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
                        onChoose = vm::choose,
                        onSwitchMode = vm::setSwitchMode,
                        onSave = vm::save,
                    ),
                )
            }
        }
        compose.onNodeWithText("שמירה").assertIsNotEnabled()
        compose.onNodeWithText("בחירת פעולה").performClick()
        compose.onNodeWithText("פנס").performClick()
        compose.onNodeWithText("הדלקה").performClick()
        // The name starts as what was chosen, until it is given one.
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
        vm.setRequest("תנווט הביתה")
        vm.setName("לנווט הביתה")
        assertEquals(ShortcutIcon.HOME, vm.state.value.drawn)
        vm.choose(ActionCatalog.find("torch")!!)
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
        assertEquals(ShortcutIcon.HOME, again.state.value.icon)
        runBlocking { graph.personalActions.save(saved.copy(icon = "torch")) }
        val fitting = ActionEditViewModel(graph, saved.id)
        idleUntil { fitting.state.value.loaded }
        assertEquals(null, fitting.state.value.icon)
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
        assertEquals(ShowWhen.Headphones, vm.state.value.showWhen)
        idleUntil { vm.state.value.condition != null }
        compose.onNodeWithText("לא להציע").assertDoesNotExist()
        compose.onNodeWithText(vm.state.value.condition!!.text).assertExists()
        compose.onNodeWithContentDescription("הסרת התנאי").performClick()
        assertEquals(ShowWhen.Always, vm.state.value.showWhen)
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
        idleUntil { vm.state.value.done }
        assertFalse(id in runBlocking { graph.settings.hiddenSuggestions.first() })
        assertEquals(ShowWhen.Headphones, runBlocking { graph.personalActions.showWhenOf(id) })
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
        first.choose(ActionCatalog.find("torch")!!)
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
        assertTrue("it says it is on a tile", again.state.value.inTile)
        again.delete()
        idleUntil { again.state.value.done }
        assertEquals(listOf<String?>(null, null, null), runBlocking { graph.settings.actionTiles.first() })
        assertFalse(tileEnabled(0))
    }

    /** A screen does not open from a tile, and three taken tiles leave none for a fourth. */
    @Test
    fun aTileIsNotOfferedForAScreenOrWhenAllAreTaken() {
        assertFalse(ActionDraft(does = ActionDoes.OpenScreen(AppScreen.NEW_NOTE)).canTile)
        runBlocking { graph.settings.setActionTiles(listOf("my:a", "my:b", "my:c")) }
        val vm = ActionEditViewModel(graph, null)
        idleUntil { vm.state.value.tilesFull }
        assertTrue(vm.state.value.tilesFull)
    }
}

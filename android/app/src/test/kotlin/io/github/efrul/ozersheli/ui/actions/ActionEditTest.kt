package io.github.efrul.ozersheli.ui.actions

import android.app.Application
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.actions.ActionPlans
import io.github.efrul.ozersheli.data.action.ActionCatalog
import io.github.efrul.ozersheli.data.action.ActionDoes
import io.github.efrul.ozersheli.data.action.ShowWhen
import io.github.efrul.ozersheli.data.action.Switch
import io.github.efrul.ozersheli.data.db.OzerDatabase
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.designsystem.theme.StylePresets
import io.github.efrul.ozersheli.screenshots.WidgetShots
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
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

    /** "מתי להציג" reaches the engine as plan conditions, checked by the tools of automations in the real packs. */
    @Test
    fun aConditionIsCheckedByTheEngine() = runBlocking {
        val now = java.time.LocalTime.now(graph.clock)
        val around = ShowWhen.Hours(now.minusHours(1), now.plusHours(1))
        val later = ShowWhen.Hours(now.plusHours(2), now.plusHours(3))
        assertEquals(true, graph.engine.holds(ActionPlans.conditions(around)!!))
        assertEquals(false, graph.engine.holds(ActionPlans.conditions(later)!!))
        assertEquals(null, ActionPlans.conditions(ShowWhen.Always))
    }

    @Test
    fun theChipsChooseWhenToShowIt() {
        var chosen: ShowWhen? = null
        compose.setContent {
            OzerTheme(preset = StylePresets.Expressive, darkTheme = false, dynamicColor = false) {
                ActionEditScreen(ActionDraft(loaded = true), ActionEditActions(onShowWhen = { chosen = it }))
            }
        }
        compose.onNodeWithText("בשעות").performClick()
        assertEquals(ShowWhen.Hours(java.time.LocalTime.of(19, 0), java.time.LocalTime.of(23, 0)), chosen)
        compose.onNodeWithText("באוזניות").performClick()
        assertEquals(ShowWhen.Headphones, chosen)
    }
}

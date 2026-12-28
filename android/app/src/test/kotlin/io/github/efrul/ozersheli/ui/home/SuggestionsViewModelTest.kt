package io.github.efrul.ozersheli.ui.home

import android.app.Application
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.PlainApp
import io.github.efrul.ozersheli.data.action.Action
import io.github.efrul.ozersheli.data.action.ActionCatalog
import io.github.efrul.ozersheli.data.action.ActionDoes
import io.github.efrul.ozersheli.data.action.ShowWhen
import io.github.efrul.ozersheli.data.db.OzerDatabase
import io.github.efrul.ozersheli.data.suggest.SuggestionTiming
import io.github.efrul.ozersheli.screenshots.WidgetShots
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.LocalTime

/** When each action is suggested, as it is saved, and what the dashboard suggests by it. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "he-rIL", application = PlainApp::class)
class SuggestionsViewModelTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val graph = AppGraph(app, WidgetShots.clock, OzerDatabase::inMemory)
    private val vm = SuggestionsViewModel(graph)
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val now = LocalTime.now(WidgetShots.clock)

    /** Around the hour of the test, and after it. */
    private val holds = ShowWhen.Hours(now.minusHours(1), now.plusHours(1))
    private val later = ShowWhen.Hours(now.plusHours(2), now.plusHours(3))

    init {
        scope.launch { vm.state.collect {} }
    }

    @After
    fun done() = scope.cancel()

    private fun until(what: String, done: () -> Boolean) {
        val end = System.currentTimeMillis() + 15_000
        while (!done() && System.currentTimeMillis() < end) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(20)
        }
        assertTrue(what, done())
    }

    private fun row(id: String) = vm.state.value.rows.firstOrNull { it.action.id == id }

    /**
     * Whether the dashboard suggests it: first comes what is known at once, and then what was checked. The main looper
     * keeps running meanwhile, as in the app: what the screen itself is asking may hold what is waited for here.
     */
    private fun suggests(id: String, wait: Long = 10_000): Boolean {
        val found = scope.async(Dispatchers.IO) {
            withTimeoutOrNull(wait) { graph.suggestions.observe().first { list -> list.any { it.id == id } } } != null
        }
        until("the suggestions were read") { found.isCompleted }
        return runBlocking { found.await() }
    }

    @Test
    fun anActionOfTheAppIsSuggestedWhileItsConditionHolds() {
        // The settings are one file for all the tests, and another one may have chosen "גישה מהירה", which has it too.
        runBlocking { graph.settings.setQuickActions(ActionCatalog.QUICK_DEFAULT) }
        until("the list is read") { !vm.state.value.loading }
        assertNull("the habits do not suggest it", row(ActionCatalog.STOPWATCH))
        assertTrue(ActionCatalog.STOPWATCH in vm.state.value.more.map { it.id })

        val stopwatch = ActionCatalog.find(ActionCatalog.STOPWATCH)!!
        vm.setTiming(stopwatch, SuggestionTiming.Condition(holds), byHabits = false)
        until("it is in the list, with its condition in words") { row(ActionCatalog.STOPWATCH)?.detail.orEmpty() != "" }
        val from = "%02d:%02d".format(holds.from.hour, holds.from.minute)
        assertTrue(row(ActionCatalog.STOPWATCH)!!.detail, from in row(ActionCatalog.STOPWATCH)!!.detail)
        assertNull("hours need no permission", row(ActionCatalog.STOPWATCH)!!.missing)
        assertTrue("it is suggested now", suggests(ActionCatalog.STOPWATCH))

        vm.setTiming(stopwatch, SuggestionTiming.Condition(later), byHabits = false)
        until("the condition changed") { row(ActionCatalog.STOPWATCH)?.show == later }
        assertFalse("not now", suggests(ActionCatalog.STOPWATCH, wait = 1_000))

        vm.setTiming(stopwatch, SuggestionTiming.Never, byHabits = false)
        until("without its condition it leaves the list") { row(ActionCatalog.STOPWATCH) == null }
        assertTrue(ActionCatalog.STOPWATCH in vm.state.value.more.map { it.id })
    }

    @Test
    fun whatTheHabitsSuggestIsHiddenAndBroughtBack() {
        until("the list is read") { vm.state.value.rows.any { it.choice.byHabits } }
        val action = vm.state.value.rows.first { it.choice.byHabits && !it.choice.pinned }.action
        vm.setTiming(action, SuggestionTiming.Never, byHabits = true)
        until("it is not suggested") { row(action.id)?.choice?.timing == SuggestionTiming.Never }
        assertFalse(suggests(action.id, wait = 1_000))
        vm.setTiming(action, SuggestionTiming.Habits, byHabits = true)
        until("it is back") { row(action.id)?.choice?.timing == SuggestionTiming.Habits }
    }

    /** The condition of the user's own action is the one its editor shows, and choosing one here brings it back too. */
    @Test
    fun anActionOfTheUsersKeepsItsConditionWithIt() {
        val id = runBlocking {
            graph.personalActions.save(Action("", "לשיר", "mic", ActionDoes.Say("תשיר")), ShowWhen.Always)
        }
        until("it can be suggested") { vm.state.value.more.any { it.id == id } }
        val own = vm.state.value.more.first { it.id == id }
        assertEquals("the user's own actions are first", id, vm.state.value.more.first().id)
        vm.setTiming(own, SuggestionTiming.Condition(ShowWhen.Headphones), byHabits = false)
        until("it is in the list") { row(id) != null }
        assertEquals(ShowWhen.Headphones, runBlocking { graph.personalActions.showWhenOf(id) })
        assertTrue(row(id)!!.own)
    }
}

package io.github.efrul.ozersheli.ui.calendar

import android.app.Application
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.PlainApp
import io.github.efrul.ozersheli.data.db.OzerDatabase
import io.github.efrul.ozersheli.data.model.CalendarEvent
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.designsystem.theme.StylePresets
import io.github.efrul.ozersheli.ui.common.LocalMessages
import io.github.efrul.ozersheli.ui.common.Messages
import io.github.efrul.ozersheli.ui.common.OzerSnackbarHost
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

/** What was written in the editor of an event is not lost: not by leaving it, not by a turn of the phone, not by the bin. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "he-rIL-ldrtl-w411dp-h891dp-xhdpi", application = PlainApp::class)
class EventEditorTest {
    @get:Rule
    val compose = createComposeRule()

    private val zone = ZoneId.of("Asia/Jerusalem")
    private val now = ZonedDateTime.of(2026, 12, 16, 8, 30, 0, 0, zone)
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val graph = AppGraph(app, Clock.fixed(now.toInstant(), zone), OzerDatabase::inMemory)
    private val scope = CoroutineScope(Dispatchers.Main)
    private val messages = Messages(scope)
    private var left = 0
    private val saved = mutableListOf<LocalDate>()

    private val question get() = compose.onNodeWithText("לשמור את האירוע?")

    @After
    fun close() {
        scope.cancel()
        graph.appScope.cancel()
    }

    private fun meeting(): CalendarEvent = runBlocking {
        val at = now.withHour(17).toInstant().toEpochMilli()
        graph.events.save(CalendarEvent(title = "אסיפת הורים", startAt = at, createdAt = 0, updatedAt = 0))
    }

    private fun start(id: Long, tester: StateRestorationTester? = null, title: String? = null) {
        val content = @Composable {
            OzerTheme(preset = StylePresets.Expressive, darkTheme = false, dynamicColor = false) {
                CompositionLocalProvider(LocalMessages provides messages) {
                    EventDestination(graph, id, date = null, onClose = { left++ }, onSaved = { saved += it })
                    OzerSnackbarHost(messages.host)
                }
            }
        }
        if (tester == null) compose.setContent(content) else tester.setContent(content)
        if (title == null) await("שמירה") else await(title)
    }

    private fun await(text: String) =
        compose.waitUntil(10_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

    private fun closeIt() = compose.onNodeWithContentDescription("סגירה").performClick()

    @Test
    fun aDeletedEventIsBroughtBackAsItWas() {
        val event = meeting()
        start(event.id, title = event.title)
        compose.onNodeWithContentDescription("מחיקה").performClick()
        await("מחקתי את „אסיפת הורים”")
        assertEquals(1, left)
        assertNull(runBlocking { graph.events.get(event.id) })
        compose.onNodeWithText("ביטול").performClick()
        compose.waitUntil(10_000) {
            // The message answers on the main thread, which moves only when the screen is asked for.
            compose.waitForIdle()
            runBlocking { graph.events.get(event.id) } != null
        }
        assertEquals(event, runBlocking { graph.events.get(event.id) })
    }

    @Test
    fun leavingAsksOnlyWhenSomethingChanged() {
        val event = meeting()
        start(event.id, title = event.title)
        closeIt()
        compose.runOnIdle { assertEquals(1, left) }
        compose.onNode(hasSetTextAction() and hasText(event.title)).performTextReplacement("אסיפת מורים")
        closeIt()
        question.assertIsDisplayed()
        compose.runOnIdle { assertEquals(1, left) }
        compose.onNodeWithText("לא לשמור").performClick()
        compose.runOnIdle { assertEquals(2, left) }
        assertEquals("אסיפת הורים", runBlocking { graph.events.get(event.id) }?.title)
    }

    @Test
    fun twoTapsOnSaveSaveOneEvent() {
        start(0)
        compose.onAllNodes(hasSetTextAction())[0].performTextReplacement("פגישה עם דני")
        compose.onNodeWithText("שמירה").performClick()
        compose.onNodeWithText("שמירה").performClick()
        compose.waitUntil(10_000) { saved.isNotEmpty() }
        // The screen is still here, as it is while it fades.
        compose.onNodeWithText("שמירה").performClick()
        compose.waitForIdle()
        assertEquals(1, saved.size)
        val events = runBlocking { graph.events.between(now.minusDays(1).toInstant(), now.plusDays(1).toInstant()) }
        assertEquals(listOf("פגישה עם דני"), events.map { it.title })
    }

    @Test
    fun aNewEventStaysWhenThePhoneIsTurned() {
        val tester = StateRestorationTester(compose)
        start(0, tester)
        compose.onAllNodes(hasSetTextAction())[0].performTextReplacement("פגישה עם דני")
        compose.onNodeWithText("כל שבוע").performClick()
        tester.emulateSavedInstanceStateRestore()
        await("פגישה עם דני")
        compose.onNodeWithText("שמירה").performClick()
        compose.waitUntil(10_000) { saved.isNotEmpty() }
        val event = runBlocking {
            graph.events.between(now.minusDays(1).toInstant(), now.plusDays(1).toInstant())
        }.single()
        assertEquals("פגישה עם דני", event.title)
        assertEquals("WEEKLY", event.repeat.name)
    }
}

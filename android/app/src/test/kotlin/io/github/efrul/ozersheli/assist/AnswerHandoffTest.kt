package io.github.efrul.ozersheli.assist

import android.app.Application
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.MainActivity
import io.github.efrul.ozersheli.engine.AssistantEngine
import io.github.efrul.ozersheli.engine.Request
import io.github.efrul.ozersheli.engine.Response
import io.github.efrul.ozersheli.engine.ResultCard
import io.github.efrul.ozersheli.ui.navigation.EventRoute
import io.github.efrul.ozersheli.ui.navigation.ListRoute
import io.github.efrul.ozersheli.ui.navigation.MinyanimRoute
import io.github.efrul.ozersheli.ui.navigation.NoteRoute
import io.github.efrul.ozersheli.ui.navigation.NotesRoute
import io.github.efrul.ozersheli.ui.navigation.RemindersRoute
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.Clock

/** Opening the app from the assistant window keeps the answer (docs/design/screens.md §3, the use review, U5). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class AnswerHandoffTest {
    private val app: Application = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        AnswerHandoff.take()
    }

    private fun TestScope.controller(answer: Response) = AssistantController(
        engine = object : AssistantEngine {
            override suspend fun handle(request: Request) = answer

            override suspend fun confirm(token: String) = answer

            override suspend fun undo() = answer
        },
        scope = this,
        speech = null,
        clock = Clock.systemUTC(),
        otherLabel = "אחר…",
        failedSay = { "" },
    )

    @Test
    fun `an answer goes on in the dashboard, which is opened for it`() = runTest {
        val times = "זמני היום\nזריחה: 06:30\nשקיעה: 16:38"
        val c = controller(Response.Done(times, ResultCard("זמני היום", toolId = "zmanim.day")))
        c.submitText("מה הזמנים של היום")
        advanceUntilIdle()
        assertEquals(Intent.ACTION_MAIN, c.openAppIntent(app).action)
        val shown = AnswerHandoff.take()!!
        assertEquals("מה הזמנים של היום", shown.state.heard)
        assertEquals(listOf("זריחה: 06:30", "שקיעה: 16:38"), shown.state.result?.lines)
        assertNull("taken once", AnswerHandoff.take())
    }

    @Test
    fun `what was changed is on its screen, and a list that was only read stays an answer`() = runTest {
        val added = controller(Response.Done("הוספתי חלב.", ResultCard("רשימה", toolId = "lists.add"), undoable = true))
        added.submitText("תוסיף חלב")
        advanceUntilIdle()
        assertEquals(MainActivity.ACTION_OPEN_LISTS, added.openAppIntent(app).action)
        assertNull(AnswerHandoff.take())

        val read = controller(Response.Done("ברשימה: חלב, לחם.", ResultCard("רשימה", toolId = "lists.show")))
        read.submitText("מה ברשימה")
        advanceUntilIdle()
        assertEquals(Intent.ACTION_MAIN, read.openAppIntent(app).action)
        assertEquals("ברשימה: חלב, לחם.", AnswerHandoff.take()?.state?.result?.title)
    }

    @Test
    fun `what was made opens itself, and what was deleted the screen it was on`() = runTest {
        suspend fun route(tool: String, vararg data: Pair<String, Any?>): Any? {
            val c =
                controller(Response.Done("בוצע.", ResultCard("", toolId = tool, data = mapOf(*data)), undoable = true))
            c.submitText("בקשה")
            testScheduler.advanceUntilIdle()
            return MainActivity.routeFor(c.openAppIntent(app))
        }
        assertEquals(NoteRoute(3), route("notes.create", "id" to 3L))
        assertEquals(NoteRoute(3), route("screen.note", "id" to 3L))
        assertEquals(NotesRoute, route("notes.delete", "id" to 3L))
        assertEquals(ListRoute(4), route("lists.add", "listId" to 4L))
        assertEquals(RemindersRoute(id = 5), route("reminders.create", "id" to 5L))
        assertEquals(RemindersRoute(), route("reminders.cancel", "id" to 5L))
        assertEquals(EventRoute(id = 6), route("calendar.add", "id" to 6L))
        assertEquals(MinyanimRoute, route("minyan.add", "id" to "7"))
    }

    @Test
    fun `an answer waits a minute, long enough to unlock the phone`() {
        val answer = ShownAnswer(AssistantUiState(), null)
        AnswerHandoff.put(answer, now = 10_000L)
        assertSame(answer, AnswerHandoff.take(now = 40_000L))
        AnswerHandoff.put(answer, now = 10_000L)
        assertNull(AnswerHandoff.take(now = 75_000L))
    }
}

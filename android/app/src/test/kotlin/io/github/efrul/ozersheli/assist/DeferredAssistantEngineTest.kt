package io.github.efrul.ozersheli.assist

import io.github.efrul.ozersheli.engine.AssistantEngine
import io.github.efrul.ozersheli.engine.Request
import io.github.efrul.ozersheli.engine.Response
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DeferredAssistantEngineTest {
    private class Named(private val name: String) : AssistantEngine {
        override suspend fun handle(request: Request): Response = Response.Done(name)

        override suspend fun confirm(token: String): Response = Response.Done("$name confirm")

        override suspend fun undo(): Response = Response.Done("$name undo")
    }

    // Not backgroundScope: it would report the failed build of the last test as a test failure.
    private fun TestScope.deferred(create: () -> AssistantEngine) = DeferredAssistantEngine(
        CoroutineScope(SupervisorJob()),
        StandardTestDispatcher(testScheduler),
        create = create,
    )

    @Test
    fun `builds the engine once, on first use or at warm-up`() = runTest {
        var built = 0
        val engine = deferred {
            built++
            Named("first")
        }
        assertEquals(0, built)
        engine.warmUp()
        runCurrent()
        assertEquals(1, built)
        assertEquals(Response.Done("first"), engine.handle(Request("שלום")))
        assertEquals(Response.Done("first undo"), engine.undo())
        assertEquals(1, built)
    }

    @Test
    fun `reload switches to a new engine`() = runTest {
        var built = 0
        val engine = deferred {
            built++
            Named("engine $built")
        }
        assertEquals(Response.Done("engine 1"), engine.handle(Request("שלום")))
        engine.reload()
        assertEquals(Response.Done("engine 2"), engine.handle(Request("שלום")))
        assertEquals(Response.Done("engine 2 confirm"), engine.confirm("token"))
    }

    /** "לא קיבלתי מסלול" for a location that is off says nothing: the reason's own text takes its place. */
    @Test
    fun `a failure with a known reason is said in its own words`() = runTest {
        val failing = object : AssistantEngine {
            override suspend fun handle(request: Request): Response = Response.Failed("לא הצלחתי.", request.text)

            override suspend fun confirm(token: String): Response = Response.Failed("לא הצלחתי.", token)

            override suspend fun undo(): Response = Response.Done("")
        }
        val engine = DeferredAssistantEngine(
            CoroutineScope(SupervisorJob()),
            StandardTestDispatcher(testScheduler),
            explain = { if (it == "location off") "המיקום כבוי." else null },
        ) { failing }
        assertEquals(Response.Failed("המיקום כבוי.", "location off"), engine.handle(Request("location off")))
        assertEquals(Response.Failed("המיקום כבוי.", "location off"), engine.confirm("location off"))
        assertEquals(Response.Failed("לא הצלחתי.", "http 500"), engine.handle(Request("http 500")))
    }

    @Test
    fun `a failed build is tried again`() = runTest {
        var attempts = 0
        val engine = deferred {
            attempts++
            check(attempts > 1) { "assets not ready" }
            Named("ok")
        }
        assertEquals(Response.Done("ok"), engine.handle(Request("שלום")))
        assertEquals(2, attempts)
    }
}

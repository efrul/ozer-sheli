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
    private fun TestScope.deferred(create: () -> AssistantEngine) =
        DeferredAssistantEngine(CoroutineScope(SupervisorJob()), StandardTestDispatcher(testScheduler), create)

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

package io.github.efrul.ozersheli.assist

import io.github.efrul.ozersheli.engine.AssistantEngine
import io.github.efrul.ozersheli.engine.AutomationCheck
import io.github.efrul.ozersheli.engine.AutomationDraftParts
import io.github.efrul.ozersheli.engine.AutomationRunner
import io.github.efrul.ozersheli.engine.AutomationStep
import io.github.efrul.ozersheli.engine.AutomationTool
import io.github.efrul.ozersheli.engine.CallPreview
import io.github.efrul.ozersheli.engine.Meaning
import io.github.efrul.ozersheli.engine.Plan
import io.github.efrul.ozersheli.engine.PlanCall
import io.github.efrul.ozersheli.engine.Request
import io.github.efrul.ozersheli.engine.Response
import io.github.efrul.ozersheli.engine.RunReport
import io.github.efrul.ozersheli.engine.Understood
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import java.util.concurrent.atomic.AtomicReference

/**
 * The engine the app hands out right away, while the real one is built in the background: reading the packs and
 * compiling their templates takes too long for the main thread, where the assistant window and the screens are
 * created. A request that comes before the engine is ready waits for it.
 *
 * [reload] builds a new engine after packs are installed or removed, or the user's places got other names; requests use
 * it once it is ready, and a pending question of the old one is dropped with it. What can be undone stays when [create]
 * gives every engine the same `UndoStack`.
 *
 * [explain] gives a clearer text than the tool's own for a failure's reason ([Failures]), or null to keep the tool's;
 * what is shown and what is said are then the same.
 */
class DeferredAssistantEngine(
    private val scope: CoroutineScope,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val explain: (reason: String?) -> String? = { null },
    private val create: () -> AssistantEngine,
) : AssistantEngine {
    private val current = AtomicReference(build())

    /** Starts building now, so the first request does not wait. */
    fun warmUp() {
        current.get().start()
    }

    /** Builds a new engine with the packs as they are now. */
    fun reload() {
        val next = build()
        current.set(next)
        next.start()
    }

    /** The engine that answered last, for [lastUnderstood]. */
    @Volatile
    private var answered: AssistantEngine? = null

    override suspend fun handle(request: Request): Response =
        engine().also { answered = it }.handle(request).explained()

    override suspend fun confirm(token: String): Response = engine().confirm(token).explained()

    override suspend fun undo(): Response = engine().undo()

    override suspend fun run(plan: Plan, label: String, onRan: (suspend (RunReport) -> Unit)?): Response =
        engine().also { answered = it }.run(plan, label, onRan).explained()

    override suspend fun holds(plan: Plan): Boolean? = engine().holds(plan)

    override suspend fun automationTools(): List<AutomationTool> = engine().automationTools()

    override suspend fun step(text: String, open: Boolean): AutomationStep? = engine().step(text, open)

    override suspend fun questions(call: PlanCall): List<String> = engine().questions(call)

    override suspend fun describe(call: PlanCall): String? = engine().describe(call)

    override suspend fun preview(call: PlanCall): CallPreview? = engine().preview(call)

    override suspend fun draft(text: String): AutomationDraftParts? = engine().draft(text)

    override suspend fun toEdit(token: String): AutomationDraftParts? = engine().toEdit(token)

    override suspend fun check(plan: Plan, steps: List<String>): AutomationCheck = engine().check(plan, steps)

    override suspend fun automations(): AutomationRunner? = engine().automations()

    override suspend fun meaning(text: String): Meaning? = engine().meaning(text)

    override fun lastUnderstood(): Understood? = answered?.lastUnderstood()

    /** What failed in the app's own words, after what was done before it. */
    private fun Response.explained(): Response {
        val why = (this as? Response.Failed)?.let { explain(it.reason) } ?: return this
        return copy(say = listOfNotNull(done, why).joinToString(" "))
    }

    private suspend fun engine(): AssistantEngine {
        val deferred = current.get()
        return try {
            deferred.await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // The build failed: try once more for this request, so one bad moment is not permanent.
            current.compareAndSet(deferred, build())
            current.get().await()
        }
    }

    private fun build(): Deferred<AssistantEngine> = scope.async(dispatcher, start = CoroutineStart.LAZY) { create() }
}

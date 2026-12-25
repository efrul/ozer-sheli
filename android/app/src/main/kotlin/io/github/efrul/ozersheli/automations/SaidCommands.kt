package io.github.efrul.ozersheli.automations

import io.github.efrul.ozersheli.automations.AutomationManager.Companion.plan
import io.github.efrul.ozersheli.automations.AutomationManager.Companion.watched
import io.github.efrul.ozersheli.builtins.TriggerSaid
import io.github.efrul.ozersheli.data.model.SavedAutomation
import io.github.efrul.ozersheli.data.repo.AutomationsRepository
import io.github.efrul.ozersheli.engine.AssistantEngine
import io.github.efrul.ozersheli.engine.ConfirmOption
import io.github.efrul.ozersheli.engine.Plan
import io.github.efrul.ozersheli.engine.PlanCall
import io.github.efrul.ozersheli.engine.PlanKind
import io.github.efrul.ozersheli.engine.Request
import io.github.efrul.ozersheli.engine.Response
import io.github.efrul.ozersheli.nlu.Lexicon
import io.github.efrul.ozersheli.nlu.SaidPhrases
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * The user's own commands ("פקודות", docs/platform/automation.md §3.2): the automations that are on and wait for what is
 * said to the assistant. A request that says one runs its steps in the request's place, with the answer, the undo and
 * the locked phone's rule that asking for those steps has.
 *
 * What a command does was approved when it was saved, so nothing of it is asked again, unless it is set to ask. It runs
 * as often as it is said, and "השהיית כל האוטומציות" does not stop it: that is for what runs by itself.
 *
 * @param lexicon the words said around any request, which a command is found between. Not read on the main thread.
 */
class SaidCommands(
    private val repository: AutomationsRepository,
    private val manager: AutomationManager,
    private val engine: () -> AssistantEngine,
    private val lexicon: () -> Lexicon,
) {
    /** A command: its automation, what it does, and the ways to say it, the first as its name. */
    data class Command(val saved: SavedAutomation, val plan: Plan, val phrases: List<String>) {
        val name: String get() = saved.name?.trim()?.ifEmpty { null } ?: phrases.first()
    }

    private var compare: Pair<Lexicon, SaidPhrases>? = null

    /** The commands that are on, the newest first. */
    suspend fun all(): List<Command> = repository.watchingNow().asReversed().mapNotNull { saved ->
        val phrases = armed(saved)
        if (phrases.isEmpty()) null else plan(saved)?.let { Command(saved, it, phrases) }
    }

    /**
     * Runs the command that [request] says and returns its answer, or null when it says none. Of several with the same
     * words the newest whose conditions hold runs. When none of them hold, the newest says so and does nothing.
     */
    suspend fun run(request: Request): Response? {
        // Most requests, on most phones: nothing to compare with.
        val commands = all().ifEmpty { return null }
        val said = withContext(Dispatchers.Default) { said(request, commands) }
        val engine = engine()
        val command = said.firstOrNull { engine.holds(it.plan) == true } ?: said.firstOrNull() ?: return null
        val confirm = if (command.saved.askFirst) ConfirmOption.ALWAYS else ConfirmOption.NEVER
        val plan = command.plan.copy(
            kind = PlanKind.IMMEDIATE,
            trigger = null,
            options = command.plan.options.copy(confirm = confirm),
        )
        return engine.run(plan, command.name) { report -> manager.said(command.saved.id, report) }
    }

    /** The newest command that [phrase] says already, other than the one with the id [except]. */
    suspend fun same(phrase: String, except: String? = null): Command? {
        val others = all().filter { it.saved.id != except }.ifEmpty { return null }
        return withContext(Dispatchers.Default) { said(Request(phrase), others) }.firstOrNull()
    }

    /** The [commands] whose words [request] says: as it was heard first, and only then as it may have been said. */
    private fun said(request: Request, commands: List<Command>): List<Command> {
        val compare = compare()
        return (listOf(request.text) + request.alternatives).firstNotNullOfOrNull { text ->
            commands.filter { command -> command.phrases.any { compare.isSaid(it, text) } }.ifEmpty { null }
        }.orEmpty()
    }

    @Synchronized
    private fun compare(): SaidPhrases {
        val words = lexicon()
        compare?.let { (of, phrases) -> if (of === words) return phrases }
        return SaidPhrases(words).also { compare = words to it }
    }

    companion object {
        /** The tool whose words make an automation a command. */
        const val TOOL = "trigger.said"

        /** Whether [saved] waits for what is said to the assistant, on or off. */
        fun isCommand(saved: SavedAutomation): Boolean = saved.triggerTool == TOOL

        /** The ways to say the command [saved], on or off, the first as its name; none when it is no command. */
        fun phrases(saved: SavedAutomation): List<String> {
            if (!isCommand(saved)) return emptyList()
            return armed(saved).ifEmpty { plan(saved)?.trigger?.let(::phrases).orEmpty() }
        }

        /** The words that the call [trigger] of [TOOL] waits for, or none when it is another trigger's. */
        fun phrases(trigger: PlanCall): List<String> {
            if (trigger.call != TOOL) return emptyList()
            fun arg(name: String) = (trigger.args[name] as? JsonPrimitive)?.contentOrNull
            return TriggerSaid.phrases(arg("phrase"), arg("also"))
        }

        /** The call of [TOOL] that waits for [phrases], the first of them as the name of the command. */
        fun trigger(phrases: List<String>): PlanCall = PlanCall(
            TOOL,
            buildMap {
                phrases.firstOrNull()?.let { put("phrase", JsonPrimitive(it)) }
                if (phrases.size > 1) put("also", JsonPrimitive(phrases.drop(1).joinToString("\n")))
            },
        )

        /** What [saved] is armed for: the words of a command that is on. */
        private fun armed(saved: SavedAutomation): List<String> =
            saved.watched()?.let { TriggerSaid.phrases(it) }.orEmpty()
    }
}

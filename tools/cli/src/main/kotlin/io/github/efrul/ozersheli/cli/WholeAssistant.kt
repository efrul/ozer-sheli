package io.github.efrul.ozersheli.cli

import io.github.efrul.ozersheli.builtins.PureBuiltins
import io.github.efrul.ozersheli.engine.DefaultAssistantEngine
import io.github.efrul.ozersheli.engine.EngineOptions
import io.github.efrul.ozersheli.engine.Expected
import io.github.efrul.ozersheli.engine.Meaning
import io.github.efrul.ozersheli.nlu.NluConfig
import io.github.efrul.ozersheli.nlu.Recognizer
import io.github.efrul.ozersheli.nlu.ToolGuesser
import io.github.efrul.ozersheli.skills.SkillRegistry
import kotlinx.coroutines.runBlocking
import java.time.Clock
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * The engine of the app with the learned layer, asked what it would do with requests of the benchmark
 * ([io.github.efrul.ozersheli.engine.AssistantEngine.meaning]), as "בדיקת ההבנה" in the app asks it. The other metrics
 * are of the recognizer, which reads a request as one and as several apart; here the engine chooses between the two.
 */
class WholeAssistant(
    private val env: CommandEnv,
    private val registry: SkillRegistry,
    private val recognizer: Recognizer,
    private val config: NluConfig,
    private val learned: ToolGuesser?,
) {
    data class Marked(val expected: Expected, val mark: Expected.Mark, val meaning: Meaning?) {
        fun describe(): String {
            val meant = expected.tools.joinToString(" + ").ifEmpty { "nothing" }
            val got = meaning?.readings?.joinToString { it.toolId }.orEmpty().ifEmpty { "nothing" }
            return "\"${expected.text}\": expected $meant, ${meaning?.does?.name?.lowercase() ?: "fails"} $got"
        }
    }

    private val apps = env.project.installedApps()
    private val known = env.project.knownNames()

    /** An engine answers one request at a time, so each has one of its own; what is slow to build they share. */
    fun mark(cases: List<BenchCase>): List<Marked> =
        cases.filterNot { it.isFuture || it.group == BenchGroup.NOISY }.parallelStream().map { case ->
            val expected =
                Expected(case.text, case.plan?.steps ?: listOfNotNull(case.tool), several = case.plan != null)
            val meaning = runBlocking { engine(case.now ?: LocalDateTime.now()).meaning(case.text) }
            Marked(expected, expected.mark(meaning), meaning)
        }.toList()

    private fun engine(now: LocalDateTime): DefaultAssistantEngine {
        val zone = ZoneId.systemDefault()
        return DefaultAssistantEngine(
            recognizer,
            registry,
            builtins,
            DryRun.launcher,
            clock = Clock.fixed(now.atZone(zone).toInstant(), zone),
            config = config,
            options = PureBuiltins.engineOptions(
                EngineOptions(dryRun = true, apps = { apps }, known = { known }, guesser = learned),
            ),
        )
    }

    private val builtins = PureBuiltins.all(numbers = env.wiring.numbers) + DryRun.platformBuiltins()
}

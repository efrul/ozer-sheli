package io.github.efrul.ozersheli.cli

import io.github.efrul.ozersheli.engine.Expected
import io.github.efrul.ozersheli.nlu.NluConfig
import io.github.efrul.ozersheli.nlu.ToolGuesser
import io.github.efrul.ozersheli.skills.PackTester
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import java.nio.file.Files
import java.nio.file.Path
import java.time.LocalDate
import kotlin.io.path.isDirectory
import kotlin.io.path.isRegularFile
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name
import kotlin.io.path.readText
import kotlin.io.path.writeText

/**
 * `ozer bench`: the NLU benchmark (docs/nlu/evaluation.md) against all installed packs. Exit code 1 when a metric or
 * an intent dropped by more than one point against the baseline; without a baseline it only reports.
 */
class BenchCommand(private val env: CommandEnv) {
    private val console = env.console
    private val workspace = env.workspace

    fun run(): Int {
        env.args.value("added")?.let { return AddedBench(env, workspace.path(it)).run() }
        val defaultData = workspace.defaultPath(Workspace.BENCHMARK)
        val dataDir = env.args.value("data")?.let(workspace::path) ?: defaultData
        // Another data folder is another test: it is compared with its own baseline.json, if it has one.
        val ownBaseline =
            if (dataDir.toAbsolutePath().normalize() == defaultData.toAbsolutePath().normalize()) {
                workspace.defaultPath(Workspace.BASELINE)
            } else {
                dataDir.resolve(BASELINE_NAME)
            }
        val baselineFile = env.args.value("baseline")?.let(workspace::path)
            ?: ownBaseline.takeIf { it.isRegularFile() }
        val baseline = baselineFile?.let(::readBaseline)
        var cases = BenchData.load(dataDir)
        val unknownTags = cases.flatMap { it.tags }.filter { it !in BenchData.TAGS }.distinct()
        if (unknownTags.isNotEmpty()) {
            console.err.println(
                "warning: tags outside the closed list: ${unknownTags.joinToString()}",
            )
        }

        val project = env.project
        val config = NluConfig()
        val registry = project.registry(project.installedPacks(), project.categories()?.tree, project.lexicon())
        val packId = env.args.value("pack")
        if (packId != null) {
            if (registry.packs.none { it.pack.id == packId }) throw UsageException("no installed pack '$packId'")
            fun inPack(toolId: String?) = toolId != null && registry.tool(toolId)?.pack?.id == packId
            cases = cases.filter { case ->
                when (case.group) {
                    BenchGroup.OUT_OF_SCOPE -> true

                    BenchGroup.COMPOUND -> case.plan!!.let {
                        (it.steps + it.conditions.map(PackTester::toolOf) + listOfNotNull(it.trigger)).any(::inPack)
                    }

                    else -> inPack(case.tool)
                }
            }
        }
        if (env.args.flag("noise")) {
            cases =
                cases + cases.filter { it.group == BenchGroup.CORE }.mapNotNull(Noise::apply)
        }
        val recognizer = project.recognizer(registry, config)
        val learned = project.learned()
        val runner = BenchRunner(
            recognizer,
            registry,
            config,
            project.installedApps(),
            project.knownNames(),
        )
        val results = runner.run(cases)
        val summary = BenchResults.of(results, env.wiring.engineName, LocalDate.now(), workspace.display(dataDir))
        val regressions = baseline?.let { summary.regressions(it, metrics = packId == null) }.orEmpty()

        printSummary(summary, baseline, baselineFile, regressions)
        learned?.let { printDecisions(runner, results, it) }
        learned?.let { printWhole(results.map { r -> r.case }, WholeAssistant(env, registry, recognizer, config, it)) }
        env.args.value("report")?.let {
            write(workspace.path(it), BenchMarkdown.render(summary, baseline, regressions))
        }
        env.args.value("out")?.let {
            write(
                workspace.path(it),
                PRETTY.encodeToString(JsonObject.serializer(), summary.toJson()) + "\n",
            )
        }
        env.args.value("rows")?.let { write(workspace.path(it), BenchRows.render(results)) }
        env.args.value("decisions")?.let { writeDecisions(workspace.path(it), runner, results, learned) }
        return if (regressions.isEmpty()) ExitCode.OK else ExitCode.FAILURE
    }

    /** What the assistant does with the single requests, without the learned layer and with it ([DecisionShares]). */
    private fun printDecisions(runner: BenchRunner, results: List<CaseResult>, learned: ToolGuesser) {
        console.out.println("What the assistant does, without the learned layer → with it:")
        for (group in listOf(BenchGroup.CORE, BenchGroup.NOISY, BenchGroup.OUT_OF_SCOPE)) {
            val lines = results.filter { it.case.group == group }
            val without = DecisionShares.of(runner.decide(lines, null)) ?: continue
            val with = DecisionShares.of(runner.decide(lines, learned)) ?: continue
            console.out.println("  ${BenchMarkdown.groupName(group)} ${lines.size}:")
            DecisionShares.describe(without, with).forEach { console.out.println("    $it") }
        }
        val values = runner.values(results.map { it.case }.filter { it.tool != null }, learned)
        if (values.isEmpty()) return
        console.out.println("The free text of a request whose tool was guessed:")
        for ((type, shares) in values) {
            console.out.println("  ${type.name.lowercase()}, ${shares.describe()}")
            if (env.args.flag("verbose")) shares.misses.forEach { console.out.println("    $it") }
        }
    }

    /** How well the assistant as a whole understands every request, those of several parts too ([WholeAssistant]). */
    private fun printWhole(cases: List<BenchCase>, assistant: WholeAssistant) {
        val marked = assistant.mark(cases)
        if (marked.isEmpty()) return
        console.out.println("The whole assistant, as in the app, ${marked.size} requests:")
        for (mark in Expected.Mark.entries) {
            val these = marked.filter { it.mark == mark }
            val share = percent(FULL * these.size / marked.size)
            console.out.println("  ${mark.name.lowercase().padEnd(MARK_WIDTH)} $share")
            if (mark == Expected.Mark.RIGHT || !env.args.flag("verbose")) continue
            these.forEach { console.out.println("    ${it.describe()}") }
        }
    }

    /**
     * What the assistant does with every single request, into the folder [out]: `alone.jsonl` with the rules alone,
     * `learned.jsonl` with the learned layer, and a file for each file of guesses in the folder of `--guesses`.
     */
    private fun writeDecisions(out: Path, runner: BenchRunner, results: List<CaseResult>, learned: ToolGuesser?) {
        val single = results.filter { it.case.group != BenchGroup.COMPOUND }
        val guessers = LinkedHashMap<String, ToolGuesser?>()
        guessers["alone.jsonl"] = null
        learned?.let { guessers["learned.jsonl"] = it }
        env.args.value("guesses")?.let(workspace::path)?.let { dir ->
            if (!dir.isDirectory()) throw CliFailure("${workspace.display(dir)}: no such directory")
            dir.listDirectoryEntries("*.jsonl").sorted().forEach { guessers[it.name] = GuessFile.read(it) }
        }
        val written = guessers.entries.toList().parallelStream().map { (name, guesser) ->
            val decisions = runner.decide(single, guesser).map { (_, decision) -> decision }
            name to BenchRows.renderDecisions(single, decisions)
        }.toList()
        written.forEach { (name, text) -> write(out.resolve(name), text) }
    }

    private fun readBaseline(file: Path): BenchResults {
        if (!file.isRegularFile()) throw CliFailure("${workspace.display(file)}: no such baseline file")
        return try {
            BenchResults.parse(file.readText())
        } catch (e: IllegalArgumentException) {
            throw CliFailure("${workspace.display(file)}: not a benchmark result: ${e.message}")
        }
    }

    private fun write(file: Path, text: String) {
        file.parent?.let(Files::createDirectories)
        file.writeText(text)
        console.out.println("Wrote ${workspace.display(file)}")
    }

    private fun printSummary(
        summary: BenchResults,
        baseline: BenchResults?,
        baselineFile: Path?,
        regressions: List<Regression>,
    ) {
        val out = console.out
        val counts = BenchGroup.entries.filter { (summary.lines[it] ?: 0) > 0 }
            .joinToString { "${BenchMarkdown.groupName(it)} ${summary.lines[it]}" }
        out.println("NLU benchmark (${summary.engine}): ${summary.lines.values.sum()} lines: $counts")
        for (row in BenchMarkdown.metricRows(summary.metrics, baseline?.metrics)) {
            val before = row.baseline?.let { "  (baseline $it)" }.orEmpty()
            out.println("  ${row.name.padEnd(METRIC_WIDTH)} ${row.value}$before")
        }
        val weak = summary.intents.filterValues { it.accuracy < FULL }.entries.sortedBy { it.value.accuracy }
        if (weak.isNotEmpty()) {
            out.println("Intents below 100%:")
            weak.forEach { (name, score) ->
                out.println("  ${name.padEnd(INTENT_WIDTH)} ${percent(score.accuracy)} of ${score.lines}")
            }
        }
        if (summary.failures.isNotEmpty()) {
            if (env.args.flag("verbose")) {
                out.println("Failed lines:")
                summary.failures.forEach { out.println("  ${BenchMarkdown.describe(it)}") }
            } else {
                out.println("${summary.failures.size} lines failed (-v lists them, --report writes them all)")
            }
        }
        when {
            baselineFile == null -> out.println("No baseline: nothing to compare with")

            regressions.isEmpty() -> out.println("No regression against ${workspace.display(baselineFile)}")

            else -> {
                out.println("Regressions against ${workspace.display(baselineFile)} (more than one point):")
                regressions.forEach { out.println("  ${it.format()}") }
            }
        }
    }

    private companion object {
        /** A `--data` folder's own baseline, other than the default benchmark's [Workspace.BASELINE]. */
        const val BASELINE_NAME = "baseline.json"
        val PRETTY = Json { prettyPrint = true }
        const val METRIC_WIDTH = 26
        const val MARK_WIDTH = 7
        const val INTENT_WIDTH = 28
        const val FULL = 100.0
    }
}

/** The Markdown report of `ozer bench --report` (the CI adds it to the job summary). */
object BenchMarkdown {
    /** One line of the metrics table. */
    data class MetricRow(val name: String, val value: String, val baseline: String?, val target: String)

    private const val MAX_FAILURES = 300

    fun groupName(group: BenchGroup): String = when (group) {
        BenchGroup.CORE -> "core"
        BenchGroup.OUT_OF_SCOPE -> "out of scope"
        BenchGroup.COMPOUND -> "compound"
        BenchGroup.NOISY -> "noisy"
    }

    fun metricRows(metrics: BenchMetrics, baseline: BenchMetrics?): List<MetricRow> {
        fun row(name: String, value: Double?, old: Double?, target: String) =
            MetricRow(name, percent(value), old?.let(::percent), target).takeIf { value != null }
        val latency = metrics.latencyP50Ms?.let {
            "%.2f / %.2f ms".format(java.util.Locale.ROOT, it, metrics.latencyP95Ms)
        }
        return listOfNotNull(
            row("Intent accuracy", metrics.intent, baseline?.intent, "≥ 95%"),
            row("Slot F1", metrics.slotF1, baseline?.slotF1, "≥ 90%"),
            row("Exact match", metrics.exact, baseline?.exact, "≥ 85%"),
            row("Correct rejection", metrics.rejection, baseline?.rejection, "≥ 95%"),
            row("Plans", metrics.plans, baseline?.plans, "≥ 80%"),
            row("Future plans (not scored)", metrics.futurePlans, baseline?.futurePlans, "–"),
            row("Noisy intent accuracy", metrics.noisyIntent, baseline?.noisyIntent, "≥ 90%"),
            latency?.let { MetricRow("Latency p50 / p95", it, null, "≤ 30 / 80 ms") },
        )
    }

    fun describe(result: CaseResult): String = buildString {
        append(result.case.id).append(" \"").append(result.case.text).append("\": expected ")
        append(BenchResults.expected(result.case))
        append(", got ").append(result.actual ?: "nothing")
        result.reason?.let { append(" (").append(it).append(')') }
    }

    fun render(summary: BenchResults, baseline: BenchResults?, regressions: List<Regression>): String = buildString {
        appendLine("# NLU benchmark")
        appendLine()
        val counts = BenchGroup.entries.filter { (summary.lines[it] ?: 0) > 0 }
            .joinToString(", ") { "${groupName(it)} ${summary.lines[it]}" }
        appendLine(
            "Engine `${summary.engine}`, data `${summary.data}`, ${summary.date}: " +
                "${summary.lines.values.sum()} lines ($counts).",
        )
        appendLine()
        appendLine("| Metric | Result | Baseline | Target 1.0 |")
        appendLine("|---|---|---|---|")
        metricRows(summary.metrics, baseline?.metrics).forEach {
            appendLine("| ${it.name} | ${it.value} | ${it.baseline ?: "–"} | ${it.target} |")
        }
        appendLine()
        when {
            baseline == null -> appendLine("No baseline: nothing was compared.")

            regressions.isEmpty() -> appendLine("No regression against the baseline.")

            else -> {
                appendLine("## Regressions (more than one point)")
                appendLine()
                regressions.forEach { appendLine("- ${cell(it.format())}") }
            }
        }
        appendLine()
        appendLine("## By intent")
        appendLine()
        appendLine("| Intent | Lines | Accuracy | Exact | Baseline |")
        appendLine("|---|---|---|---|---|")
        summary.intents.forEach { (name, score) ->
            val old = baseline?.intents?.get(name)?.accuracy
            appendLine(
                "| `$name` | ${score.lines} | ${percent(score.accuracy)} | ${percent(score.exact)} | ${percent(old)} |",
            )
        }
        appendLine()
        appendLine("## By tag")
        appendLine()
        appendLine("| Tag | Lines | Intent | Exact | Rejection | Plans |")
        appendLine("|---|---|---|---|---|---|")
        summary.tags.forEach { (tag, score) ->
            appendLine(
                "| `$tag` | ${score.lines} | ${percent(score.intent)} | ${percent(score.exact)} | " +
                    "${percent(score.rejection)} | ${percent(score.plans)} |",
            )
        }
        if (summary.failures.isNotEmpty()) {
            appendLine()
            appendLine("## Failed lines (${summary.failures.size})")
            appendLine()
            appendLine("| Id | Text | Expected | Got | Why |")
            appendLine("|---|---|---|---|---|")
            summary.failures.take(MAX_FAILURES).forEach { result ->
                appendLine(
                    "| `${result.case.id}` | ${cell(
                        result.case.text,
                    )} | ${cell(BenchResults.expected(result.case))} | " +
                        "${cell(result.actual ?: "nothing")} | ${cell(result.reason.orEmpty())} |",
                )
            }
            if (summary.failures.size > MAX_FAILURES) appendLine("\n…and ${summary.failures.size - MAX_FAILURES} more.")
        }
    }

    private fun cell(text: String): String = text.replace("|", "\\|").replace('\n', ' ')
}

package io.github.efrul.ozersheli.cli

import io.github.efrul.ozersheli.builtins.PlaceZmanim
import io.github.efrul.ozersheli.builtins.ZmanimPlaces
import io.github.efrul.ozersheli.nlu.NluConfig
import io.github.efrul.ozersheli.skills.PackTester
import io.github.efrul.ozersheli.skills.Severity
import io.github.efrul.ozersheli.skills.TestCaseResult

/**
 * `ozer test`: every example, negative and `tests.yaml` case of the packs at paths, against the
 * recognizer built from all installed packs (docs/dev/testing.md). Packs that do not load count as failures.
 */
class TestCommand(private val env: CommandEnv) {
    private val console = env.console
    private val project = env.project

    fun run(): Int {
        val verbose = env.args.flag("verbose")
        val paths = env.args.positionals.map(env.workspace::path).ifEmpty { listOf(project.packsDir) }
        val targets = project.loadPacks(paths)
        val all = project.withInstalled(targets)
        val config = NluConfig()
        val registry = project.registry(all, project.categories()?.tree, project.lexicon())
        val recognizer = project.recognizer(registry, config)
        val tester = PackTester(
            recognizer,
            config,
            toolLookup = { registry.tool(it)?.tool },
            apps = project.installedApps(),
            known = project.knownNames(),
            zmanim = PlaceZmanim(ZmanimPlaces.JERUSALEM),
        )

        var loadErrors = 0
        for (loaded in targets) {
            val errors = loaded.issues.filter { it.severity == Severity.ERROR }
            if (loaded.pack == null || errors.isNotEmpty()) {
                errors.forEach { console.out.println(it.copy(file = env.workspace.display(it.file)).format()) }
                loadErrors++
            }
        }
        val report = tester.test(targets.filter { it.pack != null })
        for (packId in report.results.map { it.packId }.distinct()) {
            val results = report.forPack(packId)
            val weak = results.weak.size
            console.out.println(
                "$packId: ${results.passedCount} passed, ${results.failures.size} failed" +
                    if (weak > 0) ", $weak weak" else "",
            )
            results.results.filter { verbose || !it.passed }.forEach { console.out.println("  ${format(it)}") }
        }
        val packs = if (targets.size == 1) "1 pack" else "${targets.size} packs"
        console.out.println(
            "Tested $packs: ${report.total} cases, ${report.passedCount} passed, ${report.failures.size} failed, " +
                "${report.weak.size} weak (the assistant would ask \"did you mean\")" +
                if (loadErrors > 0) "; $loadErrors packs did not load" else "",
        )
        return if (report.isSuccess && loadErrors == 0) ExitCode.OK else ExitCode.FAILURE
    }

    private fun format(result: TestCaseResult): String = result.copy(file = env.workspace.display(result.file)).format()
}

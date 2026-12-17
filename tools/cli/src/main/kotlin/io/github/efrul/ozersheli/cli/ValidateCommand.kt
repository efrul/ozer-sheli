package io.github.efrul.ozersheli.cli

import io.github.efrul.ozersheli.builtins.PureBuiltins
import io.github.efrul.ozersheli.engine.EngineChecks
import io.github.efrul.ozersheli.nlu.Lexicon
import io.github.efrul.ozersheli.skills.CategoryTree
import io.github.efrul.ozersheli.skills.LexiconNames
import io.github.efrul.ozersheli.skills.LoadedPack
import io.github.efrul.ozersheli.skills.PackValidator
import io.github.efrul.ozersheli.skills.ValidationIssue
import io.github.efrul.ozersheli.skills.ValidationReport
import java.nio.file.Path

/** `ozer validate`: schema and quality rules (docs/skills-system/pack-format.md §8). */
class ValidateCommand(private val env: CommandEnv) {
    private val console = env.console
    private val project = env.project

    fun run(): Int {
        val strict = env.args.flag("strict")
        val paths = env.args.positionals.map(env.workspace::path).ifEmpty { listOf(project.packsDir) }
        val targets = project.loadPacks(paths)
        val parsedCategories = project.categories()
        val lexicon = project.lexicon()
        if (lexicon == null) {
            console.err.println(
                "note: no global lexicon (${Workspace.LEXICON}): " +
                    "~verb, <rule> and list references to it were not checked",
            )
        }
        val validation = validate(targets, project.withInstalled(targets), parsedCategories?.tree, lexicon, strict)
        val categoryIssues = parsedCategories?.issues.orEmpty().let {
            if (strict) it.map(ValidationIssue::asError) else it
        }
        val report = ValidationReport(categoryIssues) + validation
        report.issues.forEach { console.out.println(it.copy(file = env.workspace.display(it.file)).format()) }
        val packs = if (targets.size == 1) "1 pack" else "${targets.size} packs"
        console.out.println(
            "Validated $packs: ${report.errors.size} errors, ${report.warnings.size} warnings" +
                if (strict) " (strict)" else "",
        )
        return if (report.isValid) ExitCode.OK else ExitCode.FAILURE
    }

    /** Packs of the repository's skills/ may use the reserved `core.*` ids; other packs may not. */
    private fun validate(
        targets: List<LoadedPack>,
        context: List<LoadedPack>,
        categories: CategoryTree?,
        lexicon: Lexicon?,
        strict: Boolean,
    ): ValidationReport {
        val (own, other) = targets.partition { env.workspace.isOwnPack(Path.of(it.origin.location)) }
        fun validator(allowReservedIds: Boolean) = PackValidator(
            builtins = PureBuiltins.catalog,
            categories = categories,
            globalLexicon = lexicon?.let(LexiconNames::of) ?: LexiconNames.EMPTY,
            lexiconAvailable = lexicon != null,
            checks = listOf(EngineChecks(PureBuiltins.filters())),
            allowReservedIds = allowReservedIds,
        )
        var report = ValidationReport(emptyList())
        if (own.isNotEmpty()) report += validator(allowReservedIds = true).validate(own, context, strict)
        if (other.isNotEmpty()) report += validator(allowReservedIds = false).validate(other, context, strict)
        return report
    }
}

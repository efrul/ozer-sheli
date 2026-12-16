package io.github.efrul.ozersheli.cli

import io.github.efrul.ozersheli.builtins.PureBuiltins
import io.github.efrul.ozersheli.engine.EngineChecks
import io.github.efrul.ozersheli.skills.LexiconNames
import io.github.efrul.ozersheli.skills.Ozpack
import io.github.efrul.ozersheli.skills.PackFileKind
import io.github.efrul.ozersheli.skills.PackSigning
import io.github.efrul.ozersheli.skills.PackValidator
import java.nio.file.Path
import java.security.GeneralSecurityException
import java.security.PrivateKey
import kotlin.io.path.isRegularFile
import kotlin.io.path.readText

/**
 * `ozer pack`: validates each pack and writes `DIR/<id>-<version>.ozpack`
 * (docs/skills-system/pack-format.md §1). A pack with validation errors is not written.
 */
class PackCommand(private val env: CommandEnv) {
    private val console = env.console
    private val workspace = env.workspace

    fun run(): Int {
        if (env.args.positionals.isEmpty()) throw UsageException("pack needs a pack directory")
        val outDir = workspace.path(env.args.value("out-dir") ?: "dist")
        val key = env.args.value("sign-key")?.let { readKey(workspace.path(it)) }
        val targets = env.project.loadPacks(env.args.positionals.map(workspace::path))
        val lexicon = env.project.lexicon()
        val context = env.project.withInstalled(targets)
        var failed = 0
        for (loaded in targets) {
            val where = workspace.display(Path.of(loaded.origin.location))
            if (loaded.origin.kind == PackFileKind.OZPACK) {
                console.err.println("$where: already an .ozpack")
                failed++
                continue
            }
            val validator = PackValidator(
                builtins = PureBuiltins.catalog,
                categories = env.project.categories()?.tree,
                globalLexicon = lexicon?.let(LexiconNames::of) ?: LexiconNames.EMPTY,
                lexiconAvailable = lexicon != null,
                checks = listOf(EngineChecks(PureBuiltins.filters())),
                allowReservedIds = workspace.isOwnPack(Path.of(loaded.origin.location)),
            )
            val errors = validator.validate(listOf(loaded), context).errors
            if (errors.isNotEmpty()) {
                errors.forEach { console.err.println(it.copy(file = workspace.display(it.file)).format()) }
                console.err.println("$where: not packed (${errors.size} errors; run ozer validate)")
                failed++
                continue
            }
            val result = Ozpack.write(loaded, outDir, key)
            val signed = if (result.signed) "signed" else "unsigned"
            console.out.println(
                "${workspace.display(result.path)}  ${result.size} bytes  sha256 ${result.sha256}  $signed",
            )
        }
        return if (failed == 0) ExitCode.OK else ExitCode.FAILURE
    }

    /** Reads the signing key. Its content is never printed. */
    private fun readKey(file: Path): PrivateKey {
        if (!file.isRegularFile()) throw CliFailure("${workspace.display(file)}: no such key file")
        if (!PackSigning.isSupported) {
            throw CliFailure(
                "this Java runtime cannot sign with Ed25519 (Java 15+ is needed)",
            )
        }
        return try {
            PackSigning.parsePrivateKey(file.readText())
        } catch (e: GeneralSecurityException) {
            throw CliFailure("${workspace.display(file)}: not an Ed25519 private key (${e::class.simpleName})")
        } catch (e: IllegalArgumentException) {
            throw CliFailure("${workspace.display(file)}: not an Ed25519 private key (${e::class.simpleName})")
        }
    }
}

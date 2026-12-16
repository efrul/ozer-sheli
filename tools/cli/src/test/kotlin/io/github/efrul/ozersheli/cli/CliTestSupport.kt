package io.github.efrul.ozersheli.cli

import io.github.efrul.ozersheli.nlu.CompoundInterpretation
import io.github.efrul.ozersheli.nlu.IntentSpec
import io.github.efrul.ozersheli.nlu.Interpretation
import io.github.efrul.ozersheli.nlu.Lexicon
import io.github.efrul.ozersheli.nlu.RecognitionContext
import io.github.efrul.ozersheli.nlu.Recognizer
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.writeText

/** The outcome of one CLI run. */
class CliRun(val code: Int, val out: String, val err: String) {
    override fun toString(): String = "exit $code\n--- out\n$out--- err\n$err"
}

/** Runs `ozer` in [dir] with [args], capturing its output. */
fun runCli(dir: Path, vararg args: String, wiring: NluWiring = NluWiring.DEFAULT): CliRun {
    val out = ByteArrayOutputStream()
    val err = ByteArrayOutputStream()
    val console = Console(PrintStream(out, true, Charsets.UTF_8), PrintStream(err, true, Charsets.UTF_8))
    val code = Cli(console, dir, wiring).run(args.toList())
    return CliRun(code, out.toString(Charsets.UTF_8), err.toString(Charsets.UTF_8))
}

object Fixtures {
    /** Copies the fixture repository (src/test/resources/repo) to [target] and marks it as the repository root. */
    fun repo(target: Path): Path {
        val source = Path.of(Fixtures::class.java.getResource("/repo")!!.toURI())
        Files.walk(source).use { paths ->
            paths.forEach { path ->
                val to = target.resolve(source.relativize(path).toString())
                if (Files.isDirectory(path)) to.createDirectories() else Files.copy(path, to)
            }
        }
        target.resolve("settings.gradle.kts").writeText("rootProject.name = \"ozer-sheli\"\n")
        return target
    }
}

/**
 * A recognizer from a table of answers, then keywords (the first keyword found in the text gives its tool with
 * score 0.95). It records what the CLI built it with.
 */
class FakeRecognizer(
    private val table: Map<String, List<Interpretation>> = emptyMap(),
    private val keywords: Map<String, String> = emptyMap(),
    private val compounds: Map<String, CompoundInterpretation> = emptyMap(),
) : Recognizer {
    var intents: List<IntentSpec> = emptyList()
    var lexicon: Lexicon? = null

    override fun recognize(text: String, context: RecognitionContext): List<Interpretation> = table[text]
        ?: keywords.entries.firstOrNull {
            text.contains(it.key)
        }?.let { listOf(Interpretation(it.value, emptyMap(), 0.95)) }
        ?: emptyList()

    override fun recognizeCompound(text: String, context: RecognitionContext): CompoundInterpretation? = compounds[text]

    fun wiring(): NluWiring = NluWiring(
        recognizers = RecognizerFactory { intents, lexicon, _ ->
            this.intents = intents
            this.lexicon = lexicon
            this
        },
    )
}

package io.github.efrul.ozersheli.cli

import io.github.efrul.ozersheli.nlu.learned.LearningLine
import io.github.efrul.ozersheli.nlu.learned.NetLearner
import io.github.efrul.ozersheli.nlu.learned.ToolNet
import io.github.efrul.ozersheli.nlu.learned.ValueLearner
import io.github.efrul.ozersheli.nlu.learned.ValueNet
import io.github.efrul.ozersheli.nlu.learned.few
import io.github.efrul.ozersheli.nlu.text.HebrewNormalizer
import java.nio.file.Files
import kotlin.io.path.bufferedWriter
import kotlin.io.path.fileSize
import kotlin.io.path.outputStream

/**
 * `ozer learn`: learns the network of the learned layer (docs/nlu/learned-layer.md §3) from the installed packs and from
 * `nlu-data/phrasings`, and writes what the app keeps: the network, where a free text is, and a few of the lines of every tool, which the phone
 * reads when it learns a skill that was added. The build of the app runs it (android/app/build.gradle.kts). `--lines FILE`
 * keeps all that it learned from, for the experiments of tools/nlu-eval.
 */
class LearnCommand(private val env: CommandEnv) {
    fun run(): Int {
        val out =
            env.args.value("out-dir")?.let(env.workspace::path) ?: throw UsageException("learn needs --out-dir DIR")
        val project = env.project
        val registry = project.registry(project.installedPacks(), categories = null, project.lexicon())
        val lines = project.learningLines(registry)
        val start = System.nanoTime()
        val net = NetLearner().learn(lines)
        val seconds = (System.nanoTime() - start) / NANOS
        Files.createDirectories(out)
        val netFile = out.resolve(NET)
        netFile.outputStream().buffered().use(net::write)
        val values = project.valueLines(registry)
        val valuesFile = out.resolve(VALUES)
        valuesFile.outputStream().buffered().use(ValueLearner().learn(values)::write)
        out.resolve(LINES).bufferedWriter().use { LearningLine.writeAll(lines.few(), it) }
        env.args.value("lines")?.let(env.workspace::path)?.let { file ->
            file.toAbsolutePath().parent?.let(Files::createDirectories)
            file.bufferedWriter().use { out ->
                for (line in lines) {
                    val text = HebrewNormalizer.normalize(line.text).text
                    out.write("${line.tool}\t${if (line.heard) "heard" else "written"}\t$text\n")
                }
            }
        }
        env.console.out.println(
            "Learned ${net.tools.count { !ToolNet.isNone(it) }} tools from ${lines.size} requests in " +
                "$seconds s: ${env.workspace.display(netFile)}, ${netFile.fileSize() / KILO} KB",
        )
        env.console.out.println(
            "Learned where a free text is from ${values.size} requests: ${env.workspace.display(valuesFile)}, " +
                "${valuesFile.fileSize() / KILO} KB",
        )
        return ExitCode.OK
    }

    companion object {
        /** The network ([ToolNet.write]). */
        const val NET = "net.bin"

        /** Where the free text of a request is ([ValueNet.write]). */
        const val VALUES = "values.bin"

        /** The requests that a phone learns an added tool against ([few], [LearningLine.writeAll]). */
        const val LINES = "lines.tsv"
        private const val NANOS = 1_000_000_000L
        private const val KILO = 1024
    }
}

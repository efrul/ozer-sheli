package io.github.efrul.ozersheli.cli

import io.github.efrul.ozersheli.nlu.Guess
import io.github.efrul.ozersheli.nlu.LikelyTool
import io.github.efrul.ozersheli.nlu.ToolGuesser
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.nio.file.Path
import kotlin.io.path.isRegularFile
import kotlin.io.path.readLines

/**
 * Guesses that were made elsewhere (`ozer bench --guesses DIR`): how a model that is not in the app yet would do in its
 * place, with everything else as it is (docs/nlu/evaluation.md §5). A line for each request, by its exact text:
 * `{"text": "…", "tools": {"alarm.set": 0.9}, "none": 0.02}`.
 */
internal class GuessFile private constructor(private val guesses: Map<String, Guess>) : ToolGuesser {
    override fun guess(text: String): Guess = guesses[text] ?: throw CliFailure("no guess for '$text'")

    companion object {
        /** Reads [file]. Throws [CliFailure] naming the line that is malformed. */
        fun read(file: Path): GuessFile {
            if (!file.isRegularFile()) throw CliFailure("$file: no such file")
            return GuessFile(
                file.readLines().withIndex().filter { it.value.isNotBlank() }.associate { (i, line) ->
                    runCatching { parse(line) }.getOrNull() ?: throw CliFailure("$file:${i + 1}: cannot be read")
                },
            )
        }

        private fun parse(line: String): Pair<String, Guess> {
            val row = Json.parseToJsonElement(line).jsonObject
            val tools = row.getValue("tools").jsonObject.map { (tool, p) -> LikelyTool(tool, p.jsonPrimitive.double) }
            return row.getValue("text").jsonPrimitive.content to
                Guess(tools.sortedByDescending { it.probability }, none = row.getValue("none").jsonPrimitive.double)
        }
    }
}

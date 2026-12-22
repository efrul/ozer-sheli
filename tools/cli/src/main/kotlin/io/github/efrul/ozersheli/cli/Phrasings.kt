package io.github.efrul.ozersheli.cli

import io.github.efrul.ozersheli.nlu.learned.LearningLine
import io.github.efrul.ozersheli.nlu.learned.ToolNet
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.nio.file.Path
import kotlin.io.path.isDirectory
import kotlin.io.path.readLines

/**
 * The requests of `nlu-data/phrasings`, which only the learned layer reads (docs/nlu/learned-layer.md §3): those that were
 * written for it in two ways, those that no tool answers, and requests of people from a public set. Its README has the
 * formats.
 */
object Phrasings {
    /** Written for the layer: `{"tool": …, "text": …}` in a line. */
    const val WRITTEN = "tools.jsonl"

    /** Written for the layer as if many different people had asked, each once: the tool and the text. */
    const val ASKED = "asked.tsv"

    /** Requests that no tool answers, one in a line. */
    const val NONE = "none.txt"

    /**
     * Requests of people: their number in MASSIVE, the tool that answers them, and the text. Those that no tool answers
     * have their topic, when they are of one ([ToolNet.isNone]).
     */
    const val PEOPLE = "massive.tsv"

    /** Reads [dir]. Throws [CliFailure] naming the line that is malformed or whose tool is not one of [tools]. */
    fun load(dir: Path, tools: (String) -> Boolean): List<LearningLine> {
        if (!dir.isDirectory()) throw CliFailure("$dir: no such directory")
        fun read(name: String, parse: (String) -> LearningLine?) = dir.resolve(name).readLines()
            .mapIndexedNotNull { i, line ->
                if (line.isBlank()) return@mapIndexedNotNull null
                val read = runCatching { parse(line) }.getOrNull() ?: throw CliFailure("$name:${i + 1}: cannot be read")
                if (!ToolNet.isNone(read.tool) && !tools(read.tool)) {
                    throw CliFailure("$name:${i + 1}: no installed pack has '${read.tool}'")
                }
                read
            }
        return read(WRITTEN, ::written) + read(ASKED, ::asked) +
            read(NONE) { LearningLine(it.trim(), ToolNet.NONE) } + read(PEOPLE, ::people)
    }

    private fun written(line: String): LearningLine {
        val row = Json.parseToJsonElement(line) as JsonObject
        return LearningLine((row["text"] as JsonPrimitive).content, (row["tool"] as JsonPrimitive).content)
    }

    private fun asked(line: String): LearningLine? =
        line.split('\t').takeIf { it.size == 2 }?.let { (tool, text) -> LearningLine(text, tool) }

    private fun people(line: String): LearningLine? =
        line.split('\t').takeIf { it.size == 3 }?.let { (_, tool, text) -> LearningLine(text, tool, heard = true) }
}

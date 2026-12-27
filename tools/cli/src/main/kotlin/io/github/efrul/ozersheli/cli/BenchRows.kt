package io.github.efrul.ozersheli.cli

import io.github.efrul.ozersheli.engine.Decision
import io.github.efrul.ozersheli.nlu.Interpretation
import io.github.efrul.ozersheli.nlu.text.HebrewNormalizer
import io.github.efrul.ozersheli.skills.ParamValues
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * What `ozer bench --rows FILE` writes: one JSON object for every line but the compound ones, with everything the rules
 * read in it. tools/nlu-eval/rules_and_model.py puts a model's answer next to it (docs/nlu/evaluation.md §5). And what
 * `--decisions DIR` writes: what the assistant does with each of them, for each guesser that it is given.
 */
object BenchRows {
    /** The JSONL text of [results], in their order. */
    fun render(results: List<CaseResult>): String =
        results.filter { it.case.group != BenchGroup.COMPOUND }.joinToString("") { "${row(it)}\n" }

    private fun row(result: CaseResult): JsonObject = buildJsonObject {
        put("id", result.case.id)
        put("group", BenchResults.key(result.case.group))
        put("text", result.case.text)
        put("normalized", HebrewNormalizer.normalize(result.case.text).text)
        put("tool", result.case.tool)
        put("executed", result.executed)
        put("readings", JsonArray(result.readings.map(::reading)))
    }

    /** The JSONL text of what the assistant did with each of [results]: `run`, `part` or `ask`, and about which tools. */
    fun renderDecisions(results: List<CaseResult>, decisions: List<Decision>): String =
        results.zip(decisions).joinToString("") { (result, decision) ->
            val (kind, readings) = when (decision) {
                is Decision.Run -> "run" to listOf(decision.reading)
                is Decision.RunPart -> "part" to listOf(decision.reading)
                is Decision.Ask -> "ask" to decision.options
            }
            val row = buildJsonObject {
                put("id", result.case.id)
                put("text", result.case.text)
                put("tool", result.case.tool)
                put("does", kind)
                put("readings", JsonArray(readings.map(::reading)))
            }
            "$row\n"
        }

    private fun reading(found: Interpretation): JsonObject = buildJsonObject {
        put("tool", found.toolId)
        put("score", found.score)
        put("params", JsonObject(ParamValues.toJson(found.params)))
        put("missing", JsonArray(found.missing.map(::JsonPrimitive)))
        put("unparsed", JsonArray(found.unparsed.map(::JsonPrimitive)))
    }
}

package io.github.efrul.ozersheli.skills

import io.github.efrul.ozersheli.nlu.IntentSpec
import io.github.efrul.ozersheli.nlu.SlotSpec
import io.github.efrul.ozersheli.nlu.SlotType
import io.github.efrul.ozersheli.nlu.learned.LearningLine
import io.github.efrul.ozersheli.nlu.learned.SampleRequests
import io.github.efrul.ozersheli.nlu.learned.ValueLine
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * What the learned layer learns [tools] from (docs/nlu/learned-layer.md §3), as their packs have it: the examples, the
 * phrasings, and up to [made] requests for each tool that are made from its sentences. Tools that are not asked for by a
 * request (triggers, conditions, a tool without sentences) have none.
 */
fun SkillRegistry.learningLines(
    made: Int = MADE_REQUESTS,
    tools: (RegisteredTool) -> Boolean = { true },
): List<LearningLine> = intentSpecs()
    .mapNotNull { intent -> tool(intent.toolId)?.takeIf { it.isAskedFor && tools(it) }?.let { it to intent } }
    .flatMap { (registered, intent) ->
        val examples = registered.tool.examples
        val sentences = SampleRequests(intent, globalLexicon, said(intent, examples)).take(made)
        (examples.map { it.text } + registered.tool.phrasings + sentences).map { LearningLine(it, registered.id) }
    }

/**
 * What the layer learns from the examples of the packs about where a free text is (docs/nlu/learned-layer.md §5): those
 * that say their params, for each type of value that is looked for ([ValueLine.slots]).
 */
fun SkillRegistry.valueLines(): List<ValueLine> = intentSpecs()
    .mapNotNull { intent -> tool(intent.toolId)?.takeIf { it.isAskedFor }?.let { it to intent } }
    .flatMap { (registered, intent) ->
        registered.tool.examples.filter { it.params.isNotEmpty() }.flatMap { example ->
            val said = example.params.mapValues { (_, value) -> (value as? JsonPrimitive)?.contentOrNull }
            valueLines(example.text, registered.id, intent.slots, said)
        }
    }

/**
 * A line for each type of value that [text], a request for [tool], may say, with what it does say: [said], by slot. A type
 * whose words are also the value of another slot, or that is there more than once, teaches nothing.
 */
fun valueLines(text: String, tool: String, slots: Map<String, SlotSpec>, said: Map<String, String?>): List<ValueLine> =
    ValueLine.slots(slots).mapNotNull { (type, slot) ->
        val others = said.keys.any { it != slot && slots[it]?.type == type && slots[it]?.known == null }
        ValueLine(text, tool, type, said[slot]).takeUnless { others || (slot in said && said[slot] == null) }
    }

/** Whether a request can mean this tool. */
val RegisteredTool.isAskedFor: Boolean get() = tool.kind == ToolKind.ACTION || tool.kind == ToolKind.QUERY

/**
 * Requests that are made from the sentences of a tool that `nlu-data/phrasings` has written ones for. More of them add
 * nothing (docs/nlu/learned-layer.md §6).
 */
const val MADE_REQUESTS = 20

/** The same for a tool that was added, whose sentences are most of what is known about it. There more of them help. */
const val MADE_REQUESTS_ADDED = 200

/** The values that [examples] say, by slot: what stands in the sentences where a text or a name is. */
private fun said(intent: IntentSpec, examples: List<Example>): Map<String, List<String>> = intent.slots
    .filterValues { it.type == SlotType.TEXT || it.type.isEntity }
    .mapValues { (name, _) ->
        examples.mapNotNull { example ->
            (example.params[name] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() && it in example.text }
        }
    }

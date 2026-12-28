package io.github.efrul.ozersheli.nlu.learned

import io.github.efrul.ozersheli.nlu.Guess
import io.github.efrul.ozersheli.nlu.LikelyTool
import io.github.efrul.ozersheli.nlu.SlotType
import io.github.efrul.ozersheli.nlu.ToolGuesser
import io.github.efrul.ozersheli.nlu.ValueSpan

/**
 * The learned layer (docs/nlu/learned-layer.md): the network of the app, and next to it the tools that were added on this
 * phone, if there are any. It knows also tools of the app that are not installed now, so that a request about one is not
 * taken for a request about another. Thread-safe.
 *
 * @param values finds the free text of a request; without it the assistant asks for one.
 */
class LearnedTools(
    private val net: ToolNet,
    private val added: AddedTools? = null,
    private val values: ValueNet? = null,
) : ToolGuesser {
    private val tools = net.tools + added?.tools.orEmpty()
    private val taken = TakenTopics(net, added?.topics.orEmpty())

    override fun guess(text: String): Guess {
        val request = Letters.of(text)
        if (request.places.isEmpty()) return Guess.NOTHING
        val middle = net.middle(request)
        val known = net.scores(middle)
        val own = taken.takeFrom(known)
        added?.scores(request, middle)?.forEachIndexed { tool, score -> own[tool] += score }
        val (none, some) = likely(known + own).withIndex().partition { ToolNet.isNone(tools[it.index]) }
        return Guess(
            tools = some.map { LikelyTool(tools[it.index], it.value) }.sortedByDescending { it.probability },
            none = none.sumOf { it.value },
        )
    }

    override fun locate(toolId: String, type: SlotType, words: List<String>, taken: Set<Int>, most: Int): ValueSpan? =
        values?.locate(toolId, type, words, taken, most)
}

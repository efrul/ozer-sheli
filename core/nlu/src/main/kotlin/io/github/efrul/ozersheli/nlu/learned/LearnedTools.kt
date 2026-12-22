package io.github.efrul.ozersheli.nlu.learned

import io.github.efrul.ozersheli.nlu.Guess
import io.github.efrul.ozersheli.nlu.LikelyTool
import io.github.efrul.ozersheli.nlu.ToolGuesser
import kotlin.math.exp

/**
 * The learned layer (docs/nlu/learned-layer.md): the network of the app, and next to it the tools that were added on this
 * phone, if there are any. It knows also tools of the app that are not installed now, so that a request about one is not
 * taken for a request about another. Thread-safe.
 */
class LearnedTools(private val net: ToolNet, private val added: AddedTools? = null) : ToolGuesser {
    private val tools = net.tools + added?.tools.orEmpty()

    override fun guess(text: String): Guess {
        val request = Letters.of(text)
        if (request.places.isEmpty()) return Guess.NOTHING
        val middle = net.middle(request)
        val scores = net.scores(middle) + (added?.scores(request, middle) ?: FloatArray(0))
        val top = scores.max()
        val shares = DoubleArray(scores.size) { exp((scores[it] - top).toDouble()) }
        val total = shares.sum()
        return Guess(
            tools = tools.indices.filter { tools[it] != ToolNet.NONE }
                .map { LikelyTool(tools[it], shares[it] / total) }
                .sortedByDescending { it.probability },
            none = tools.indexOf(ToolNet.NONE).let { if (it < 0) 0.0 else shares[it] / total },
        )
    }
}

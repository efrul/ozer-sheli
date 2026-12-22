package io.github.efrul.ozersheli.cli

import io.github.efrul.ozersheli.engine.Decision

/**
 * What the assistant does with some benchmark lines, each a request for one tool or for none, in percent of them
 * (docs/nlu/learned-layer.md §6). For lines that no tool answers, [runs] and [offers] are 0 and [notUnderstood] is right.
 *
 * @property runs It runs the expected tool, or asks for a value that it lacks.
 * @property offers It asks, and the expected tool is one of the options, or is run once it is told to skip a part.
 * @property runsAnother It runs another tool.
 * @property offersOthers It asks about other tools only.
 * @property notUnderstood It says that it did not understand.
 */
data class DecisionShares(
    val lines: Int,
    val runs: Double,
    val offers: Double,
    val runsAnother: Double,
    val offersOthers: Double,
    val notUnderstood: Double,
) {
    companion object {
        /** The shares of [decisions], each with the tool that its line expects; null when there are none. */
        fun of(decisions: List<Pair<String?, Decision>>): DecisionShares? {
            if (decisions.isEmpty()) return null
            fun share(ok: (String?, Decision) -> Boolean) =
                100.0 * decisions.count { (tool, decision) -> ok(tool, decision) } / decisions.size
            return DecisionShares(
                lines = decisions.size,
                runs = share { tool, it -> tool != null && ran(it) == tool },
                offers = share { tool, it -> tool != null && tool in asked(it) },
                runsAnother = share { tool, it -> ran(it) != null && ran(it) != tool },
                offersOthers = share { tool, it -> asked(it).isNotEmpty() && tool !in asked(it) },
                notUnderstood = share { _, it -> ran(it) == null && asked(it).isEmpty() },
            )
        }

        private fun ran(decision: Decision): String? = (decision as? Decision.Run)?.reading?.toolId

        private fun asked(decision: Decision): List<String> = when (decision) {
            is Decision.Run -> emptyList()
            is Decision.RunPart -> listOf(decision.reading.toolId)
            is Decision.Ask -> decision.options.map { it.toolId }
        }

        /** One line of text for each share: [without] the learned layer, and [with] it. */
        fun describe(without: DecisionShares, with: DecisionShares): List<String> = listOfNotNull(
            "runs the tool" to DecisionShares::runs,
            "offers it" to DecisionShares::offers,
            "runs another" to DecisionShares::runsAnother,
            "offers only others" to DecisionShares::offersOthers,
            "not understood" to DecisionShares::notUnderstood,
        ).filter { (_, share) -> share(without) > 0 || share(with) > 0 }
            .map { (name, share) -> "${name.padEnd(NAME_WIDTH)} ${percent(share(without))} → ${percent(share(with))}" }

        private const val NAME_WIDTH = 20
    }
}

package io.github.efrul.ozersheli.engine

/**
 * What is done with a request.
 *
 * @property readings what it was understood as, best first; for [Does.SEVERAL] the parts, in the order that they are said.
 *   Empty when it was not understood.
 */
data class Meaning(val does: Does, val readings: List<Understood>) {
    enum class Does {
        /** The first of [readings] is done, or a value that it lacks is asked for. */
        RUN,

        /** It is asked whether one of [readings] was meant; with none, it was not understood. */
        ASK,

        /** Several things, or an automation. */
        SEVERAL,
    }
}

/** How a request was understood: the tool, its values in words ("תזכורת: מחר ב-08:00, לקנות חלב"), and the score. */
data class Understood(val toolId: String, val summary: String, val score: Double)

/**
 * A request and what it is for, to check how well it is understood: [tools] is empty when no tool does it, and has those
 * of its steps when it asks for [several] things.
 */
data class Expected(val text: String, val tools: List<String>, val several: Boolean = false) {
    /** How well the assistant understood it, when it would do what [meaning] says ([AssistantEngine.meaning]). */
    fun mark(meaning: Meaning?): Mark {
        val readings = meaning?.readings.orEmpty().map { it.toolId }
        val does = meaning?.does ?: Meaning.Does.ASK
        return when {
            tools.isEmpty() -> if (does == Meaning.Does.ASK) Mark.RIGHT else Mark.WRONG
            several && does == Meaning.Does.SEVERAL && readings.containsAll(tools) -> Mark.RIGHT
            !several && does == Meaning.Does.RUN && readings.first() == tools.single() -> Mark.RIGHT
            does != Meaning.Does.ASK -> Mark.WRONG
            readings.any { it in tools } -> Mark.ASKED
            else -> Mark.MISSED
        }
    }

    enum class Mark {
        /** What was meant is done; for what no tool does, nothing is done. */
        RIGHT,

        /** "התכוונתם ל…?" is asked, and what was meant is among the answers. */
        ASKED,

        /** Not understood, or only other things are offered. */
        MISSED,

        /** Something else would be done. */
        WRONG,
    }
}

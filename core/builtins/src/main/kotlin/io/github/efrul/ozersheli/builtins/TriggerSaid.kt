package io.github.efrul.ozersheli.builtins

import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import io.github.efrul.ozersheli.engine.Commands
import io.github.efrul.ozersheli.engine.Values

/**
 * `trigger.said { phrase, also }`: when `phrase` is said to the assistant, or one of the other ways to say it in `also`,
 * one on a line. It is what makes an automation a command ([Commands]): "כשאני אומר לילה טוב תכבו את הפנס". Answers
 * `watch: said`, `phrases` (all of them) and `text` (`כשאומרים "לילה טוב"`).
 */
class TriggerSaid : Builtin {
    override val id: String = "trigger.said"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult = guarded {
        val phrases = phrases(Args.text(args, "phrase"), Args.text(args, "also"))
        if (phrases.isEmpty()) throw ArgumentException("'phrase' has no words")
        BuiltinResult(
            data = mapOf("watch" to Commands.WATCH, Commands.PHRASES to phrases, "text" to text(phrases)),
        )
    }

    companion object {
        private val EDGES = charArrayOf(' ', '"', '\'', '״', '׳', '„', '”', '“', '.', ',', '!', '?', ':', ';', '-', '–')

        /** What is said, each way once: [phrase] first, then the lines of [also], without the marks around them. */
        fun phrases(phrase: String?, also: String?): List<String> = (listOf(phrase.orEmpty()) + also.orEmpty().lines())
            .map { line -> line.trim(*EDGES).replace(Regex("\\s+"), " ") }
            .filter { line -> line.any(Char::isLetterOrDigit) }
            .distinctBy(HebrewKeys::normalize)

        /** The phrases a trigger's answer has ([invoke]); none when it is not a command's. */
        fun phrases(answer: Map<String, Any?>): List<String> = (answer[Commands.PHRASES] as? List<*>).orEmpty()
            .filter { answer["watch"] == Commands.WATCH }
            .mapNotNull { it?.let(Values::text) }

        private fun text(phrases: List<String>): String = when (phrases.size) {
            1 -> "כשאומרים \"${phrases[0]}\""
            2 -> "כשאומרים \"${phrases[0]}\" או \"${phrases[1]}\""
            else -> "כשאומרים \"${phrases[0]}\", או בעוד ${phrases.size - 1} דרכים"
        }
    }
}

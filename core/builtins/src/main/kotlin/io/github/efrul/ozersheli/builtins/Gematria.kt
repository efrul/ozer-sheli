package io.github.efrul.ozersheli.builtins

import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult

/**
 * `calc.gematria { text }` → `value`, `word` and `text` ("שלום בגימטריה: 376"). The standard count (mispar hechrechi):
 * א = 1 … ת = 400, and a final letter counts as its plain form (ם = 40). Letters only: niqqud, quotes and other
 * characters are left out. Fails when [text] has no Hebrew letter.
 */
class Gematria : Builtin {
    override val id: String = "calc.gematria"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult = guarded {
        val word = Args.requireText(args, "text").trim().trim('"', '\'', '״', '׳').trim()
        val letters = word.filter { it in VALUES }
        if (letters.isEmpty()) throw ArgumentException("no Hebrew letters in '$word'")
        val value = letters.sumOf { VALUES.getValue(it) }
        BuiltinResult(data = mapOf("value" to value.toLong(), "word" to word, "text" to "$word בגימטריה: $value"))
    }

    internal companion object {
        /** The value of every Hebrew letter, final letters included. */
        val VALUES: Map<Char, Int> = buildMap {
            "אבגדהוזחט".forEachIndexed { i, c -> put(c, i + 1) }
            "יכלמנסעפצ".forEachIndexed { i, c -> put(c, (i + 1) * 10) }
            "קרשת".forEachIndexed { i, c -> put(c, (i + 1) * 100) }
            mapOf('ך' to 'כ', 'ם' to 'מ', 'ן' to 'נ', 'ף' to 'פ', 'ץ' to 'צ').forEach { (f, plain) ->
                put(f, getValue(plain))
            }
        }
    }
}

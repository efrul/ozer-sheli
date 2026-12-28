package io.github.efrul.ozersheli.builtins

import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * `calc.evaluate { expression }` → `value`, `text`. Reads digits and Hebrew words: ועוד/פלוס, פחות/מינוס, כפול,
 * חלקי/לחלק ל, בחזקת, בריבוע, שורש (של), אחוז (מ), and parentheses. Number words go through [numbers] (core:nlu's
 * parser in the app), then [HebrewNumberWords].
 */
class CalcEvaluate(private val numbers: (String) -> Double? = { null }) : Builtin {
    override val id: String = "calc.evaluate"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult = guarded {
        val expression = Args.requireText(args, "expression")
        val value = Calculator(numbers).evaluate(expression)
        BuiltinResult(data = mapOf("value" to Numbers.value(value), "text" to Numbers.format(value)))
    }
}

/** `calc.percent { percent | part, of }` → `value` (percent × of / 100, or that part of it, `half`), `text` and `said`. */
class CalcPercent(private val numbers: (String) -> Double? = { null }) : Builtin {
    override val id: String = "calc.percent"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult = guarded {
        val of = Args.requireNumber(args, "of", numbers)
        // "חצי מ-90" is a part of the number, and not half a percent of it.
        val part = Args.text(args, "part")?.ifBlank { null }
        if (part != null) {
            val (said, over, under) = PARTS[part] ?: return@guarded BuiltinResult.fail("bad part")
            return@guarded answer(of * over / under, said)
        }
        val percent = Args.requireNumber(args, "percent", numbers)
        answer(percent * of / 100, "${Numbers.format(percent)}%")
    }

    private fun answer(value: Double, said: String) =
        BuiltinResult(data = mapOf("value" to Numbers.value(value), "text" to Numbers.format(value), "said" to said))

    private companion object {
        val PARTS = mapOf(
            "half" to Triple("חצי", 1, 2),
            "third" to Triple("שליש", 1, 3),
            "quarter" to Triple("רבע", 1, 4),
            "fifth" to Triple("חמישית", 1, 5),
            "tenth" to Triple("עשירית", 1, 10),
            "two_thirds" to Triple("שני שליש", 2, 3),
            "percent_and_half" to Triple("אחוז וחצי", 3, 200),
            "percent_and_quarter" to Triple("אחוז ורבע", 5, 400),
            "two_percent_and_half" to Triple("שני אחוז וחצי", 5, 200),
            "three_quarters" to Triple("שלושת רבעי", 3, 4),
        )
    }
}

/** Runs [block]; argument and calculation errors become a failed result. */
internal inline fun guarded(block: () -> BuiltinResult): BuiltinResult = try {
    block()
} catch (e: ArgumentException) {
    BuiltinResult.fail(e.message ?: "bad arguments")
} catch (e: CalcException) {
    BuiltinResult.fail(e.message ?: "cannot calculate")
}

/** An expression that cannot be read or calculated. */
class CalcException(message: String) : Exception(message)

/**
 * A spoken-arithmetic evaluator. Precedence, lowest first: + −; × ÷ and "X אחוז מ Y"; power (right to left); unary
 * minus and square root; postfix "בריבוע" and "אחוז". A percent that is added or taken is of what is before it, as a
 * pocket calculator has it: "240 פחות 15 אחוז" is 204.
 */
class Calculator(private val numbers: (String) -> Double? = { null }) {
    /** The value of [expression]; throws [CalcException] when it cannot be read, or divides by zero. */
    fun evaluate(expression: String): Double {
        val tokens = tokenize(expression)
        if (tokens.isEmpty()) throw CalcException("the expression is empty")
        val parser = Parser(tokens)
        val value = parser.parse()
        if (value.isNaN() || value.isInfinite()) throw CalcException("the result is not a number")
        return value
    }

    private enum class Op { PLUS, MINUS, TIMES, DIVIDE, POWER, SQRT, SQUARE, PERCENT, PERCENT_OF, OPEN, CLOSE }

    private sealed interface Token {
        data class Num(val value: Double) : Token

        data class Operator(val op: Op) : Token
    }

    private fun tokenize(expression: String): List<Token> {
        val spaced = expression
            .replace("√", " √ ")
            .replace(Regex("([+*/×÷^()%])"), " $1 ")
            .replace(Regex("(?<=\\d)\\s*-\\s*(?=\\d)"), " - ")
            .replace(Regex("(?<=\\s|^)x(?=\\s|$)"), " × ")
            .trim('?', '.', '!', ' ')
        val words = spaced.split(Regex("\\s+")).filter { it.isNotEmpty() }
        val out = mutableListOf<Token>()
        val phrase = mutableListOf<String>()
        fun flush() {
            if (phrase.isEmpty()) return
            val text = phrase.joinToString(" ")
            phrase.clear()
            val value = HebrewNumberWords.parseNumber(text, numbers) ?: throw CalcException("'$text' is not a number")
            out += Token.Num(value)
        }
        var i = 0
        while (i < words.size) {
            val match = PHRASES.firstOrNull { (phraseWords, _) ->
                phraseWords.indices.all { k -> words.getOrNull(i + k) == phraseWords[k] }
            }
            if (match == null) {
                val word = words[i]
                if (word in FILLERS && phrase.isEmpty()) {
                    i++
                    continue
                }
                // A preposition glued to a number: "אחוז מ-240" (of), "לחלק ל-8", "חלקי ב-3".
                val previous = (out.lastOrNull() as? Token.Operator)?.op
                val bare = word.drop(1).removePrefix("-")
                val glued = phrase.isEmpty() && previous != null && word.length > 1 && word[0] in "מלב" &&
                    HebrewNumberWords.parseNumber(bare, numbers) != null
                if (glued && previous == Op.PERCENT &&
                    word[0] == 'מ'
                ) {
                    out[out.lastIndex] = Token.Operator(Op.PERCENT_OF)
                }
                phrase += if (glued) bare else word
                i++
                continue
            }
            flush()
            out += Token.Operator(match.second)
            i += match.first.size
        }
        flush()
        return out
    }

    private class Parser(private val tokens: List<Token>) {
        private var index = 0

        fun parse(): Double {
            val value = sum()
            if (index < tokens.size) throw CalcException("unexpected ${describe(tokens[index])}")
            return value
        }

        private fun peek(): Op? = (tokens.getOrNull(index) as? Token.Operator)?.op

        /** Consumes the operator [op] when it is next. */
        private fun take(op: Op): Boolean {
            if (peek() != op) return false
            index++
            return true
        }

        private fun sum(): Double {
            var value = product()
            while (true) {
                value = when {
                    take(Op.PLUS) -> value + (share(value) ?: product())
                    take(Op.MINUS) -> value - (share(value) ?: product())
                    else -> return value
                }
            }
        }

        /** "240 פחות 15 אחוז" takes 15 percent of the 240: what a percent alone after + or − is, else null. */
        private fun share(of: Double): Double? {
            val percent = tokens.getOrNull(index) as? Token.Num ?: return null
            if (tokens.getOrNull(index + 1) != Token.Operator(Op.PERCENT)) return null
            val after = (tokens.getOrNull(index + 2) as? Token.Operator)?.op
            if (after != null && after !in ADDITIVE) return null
            index += 2
            return of * percent.value / 100
        }

        private fun product(): Double {
            var value = power()
            while (true) {
                value = when {
                    take(Op.TIMES) -> value * power()

                    take(Op.DIVIDE) -> {
                        val divisor = power()
                        if (divisor == 0.0) throw CalcException("division by zero")
                        value / divisor
                    }

                    take(Op.PERCENT_OF) -> value / 100 * power()

                    else -> return value
                }
            }
        }

        private fun power(): Double {
            val base = unary()
            return if (take(Op.POWER)) base.pow(power()) else base
        }

        private fun unary(): Double = when {
            take(Op.MINUS) -> -unary()

            take(Op.PLUS) -> unary()

            take(Op.SQRT) -> {
                val value = unary()
                if (value < 0) throw CalcException("square root of a negative number")
                sqrt(value)
            }

            else -> postfix()
        }

        private fun postfix(): Double {
            var value = primary()
            while (true) {
                value = when {
                    take(Op.SQUARE) -> value * value
                    take(Op.PERCENT) -> value / 100
                    else -> return value
                }
            }
        }

        private fun primary(): Double {
            val token = tokens.getOrNull(index) ?: throw CalcException("the expression ends too early")
            index++
            return when {
                token is Token.Num -> token.value

                token == Token.Operator(Op.OPEN) -> {
                    val value = sum()
                    if (peek() != Op.CLOSE) throw CalcException("a parenthesis is not closed")
                    index++
                    value
                }

                else -> throw CalcException("unexpected ${describe(token)}")
            }
        }

        private fun describe(token: Token): String = when (token) {
            is Token.Num -> "number ${token.value}"
            is Token.Operator -> token.op.name.lowercase()
        }
    }

    private companion object {
        /** What may follow a percent that is of the number before it. */
        val ADDITIVE = setOf(Op.PLUS, Op.MINUS, Op.CLOSE)

        /** Operator phrases, longest first. */
        val PHRASES: List<Pair<List<String>, Op>> = listOf(
            "שורש ריבועי של" to Op.SQRT,
            "השורש הריבועי של" to Op.SQRT,
            "השורש של" to Op.SQRT,
            "שורש של" to Op.SQRT,
            "שורש ריבועי" to Op.SQRT,
            "לחלק ל" to Op.DIVIDE,
            "לחלק ב" to Op.DIVIDE,
            "מחולק ב" to Op.DIVIDE,
            "מחולק ל" to Op.DIVIDE,
            "אחוז מתוך" to Op.PERCENT_OF,
            "אחוזים מתוך" to Op.PERCENT_OF,
            "% מתוך" to Op.PERCENT_OF,
            "אחוז מ" to Op.PERCENT_OF,
            "אחוזים מ" to Op.PERCENT_OF,
            "% מ" to Op.PERCENT_OF,
            "ועוד" to Op.PLUS,
            "פלוס" to Op.PLUS,
            "+" to Op.PLUS,
            "פחות" to Op.MINUS,
            "מינוס" to Op.MINUS,
            "-" to Op.MINUS,
            "כפול" to Op.TIMES,
            "כפל" to Op.TIMES,
            "פעמים" to Op.TIMES,
            "*" to Op.TIMES,
            "×" to Op.TIMES,
            "חלקי" to Op.DIVIDE,
            "לחלק" to Op.DIVIDE,
            "/" to Op.DIVIDE,
            "÷" to Op.DIVIDE,
            "בחזקת" to Op.POWER,
            "^" to Op.POWER,
            "בריבוע" to Op.SQUARE,
            "שורש" to Op.SQRT,
            "√" to Op.SQRT,
            "אחוז" to Op.PERCENT,
            "אחוזים" to Op.PERCENT,
            "%" to Op.PERCENT,
            "(" to Op.OPEN,
            ")" to Op.CLOSE,
        ).map { (text, op) -> text.split(' ') to op }.sortedByDescending { it.first.size }

        /** Words that may open a spoken expression and mean nothing: "כמה זה", "את". */
        val FILLERS = setOf("כמה", "זה", "את", "של", "יוצא", "שווה")
    }
}

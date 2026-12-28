package io.github.efrul.ozersheli.nlu.slots

import io.github.efrul.ozersheli.nlu.match.HebrewFuzzy

/** An arithmetic expression as said, and the fuzzy penalty of an operator word that was misheard. */
internal class ExpressionMatch(val text: String, val penalty: Double)

/**
 * Spoken arithmetic for `expression` slots (docs/nlu/stage1-rules.md §4): numbers joined by operators, as in "15 כפול 4",
 * "שלושה ועוד שמונה", "שורש של 144", "7 בריבוע" or "(3+4)*2". A span is an expression only when it holds an operator and
 * every word belongs to a number or an operator, so "עולה" and "100 דולר בשקלים" are not one, and the calculator does
 * not catch "כמה זה עולה?".
 *
 * The value is the span as said, with a misheard operator word written as it should be ("קפול" → "כפול") for the
 * calculator (`calc.evaluate`), which knows every operator here. A percentage is only one that is added or taken, "240
 * פחות 15 אחוז": "15 אחוז מ-240" is `calc.percent`'s.
 */
internal object HebrewExpressions {
    private enum class Position { BINARY, PREFIX, POSTFIX }

    private class Operator(
        phrase: String,
        val position: Position,
        val divides: Boolean = false,
        val adds: Boolean = false,
        val percent: Boolean = false,
    ) {
        val words: List<String> = phrase.split(' ')
        val keys: List<String> = words.map { SlotWords.key(it) }
    }

    private val operators: List<Operator> = listOf(
        Operator("ועוד", Position.BINARY, adds = true),
        Operator("פלוס", Position.BINARY, adds = true),
        Operator("פחות", Position.BINARY, adds = true),
        Operator("מינוס", Position.BINARY, adds = true),
        Operator("מינוס", Position.PREFIX),
        Operator("כפול", Position.BINARY),
        Operator("כפל", Position.BINARY),
        Operator("פעמים", Position.BINARY),
        Operator("חלקי", Position.BINARY, divides = true),
        Operator("לחלק", Position.BINARY, divides = true),
        Operator("לחלק ל", Position.BINARY),
        Operator("לחלק ב", Position.BINARY),
        Operator("מחולק ל", Position.BINARY),
        Operator("מחולק ב", Position.BINARY),
        Operator("בחזקת", Position.BINARY),
        Operator("בריבוע", Position.POSTFIX),
        // Only of a number that is added or taken: "240 פחות 15 אחוז".
        Operator("אחוז", Position.POSTFIX, percent = true),
        Operator("אחוזים", Position.POSTFIX, percent = true),
        Operator("שורש", Position.PREFIX),
        Operator("שורש של", Position.PREFIX),
        Operator("השורש של", Position.PREFIX),
        Operator("שורש ריבועי", Position.PREFIX),
        Operator("שורש ריבועי של", Position.PREFIX),
        Operator("השורש הריבועי של", Position.PREFIX),
    ).sortedByDescending { it.words.size }

    /** Keys of every operator word (for the lattice's "known stem" check). */
    val vocabulary: Set<String> = operators.flatMapTo(HashSet()) { it.keys }

    /** Symbols as operator words, so "15*4" and "√81" read like "15 כפול 4" and "שורש 81". */
    private val symbols: List<Pair<Regex, String>> = listOf(
        Regex("[×*]") to " כפול ",
        Regex("(?<=[\\d\\s)])[xX](?=[\\s\\d(])") to " כפול ",
        Regex("[÷/]") to " חלקי ",
        Regex("\\^") to " בחזקת ",
        Regex("√") to " שורש ",
        Regex("\\+") to " ועוד ",
        Regex("(?<=[\\d)])\\s*-\\s*(?=[\\d(])") to " פחות ",
        Regex("(?<![\\S])-") to " מינוס ",
        Regex("[()=]") to " ",
        Regex("%") to " אחוז ",
    )

    /**
     * The expression in [raw], the span of a slot as said, or null when it is not one: words that are neither part of a
     * number nor an operator, an operator with nothing after it, or no operator at all (a number alone is no
     * expression).
     */
    fun parse(raw: String, fuzzy: HebrewFuzzy): ExpressionMatch? {
        var spoken = raw
        for ((symbol, word) in symbols) spoken = spoken.replace(symbol, word)
        val words = SlotWords.words(spoken)
        if (words.isEmpty()) return null
        val misheard = HashMap<String, String>()
        var penalty = 0.0
        var count = 0
        var expectNumber = true
        var afterDivide = false
        var afterAdding = false
        var i = 0
        while (i < words.size) {
            if (expectNumber) {
                val prefix = exact(words, i, Position.PREFIX)
                if (prefix != null) {
                    count++
                    i += prefix.words.size
                    continue
                }
                val number = HebrewNumbers.parsePrefix(words, i, allowProclitic = afterDivide)
                if (number != null) {
                    expectNumber = false
                    afterDivide = false
                    i = number.end
                    continue
                }
                val (heard, cost) = fuzzy(words[i], Position.PREFIX, fuzzy) ?: return null
                misheard[SlotWords.key(words[i])] = heard.words.single()
                penalty = maxOf(penalty, cost)
                count++
                i++
                continue
            }
            var op = exact(words, i, Position.POSTFIX) ?: exact(words, i, Position.BINARY)
            if (op == null) {
                val (heard, cost) = fuzzy(words[i], Position.POSTFIX, fuzzy)
                    ?: fuzzy(words[i], Position.BINARY, fuzzy)
                    ?: return null
                misheard[SlotWords.key(words[i])] = heard.words.single()
                penalty = maxOf(penalty, cost)
                op = heard
            }
            if (op.percent && !afterAdding) return null
            count++
            i += op.words.size
            if (op.position == Position.BINARY) {
                expectNumber = true
                afterDivide = op.divides
                afterAdding = op.adds
            }
        }
        if (expectNumber || count == 0) return null
        val text = if (misheard.isEmpty()) {
            raw.trim()
        } else {
            raw.trim().split(' ').joinToString(" ") { word -> misheard[SlotWords.key(word)] ?: word }
        }
        return ExpressionMatch(balanced(text), penalty)
    }

    /**
     * [text] with its parentheses closed. A slot never starts or ends on punctuation, so the span of "(3+4)*2" is
     * "3+4)*2"; the parenthesis it lost goes back.
     */
    private fun balanced(text: String): String {
        val open = text.count { it == '(' }
        val close = text.count { it == ')' }
        return "(".repeat(maxOf(0, close - open)) + text + ")".repeat(maxOf(0, open - close))
    }

    /** The longest operator at [position] whose words start at [i], read exactly. */
    private fun exact(words: List<String>, i: Int, position: Position): Operator? = operators.firstOrNull { op ->
        op.position == position && i + op.keys.size <= words.size &&
            op.keys.indices.all { k -> SlotWords.key(words[i + k]) == op.keys[k] }
    }

    /** A one-word operator at [position] that [word] may be misheard for ("קפול" for "כפול"), with its penalty. */
    private fun fuzzy(word: String, position: Position, fuzzy: HebrewFuzzy): Pair<Operator, Double>? {
        val key = SlotWords.key(word)
        return operators.asSequence()
            .filter { it.position == position && it.keys.size == 1 }
            .mapNotNull { op -> fuzzy.penalty(key, op.keys[0])?.let { op to it } }
            .minByOrNull { it.second }
    }
}

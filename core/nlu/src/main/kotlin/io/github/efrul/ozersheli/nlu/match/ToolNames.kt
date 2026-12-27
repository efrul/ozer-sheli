package io.github.efrul.ozersheli.nlu.match

import io.github.efrul.ozersheli.nlu.IntentKind
import io.github.efrul.ozersheli.nlu.IntentSpec
import io.github.efrul.ozersheli.nlu.Interpretation
import io.github.efrul.ozersheli.nlu.SlotSpec
import io.github.efrul.ozersheli.nlu.SlotValue
import io.github.efrul.ozersheli.nlu.Source
import io.github.efrul.ozersheli.nlu.slots.SlotParsers
import io.github.efrul.ozersheli.nlu.text.HebrewNormalizer
import io.github.efrul.ozersheli.nlu.text.Token
import io.github.efrul.ozersheli.nlu.text.TokenType
import io.github.efrul.ozersheli.nlu.text.Tokenizer

/**
 * The name of a tool as a request (docs/nlu/stage1-rules.md §2.8). The assistant shows these names in its questions and on
 * the skills screen, so people say them back: "ניווט ליעד" is the tool, which then asks where to, and no trip to a place
 * called "יעד". With a colon the values come after it, in the order of the tool's params: "קו בתחנה לפי שם: 5, הדקל".
 */
internal class ToolNames(intents: List<IntentSpec>) {
    /** By the keys of the words of a name, the tools that are called so. */
    private val byName: Map<List<String>, List<Pair<Int, IntentSpec>>> = intents.withIndex()
        .filter { (_, intent) -> intent.kind == IntentKind.ACTION || intent.kind == IntentKind.QUERY }
        .flatMap { (i, intent) -> intent.names.map { keysOf(it) to (i to intent) } }
        .filter { (keys, _) -> keys.isNotEmpty() }
        .groupBy({ it.first }, { it.second })

    /**
     * The tools whose name [text] is, or starts with before a colon; empty when there are none. [parse] reads words as a
     * value of a slot of the intent at an index.
     */
    fun read(text: String, parse: (intent: Int, spec: SlotSpec, words: String) -> SlotValue?): List<Interpretation> {
        val normalized = HebrewNormalizer.normalize(text)
        val tokens = Tokenizer.tokenize(normalized)
        val colon = tokens.indexOfFirst { it.type == TokenType.PUNCT && it.text == COLON }
        val name = if (colon < 0) tokens else tokens.subList(0, colon)
        val keys = name.filter { it.type != TokenType.PUNCT }.map { it.key }
        val values = if (colon < 0) emptyList() else pieces(tokens.drop(colon + 1), normalized.text)
        // Before a colon one word is mostly what comes after it: "הודעה: אני מאחרת".
        if (values.isNotEmpty() && keys.size < 2) return emptyList()
        return byName[keys].orEmpty().map { (i, intent) ->
            val params = fill(intent.slots, values) { spec, words -> parse(i, spec, words) }
            Interpretation(
                toolId = intent.toolId,
                params = params,
                score = 1.0,
                source = Source.RULES,
                matchedSentence = intent.names.first(),
                missing = intent.slots.filter { (slot, spec) -> spec.required && slot !in params }.keys.toList(),
            )
        }
    }

    /** What [tokens] say between commas. */
    private fun pieces(tokens: List<Token>, text: String): List<String> = buildList {
        var from = 0
        for (i in 0..tokens.size) {
            if (i < tokens.size && !(tokens[i].type == TokenType.PUNCT && tokens[i].text in SEPARATORS)) continue
            val part = tokens.subList(from, i).dropWhile { it.type == TokenType.PUNCT }
                .dropLastWhile { it.type == TokenType.PUNCT }
            if (part.isNotEmpty()) add(text.substring(part.first().start, part.last().end))
            from = i + 1
        }
    }

    /**
     * Each of [pieces] in the first of [slots] that is still empty and takes it. The last slot of free words takes what is
     * left, commas and all: "פתק חדש: חלב, ביצים" is one note.
     */
    private fun fill(
        slots: Map<String, SlotSpec>,
        pieces: List<String>,
        parse: (SlotSpec, String) -> SlotValue?,
    ): Map<String, SlotValue> {
        val filled = LinkedHashMap<String, SlotValue>()
        for ((i, piece) in pieces.withIndex()) {
            for ((name, spec) in slots) {
                if (name in filled) continue
                val free = SlotParsers.isFreeText(spec.type)
                val last = free && slots.none { (other, s) -> other != name && other !in filled && s.required }
                val words = if (last) pieces.drop(i).joinToString(", ") else piece
                val value = when {
                    !free -> parse(spec, words)
                    spec.type.isEntity -> SlotValue.Entity(spec.type, words)
                    else -> SlotValue.Text(words)
                } ?: continue
                filled[name] = value
                if (last) return filled
                break
            }
        }
        return filled
    }

    private companion object {
        const val COLON = ":"

        val SEPARATORS = setOf(",", ";")

        fun keysOf(name: String): List<String> =
            Tokenizer.tokenize(HebrewNormalizer.normalize(name)).filter { it.type != TokenType.PUNCT }.map { it.key }
    }
}

package io.github.efrul.ozersheli.nlu.learned

import io.github.efrul.ozersheli.nlu.SlotType
import io.github.efrul.ozersheli.nlu.ValueSpan
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import kotlin.math.exp

/**
 * Finds the free text in a request that no sentence reads: "לקנות חלב" of "אסור לי לשכוח לקנות חלב"
 * (docs/nlu/learned-layer.md §5). For every word it has a score for being a part of the value, for starting it and for
 * ending it, by the letters of the word and of those beside it, its place, and the tool; the value is the run of words with
 * the best scores together.
 *
 * About 400 KB. Immutable.
 */
class ValueNet internal constructor(private val tools: Set<String>, private val weights: Weights) {
    /**
     * Where [words], a request for [tool], say its value of [type]: at most [most] words, and none of [taken]. Null when it
     * has none, or when it is not clear where.
     */
    fun locate(tool: String, type: SlotType, words: List<String>, taken: Set<Int>, most: Int): ValueSpan? {
        val kind = ValueLine.TYPES.indexOf(type)
        if (kind < 0 || words.isEmpty()) return null
        val reader = ValueWords(words, tool.takeIf { it in tools })
        val scores = Array(words.size) { word ->
            val sums = FloatArray(ROWS)
            for (place in reader.of(word)) weights.add(place, 1f, sums)
            weights.finish(sums)
        }
        fun score(word: Int, role: Int) = scores[word][kind * ROLES + role]
        var best = Double.NEGATIVE_INFINITY
        var span: IntRange? = null
        // All that it may be, and also nothing, whose score is 0.
        var total = 1.0
        for (first in words.indices) {
            var inside = 0.0
            for (last in first until minOf(words.size, first + most)) {
                if (last in taken) break
                inside += score(last, INSIDE)
                val all = score(first, START) + score(last, END) + INSIDE_COUNTS * inside
                total += exp(all)
                if (all > best) {
                    best = all
                    span = first..last
                }
            }
        }
        val found = span ?: return null
        val sure = exp(best) / total
        if (sure < SURE) return null
        val letter = words[found.first].first() in LETTERS && score(found.first, LETTER) > 0
        return ValueSpan(found, afterLetter = letter)
    }

    @Throws(IOException::class)
    fun write(out: OutputStream) {
        val data = DataOutputStream(out)
        data.writeInt(MAGIC)
        data.writeInt(tools.size)
        for (tool in tools) data.writeUTF(tool)
        weights.write(data)
        data.flush()
    }

    companion object {
        /** What is scored for each word and type of value. */
        internal const val INSIDE = 0
        internal const val START = 1
        internal const val END = 2

        /** Of the first word: whether its first letter is before the value, as the "ל" of "לסבתא". */
        internal const val LETTER = 3
        internal const val ROLES = 4
        internal val ROWS = ROLES * ValueLine.TYPES.size

        /** How much the words inside count, next to where the value starts and ends. */
        private const val INSIDE_COUNTS = 0.5

        /** A value that is not more likely than all else together is not taken: the assistant asks for it. */
        private const val SURE = 0.5

        /** The letters that are written with the word after them. */
        private const val LETTERS = "ובכלמשה"

        /** "OZV" and the version of the layout and of [ValueWords]. */
        private const val MAGIC = 0x4F5A5601

        /** Reads what [write] wrote. Throws [IOException] when it is something else, or of another version. */
        @Throws(IOException::class)
        fun read(input: InputStream): ValueNet {
            val data = DataInputStream(input)
            if (data.readInt() != MAGIC) throw IOException("not the values of this version")
            val count = data.readInt()
            if (count !in 0..ToolNet.MOST_TOOLS) throw IOException("values of $count tools")
            val tools = List(count) { data.readUTF() }
            return ValueNet(tools.toSet(), Weights.read(data, ValueWords.SIZE, ROWS))
        }
    }
}

/**
 * What is read about each of [words], a request for [tool]: every group of 2 to 4 letters of the word and of the two
 * beside it, the words themselves up to four away, how far it is from both ends, and the tool with some of these. Each
 * stands at one of [SIZE] places by its CRC-32. A digit is read as 0. Without a tool, or with one that was not learned,
 * only what is alike in all tools is read.
 */
internal class ValueWords(words: List<String>, private val tool: String?) {
    private val words = words.map { word -> word.map { if (it.isDigit()) '0' else it }.joinToString("") }
    private var places = IntArray(FIRST_CAPACITY)
    private var count = 0

    /** The places of the word at [i], in no order, each once. */
    fun of(i: Int): IntArray {
        count = 0
        val word = at(i)
        val before = at(i - 1)
        val after = at(i + 1)
        groups('0', word)
        groups('-', before)
        groups('+', after)
        add("w0", word)
        add("w-", before)
        add("w+", after)
        add("w--", at(i - 2))
        add("w++", at(i + 2))
        add("b-", before, "_", word)
        add("b+", word, "_", after)
        add("bb", at(i - 2), "_", before)
        val start = DISTANCES[minOf(i, FAR)]
        val end = DISTANCES[minOf(words.size - 1 - i, FAR)]
        add("p", start)
        add("e", end)
        add("p", start, "e", end)
        if (tool != null) {
            add("t", tool)
            add("t", tool, "p", start)
            add("t", tool, "e", end)
            add("t", tool, "w", word)
            add("t", tool, "1", word.take(1))
            add("t", tool, "2", word.take(2))
            add("t", tool, "-", before)
        }
        for (k in maxOf(0, i - AROUND) until i) add("l", at(k))
        for (k in i + 1..minOf(words.size - 1, i + AROUND)) add("r", at(k))
        places.sort(0, count)
        var kept = 0
        for (k in 0 until count) if (k == 0 || places[k] != places[k - 1]) places[kept++] = places[k]
        return places.copyOf(kept)
    }

    private fun at(i: Int): String = if (i < 0) "<s>" else words.getOrElse(i) { "</s>" }

    private fun groups(side: Char, word: String) {
        val spaced = " $word "
        for (from in 0..spaced.length - SHORTEST) {
            var crc = Crc32.update(-1, side)
            for (length in 1..minOf(LONGEST, spaced.length - from)) {
                crc = Crc32.update(crc, spaced[from + length - 1])
                if (length >= SHORTEST) put(crc)
            }
        }
    }

    private fun add(vararg parts: String) {
        var crc = -1
        for (part in parts) for (letter in part) crc = Crc32.update(crc, letter)
        put(crc)
    }

    private fun put(crc: Int) {
        if (count == places.size) places = places.copyOf(count * 2)
        places[count++] = crc.inv() and (SIZE - 1)
    }

    companion object {
        /** How many places there are. A power of two. */
        const val SIZE = 32_768
        private const val SHORTEST = 2
        private const val LONGEST = 4

        /** How many words before and after are read, wherever they stand there. */
        private const val AROUND = 4

        /** From here on, far is far. */
        private const val FAR = 4
        private val DISTANCES = List(FAR + 1) { it.toString() }
        private const val FIRST_CAPACITY = 128
    }
}

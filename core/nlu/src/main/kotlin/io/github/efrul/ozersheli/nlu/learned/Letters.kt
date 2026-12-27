package io.github.efrul.ozersheli.nlu.learned

import io.github.efrul.ozersheli.nlu.text.HebrewNormalizer
import kotlin.math.sqrt

/**
 * A request as [Letters.SIZE] numbers, of which only a few dozen are not zero: [values]`[i]` at [places]`[i]`, in the
 * order of the places. Its length is 1, or it is empty when the request has no letters.
 */
class LetterVector internal constructor(internal val places: ShortArray, internal val values: FloatArray)

/**
 * What the learned layer reads in a request (docs/nlu/learned-layer.md §2): every group of 2 to 5 letters inside its
 * words, with a space at both ends of each word, so that " תז" starts one and "יר " ends one. Punctuation around a word
 * is left out, and every digit is read as 0: "ב-7:30" and "ב-8:15" are the same. A group stands at one of [SIZE] places,
 * plus or minus, both by its CRC-32; it counts by the root of how many times it is there.
 *
 * The network of the app is learned from these numbers ([NetLearner]), so a change here needs it to be learned again.
 */
object Letters {
    /** How many numbers a request becomes. A power of two. */
    const val SIZE = 16_384

    /** The numbers of [text], normalized as everything else in the core ([HebrewNormalizer]). */
    fun of(text: String): LetterVector = LetterReader().read(text)
}

/** Reads one request after another. Keeps its working space between them, so it belongs to one thread. */
internal class LetterReader {
    private val sums = FloatArray(Letters.SIZE)
    private val taken = LongArray(Letters.SIZE / Long.SIZE_BITS)
    private var codes = IntArray(FIRST_CAPACITY)
    private var count = 0

    fun read(text: String): LetterVector {
        count = 0
        for (word in HebrewNormalizer.normalize(text).text.split(' ')) {
            val letters = word.trim { it in AROUND_WORDS }
            if (letters.isNotEmpty()) groups(" $letters ")
        }
        codes.sort(0, count)
        var from = 0
        while (from < count) {
            var to = from + 1
            while (to < count && codes[to] == codes[from]) to++
            put(codes[from], sqrt((to - from).toFloat()))
            from = to
        }
        return take()
    }

    /** Adds the code of every group of [SHORTEST] to [LONGEST] letters in [word]. */
    private fun groups(word: String) {
        for (start in 0..word.length - SHORTEST) {
            var crc = -1
            for (length in 1..minOf(LONGEST, word.length - start)) {
                val letter = word[start + length - 1]
                crc = Crc32.update(crc, if (letter.isDigit()) '0' else letter)
                if (length >= SHORTEST) add(crc.inv())
            }
        }
    }

    private fun add(code: Int) {
        if (count == codes.size) codes = codes.copyOf(count * 2)
        codes[count++] = code
    }

    private fun put(code: Int, value: Float) {
        val place = code and (Letters.SIZE - 1)
        sums[place] += if (code < 0) value else -value
        taken[place / Long.SIZE_BITS] = taken[place / Long.SIZE_BITS] or (1L shl place)
    }

    /** The numbers that were put, at length 1, and an empty working space for the next request. */
    private fun take(): LetterVector {
        val places = ShortArray(taken.sumOf { java.lang.Long.bitCount(it) })
        val values = FloatArray(places.size)
        var size = 0
        var squares = 0.0
        for (group in taken.indices) {
            var left = taken[group]
            taken[group] = 0
            while (left != 0L) {
                val place = group * Long.SIZE_BITS + java.lang.Long.numberOfTrailingZeros(left)
                left = left and (left - 1)
                val value = sums[place]
                sums[place] = 0f
                if (value == 0f) continue // two groups that cancel each other
                places[size] = place.toShort()
                values[size++] = value
                squares += value * value.toDouble()
            }
        }
        val length = sqrt(squares).toFloat()
        for (i in 0 until size) values[i] /= length
        return LetterVector(places.copyOf(size), values.copyOf(size))
    }

    private companion object {
        const val SHORTEST = 2
        const val LONGEST = 5
        const val FIRST_CAPACITY = 256

        /** Not the signs that say something: "20%", "+", "₪". */
        const val AROUND_WORDS = ".,?!:;…-\"'׳״()[]{}<>"
    }
}

/** CRC-32, as in zip files, over the UTF-8 bytes of letters added one at a time: a group's code goes on to the next. */
internal object Crc32 {
    private const val POLYNOMIAL = 0xEDB88320.toInt()
    private val table = IntArray(256) { byte ->
        (0 until 8).fold(byte) { code, _ -> if (code and 1 != 0) (code ushr 1) xor POLYNOMIAL else code ushr 1 }
    }

    fun update(crc: Int, letter: Char): Int {
        val code = letter.code
        return when {
            code < 0x80 -> byte(crc, code)
            code < 0x800 -> byte(byte(crc, 0xC0 or (code shr 6)), 0x80 or (code and 0x3F))
            else -> byte(byte(byte(crc, 0xE0 or (code shr 12)), 0x80 or (code shr 6 and 0x3F)), 0x80 or (code and 0x3F))
        }
    }

    private fun byte(crc: Int, byte: Int): Int = (crc ushr 8) xor table[(crc xor byte) and 0xFF]
}

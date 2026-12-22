package io.github.efrul.ozersheli.nlu.learned

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Test
import java.util.zip.CRC32

/** What the learned layer reads in a request (docs/nlu/learned-layer.md §2). */
class LettersTest {
    private fun numbers(text: String): Map<Int, Float> =
        Letters.of(text).let { v -> v.places.indices.associate { v.places[it].toInt() to v.values[it] } }

    @Test
    fun `a request is its groups of 2 to 5 letters, a space at both ends of each word`() {
        val groups = listOf(" א", "אב", "ב ", " אב", "אב ", " אב ", " ג", "ג ", " ג ")
        val expected = groups.associate { group ->
            val code = CRC32().apply { update(group.toByteArray()) }.value.toInt()
            (code and Letters.SIZE - 1) to if (code < 0) 1f else -1f
        }
        assertEquals(groups.size, expected.size, "the test needs groups with places of their own")
        val length = 3f // the root of 9 groups
        assertEquals(expected.mapValues { it.value / length }, numbers("אב ג").mapValues { it.value })
    }

    @Test
    fun `a group that is there more than once counts by the root, and the length is 1`() {
        val once = numbers("אא")
        val twice = numbers("אא אא")
        assertEquals(once.keys, twice.keys)
        for ((place, value) in once) assertEquals(value, twice.getValue(place), 1e-6f)
        for (text in listOf("תזכירו לי מחר בשמונה לקנות חלב", "הה הה ההה", "ok")) {
            assertEquals(1f, numbers(text).values.sumOf { it.toDouble() * it }.toFloat(), 1e-5f, text)
        }
    }

    @Test
    fun `punctuation around a word, vowels, and which digits it has say nothing`() {
        assertEquals(numbers("תזכירו לי ב-7:30"), numbers("תזכירו, לי! ב-8:15?"))
        assertEquals(numbers("שלום"), numbers("\"שָׁלוֹם\"…"))
        assertEquals(numbers("open waze"), numbers("Open Waze"))
        assertNotEquals(numbers("20"), numbers("20%"))
    }

    @Test
    fun `a request without letters is empty`() {
        for (text in listOf("", "  ", "?!", "...")) assertArrayEquals(ShortArray(0), Letters.of(text).places, text)
    }
}

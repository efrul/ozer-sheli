package io.github.efrul.ozersheli.nlu.match

import io.github.efrul.ozersheli.nlu.Fixtures
import io.github.efrul.ozersheli.nlu.text.HebrewNormalizer
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import kotlin.random.Random

class HebrewFuzzyTest {
    private val fuzzy = HebrewFuzzy(Fixtures.global.confusions)

    @ParameterizedTest(name = "{0} ~ {1}")
    @CsvSource(
        "תתכשר,תתקשר", // כ/ק (speech recognition)
        "תתקשר,תתקשר",
        "תזכירי,תזכרי", // ktiv male/haser
        "טיימר,תיימר", // ט/ת
        "תנוט,תנווט",
        "שעון,שעונ",
        "תפטח,תפתח",
        "תדליקק,תדליק",
        "פטח,פתח", // three letters: one sound-alike letter
        "מכר,מחר",
        "דכה,דקה",
    )
    fun `accepts Hebrew spelling and speech errors`(input: String, expected: String) {
        val p = fuzzy.penalty(input, expected)
        assertNotNull(p, "$input ~ $expected")
        assertTrue(p!! in 0.0..0.5, "penalty $p")
    }

    @ParameterizedTest(name = "{0} !~ {1}")
    @CsvSource("פנס,כוס", "את,אז", "בית,בת", "תדליק,תכבה", "שלום,שעון", "תזכיר,תסגור", "פתח,פסח", "מחר,מחק")
    fun `rejects different words`(input: String, expected: String) {
        assertNull(fuzzy.penalty(input, expected), "$input ~ $expected")
    }

    @ParameterizedTest(name = "{0} is not {1}")
    @CsvSource("קניון,קנינו", "חתונה,תחנה", "בחתונה,בתחנה", "ישיר,שיר", "כיתה,כתוב")
    fun `a word that people say is not a misspelling of another`(input: String, expected: String) {
        val said = HebrewFuzzy(Fixtures.global.confusions, setOf("קניון", "חתונה", "ישיר", "כיתה"))
        val (a, b) = HebrewNormalizer.key(input) to HebrewNormalizer.key(expected)
        assertNull(said.penalty(a, b), "$input !~ $expected")
        // Without the list, the same letters are taken for a slip.
        if (input == "קניון") assertNotNull(fuzzy.penalty(a, b))
    }

    @ParameterizedTest(name = "{0} is {1}")
    @CsvSource("הקניות,קניות", "קניות,הקניות", "האוטומציה,אוטומציות", "במפה,המפה", "מחר,מכר", "תוכנית,תכנית")
    fun `a word that people say may be the expected one in another form`(input: String, expected: String) {
        val said = HebrewFuzzy(Fixtures.global.confusions, setOf("קניות", "האוטומציה", "מפה", "מחר", "תוכנית"))
        assertNotNull(said.penalty(HebrewNormalizer.key(input), HebrewNormalizer.key(expected)), "$input ~ $expected")
    }

    @Test
    fun `a word that people say has more vowel letters or fewer, not in other places`() {
        val said = HebrewFuzzy(words = setOf("קניון", "תוכנית"))
        val (mall, bought) = HebrewNormalizer.key("קניון") to HebrewNormalizer.key("קנינו")
        assertEquals(HebrewNormalizer.skeleton("קניון"), HebrewNormalizer.skeleton("קנינו"))
        assertFalse(said.maySpell(mall, bought))
        assertTrue(said.maySpell("תוכנית", "תכנית"))
        assertTrue(HebrewFuzzy().maySpell(mall, bought), "no list: any word may be one")
    }

    @Test
    fun `cheap confusions cost less than other edits`() {
        assertTrue(fuzzy.cost("תתכשר", "תתקשר") < fuzzy.cost("תתגשר", "תתקשר"))
        assertTrue(fuzzy.cost("תזכירי", "תזכרי") <= 0.25 + 1e-9)
        // Up to three letters: exact only.
        assertNull(fuzzy.penalty("אתה", "את"))
    }

    @Test
    fun `a letter that is not Hebrew takes a whole edit`() {
        assertEquals(1.0, fuzzy.cost("וויפיx", "וויפי"))
        assertEquals(1.0, fuzzy.cost("קו7", "קו8"))
        assertEquals(0.0, fuzzy.cost("wifi", "wifi"))
        // The first and the last letter of the alphabet have costs of their own.
        assertEquals(0.3, fuzzy.cost("אבנ", "עבנ"))
        assertEquals(0.3, fuzzy.cost("תפל", "טפל"))
    }

    @Test
    fun `skipping words that are too far apart loses none within the limit`() {
        val random = Random(20261223)
        val letters = "אבגדהוזחטיכלמנסעפצקרשתx7"
        fun letter() = letters[random.nextInt(letters.length)]
        var within = 0
        repeat(20_000) {
            val a = String(CharArray(random.nextInt(3, 10)) { letter() })
            // Up to three edits away, around the limits. No swaps: the rows stop before some of those, limit or no limit.
            val b = StringBuilder(a)
            repeat(random.nextInt(4)) {
                val i = random.nextInt(b.length)
                when (random.nextInt(3)) {
                    0 -> b[i] = letter()
                    1 -> b.insert(i, letter())
                    else -> if (b.length > 1) b.deleteCharAt(i)
                }
            }
            val cost = fuzzy.cost(a, b.toString())
            for (max in listOf(0.35, 1.0, 2.0)) {
                val limited = fuzzy.cost(a, b.toString(), max)
                if (cost <= max) {
                    within++
                    assertEquals(cost, limited, "$a ~ $b up to $max")
                } else {
                    assertTrue(limited > max, "$a ~ $b up to $max: $limited, not $cost")
                }
            }
        }
        assertTrue(within > 10_000, "$within")
    }
}

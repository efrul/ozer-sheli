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
}

package io.github.efrul.ozersheli.nlu.match

import io.github.efrul.ozersheli.nlu.Fixtures
import org.junit.jupiter.api.Assertions.assertEquals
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

    @Test
    fun `cheap confusions cost less than other edits`() {
        assertTrue(fuzzy.cost("תתכשר", "תתקשר") < fuzzy.cost("תתגשר", "תתקשר"))
        assertTrue(fuzzy.cost("תזכירי", "תזכרי") <= 0.25 + 1e-9)
        // Up to three letters: exact only.
        assertNull(fuzzy.penalty("אתה", "את"))
    }
}

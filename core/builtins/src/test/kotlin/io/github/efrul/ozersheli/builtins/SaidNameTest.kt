package io.github.efrul.ozersheli.builtins

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SaidNameTest {
    @Test
    fun `a name is found by the words that were said, whatever links them`() {
        assertTrue(SaidName.isIn("החתונה של דנה", "חתונה של דנה ומיכאל"))
        assertTrue(SaidName.isIn("יום ההולדת של רותם", "יום הולדת לרותם"))
        assertTrue(SaidName.isIn("הבר מצווה של יואב", "בר מצווה יואב"))
        // What it is may be missing from its name, but not what it is about.
        assertTrue(SaidName.isIn("התור לרופא שיניים", "רופא שיניים"))
        assertTrue(SaidName.isIn("הפגישה עם יוסי", "קפה עם יוסי"))
        assertTrue(SaidName.isIn("הפגישה", "פגישת צוות"))
        assertFalse(SaidName.isIn("הפגישה", "ארוחה"))
        assertFalse(SaidName.isIn("החתונה של דנה", "חתונה של דני"))
        assertFalse(SaidName.isIn("החתונה של דנה", "ארוחה עם דנה"))
        assertFalse(SaidName.isIn("של", "חתונה של דנה"))
    }
}

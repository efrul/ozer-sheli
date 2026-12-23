package io.github.efrul.ozersheli.data

import io.github.efrul.ozersheli.data.repo.ItemQuantity
import io.github.efrul.ozersheli.data.repo.ItemQuantity.Split
import org.junit.Assert.assertEquals
import org.junit.Test

/** Quantities said at the start or the end of a list item (the design review, D39). */
class ItemQuantityTest {
    private fun assertSplit(raw: String, text: String, quantity: String?) =
        assertEquals(raw, Split(text, quantity), ItemQuantity.split(raw))

    @Test
    fun countBeforeTheItem_isHowManyOfIt_orTheCountOfAPlural() {
        assertSplit("2 חלב", "חלב", "×2")
        assertSplit("2 חלב 3%", "חלב 3%", "×2")
        assertSplit("10 פיתות", "פיתות", "10")
        assertSplit("12 ביצים L", "ביצים L", "12")
        assertSplit("3 בקבוקי מים", "בקבוקי מים", "3")
        assertSplit("שלושה בקבוקי מים", "בקבוקי מים", "3")
        assertSplit("שני לחם אחיד", "לחם אחיד", "×2")
        assertSplit("שתי חבילות פסטה", "חבילות פסטה", "2")
        assertSplit("אחת עשרה ביצים", "ביצים", "11")
        assertSplit("תריסר ביצים", "ביצים", "12")
        assertSplit("עשרים פיתות", "פיתות", "20")
        assertSplit("1 חלב", "חלב", null)
    }

    @Test
    fun amountOfWeightOrVolume_beforeTheItem() {
        assertSplit("קילו עגבניות", "עגבניות", "1 ק״ג")
        assertSplit("2 קילו עגבניות", "עגבניות", "2 ק״ג")
        assertSplit("חצי קילו גבינה", "גבינה", "0.5 ק״ג")
        assertSplit("קילו וחצי תפוחי אדמה", "תפוחי אדמה", "1.5 ק״ג")
        assertSplit("2 וחצי קילו עגבניות", "עגבניות", "2.5 ק״ג")
        assertSplit("שני קילו בצל", "בצל", "2 ק״ג")
        assertSplit("200 גרם גבינה צהובה", "גבינה צהובה", "200 גרם")
        assertSplit("1.5 ליטר קולה", "קולה", "1.5 ליטר")
        assertSplit("ליטר חלב", "חלב", "1 ליטר")
        assertSplit("500 מ\"ל שמנת מתוקה", "שמנת מתוקה", "500 מ״ל")
        assertSplit("2 ק\"ג קמח", "קמח", "2 ק״ג")
        assertSplit("קילו של עגבניות", "עגבניות", "1 ק״ג")
    }

    @Test
    fun amountOrCountAfterTheItem() {
        assertSplit("עגבניות 2 קילו", "עגבניות", "2 ק״ג")
        assertSplit("עגבניות קילו", "עגבניות", "1 ק״ג")
        assertSplit("עגבניות קילו וחצי", "עגבניות", "1.5 ק״ג")
        assertSplit("עגבניות 2 קילו וחצי", "עגבניות", "2.5 ק״ג")
        assertSplit("גבינה צהובה 200 גרם", "גבינה צהובה", "200 גרם")
        assertSplit("חלב ×2", "חלב", "×2")
        assertSplit("חלב x2", "חלב", "×2")
        assertSplit("חלב 2x", "חלב", "×2")
        assertSplit("חלב × 3", "חלב", "×3")
        assertSplit("חלב ×1", "חלב", null)
    }

    @Test
    fun whatIsNoQuantity_staysInTheText() {
        for (raw in listOf(
            "חלב",
            "חלב 3%",
            "קוטג' 5%",
            "חלב 2",
            "אייפון 15",
            "1. חלב",
            "2",
            "200 גרם",
            "2 קילו",
            "קילו",
            "חצי עוף",
            "גבינה גרם",
            "10 דקות הליכה",
            "8 בבוקר להתקשר לרופא",
            "3 פעמים בשבוע ריצה",
            "5 קילומטר ריצה",
            "50 שקל לגננת",
            "שלושת המוסקטרים",
            "שני הצדדים של המטבע",
            "יום שני",
        )) {
            assertSplit(raw, raw, null)
        }
    }

    @Test
    fun spacesAroundAreTrimmed() {
        assertSplit("  2   חלב ", "חלב", "×2")
        assertSplit(" חלב ", "חלב", null)
    }

    @Test
    fun inline_saysTheQuantityFirst() {
        assertEquals("2 חלב", ItemQuantity.inline("חלב", "×2"))
        assertEquals("10 פיתות", ItemQuantity.inline("פיתות", "10"))
        assertEquals("קילו עגבניות", ItemQuantity.inline("עגבניות", "1 ק״ג"))
        assertEquals("חצי קילו גבינה", ItemQuantity.inline("גבינה", "0.5 ק״ג"))
        assertEquals("קילו וחצי עגבניות", ItemQuantity.inline("עגבניות", "1.5 ק״ג"))
        assertEquals("2 קילו עגבניות", ItemQuantity.inline("עגבניות", "2 ק״ג"))
        assertEquals("2.5 קילו עגבניות", ItemQuantity.inline("עגבניות", "2.5 ק״ג"))
        assertEquals("ליטר חלב", ItemQuantity.inline("חלב", "1 ליטר"))
        assertEquals("חצי ליטר שמנת", ItemQuantity.inline("שמנת", "0.5 ליטר"))
        assertEquals("200 גרם גבינה צהובה", ItemQuantity.inline("גבינה צהובה", "200 גרם"))
        assertEquals("500 מ״ל שמנת", ItemQuantity.inline("שמנת", "500 מ״ל"))
        assertEquals("חלב", ItemQuantity.inline("חלב", null))
        assertEquals("חלב", ItemQuantity.inline("חלב", " "))
        assertEquals("זוג גרביים", ItemQuantity.inline("גרביים", "זוג"))
    }

    @Test
    fun aSplitItemSaidInOneLine_isWhatWasSaid() {
        for (raw in listOf("2 חלב", "10 פיתות", "קילו עגבניות", "חצי קילו גבינה", "200 גרם גבינה צהובה", "ליטר חלב")) {
            val split = ItemQuantity.split(raw)
            assertEquals(raw, ItemQuantity.inline(split.text, split.quantity))
        }
    }

    @Test
    fun typed_isTheWrittenFormOfWhatWasTyped() {
        assertEquals("×2", ItemQuantity.typed("חלב", "2"))
        assertEquals("2", ItemQuantity.typed("פיתות", " 2 "))
        assertEquals("×3", ItemQuantity.typed("חלב", "x3"))
        assertEquals("0.5 ק״ג", ItemQuantity.typed("גבינה", "חצי קילו"))
        assertEquals("1.5 ליטר", ItemQuantity.typed("קולה", "1.5 ליטר"))
        assertEquals("2 חבילות", ItemQuantity.typed("פסטה", "2 חבילות"))
        assertEquals("חבילה גדולה", ItemQuantity.typed("פסטה", "חבילה גדולה"))
        assertEquals("one of it is no quantity", null, ItemQuantity.typed("חלב", "1"))
        assertEquals(null, ItemQuantity.typed("חלב", "  "))
    }

    @Test
    fun step_isOneMoreOrOneLess() {
        fun steps(text: String, from: String?, up: Boolean) =
            generateSequence(Pair(from, 0)) { (q, n) -> (ItemQuantity.step(text, q, up) to n + 1).takeIf { n < 3 } }
                .map { it.first }.drop(1).toList()
        assertEquals(listOf("×2", "×3", "×4"), steps("חלב", null, up = true))
        assertEquals(listOf("2", "3", "4"), steps("פיתות", null, up = true))
        assertEquals(listOf("×2", null, null), steps("חלב", "×3", up = false))
        assertEquals(listOf("1.5 ק״ג", "2 ק״ג", "2.5 ק״ג"), steps("עגבניות", "1 ק״ג", up = true))
        assertEquals(listOf("0.5 ק״ג", null, null), steps("עגבניות", "1 ק״ג", up = false))
        assertEquals(listOf("250 גרם", "300 גרם", "350 גרם"), steps("גבינה", "200 גרם", up = true))
        assertEquals(listOf("2 חבילות", null, null), steps("פסטה", "3 חבילות", up = false))
        assertEquals("nothing to count", "חבילה", ItemQuantity.step("פסטה", "חבילה", up = true))
    }

    @Test
    fun inUnit_keepsTheNumberWhereItMakesSense() {
        assertEquals("2 ק״ג", ItemQuantity.inUnit("עגבניות", "2", "ק״ג"))
        assertEquals("1 ק״ג", ItemQuantity.inUnit("עגבניות", null, "ק״ג"))
        assertEquals("100 גרם", ItemQuantity.inUnit("גבינה", "×2", "גרם"))
        assertEquals("1 ק״ג", ItemQuantity.inUnit("גבינה", "200 גרם", "ק״ג"))
        assertEquals("×2", ItemQuantity.inUnit("חלב", "1.5 ליטר", null))
        assertEquals(null, ItemQuantity.inUnit("גבינה", "200 גרם", null))
        assertEquals("ק״ג", ItemQuantity.unit("1.5 ק״ג"))
        assertEquals(null, ItemQuantity.unit("×2"))
    }
}

package io.github.efrul.ozersheli.nlu

import io.github.efrul.ozersheli.nlu.slots.HouseNumbers
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** The number of a house in words (docs/nlu/stage1-rules.md §4). */
class HouseNumbersTest {
    @Test
    fun `a number after the name of a street is in digits`() {
        val read = mapOf(
            "הרצל ארבע עשרה" to "הרצל 14",
            "רחוב הרצל ארבע עשרה תל אביב" to "רחוב הרצל 14 תל אביב",
            "ביאליק שלוש, מודיעין" to "ביאליק 3, מודיעין",
            "אחד העם עשרים ושתיים" to "אחד העם 22",
            "שדרות ירושלים מאה עשרים וארבע יפו" to "שדרות ירושלים 124 יפו",
            "הדקל שלוש באר שבע" to "הדקל 3 באר שבע",
            "הדקל חמש ירושלים" to "הדקל 5 ירושלים",
        )
        assertEquals(read, read.mapValues { (said, _) -> HouseNumbers.inDigits(said) })
    }

    @Test
    fun `a number that is a part of a name stays`() {
        val names = listOf(
            "באר שבע", "קריית שמונה", "קרית ארבע", "מאה שערים", "רחוב מאה שערים", "ישיבת מאה שערים", "שבע טחנות",
            "כיכר השלושה", "אחד העם", "רחוב אחד במאי", "הרצל 14", "שוק ארבע", "ביאליק שלוש וחצי", "קניון",
        )
        assertEquals(names, names.map(HouseNumbers::inDigits))
    }
}

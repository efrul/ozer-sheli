package io.github.efrul.ozersheli.executors

import org.junit.Assert.assertEquals
import org.junit.Test

class ItemSplitterTest {
    @Test
    fun `splits on commas and on the conjunction vav`() {
        assertEquals(listOf("חלב", "לחם"), ItemSplitter.split("חלב ולחם"))
        assertEquals(listOf("חלב", "ביצים", "לחם"), ItemSplitter.split("חלב, ביצים ולחם"))
        assertEquals(listOf("גבינה צהובה", "עגבניות"), ItemSplitter.split("גבינה צהובה ועגבניות."))
        assertEquals(listOf("קפה", "סוכר"), ItemSplitter.split("קפה\nסוכר"))
        assertEquals(listOf("חצי קילו גבינה", "2 לחם"), ItemSplitter.split("חצי קילו גבינה ו-2 לחם"))
    }

    /** The speech engine writes a full stop where the voice rests. */
    @Test
    fun `splits where the voice rested`() {
        assertEquals(listOf("גזר", "חסה", "2 לחם", "שמן זית"), ItemSplitter.split("גזר. חסה. 2 לחם. שמן זית."))
        assertEquals(listOf("1.5 ליטר חלב", "גבינה 5.5 אחוז"), ItemSplitter.split("1.5 ליטר חלב. גבינה 5.5 אחוז"))
        assertEquals(listOf("קילו קמח", "ק. מ. של חוט"), ItemSplitter.split("קילו קמח, ק. מ. של חוט"))
    }

    /** Some speech engines write no marks at all. */
    @Test
    fun `splits known items that were said with nothing between them`() {
        fun assertItems(text: String, vararg items: String) = assertEquals(items.toList(), ItemSplitter.split(text))
        assertItems("גזרים קישועים בצל כוסברה", "גזרים", "קישועים", "בצל", "כוסברה")
        assertItems("תפוחי אדמה בצל סגול שמן זית וחסה", "תפוחי אדמה", "בצל סגול", "שמן זית", "חסה")
        assertItems("חלב שקדים לחם שום ביצים", "חלב שקדים", "לחם שום", "ביצים")
        assertItems("2 קילו עגבניות 3 מלפפונים חצי קילו גבינה", "2 קילו עגבניות", "3 מלפפונים", "חצי קילו גבינה")
        assertItems("עגבניות 2 קילו מלפפונים קילו", "עגבניות 2 קילו", "מלפפונים קילו")
    }

    @Test
    fun `words that are not known items stay one`() {
        for (text in listOf(
            "גרביים חולצות מכנסיים",
            "מרק בצל",
            "להחליף סוללות בשלט",
            "חלב 3 אחוז",
            "קופסת תירס",
            "אורז לבן",
        )) {
            assertEquals(listOf(text), ItemSplitter.split(text))
        }
        assertEquals(listOf("לקנות גזר", "בצל"), ItemSplitter.split("לקנות גזר בצל"))
    }

    @Test
    fun `keeps words that only start with vav`() {
        assertEquals(listOf("גלידת וניל"), ItemSplitter.split("גלידת וניל"))
        assertEquals(listOf("ופלים", "קפה"), ItemSplitter.split("ופלים וקפה"))
        assertEquals(listOf("חלב"), ItemSplitter.split("חלב"))
        assertEquals(listOf("קילו וחצי עגבניות", "לחם"), ItemSplitter.split("קילו וחצי עגבניות ולחם"))
    }

    @Test
    fun `joins items the Hebrew way`() {
        assertEquals("", hebrewJoin(emptyList()))
        assertEquals("חלב", hebrewJoin(listOf("חלב")))
        assertEquals("חלב ולחם", hebrewJoin(listOf("חלב", "לחם")))
        assertEquals("חלב, ביצים ולחם", hebrewJoin(listOf("חלב", "ביצים", "לחם")))
        assertEquals("קילו עגבניות ו-10 פיתות", hebrewJoin(listOf("קילו עגבניות", "10 פיתות")))
    }
}

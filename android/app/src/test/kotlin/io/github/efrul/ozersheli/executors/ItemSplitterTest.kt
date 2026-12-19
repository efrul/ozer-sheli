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

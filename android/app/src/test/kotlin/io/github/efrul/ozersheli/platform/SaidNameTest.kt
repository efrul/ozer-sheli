package io.github.efrul.ozersheli.platform

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Finding a thing on the phone by the name that was said for it, also when it is written in the other alphabet. */
class SaidNameTest {
    private fun isIt(said: String, name: String) =
        assertTrue("$said / $name = ${SaidName.score(said, name)}", SaidName.score(said, name) >= SaidName.MIN)

    private fun isNot(said: String, name: String) =
        assertTrue("$said / $name = ${SaidName.score(said, name)}", SaidName.score(said, name) < SaidName.MIN)

    @Test
    fun `as it is written, with or without the article`() {
        assertEquals(1.0, SaidName.score("הגפן", "הגפן"), 0.0)
        assertEquals(1.0, SaidName.score("הגפן", "גפן"), 0.0)
        isIt("ירושלים של זהב", "ירושלים של זהב (גרסה חיה)")
        isIt("שיעורים", "שיעורים לנסיעה")
        isNot("הדקל", "הגפן")
        assertEquals("nothing was said", 0.0, SaidName.score("", "הגפן"), 0.0)
    }

    @Test
    fun `said in Hebrew and written in Latin letters`() {
        isIt("ביטלס", "The Beatles")
        isIt("קולדפליי", "Coldplay")
        isIt("מטאליקה", "Metallica")
        isIt("לינקין פארק", "Linkin Park")
        isIt("סוני", "Sony WH-1000XM4")
        isIt("ג'יי בי אל", "JBL Flip 5")
        isIt("ג׳יי בי אל פליפ", "JBL Flip 5")
        isIt("וולוו", "Volvo")
        isIt("Hagefen", "הגפן")
        isNot("ביטלס", "Coldplay")
        isNot("סוני", "Samsung Buds")
        isNot("בי", "Beatles")
    }

    @Test
    fun `the best of several, and all of them when they are as good`() {
        val devices = listOf("JBL Flip 5", "JBL Charge", "Car Multimedia")
        assertEquals(listOf("JBL Flip 5"), SaidName.best("ג'יי בי אל פליפ", devices) { listOf(it) })
        assertEquals(devices.take(2), SaidName.best("ג'יי בי אל", devices) { listOf(it) })
        assertEquals(emptyList<String>(), SaidName.best("הגפן", devices) { listOf(it) })
        assertEquals(emptyList<String>(), SaidName.best("הגפן", emptyList<String>()) { listOf(it) })
    }
}

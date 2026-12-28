package io.github.efrul.ozersheli.platform

import org.junit.Assert.assertEquals
import org.junit.Test

class ContactNameTest {
    @Test
    fun `a mark before the name is not said`() {
        assertEquals("דני", ContactName.said(".דני"))
        assertEquals("רינה כהן", ContactName.said("- רינה כהן"))
        assertEquals("Avi", ContactName.said("..Avi"))
        assertEquals("יעל", ContactName.said("\u200F.יעל "))
    }

    @Test
    fun `the rest of the name stays as it is`() {
        assertEquals("בן-דוד", ContactName.said("בן-דוד"))
        assertEquals("ד. לוי", ContactName.said("ד. לוי"))
        assertEquals("\"דודו\" לוי", ContactName.said("\"דודו\" לוי"))
    }

    @Test
    fun `a number, and a name that is only marks, stay`() {
        assertEquals("*100", ContactName.said("*100"))
        assertEquals("+972501234567", ContactName.said("+972501234567"))
        assertEquals("...", ContactName.said("..."))
        assertEquals("", ContactName.said(""))
    }
}

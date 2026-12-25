package io.github.efrul.ozersheli.ui.automations

import org.junit.Assert.assertEquals
import org.junit.Test

/** "כשאני אומר שלום בית תתקשר לנועה" (U57): the words of the command and the request its page opens with. */
class NamedRequestTest {
    @Test
    fun theRequestStartsAtTheFirstImperativeAfterTheWords() {
        assertEquals("שלום בית" to "תתקשר לנועה", NamedRequest.split("שלום בית תתקשר לנועה"))
        assertEquals("לילה טוב" to "תכבי את הפנס", NamedRequest.split("לילה טוב תכבי את הפנס"))
        assertEquals("יוצא מהבית" to "כבה את הוויפי", NamedRequest.split("יוצא מהבית כבה את הוויפי"))
        assertEquals("עבודה" to "שתנווט למשרד", NamedRequest.split("עבודה שתנווט למשרד"))
    }

    @Test
    fun aCommaOrAzSplitsFirst() {
        assertEquals("תודה רבה" to "תדליק אור", NamedRequest.split("תודה רבה, תדליק אור"))
        assertEquals("בוקר" to "מצב רגיל", NamedRequest.split("בוקר אז מצב רגיל"))
    }

    @Test
    fun withoutARequestAllOfItIsWhatIsSaid() {
        assertEquals("שלום בית" to "", NamedRequest.split("שלום בית"))
        assertEquals("תודה" to "", NamedRequest.split("תודה"))
    }
}

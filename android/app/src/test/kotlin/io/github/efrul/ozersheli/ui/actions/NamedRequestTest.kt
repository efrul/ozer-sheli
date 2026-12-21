package io.github.efrul.ozersheli.ui.actions

import org.junit.Assert.assertEquals
import org.junit.Test

/** "כשאני אומר שלום בית תתקשר לנועה" (U57): the name and the request the editor opens with. */
class NamedRequestTest {
    @Test
    fun theRequestStartsAtTheFirstImperativeAfterTheName() {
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
    fun withoutARequestAllOfItIsTheName() {
        assertEquals("שלום בית" to "", NamedRequest.split("שלום בית"))
        assertEquals("תודה" to "", NamedRequest.split("תודה"))
    }

    @Test
    fun skippedFillersAreTakenBackFromTheRequest() {
        val said = "כשאני אומר שלום בית תתקשר לנועה"
        assertEquals("שלום בית תתקשר לנועה", NamedRequest.recover(said, "בית תתקשר לנועה"))
        assertEquals("שלום בית תתקשר לנועה", NamedRequest.recover(said, "שלום בית תתקשר לנועה"))
        assertEquals("שלום בית תתקשר לנועה", NamedRequest.recover("כשאגיד לך שלום בית תתקשר לנועה", "בית תתקשר לנועה"))
        assertEquals("unknown request", "בית תתקשר לנועה", NamedRequest.recover(null, "בית תתקשר לנועה"))
        assertEquals("not in it", "בית", NamedRequest.recover("משהו אחר", "בית"))
        assertEquals("no verb before it", "בית", NamedRequest.recover("שלום שלום בית", "בית"))
    }
}

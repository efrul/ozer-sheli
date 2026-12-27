package io.github.efrul.ozersheli.nlu

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class HeardWordsTest {
    private val fixes = listOf(HeardFix("נועה", "נועם"), HeardFix("מוביט אוס", "מוביטוס"), HeardFix("אס", "אסף"))

    @Test
    fun `whole words are put right, also after a letter`() {
        assertEquals("תתקשרו לנועם עכשיו", HeardWords.fix("תתקשרו לנועה עכשיו", fixes))
        assertEquals("נועם, ומה עם מוביטוס?", HeardWords.fix("נועה, ומה עם מוביט אוס?", fixes))
        assertEquals("תשלחו לאסף", HeardWords.fix("תשלחו לאס", fixes))
    }

    @Test
    fun `other words stay as they were heard`() {
        for (said in listOf("נועהלה", "מוביט", "תנועה בכבישים", "מה השעה?")) {
            assertEquals(said, HeardWords.fix(said, fixes))
        }
    }

    @Test
    fun `a word that was put right is not looked at again`() {
        val back = listOf(HeardFix("דנה", "דינה"), HeardFix("דינה", "דנה"))
        assertEquals("לדינה ולדנה", HeardWords.fix("לדנה ולדינה", back))
    }

    @Test
    fun `what was typed after it was heard says which word was wrong`() {
        assertEquals(HeardFix("נועה", "נועם"), HeardWords.difference("תתקשרו לנועה", "תתקשרו לנועם"))
        assertEquals(HeardFix("מוביט אוס", "מוביטוס"), HeardWords.difference("תפתחו מוביט אוס", "תפתחו מוביטוס"))
        assertEquals(HeardFix("משה", "מושי"), HeardWords.difference("תתקשרו אל משה", "תתקשרו אל מושי"))
    }

    @Test
    fun `another request teaches nothing`() {
        assertNull(HeardWords.difference("תתקשרו לאמא", "תתקשרו לרונית"))
        assertNull(HeardWords.difference("מה השעה", "תדליקו את הפנס"))
        assertNull(HeardWords.difference("תתקשרו לנועם", "תתקשרו לנועם"))
        assertNull(HeardWords.difference("טיימר ל-15 דקות", "טיימר ל-50 דקות"))
        assertNull(HeardWords.difference("נועה", "נועם"))
    }

    @Test
    fun `the same word is no fix`() {
        assertTrue(HeardWords.isFix(HeardFix("נועה", "נועם")))
        assertFalse(HeardWords.isFix(HeardFix("נועם", "נועם")))
        assertFalse(HeardWords.isFix(HeardFix("?", "נועם")))
        assertTrue(HeardWords.soundAlike(HeardFix("מוביט אוס", "מוביטוס")))
        assertFalse(HeardWords.soundAlike(HeardFix("בא", "שאני")))
    }
}

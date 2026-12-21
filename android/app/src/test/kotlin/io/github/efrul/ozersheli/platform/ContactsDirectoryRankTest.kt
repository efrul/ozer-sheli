package io.github.efrul.ozersheli.platform

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** U7 (docs/design/review-2026-12-use.md): the full name said exactly wins, then a nickname, then a first word. */
class ContactsDirectoryRankTest {
    private fun rank(key: String, name: String, nicknames: List<String> = emptyList()) =
        ContactsDirectory.rank(ContactsDirectory.normalize(key), name, nicknames)

    @Test
    fun `the full name beats the first word of a longer name`() {
        // Before U7 both were 1.0, and the primary number decided.
        assertTrue(rank("נועם", "נועם") > rank("נועם", "נועם ומיכל"))
        assertTrue(rank("נועם", "נועם") > rank("נועם", "נועם לוי"))
    }

    @Test
    fun `a nickname beats a first word, and loses to the full name`() {
        val nickname = rank("נוני", "אלון ברק", listOf("נוני"))
        assertTrue(nickname > rank("נוני", "נוני שטרן"))
        assertTrue(nickname < rank("נוני", "נוני"))
    }

    @Test
    fun `any exact match beats a fuzzy one`() {
        assertTrue(rank("נועם", "נועם ומיכל") > rank("נועם", "נעם"))
        assertTrue(rank("לוי", "נועם לוי") < rank("נועם", "נועם ומיכל"))
    }

    @Test
    fun `a name that is not the contact stays below the bar`() {
        assertTrue(rank("יעל", "אורי") < ContactsDirectory.MIN_SCORE)
        assertEquals(0.0, rank("", "אורי"), 0.0)
    }
}

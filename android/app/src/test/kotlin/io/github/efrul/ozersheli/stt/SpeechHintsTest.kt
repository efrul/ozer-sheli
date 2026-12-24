package io.github.efrul.ozersheli.stt

import org.junit.Assert.assertEquals
import org.junit.Test

class SpeechHintsTest {
    @Test
    fun `hints are the user's own commands, lists, places, contacts and apps, without repeats, up to the limit`() {
        // U77: only list names were given, and contacts, apps and stations were misheard.
        val hints = SpeechHints.merge(
            own = listOf("לילה טוב", "אנחנו יוצאים"),
            lists = listOf("קניות", "סידורים"),
            places = listOf("הבית"),
            contacts = listOf("אורי לוינסון", "קניות", "  "),
            apps = listOf("מובידוס", "אורי לוינסון"),
        )
        assertEquals(
            listOf("לילה טוב", "אנחנו יוצאים", "קניות", "סידורים", "הבית", "אורי לוינסון", "מובידוס"),
            hints,
        )

        val many = SpeechHints.merge(
            lists = listOf("קניות"),
            contacts = (1..80).map { "איש קשר $it" },
            apps = (1..80).map { "אפליקציה $it" },
        )
        assertEquals(SpeechHints.MAX, many.size)
        assertEquals(SpeechHints.MAX_CONTACTS, many.count { it.startsWith("איש קשר") })
        assertEquals("אפליקציה 1", many[1 + SpeechHints.MAX_CONTACTS])
    }

    @Test
    fun `a what or a well said at the end is not part of the request`() {
        assertEquals("תתקשר לאורי", SpeechHints.withoutTrailingFillers("תתקשר לאורי מה?"))
        assertEquals("תתקשר לאורי", SpeechHints.withoutTrailingFillers(" תתקשר לאורי נו "))
        assertEquals("תדליק פנס", SpeechHints.withoutTrailingFillers("תדליק פנס נו מה"))
        assertEquals("מה השעה", SpeechHints.withoutTrailingFillers("מה השעה"))
        assertEquals("מה?", SpeechHints.withoutTrailingFillers("מה?"))
        assertEquals("נו נו", SpeechHints.withoutTrailingFillers("נו נו"))
        assertEquals("", SpeechHints.withoutTrailingFillers("  "))
    }
}

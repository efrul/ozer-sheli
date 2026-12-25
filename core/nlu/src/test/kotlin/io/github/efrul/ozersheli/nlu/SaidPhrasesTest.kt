package io.github.efrul.ozersheli.nlu

import io.github.efrul.ozersheli.nlu.lexicon.LexiconYaml
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

class SaidPhrasesTest {
    private val phrases: SaidPhrases by lazy {
        val dir = generateSequence(File("").absoluteFile) { it.parentFile }
            .map { File(it, "nlu-data/he") }
            .first { it.isDirectory }
        SaidPhrases(LexiconYaml.loadDir(dir.toPath()))
    }

    @Test
    fun `a phrase is said by its words, with what people say around any request`() {
        for (request in listOf(
            "לילה טוב",
            "לילה טוב!",
            "לַיְלָה טוֹב",
            "היי עוזר, לילה טוב",
            "לילה טוב בבקשה",
            "יאללה, לילה טוב, תודה רבה",
        )) {
            assertTrue(phrases.isSaid("לילה טוב", request), request)
        }
        // With and without the ו and י of ktiv male, and as a final letter that speech left out.
        assertTrue(phrases.isSaid("בוקר טוב", "בקר טוב"))
        assertTrue(phrases.isSaid("שלום בית", "שלומ בית"))
        assertTrue(phrases.isSaid("סופ״ש", "סופש"))
        assertTrue(phrases.isSaid("Good night", "good night"))
    }

    @Test
    fun `other words are another request`() {
        for (request in listOf("לילה", "לילה טוב לכולם", "תגיד לילה טוב לאמא", "טוב לילה", "בוקר טוב", "", "?")) {
            assertFalse(phrases.isSaid("לילה טוב", request), request)
        }
        // Short words with other letters are other words.
        assertFalse(phrases.isSaid("שיר", "שר"))
        assertFalse(phrases.isSaid("", "לילה טוב"))
        assertFalse(phrases.isSaid("?!", "?!"))
    }

    @Test
    fun `a phrase of words that are skipped elsewhere is said by them`() {
        assertTrue(phrases.isSaid("שלום", "שלום"))
        assertTrue(phrases.isSaid("שלום בית", "שלום בית"))
        assertTrue(phrases.isSaid("עכשיו", "עכשיו בבקשה"))
        assertTrue(phrases.isSaid("לילה טוב בבקשה", "לילה טוב"))
        // Kept with a word that is left out of a request, it is not any other request that has the rest.
        assertFalse(phrases.isSaid("שלום", "תודה"))
        assertFalse(phrases.isSaid("שלום", "היי"))
    }
}

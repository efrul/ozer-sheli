package io.github.efrul.ozersheli.nlu.text

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

class HebrewNormalizerTest {
    @ParameterizedTest(name = "{0} → {1}")
    @CsvSource(
        delimiter = '|',
        value = [
            "שָׁלוֹם|שלום", // niqqud
            "תַּזְכִּיר לִי|תזכיר לי",
            "‏תזכיר‏ לי|תזכיר לי", // RLM from speech recognition
            "װאַטסאַפּ|וואטסאפ", // Yiddish ligature
            "ד\"ר כהן|ד״ר כהן", // gershayim between Hebrew letters
            "צ'יפס|צ׳יפס", // geresh
            "WhatsApp|whatsapp",
            "תזכיר    לי|תזכיר לי",
        ],
    )
    fun `normalizes text`(input: String, expected: String) {
        assertEquals(expected, HebrewNormalizer.normalize(input).text)
    }

    @Test
    fun `keeps a map back to the original text`() {
        val n = HebrewNormalizer.normalize("תַּזְכִּיר לִי מָחָר")
        val start = n.text.indexOf("מחר")
        assertEquals("מָחָר", n.originalSpan(start, start + 3))
        assertEquals("תַּזְכִּיר", n.originalSpan(0, 5))
    }

    @ParameterizedTest(name = "key {0} = {1}")
    @CsvSource("שלום,שלומ", "ערך,ערכ", "ארץ,ארצ", "כנף,כנפ", "אמן,אמנ", "מחר,מחר")
    fun `comparison key folds final letters`(word: String, key: String) {
        assertEquals(key, HebrewNormalizer.key(word))
    }

    @Test
    fun `skeleton makes ktiv male and haser equal`() {
        assertEquals(HebrewNormalizer.skeleton("כשלון"), HebrewNormalizer.skeleton("כישלון"))
        assertEquals(HebrewNormalizer.skeleton("יתכן"), HebrewNormalizer.skeleton("ייתכן"))
        assertEquals(HebrewNormalizer.skeleton("תוכנית"), HebrewNormalizer.skeleton("תכנית"))
        assertTrue(HebrewNormalizer.skeleton("ולד").startsWith("ו"), "a leading ו stays")
    }
}

class TokenizerTest {
    private fun tokens(text: String) = Tokenizer.tokenize(text).map { "${it.type}:${it.text}" }

    @Test
    fun `splits a proclitic before digits and Latin letters`() {
        assertEquals(listOf("PROCLITIC:ב", "NUMBER:10"), tokens("ב-10"))
        assertEquals(listOf("PROCLITIC:ב", "NUMBER:10"), tokens("ב10"))
        assertEquals(listOf("PROCLITIC:ל", "LATIN:whatsapp"), tokens("ל-WhatsApp"))
    }

    @Test
    fun `joins a hyphenated proclitic with a Hebrew word`() {
        assertEquals(listOf("WORD:לאמא"), tokens("ל-אמא"))
    }

    @Test
    fun `recognizes times, phones, dates and urls`() {
        assertEquals(listOf("TIME:7:30"), tokens("7:30"))
        assertEquals(listOf("PHONE:054-1234567"), tokens("054-1234567"))
        assertEquals(listOf("DATE:15/1"), tokens("15/1"))
        assertEquals("URL", Tokenizer.tokenize("www.ynet.co.il").single().type.name)
        assertEquals(listOf("NUMBER:3.5"), tokens("3.5"))
    }

    @Test
    fun `keeps acronyms and treats punctuation as boundaries`() {
        assertEquals(listOf("WORD:ד״ר", "WORD:כהן"), tokens("ד\"ר כהן"))
        assertEquals(listOf("WORD:תדליק", "PUNCT:,", "WORD:בבקשה", "PUNCT:?"), tokens("תדליק, בבקשה?"))
        assertEquals(listOf("NUMBER:15", "SYMBOL:%"), tokens("15%"))
    }

    @Test
    fun `marks standalone proclitics from speech recognition`() {
        assertEquals(listOf("PROCLITIC:ל", "WORD:רשימת", "WORD:הקניות"), tokens("ל רשימת הקניות"))
        assertEquals(listOf("WORD:תתקשר", "PROCLITIC:ל", "WORD:אמא"), tokens("תתקשר ל אמא"))
    }

    @Test
    fun `token positions point into the normalized text`() {
        val t = Tokenizer.tokenize("תדליק את הפנס")
        assertEquals(listOf(0, 6, 9), t.map { it.start })
        assertEquals("הפנס", t[2].text)
        assertEquals("הפנס", t[2].key)
        assertEquals("שלומ", Tokenizer.tokenize("שלום").single().key)
    }
}

class KeyboardLayoutTest {
    @Test
    fun `maps an English layout to Hebrew`() {
        assertEquals("שלום", KeyboardLayout.latinToHebrew("akuo"))
        assertEquals("כבה פנס", KeyboardLayout.latinToHebrew("fcv pbx"))
    }

    @Test
    fun `detects mistyped text only when no word is a known Latin word`() {
        assertTrue(KeyboardLayout.looksMistyped("fcv pbx", emptySet()))
        assertFalse(KeyboardLayout.looksMistyped("open waze", setOf("waze", "open")))
        assertFalse(KeyboardLayout.looksMistyped("תדליק את הפנס", emptySet()))
    }

    @Test
    fun `a final letter inside a word is a slip to the key beside it`() {
        assertEquals(listOf("שניות", "שניית", "שניחת"), KeyboardLayout.besideFinal("שניןת"))
        for (word in listOf("שעון", "שלום", "תזכיר", "", "ן", "ןםן")) {
            assertEquals(emptyList<String>(), KeyboardLayout.besideFinal(word), word)
        }
    }
}

class HebrewLettersTest {
    @Test
    fun `knows proclitic stacks`() {
        val stacks =
            listOf("ו", "ה", "ב", "כ", "ל", "מ", "ש", "וה", "וב", "ול", "ומ", "וש", "כש", "וכש", "שה", "של", "מה")
        for (s in stacks) {
            assertTrue(HebrewLetters.isProcliticStack(s), s)
        }
        assertFalse(HebrewLetters.isProcliticStack("את"))
        assertEquals('כ', HebrewLetters.foldFinal('ך'))
        assertTrue(HebrewLetters.isHebrewWord("שלום"))
        assertFalse(HebrewLetters.isHebrewWord("abc"))
    }
}

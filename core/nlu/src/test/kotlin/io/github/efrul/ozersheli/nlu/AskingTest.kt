package io.github.efrul.ozersheli.nlu

import io.github.efrul.ozersheli.nlu.compound.Asking
import io.github.efrul.ozersheli.nlu.text.HebrewNormalizer
import io.github.efrul.ozersheli.nlu.text.Tokenizer
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class AskingTest {
    private fun words(text: String): String? {
        val tokens = Tokenizer.tokenize(HebrewNormalizer.normalize(text))
        return Asking.words(tokens)?.joinToString(" ") { tokens[it].text }
    }

    @Test
    fun `the words that ask to be asked first, before what to do and after it`() {
        val asked = mapOf(
            "כשאני מגיע הביתה תשאל אותי אם להדליק את הפנס" to "תשאל אותי אם",
            "כל ערב בעשר תשאלו אותנו אם אנחנו רוצים להוריד את הבהירות" to "תשאלו אותנו אם אנחנו רוצים",
            "כשאמא מתקשרת תשאלי קודם האם להשתיק" to "תשאלי קודם האם",
            "כשאני מגיע לעבודה תציע לי להעביר לשקט" to "תציע לי",
            "כשאני יוצא מהבית תדליק בלוטות אבל תשאל אותי קודם" to "אבל תשאל אותי קודם",
            "כשאני יוצא מהבית תדליק בלוטות ותשאלו לפני" to "ותשאלו לפני",
            "כשאני יוצא מהבית תדליק בלוטות רק אחרי שתשאל אותי" to "רק אחרי שתשאל אותי",
        )
        for ((text, said) in asked) assertEquals(said, words(text), text)
    }

    @Test
    fun `asking about something else, or asking someone else, is not one`() {
        val others = listOf(
            "כשאני מגיע הביתה תשאל אותי אם לקחתי כדור",
            "כשאני מגיע הביתה תזכיר לי לשאול אם להביא חלב",
            "כשאני מגיע לסופר תזכיר לי שאבא שאל אם להביא לחם",
            "כשאני מגיע הביתה תזכיר לי לשאול קודם",
            "כל בוקר תזכיר לי לשאול את המורה אם להביא ציוד",
            "כשאני מגיע הביתה תציע לי משהו לאכול",
            "תשאל אותי",
        )
        for (text in others) assertNull(words(text), text)
    }
}

package io.github.efrul.ozersheli.nlu

import io.github.efrul.ozersheli.nlu.compound.Ending
import io.github.efrul.ozersheli.nlu.text.HebrewNormalizer
import io.github.efrul.ozersheli.nlu.text.Tokenizer
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.time.LocalDateTime

class EndingTest {
    private fun tokens(text: String) = Tokenizer.tokenize(HebrewNormalizer.normalize(text))

    @Test
    fun `the words to put back end the request`() {
        val ends = listOf(
            "ותחזיר",
            "ותחזיר אותו",
            "ואז תחזיר למה שהיה",
            "ותחזירי הכל בסוף",
            "ותחזירו אחר כך",
            "ואחר כך תחזיר אותו",
            "ותחזיר כשאני יוצא",
            "ותחזיר את הצליל כשאצא",
            "וכשאני יוצאת תחזיר",
            "וכשזה נגמר תחזיר את הצלצול",
            "ולהחזיר כשהפגישה נגמרת",
        )
        for (end in ends) assertEquals(3, Ending.putBack(tokens("תשתיק את הטלפון $end")), end)
    }

    @Test
    fun `returning a thing, or at another time, is something else`() {
        val others = listOf(
            "תזכיר לי להחזיר את הספר לספרייה",
            "תזכיר לי להחזיר לדני כסף",
            "תזכיר לי לקחת את הספר ולהחזיר אותו",
            "תזכיר לי לקחת את הסידור ולהחזיר",
            "תזכיר לי לקחת את הספר ולהחזיר אותו כשאני יוצא",
            "תגביר את הווליום ותחזיר לצלצול",
            "תשתיק את הטלפון ותחזיר כשאני מגיע הביתה",
            "תחזיר למה שהיה",
            "תשתיק ותחזיר את הצלצול",
        )
        for (text in others) assertNull(Ending.putBack(tokens(text)), text)
    }

    private fun forSoLong(text: String) = Ending.forSoLong(tokens(text), LocalDateTime.parse("2026-12-16T14:00"), null)

    @Test
    fun `for how long, wherever it is said`() {
        fun assertLength(text: String, seconds: Long, words: IntRange, raw: String) {
            val found = requireNotNull(forSoLong(text)) { text }
            assertEquals(SlotValue.Duration(seconds, raw), found.value, text)
            assertEquals(words, found.first..found.last, text)
        }
        assertLength("תשתיק את הטלפון לעשרים דקות", 1200, 3..4, "עשרים דקות")
        assertLength("תשתיק לשעה את הטלפון", 3600, 1..1, "שעה")
        assertLength("תשתיק את הטלפון למשך שעתיים", 7200, 3..4, "שעתיים")
        assertLength("בשעה הקרובה תשתיק את הטלפון", 3600, 0..1, "שעה")
        assertLength("תדליק פנס ל-30 שניות", 30, 2..4, "30 שניות")
        // When, a value without a unit, and a length that is of something else.
        for (text in listOf("תשתיק בעוד שעה", "תגביר לעשרים", "תשתיק בשעה שמונה", "טיימר עשר דקות", "תשתיק")) {
            assertNull(forSoLong(text), text)
        }
    }

    @Test
    fun `until when, wherever it is said`() {
        fun until(text: String) = (forSoLong(text)?.value as? SlotValue.DateTime)?.dateTime?.toString()
        assertEquals("2026-12-16T18:00", until("תשתיק את הטלפון עד שש"))
        assertEquals("2026-12-17T06:00", until("תשתיק עד שש בבוקר את הטלפון"))
        assertEquals("2026-12-17T08:00", until("תשתיק את הטלפון עד מחר בשמונה"))
        for (text in listOf("תקרא עד הסוף", "תשתיק עד מחר", "תגביר עד שמונים אחוז")) assertNull(until(text), text)
    }

    @Test
    fun `an hour after until ends the request`() {
        assertEquals(3, Ending.until(tokens("תשתיק את הטלפון עד שש בבוקר")))
        assertEquals(3, Ending.until(tokens("תשתיק את הטלפון עד צאת השבת")))
        for (text in listOf("תקרא עד הסוף", "עד שש בבוקר", "תשתיק עד שש בבוקר את הטלפון")) {
            assertNull(Ending.until(tokens(text)), text)
        }
        assertNull(Ending.during(tokens("תזכיר לי להגיע בזמן")))
    }
}

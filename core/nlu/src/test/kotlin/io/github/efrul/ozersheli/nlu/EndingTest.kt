package io.github.efrul.ozersheli.nlu

import io.github.efrul.ozersheli.nlu.compound.Ending
import io.github.efrul.ozersheli.nlu.text.HebrewNormalizer
import io.github.efrul.ozersheli.nlu.text.Tokenizer
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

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
            "תגביר את הווליום ותחזיר לצלצול",
            "תשתיק את הטלפון ותחזיר כשאני מגיע הביתה",
            "תחזיר למה שהיה",
            "תשתיק ותחזיר את הצלצול",
        )
        for (text in others) assertNull(Ending.putBack(tokens(text)), text)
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

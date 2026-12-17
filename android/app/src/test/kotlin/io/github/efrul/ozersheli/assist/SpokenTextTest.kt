package io.github.efrul.ozersheli.assist

import io.github.efrul.ozersheli.tts.SpokenText
import org.junit.Assert.assertEquals
import org.junit.Test

class SpokenTextTest {
    @Test
    fun `what the voice reads has no emoji, hyphens after a prefix, or symbols it would spell`() {
        assertEquals("כיוונתי תזכורת מחר ב08:00: לקנות חלב", SpokenText.of("כיוונתי תזכורת מחר ב-08:00: לקנות חלב ⏰"))
        assertEquals("העוצמה עכשיו 40 אחוז.", SpokenText.of("העוצמה עכשיו 40%."))
        assertEquals("טיימר ל10 דקות, עוד 3 ימים", SpokenText.of("טיימר ל-10 דקות · עוד 3 ימים"))
        assertEquals("a hyphen between words stays", "תל-אביב", SpokenText.of("תל-אביב"))
        assertEquals("", SpokenText.of(null))
    }
}

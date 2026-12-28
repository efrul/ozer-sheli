package io.github.efrul.ozersheli.builtins

import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDateTime

class CalcAndUnitsTest {
    private val context = BuiltinContext(LocalDateTime.of(2026, 12, 16, 14, 0))
    private val calculator = Calculator()

    private suspend fun calc(expression: String): BuiltinResult =
        CalcEvaluate().invoke(mapOf("expression" to expression), context)

    @Test
    fun `a percent that is added or taken is of the number before it`() = runTest {
        val calculator = Calculator()
        assertEquals(204.0, calculator.evaluate("240 פחות 15 אחוז"))
        assertEquals(118.0, calculator.evaluate("100 ועוד 18%"), 1e-9)
        assertEquals(95.0, calculator.evaluate("100 פחות 10 אחוז ועוד 5"))
        // Still a part of the other number.
        assertEquals(124.0, calculator.evaluate("100 ועוד 10 אחוז מ-240"))
        assertEquals(0.8, calculator.evaluate("8 כפול 10 אחוז"), 1e-9)
    }

    @Test
    fun `a temperature below zero`() = runTest {
        val cold = mapOf("value" to -40, "from" to "c", "to" to "f")
        assertEquals(
            "-40 מעלות פרנהייט",
            ConvertUnit().invoke(cold, BuiltinContext(LocalDateTime.of(2026, 12, 28, 10, 0))).data["text"],
        )
    }

    @Test
    fun `spoken arithmetic`() {
        assertEquals(60.0, calculator.evaluate("15 כפול 4"))
        assertEquals(7.0, calculator.evaluate("שלוש ועוד ארבע"))
        assertEquals(15.0, calculator.evaluate("120 חלקי 8"))
        assertEquals(56.0, calculator.evaluate("7 כפול 8"))
        assertEquals(1024.0, calculator.evaluate("2 בחזקת 10"))
        assertEquals(875.0, calculator.evaluate("1250 פחות 375"))
        assertEquals(62.0, calculator.evaluate("45 ועוד 17"))
        assertEquals(12.0, calculator.evaluate("שורש של 144"))
        assertEquals(42.0, calculator.evaluate("3.5 כפול 12"))
        assertEquals(33.0, calculator.evaluate("99 חלקי 3"))
        assertEquals(36.0, calculator.evaluate("15 אחוז מ-240"))
        assertEquals(50.0, calculator.evaluate("חמישה אחוז מאלף"))
        assertEquals(60.0, calculator.evaluate("12% מ-500"))
        assertEquals(4.0, calculator.evaluate("12 לחלק ל-3"))
        assertEquals(14.0, calculator.evaluate("2 ועוד 3 כפול 4"))
        assertEquals(20.0, calculator.evaluate("(2 + 3) * 4"))
        assertEquals(-3.0, calculator.evaluate("מינוס 5 פלוס 2"))
        assertEquals(81.0, calculator.evaluate("9 בריבוע"))
        assertEquals(512.0, calculator.evaluate("2 ^ 3 ^ 2"))
        assertEquals(25.0, calculator.evaluate("עשרים וחמש"))
        assertEquals(3200.0, calculator.evaluate("שלושת אלפים ומאתיים"))
        assertEquals(1500.0, calculator.evaluate("1,250 ועוד 250"))
        assertEquals(13.0, calculator.evaluate("כמה זה שלושה עשר"))
    }

    @Test
    fun `a number word hook is used before the fallback`() {
        val hook = Calculator { if (it == "תריסר") 12.0 else null }
        assertEquals(24.0, hook.evaluate("תריסר כפול 2"))
        assertThrows(CalcException::class.java) { calculator.evaluate("תריסר כפול 2") }
    }

    @Test
    fun `errors are reported, not thrown`() = runTest {
        assertThrows(CalcException::class.java) { calculator.evaluate("5 חלקי 0") }
        assertThrows(CalcException::class.java) { calculator.evaluate("5 ועוד") }
        assertThrows(CalcException::class.java) { calculator.evaluate("(5 ועוד 2") }
        assertThrows(CalcException::class.java) { calculator.evaluate("שורש של מינוס 4") }
        assertThrows(CalcException::class.java) { calculator.evaluate("") }
        val failed = calc("5 חלקי 0")
        assertFalse(failed.ok)
        assertEquals("division by zero", failed.error)
        assertFalse(CalcEvaluate().invoke(emptyMap(), context).ok)
    }

    @Test
    fun `results have a value and a text`() = runTest {
        val whole = calc("15 כפול 4")
        assertEquals(mapOf("value" to 60L, "text" to "60"), whole.data)
        val third = calc("1 חלקי 3")
        assertEquals("0.3333", third.data["text"])
        assertEquals(0.3333333333, third.data["value"])
        assertEquals("2.5", calc("5 חלקי 2").data["text"])

        val percent = CalcPercent().invoke(mapOf("percent" to 15L, "of" to 240L), context)
        assertEquals(mapOf("value" to 36L, "text" to "36", "said" to "15%"), percent.data)
        // "כמה זה חצי מ-90" is half of it, and not half a percent.
        val half = CalcPercent().invoke(mapOf("percent" to "", "part" to "half", "of" to 90), context)
        assertEquals(mapOf("value" to 45L, "text" to "45", "said" to "חצי"), half.data)
        assertEquals("200", CalcPercent().invoke(mapOf("part" to "third", "of" to 600), context).data["text"])
        val words = CalcPercent().invoke(mapOf("percent" to "עשרים", "of" to "80"), context)
        assertEquals("16", words.data["text"])
        assertEquals("12.5", CalcPercent().invoke(mapOf("percent" to 12.5, "of" to 100), context).data["text"])
        assertFalse(CalcPercent().invoke(mapOf("percent" to "הרבה", "of" to 3), context).ok)
    }

    @Test
    fun `hebrew number words`() {
        assertEquals(0.0, HebrewNumberWords.parse("אפס"))
        assertEquals(11.0, HebrewNumberWords.parse("אחת עשרה"))
        assertEquals(12.0, HebrewNumberWords.parse("שנים עשר"))
        assertEquals(120.0, HebrewNumberWords.parse("מאה ועשרים"))
        assertEquals(300.0, HebrewNumberWords.parse("שלוש מאות"))
        assertEquals(2.5, HebrewNumberWords.parse("שתיים וחצי"))
        assertEquals(10_000.0, HebrewNumberWords.parse("עשרת אלפים"))
        assertEquals(2_000_000.0, HebrewNumberWords.parse("שני מיליון"))
        assertEquals(2025.0, HebrewNumberWords.parse("אלפיים עשרים וחמש"))
        assertEquals(3.5, HebrewNumberWords.parse("3.5"))
        assertNull(HebrewNumberWords.parse("חלב"))
        assertNull(HebrewNumberWords.parse(""))
    }

    @Test
    fun `unit conversion`() = runTest {
        suspend fun convert(value: Any, from: String, to: String) =
            ConvertUnit().invoke(mapOf("value" to value, "from" to from, "to" to to), context)

        assertEquals(
            mapOf("value" to 3.106856, "text" to "3.11 מייל", "unit" to "mi"),
            convert(5, "קילומטרים", "מייל").data,
        )
        assertEquals("480 מיליליטר", convert(2, "כוסות", "מ\"ל").data["text"])
        assertEquals("3 כפיות", convert(1, "כף", "כפיות").data["text"])
        assertEquals("1 כוס", convert(16, "כפות", "כוס").data["text"])
        assertEquals("212 מעלות פרנהייט", convert(100, "צלזיוס", "פרנהייט").data["text"])
        assertEquals("37 מעלות צלזיוס", convert(98.6, "°F", "°C").data["text"])
        assertEquals("273.15 קלווין", convert(0, "C", "kelvin").data["text"])
        assertEquals("2.2 פאונד", convert(1, "קילו", "פאונד").data["text"])
        assertEquals("3000 מטרים רבועים", convert(3, "דונם", "מ\"ר").data["text"])
        assertEquals("168 שעות", convert(1, "week", "h").data["text"])
        assertEquals("90 דקות", convert(1.5, "שעות", "דקות").data["text"])
        assertEquals("1 שנה", convert(365.2425, "ימים", "שנים").data["text"])
        assertEquals(30.48, convert(1, "רגל", "ס\"מ").data["value"])
        assertEquals("2.5 קילו", convert("2500", "גרם", "בקילו").data["text"])

        val mixed = convert(1, "ק\"ג", "ליטר")
        assertFalse(mixed.ok)
        assertTrue(mixed.error!!.contains("cannot convert"))
        assertFalse(convert(1, "שליש", "מטר").ok)
    }

    @Test
    fun `gematria counts Hebrew letters only`() = runTest {
        suspend fun gematria(text: String) = Gematria().invoke(mapOf("text" to text), context)

        assertEquals(
            mapOf("value" to 376L, "word" to "שלום", "text" to "שלום בגימטריה: 376"),
            gematria("שלום").data,
        )
        assertEquals(13L, gematria("אהבה").data["value"])
        assertEquals(913L, gematria("בראשית").data["value"])
        // A final letter counts as its plain form; niqqud, quotes and spaces are not letters.
        assertEquals(gematria("כפ").data["value"], gematria("כף").data["value"])
        assertEquals(18L, gematria("חַי").data["value"])
        assertEquals("ירושלים", gematria("\"ירושלים\"").data["word"])
        assertEquals(596L, gematria("\"ירושלים\"").data["value"])
        assertEquals(236L, gematria("ברוך הבא").data["value"])
        assertFalse(gematria("abc").ok)
    }

    @Test
    fun `the measures of the Sages are told by each opinion`() = runTest {
        suspend fun text(value: Any, from: String, to: String? = null) =
            ConvertUnit().invoke(mapOf("value" to value, "from" to from, "to" to to), context).data["text"]

        assertEquals(
            "48 סנטימטרים לפי ר׳ חיים נאה, 54 סנטימטרים לפי ר׳ משה פיינשטיין ו-57.6 סנטימטרים לפי החזון איש",
            text(1, "אמה"),
        )
        assertEquals("86.4 מיליליטר לפי ר׳ חיים נאה ו-149.3 מיליליטר לפי החזון איש", text(1, "רביעית"))
        assertEquals("28.8 מיליליטר לפי ר׳ חיים נאה ו-49.8 מיליליטר לפי החזון איש", text(1, "כזית", "מ\"ל"))
        assertEquals("331.8 ליטר לפי ר׳ חיים נאה ו-573.3 ליטר לפי החזון איש", text(40, "סאה"))
        assertEquals(
            "960 מטרים לפי ר׳ חיים נאה, 1079.5 מטרים לפי ר׳ משה פיינשטיין ו-1152 מטרים לפי החזון איש",
            text(1, "mil"),
        )
        assertEquals(
            "2.08 אמות לפי ר׳ חיים נאה, 1.85 אמות לפי ר׳ משה פיינשטיין ו-1.74 אמות לפי החזון איש",
            text(1, "מטר", "אמות"),
        )
        // Between themselves they have one ratio, and "מיל" beside a unit of today is a mile.
        assertEquals("6 טפחים", text(1, "אמה", "טפחים"))
        assertEquals("1.61 קילומטרים", text(1, "מיל", "קילומטר"))
        assertFalse(ConvertUnit().invoke(mapOf("value" to 1, "from" to "מטר"), context).ok)
        assertFalse(ConvertUnit().invoke(mapOf("value" to 1, "from" to "אמה", "to" to "ליטר"), context).ok)
    }
}

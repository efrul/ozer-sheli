package io.github.efrul.ozersheli.executors

import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.platform.ScreenContent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

/** `screen.read`, and what [ScreenContent] keeps of a screen: its lines once each, and the phone numbers in it. */
class ScreenReadTest {
    private val context = BuiltinContext(LocalDateTime.parse("2026-12-18T20:00"))

    @Test
    fun `reads the screen the window was opened over, and nothing once it closed`() = runTest {
        val screen = ScreenContent()
        val read = ScreenRead(screen)
        assertFalse(read.invoke(emptyMap(), context).ok)

        screen.update("מרפאת השיניים\nלתורים: 02-6543210\nאו בנייד 050-1234567")
        val result = read.invoke(emptyMap(), context)
        assertTrue(result.ok)
        assertEquals("מרפאת השיניים\nלתורים: 02-6543210\nאו בנייד 050-1234567", result.data["text"])
        assertEquals(listOf("026543210", "0501234567"), result.data["numbers"])

        screen.clear()
        assertFalse(read.invoke(emptyMap(), context).ok)
        screen.update("   ")
        assertFalse(read.invoke(emptyMap(), context).ok)
    }

    @Test
    fun `keeps each line once, without blanks, and cuts a long screen at a line`() {
        assertEquals("שלום\nמה נשמע", ScreenContent.join(listOf("  שלום ", "", "מה   נשמע", "שלום")))
        val long = ScreenContent.join(List(400) { "שורה מספר $it" })
        assertTrue(long.length <= ScreenContent.MAX_CHARS)
        assertTrue(long.endsWith(long.lines().last()))
        assertFalse(long.endsWith(" "))
    }

    @Test
    fun `finds Israeli phone numbers, and says them with a dash`() {
        val text = "מוקד 03-1234567, נייד +972 52 123 4567 ושוב 0521234567. קוד 12345, תאריך 2026-12-18"
        assertEquals(listOf("031234567", "0521234567"), ScreenContent.phoneNumbers(text, limit = 5))
        assertEquals(listOf("031234567"), ScreenContent.phoneNumbers(text, limit = 1))
        assertEquals("052-1234567", ScreenContent.display("0521234567"))
        assertEquals("03-1234567", ScreenContent.display("031234567"))
        assertTrue(ScreenContent.phoneNumbers("מספר הזמנה 4567890123").isEmpty())
    }
}

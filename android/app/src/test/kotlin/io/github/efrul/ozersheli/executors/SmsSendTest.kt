package io.github.efrul.ozersheli.executors

import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.platform.Screens
import io.github.efrul.ozersheli.platform.SmsChannel
import io.github.efrul.ozersheli.platform.SmsOutcome
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class SmsSendTest {
    private class FakeSms(
        private val allowed: Boolean,
        private val outcome: SmsOutcome = SmsOutcome.SENT,
        private val composes: Screens.Opened = Screens.Opened.NOW,
    ) : SmsChannel {
        val sent = mutableListOf<Pair<String, String>>()
        val composed = mutableListOf<Pair<String, String>>()

        override fun canSend() = allowed

        override suspend fun send(number: String, text: String): SmsOutcome {
            sent += number to text
            return outcome
        }

        override suspend fun compose(number: String, text: String): Screens.Opened {
            composed += number to text
            return composes
        }
    }

    private val context = BuiltinContext(LocalDateTime.parse("2026-12-18T10:00"))
    private val args = mapOf("number" to "054-123-4567", "text" to "אני בדרך", "name" to "אמא")

    @Test
    fun `it sends by itself when it may, and says so`() = runTest {
        val sms = FakeSms(allowed = true)
        val result = SmsSend(sms).invoke(args, context)
        assertTrue(result.ok)
        assertEquals(listOf("0541234567" to "אני בדרך"), sms.sent)
        assertEquals("שלחתי לאמא: אני בדרך", result.data["text"])
        assertTrue(sms.composed.isEmpty())
    }

    @Test
    fun `without the permission the message opens ready in the messaging app`() = runTest {
        val sms = FakeSms(allowed = false)
        val result = SmsSend(sms).invoke(args, context)
        assertTrue(sms.sent.isEmpty())
        assertEquals(listOf("0541234567" to "אני בדרך"), sms.composed)
        assertFalse(result.data["sent"] as Boolean)
        assertEquals("פתחתי את ההודעה לאמא באפליקציית ההודעות. כדי לשלוח, לוחצים שליחה.", result.data["text"])
    }

    @Test
    fun `a ready message that may not come up by itself waits for a tap`() = runTest {
        val sms = FakeSms(allowed = false, composes = Screens.Opened.BY_TAP)
        assertTrue(SmsSend(sms).invoke(args, context).waiting)
        assertFalse(SmsSend(FakeSms(allowed = true)).invoke(args, context).waiting)
    }

    @Test
    fun `it goes to the very number, or not at all`() = runTest {
        val sms = FakeSms(allowed = true)
        assertFalse(SmsSend(sms).invoke(args + ("number" to "*2700"), context).ok)
        assertTrue(sms.sent.isEmpty() && sms.composed.isEmpty())
        SmsSend(sms).invoke(args + ("number" to "03-5551234,,12"), context)
        assertEquals("035551234", sms.sent.single().first)
    }

    @Test
    fun `a failed send falls back to the ready message, and no answer is said as such`() = runTest {
        val failing = FakeSms(allowed = true, outcome = SmsOutcome.FAILED)
        val failed = SmsSend(failing).invoke(args, context)
        assertEquals(1, failing.composed.size)
        assertEquals("השליחה לאמא לא הצליחה, ולכן פתחתי את ההודעה באפליקציית ההודעות.", failed.data["text"])

        val pending = SmsSend(FakeSms(allowed = true, outcome = SmsOutcome.PENDING)).invoke(args, context)
        assertEquals("העברתי את ההודעה לאמא לשליחה, ועוד אין אישור שיצאה.", pending.data["text"])

        val nowhere = SmsSend(FakeSms(allowed = false, composes = Screens.Opened.NO)).invoke(args, context)
        assertFalse(nowhere.ok)
    }

    @Test
    fun `a number without a contact name is read in groups, and a dry run sends nothing`() = runTest {
        val sms = FakeSms(allowed = true)
        val dry = BuiltinContext(LocalDateTime.parse("2026-12-18T10:00"), dryRun = true)
        val result = SmsSend(sms).invoke(mapOf("number" to "+972541234567", "text" to "בדרך"), dry)
        assertEquals("שלחתי ל-054-123-4567: בדרך", result.data["text"])
        assertTrue(sms.sent.isEmpty())
        assertFalse(SmsSend(sms).invoke(mapOf("text" to "בדרך"), context).ok)
    }
}

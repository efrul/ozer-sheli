package io.github.efrul.ozersheli.executors

import android.Manifest
import android.app.Application
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.platform.CallEntry
import io.github.efrul.ozersheli.platform.CallHistory
import io.github.efrul.ozersheli.platform.CallKind
import io.github.efrul.ozersheli.platform.MissingAccess
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.LocalDateTime

/** `calllog.find` (U32): calls with someone, calls of a day, and calls not returned. Names and numbers are made up. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class CallLogFindTest {
    // Wednesday 2026-12-16, 16:00.
    private val now = LocalDateTime.parse("2026-12-16T16:00")
    private val context = BuiltinContext(now)

    private class FakeHistory(private val readable: Boolean, private val calls: List<CallEntry>) : CallHistory {
        override fun canRead() = readable

        override suspend fun recent(limit: Int) = calls.take(limit)
    }

    // Newest first, as the call log gives them.
    private val calls = listOf(
        CallEntry("יעל כהן", "0541112222", CallKind.MISSED, now.withHour(14).withMinute(32)),
        CallEntry(null, "+972501234567", CallKind.MISSED, now.withHour(12).withMinute(5)),
        CallEntry("אורי לב", "0523334444", CallKind.OUTGOING, now.withHour(11).withMinute(0), 125),
        CallEntry("יעל כהן", "054-1112222", CallKind.MISSED, now.withHour(9).withMinute(15)),
        CallEntry("אורי לב", "0523334444", CallKind.MISSED, now.minusDays(1).withHour(20).withMinute(0)),
        CallEntry("יעל כהן", "0541112222", CallKind.INCOMING, now.minusDays(1).withHour(9).withMinute(10), 185),
        CallEntry("נועם ומיכל", "0535556666", CallKind.MISSED, now.minusDays(2).withHour(8).withMinute(0)),
        CallEntry("נועם", "0537778888", CallKind.INCOMING, now.minusDays(2).withHour(7).withMinute(0), 30),
        CallEntry(null, null, CallKind.MISSED, now.minusDays(3)),
        // Older than a week: not waiting for a call back any more.
        CallEntry("שקד", "0549990000", CallKind.MISSED, now.minusDays(9)),
    )

    private suspend fun run(vararg args: Pair<String, String>, history: CallHistory = FakeHistory(true, calls)) =
        CallLogFind(history).invoke(args.toMap(), context)

    @Test
    fun `without the permission it fails with a reason the card turns into an access button`() = runTest {
        val result = run("type" to "unreturned", history = FakeHistory(readable = false, calls))
        assertFalse(result.ok)
        assertEquals(Manifest.permission.READ_CALL_LOG, MissingAccess.permission(result.error))
    }

    @Test
    fun `when someone called, by the first word of the name, newest first`() = runTest {
        val result = run("contact" to "יעל", "type" to "from")
        assertEquals(
            "3 שיחות נכנסות מיעל כהן:\nהיום ב-14:32, לא נענתה.\nהיום ב-09:15, לא נענתה.\nאתמול ב-09:10, 3 דקות.",
            result.data["text"],
        )
        assertEquals("יעל כהן", result.data["name"])
        assertEquals("ליעל כהן", result.data["callTo"])
        assertEquals("three calls, and one to call", "להתקשר ליעל כהן?", result.data["ask"])
        assertEquals(3, result.data["count"])
    }

    @Test
    fun `all the calls with someone say which way each went`() = runTest {
        val result = run("contact" to "אורי")
        assertEquals(
            "2 שיחות עם אורי לב:\nהיום ב-11:00, יוצאת, 2 דקות.\nאתמול ב-20:00, לא נענתה.",
            result.data["text"],
        )
    }

    @Test
    fun `the contact called exactly that name wins over a longer name (U7)`() = runTest {
        val result = run("contact" to "נועם")
        assertEquals("שיחה אחת עם נועם:\nביום שני ב-07:00, נכנסת, פחות מדקה.", result.data["text"])
    }

    @Test
    fun `the calls with אבא are not those with somebody called Avi`() = runTest {
        val avi = CallEntry("אבי לוי", "0541112222", CallKind.INCOMING, now.minusHours(1), 60)
        assertEquals(false, run("contact" to "אבא", history = FakeHistory(true, listOf(avi))).data["found"])
    }

    @Test
    fun `nobody by that name`() = runTest {
        assertEquals("לא מצאתי ביומן השיחות שיחות יוצאות לדנה.", run("contact" to "דנה", "type" to "to").data["text"])
        assertFalse(run("contact" to "דנה").data["found"] as Boolean)
    }

    @Test
    fun `who called today, with names and without the day`() = runTest {
        val result = run("day" to "today", "type" to "from")
        assertEquals(
            "היום 3 שיחות נכנסות:\nיעל כהן, ב-14:32, לא נענתה.\n050-123-4567, ב-12:05, לא נענתה.\n" +
                "יעל כהן, ב-09:15, לא נענתה.",
            result.data["text"],
        )
        assertEquals("אתמול לא היו שיחות יוצאות.", run("day" to "yesterday", "type" to "to").data["text"])
    }

    @Test
    fun `not returned is a number whose latest call was missed, once per number`() = runTest {
        val result = run("type" to "unreturned")
        // Ori was called back at 11:00; the withheld number cannot be; Shaked is older than a week.
        assertEquals(
            "3 מחכים לשיחה חוזרת:\nיעל כהן, היום ב-14:32, 2 שיחות.\n050-123-4567, היום ב-12:05.\n" +
                "נועם ומיכל, ביום שני ב-08:00.",
            result.data["text"],
        )
        assertEquals("ליעל כהן", result.data["callTo"])
        @Suppress("UNCHECKED_CAST")
        val items = result.data["items"] as List<Map<String, Any?>>
        assertEquals(listOf(2, 1, 1), items.map { it["calls"] })
    }

    @Test
    fun `nothing waiting is not a failure`() = runTest {
        val result = run("type" to "unreturned", history = FakeHistory(true, calls.drop(2).take(1)))
        assertTrue(result.ok)
        assertEquals("אין שיחה שמחכה לשיחה חוזרת מהשבוע האחרון.", result.data["text"])
    }

    @Test
    fun `an unknown type or day is an error of the pack`() = runTest {
        assertFalse(run("type" to "sometimes").ok)
        assertFalse(run("day" to "tomorrow").ok)
    }
}

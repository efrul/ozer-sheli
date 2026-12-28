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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.LocalDateTime

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class CallLogLastTest {
    // Wednesday 2026-12-16, 16:00.
    private val now = LocalDateTime.parse("2026-12-16T16:00")
    private val context = BuiltinContext(now)

    private class FakeHistory(private val readable: Boolean, private val calls: List<CallEntry>) : CallHistory {
        override fun canRead() = readable

        override suspend fun recent(limit: Int) = calls.take(limit)
    }

    private val calls = listOf(
        CallEntry("אמא", "0541234567", CallKind.MISSED, now.minusMinutes(88)),
        CallEntry(null, "+972501234567", CallKind.INCOMING, now.minusHours(5), durationSeconds = 185),
        CallEntry("דני", "0529876543", CallKind.OUTGOING, now.minusDays(1).withHour(9).withMinute(10), 40),
        CallEntry(null, null, CallKind.MISSED, now.minusDays(2).withHour(20).withMinute(5)),
        // Older than a week: not counted among the missed calls.
        CallEntry("שירה", "0547777777", CallKind.MISSED, now.minusDays(9)),
    )

    private suspend fun run(type: String? = null, history: CallHistory = FakeHistory(true, calls)) =
        CallLogLast(history).invoke(if (type == null) emptyMap() else mapOf("type" to type), context)

    @Test
    fun `without the permission it fails with a reason the card turns into an access button`() = runTest {
        val result = run(history = FakeHistory(readable = false, calls))
        assertFalse(result.ok)
        assertEquals(Manifest.permission.READ_CALL_LOG, MissingAccess.permission(result.error))
    }

    @Test
    fun `the last call, whatever it was`() = runTest {
        val result = run()
        assertEquals("השיחה האחרונה לא נענתה: מאמא, היום ב-14:32.", result.data["text"])
        assertEquals("אמא", result.data["callback"])
        assertEquals("לאמא", result.data["callTo"])
        assertEquals(true, result.data["saved"])
        assertEquals("missed", result.data["kind"])
    }

    /** From the trial of 2026-12-25: "מה השיחות האחרונות" told of one call only. */
    @Test
    fun `the last calls are a few, each with a row that calls back`() = runTest {
        suspend fun many(type: String) =
            CallLogLast(FakeHistory(true, calls)).invoke(mapOf("type" to type, "many" to "true"), context).data
        val any = many("any")
        assertEquals(
            "השיחות האחרונות:\nאמא, היום ב-14:32, לא נענתה.\n050-123-4567, היום ב-11:00, נכנסת, 3 דקות.\n" +
                "דני, אתמול ב-09:10, יוצאת, פחות מדקה.",
            any["text"],
        )
        val rows = (any["rows"] as List<*>).map { it as Map<*, *> }
        assertEquals(calls.size, rows.size)
        assertEquals("להתקשר לדני", rows[2]["request"])
        assertEquals("היום ב-14:32 · לא נענתה", rows[0]["detail"])
        assertNull("a withheld number", rows[3]["request"])
        assertEquals("השיחות הנכנסות האחרונות:", (many("incoming")["text"] as String).lines().first())
        // One of a kind is told as one, and an answer about one call has no rows.
        assertEquals("השיחה היוצאת האחרונה הייתה לדני, אתמול ב-09:10 (פחות מדקה).", many("outgoing")["text"])
        assertEquals(emptyList<Any>(), run().data["rows"])
        assertEquals(2, (run("missed").data["rows"] as List<*>).size)
    }

    /** What the answer asks at its end, as the owner asked: whom to call, or whether to call one of them. */
    @Test
    fun `it asks about the only one there is to call, or about one of several`() = runTest {
        assertEquals("להתקשר לאמא?", run().data["ask"])
        assertEquals("the other was withheld", "להתקשר לאמא?", run("missed").data["ask"])
        val any = CallLogLast(FakeHistory(true, calls)).invoke(mapOf("many" to "true"), context)
        assertEquals("לחייג לאחת מהן?", any.data["ask"])
        val withheld = listOf(CallEntry(null, null, CallKind.MISSED, calls.first().at))
        for (args in listOf(emptyMap(), mapOf("type" to "missed"))) {
            assertNull("$args", CallLogLast(FakeHistory(true, withheld)).invoke(args, context).data["ask"])
            assertNull("$args", CallLogLast(FakeHistory(true, emptyList())).invoke(args, context).data["ask"])
        }
    }

    @Test
    fun `who called last is also who was not answered`() = runTest {
        assertEquals("השיחה הנכנסת האחרונה לא נענתה: מאמא, היום ב-14:32.", run("incoming").data["text"])
    }

    @Test
    fun `the last incoming and outgoing calls, with how long they took`() = runTest {
        val incoming = run("incoming", FakeHistory(true, calls.drop(1)))
        // Not a contact: the number in groups, local form.
        assertEquals("השיחה הנכנסת האחרונה הייתה מ-050-123-4567, היום ב-11:00 (3 דקות).", incoming.data["text"])
        assertEquals("ל-050-123-4567", incoming.data["callTo"])
        assertEquals(false, incoming.data["saved"])
        assertEquals(
            "השיחה היוצאת האחרונה הייתה לדני, אתמול ב-09:10 (פחות מדקה).",
            run("outgoing").data["text"],
        )
    }

    @Test
    fun `the missed calls of the last week, a line each`() = runTest {
        val result = run("missed")
        assertEquals(2, result.data["count"])
        assertEquals(
            "2 שיחות שלא נענו.\nמאמא, היום ב-14:32.\nממספר חסוי, ביום שני ב-20:05.",
            result.data["text"],
        )
    }

    @Test
    fun `nothing to say when there is nothing, and a withheld number cannot be called back`() = runTest {
        val empty = FakeHistory(true, emptyList())
        assertEquals("יומן השיחות ריק.", run(history = empty).data["text"])
        assertEquals("אין שיחות שלא נענו בשבוע האחרון.", run("missed", empty).data["text"])
        assertFalse(run(history = empty).data["found"] as Boolean)

        val withheld = FakeHistory(true, listOf(CallEntry(null, null, CallKind.INCOMING, now.minusMinutes(5), 70)))
        val result = run(history = withheld)
        assertEquals("השיחה האחרונה הייתה ממספר חסוי, היום ב-15:55 (דקה).", result.data["text"])
        assertNull(result.data["callTo"])
        assertTrue(result.ok)
        assertFalse(run("sometimes").ok)
    }
}

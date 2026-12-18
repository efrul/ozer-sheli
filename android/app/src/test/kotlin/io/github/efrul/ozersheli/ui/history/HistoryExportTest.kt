package io.github.efrul.ozersheli.ui.history

import android.app.Application
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.data.model.HistoryEntry
import io.github.efrul.ozersheli.platform.HebrewDates
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** "ייצוא היומן" (ozer-log/1) and the history screen's days. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class HistoryExportTest {
    private val zone = ZoneId.of("Asia/Jerusalem")
    private val morning = Instant.parse("2026-12-18T06:30:00Z").toEpochMilli()

    private val entries = listOf(
        HistoryEntry(
            id = 1,
            text = "תזכיר לי מחר בשמונה לקנות חלב",
            source = "voice",
            outcome = "done",
            toolId = "reminders.create",
            say = "כיוונתי תזכורת למחר ב-08:00.",
            createdAt = morning,
            understood = "תזכורת: מחר ב-08:00, לקנות חלב",
            score = 0.97354,
        ),
        HistoryEntry(
            id = 2,
            text = "בלה בלה",
            source = "typed",
            outcome = "not_understood",
            createdAt = morning + 60_000,
        ),
    )

    @Test
    fun `the export has a header and every entry with how it was understood`() {
        val json = JSONObject(HistoryExport.json(entries, "0.3.0", Instant.parse("2026-12-18T07:00:00Z"), zone))
        assertEquals("ozer-log/1", json.getString("format"))
        assertEquals("0.3.0", json.getString("app"))
        assertEquals("2026-12-18T09:00:00+02:00", json.getString("exported"))
        assertEquals(2, json.getInt("count"))
        val first = json.getJSONArray("entries").getJSONObject(0)
        assertEquals("2026-12-18T08:30:00+02:00", first.getString("time"))
        assertEquals("תזכיר לי מחר בשמונה לקנות חלב", first.getString("text"))
        assertEquals("תזכורת: מחר ב-08:00, לקנות חלב", first.getString("understood"))
        assertEquals("reminders.create", first.getString("tool"))
        assertEquals(0.974, first.getDouble("score"), 0.0)
        assertEquals("done", first.getString("outcome"))
        val second = json.getJSONArray("entries").getJSONObject(1)
        assertTrue("not understood: no reading", second.isNull("understood") && second.isNull("tool"))
        assertFalse(second.has("missing"))
    }

    @Test
    fun `history is shown by day, newest first, with each request's outcome`() {
        val words = HebrewDates.DayWords("היום", "מחר", "אתמול")
        val older = entries[0].copy(id = 3, createdAt = morning - 3 * 86_400_000L)
        val state = HistoryUiState.build(entries.reversed() + older, LocalDate.of(2026, 12, 18), zone, words, true)
        assertEquals(listOf("היום", "יום שלישי, 15 בדצמבר"), state.groups.map { it.title })
        assertEquals(listOf(2L, 1L), state.groups[0].rows.map { it.id })
        assertEquals(HistoryOutcome.NOT_UNDERSTOOD, state.groups[0].rows[0].outcome)
        assertEquals("08:30", state.groups[0].rows[1].time)
    }
}

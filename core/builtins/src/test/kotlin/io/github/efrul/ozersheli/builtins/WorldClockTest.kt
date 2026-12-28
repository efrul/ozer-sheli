package io.github.efrul.ozersheli.builtins

import io.github.efrul.ozersheli.engine.BuiltinContext
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test
import java.time.LocalDateTime
import java.time.ZoneId

class WorldClockTest {
    private val israel = ZoneId.of("Asia/Jerusalem")

    private suspend fun now(city: String, at: LocalDateTime): Map<String, Any?> =
        TimeNow().invoke(mapOf("city" to city), BuiltinContext(at, zone = israel)).data

    @Test
    fun `the time elsewhere, and how far it is from here`() = runTest {
        val winter = LocalDateTime.of(2026, 12, 27, 19, 0)
        assertEquals("בלונדון השעה 17:00, שעתיים פחות מכאן.", now("london", winter)["text"])
        assertEquals("בניו יורק השעה 12:00, 7 שעות פחות מכאן.", now("ניו יורק", winter)["text"])
        assertEquals("בטוקיו כבר מחר, והשעה 02:00, 7 שעות יותר מכאן.", now("tokyo", winter)["text"])
        assertEquals("באתונה השעה 19:00, כמו כאן.", now("אתונה", winter)["text"])
        assertEquals("2026-12-28", now("tokyo", winter)["date"])
        // Just after midnight it is still yesterday to the west.
        val night = LocalDateTime.of(2026, 12, 27, 0, 30)
        assertEquals("בפריז עדיין אתמול, והשעה 23:30, שעה פחות מכאן.", now("paris", night)["text"])
    }

    @Test
    fun `each place goes by its own summer time`() = runTest {
        // In the week between Israel's change, Friday 26.3.2027, and Europe's, on Sunday, London is three hours away.
        val between = LocalDateTime.of(2027, 3, 27, 12, 0)
        assertEquals("09:00", now("london", between)["time"])
        assertEquals("10:00", now("london", between.plusDays(7))["time"])
    }

    @Test
    fun `when the clock moves to summer time and back`() = runTest {
        val at = BuiltinContext(LocalDateTime.of(2026, 12, 27, 19, 0), zone = israel)
        suspend fun change(vararg args: Pair<String, Any?>) = TimeChange().invoke(mapOf(*args), at)
        assertEquals(
            "עוברים לשעון קיץ ביום שישי, 26 במרץ 2027, ב-02:00: השעון זז קדימה. עוד 89 ימים.",
            change().data["text"],
        )
        assertEquals("2027-03-26", change("which" to "summer").data["date"])
        assertEquals("2027-10-31", change("which" to "winter").data["date"])
        assertFalse(TimeChange().invoke(emptyMap(), BuiltinContext(at.now, zone = ZoneId.of("UTC"))).ok)
    }

    @Test
    fun `how long until an hour, since it, and between two`() = runTest {
        val at = BuiltinContext(LocalDateTime.of(2026, 12, 27, 19, 25, 40), zone = israel)
        suspend fun until(vararg args: Pair<String, Any?>) = TimeUntil().invoke(mapOf(*args), at)
        assertEquals("עד 06:00: 10 שעות ו-35 דקות.", until("when" to "2026-12-28T06:00").data["text"])
        assertEquals("עד 06:00: 10 שעות ו-35 דקות.", until("when" to "06:00").data["text"])
        assertEquals("עד מחרתיים ב-09:00: יום, 13 שעות ו-35 דקות.", until("when" to "2026-12-29T09:00").data["text"])
        assertEquals("מאז 09:00: 10 שעות ו-25 דקות.", until("when" to "09:00", "past" to true).data["text"])
        assertEquals("מאז 23:00: 20 שעות ו-25 דקות.", until("when" to "23:00", "past" to true).data["text"])
        assertEquals("מ-23:00 עד 06:30: 7 שעות וחצי.", until("from" to "23:00", "when" to "06:30").data["text"])
        assertEquals(480L, until("from" to "09:00", "when" to "17:00").data["minutes"])
        assertFalse(until("from" to "09:00").ok)
    }

    @Test
    fun `an unknown city fails, and without one it is the time here`() = runTest {
        val at = LocalDateTime.of(2026, 12, 27, 19, 0)
        assertFalse(TimeNow().invoke(mapOf("city" to "אטלנטיס"), BuiltinContext(at, zone = israel)).ok)
        assertEquals("יום ראשון, 27 בדצמבר", TimeNow().invoke(emptyMap(), BuiltinContext(at)).data["text"])
    }

    @Test
    fun `zmanim of a city that is said name it, and abroad go by its day`() = runTest {
        val evening = BuiltinContext(LocalDateTime.of(2026, 12, 27, 19, 0), zone = israel)
        suspend fun zman(which: String, city: String) =
            ZmanimGet().invoke(mapOf("which" to which, "city" to city), evening).data
        assertEquals("הדלקת נרות ביום שישי ב-16:14, בחיפה", zman("candle_lighting", "haifa")["text"])
        // At 19:00 in Israel it is noon in New York, whose sunset is still ahead today.
        assertEquals("2026-12-27", zman("sunset", "new_york")["date"])
        assertEquals("2026-12-28", zman("sunset", "jerusalem")["date"])
    }

    @Test
    fun `the next fast is found from any day`() = runTest {
        for (month in 1L..12L) {
            val at = BuiltinContext(LocalDateTime.of(2026, 12, 27, 19, 0).plusMonths(month))
            assertEquals(true, ZmanimGet().invoke(mapOf("which" to "fast_start"), at).ok)
        }
    }
}

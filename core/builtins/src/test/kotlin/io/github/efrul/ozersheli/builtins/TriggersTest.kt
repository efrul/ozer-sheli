package io.github.efrul.ozersheli.builtins

import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * Time triggers. Zmanim were checked against KosherJava directly (ComprehensiveZmanimCalendar with each city's
 * coordinates, elevation, time zone and candle lighting minutes), not taken from the triggers' own code. Comments give
 * the time before rounding: candle lighting, sunset and a fast's start are rounded down; havdalah, sunrise and a fast's
 * end up; midnight to the nearest minute.
 */
class TriggersTest {
    private val israel = ZoneId.of("Asia/Jerusalem")
    private val newYorkZone = ZoneId.of("America/New_York")
    private val jerusalem = ZmanimPlaces.JERUSALEM
    private val telAviv = ZmanimPlaces.find("תל אביב")!!
    private val newYork = ZmanimPlaces.find("ניו יורק")!!

    private fun context(now: String, zone: ZoneId = israel) = BuiltinContext(LocalDateTime.parse(now), zone = zone)

    private suspend fun timeAt(now: String, vararg args: Pair<String, Any?>, zone: ZoneId = israel): BuiltinResult =
        TriggerTimeAt().invoke(mapOf(*args), context(now, zone))

    private suspend fun zmanim(now: String, vararg args: Pair<String, Any?>, zone: ZoneId = israel): BuiltinResult =
        TriggerZmanim().invoke(mapOf(*args), context(now, zone))

    /**
     * The first [count] times [event] fires at [place] after [from] (local time there), asking again at each answer as
     * the app does once the alarm fired.
     */
    private fun firings(
        event: String,
        place: ZmanimPlace,
        from: String,
        count: Int,
        days: Set<Int> = emptySet(),
    ): List<String> {
        val first = TriggerTimes.zman(event, place, days = days, after = LocalDateTime.parse(from).atZone(place.zone))
        return generateSequence(first) { TriggerTimes.zman(event, place, days = days, after = it) }
            .take(count)
            .map { it.toOffsetDateTime().toString() }
            .toList()
    }

    @Test
    fun `an hour of going to bed is of the evening`() = runTest {
        suspend fun text(time: String) = TriggerTimeAt()
            .invoke(mapOf("time" to time, "night" to true), BuiltinContext(LocalDateTime.parse("2026-12-16T12:00")))
            .data["text"]
        assertEquals("ב-22:00", text("10:00"))
        assertEquals("ב-23:30", text("23:30"))
        assertEquals("ב-00:00", text("12:00"))
        assertEquals("ב-01:00", text("01:00"))
    }

    @Test
    fun `a time of day fires today when it has not passed, else tomorrow`() = runTest {
        val wednesday = "2026-12-16T08:00"
        val tomorrow = timeAt(wednesday, "time" to "07:00").data
        assertEquals("2026-12-17T07:00+02:00", tomorrow["at"])
        assertEquals("2026-12-17T07:00", tomorrow["next"])
        assertEquals("ב-07:00", tomorrow["text"])
        assertEquals("מחר ב-07:00", tomorrow["nextText"])
        val today = timeAt(wednesday, "time" to "18:30").data
        assertEquals("2026-12-16T18:30+02:00", today["at"])
        assertEquals("היום ב-18:30", today["nextText"])
        // Asked again when it fires, it answers the next day: a trigger fires once at its time.
        assertEquals("2026-12-18T07:00+02:00", timeAt("2026-12-17T07:00", "time" to "07:00").data["at"])
        val everyDay = timeAt(wednesday, "time" to "07:00", "days" to listOf(1, 2, 3, 4, 5, 6, 7)).data
        assertEquals("כל יום ב-07:00", everyDay["text"])
    }

    @Test
    fun `on some weekdays, or once on a date`() = runTest {
        val thursday = "2026-12-17T08:00"
        val weekdays = timeAt(thursday, "time" to "07:00", "days" to listOf(1, 2, 3, 4, 5)).data
        assertEquals("2026-12-20T07:00+02:00", weekdays["at"])
        assertEquals("בימי חול ב-07:00", weekdays["text"])
        assertEquals("ביום ראשון ב-07:00", weekdays["nextText"])
        val weekend = timeAt(thursday, "time" to "09:00", "days" to "6,7").data
        assertEquals("2026-12-18T09:00+02:00", weekend["at"])
        assertEquals("בסופי שבוע ב-09:00", weekend["text"])
        val once = timeAt(thursday, "time" to "09:00", "date" to "2026-12-25").data
        assertEquals("2026-12-25T09:00+02:00", once["at"])
        assertEquals("ב-25 בדצמבר ב-09:00", once["text"])
        assertEquals(
            "ב-5 בינואר 2027 ב-09:00",
            timeAt(thursday, "time" to "09:00", "date" to "2027-01-05").data["text"],
        )
        // A date that has passed, or today's time once it has, does not fire again.
        assertFalse(timeAt(thursday, "time" to "09:00", "date" to "2026-12-15").ok)
        assertFalse(timeAt(thursday, "time" to "07:00", "date" to "2026-12-17").ok)
        assertFalse(timeAt(thursday, "time" to "07:00", "days" to listOf(8)).ok)
        assertFalse(timeAt(thursday, "time" to "noon").ok)
        assertFalse(timeAt(thursday).ok)
    }

    @Test
    fun `a time the clock skips comes when it jumps, and a time it repeats fires once`() = runTest {
        // Israel moves to summer time on Friday 26.3.2027 at 02:00, and back on Sunday 31.10.2027 at 02:00.
        assertEquals("2027-03-26T03:30+03:00", timeAt("2027-03-25T12:00", "time" to "02:30").data["at"])
        assertEquals("2027-03-27T02:30+03:00", timeAt("2027-03-26T03:30", "time" to "02:30").data["at"])
        assertEquals("2027-03-26T07:00+03:00", timeAt("2027-03-25T08:00", "time" to "07:00").data["at"])

        assertEquals("2027-10-31T01:30+03:00", timeAt("2027-10-30T12:00", "time" to "01:30").data["at"])
        // Asked again when it fired, in the first 01:30, it answers the next night and not the second 01:30.
        val fired =
            BuiltinContext(LocalDateTime.parse("2027-10-31T01:30"), zone = israel, offset = ZoneOffset.ofHours(3))
        assertEquals("2027-11-01T01:30+02:00", TriggerTimeAt().invoke(mapOf("time" to "01:30"), fired).data["at"])
        // Asked in the second 01:10 (after a restart), it does not answer the first 01:30, which has passed.
        val second =
            BuiltinContext(LocalDateTime.parse("2027-10-31T01:10"), zone = israel, offset = ZoneOffset.ofHours(2))
        assertEquals("2027-11-01T01:30+02:00", TriggerTimeAt().invoke(mapOf("time" to "01:30"), second).data["at"])
        // Without an offset, 01:10 is the first of the two.
        assertEquals("2027-10-31T01:30+03:00", timeAt("2027-10-31T01:10", "time" to "01:30").data["at"])
        assertEquals("2027-10-31T07:00+02:00", timeAt("2027-10-30T08:00", "time" to "07:00").data["at"])
    }

    @Test
    fun `in New York the clock moves on a Sunday`() = runTest {
        // Summer time from 14.3.2027 at 02:00 until 7.11.2027 at 02:00.
        assertEquals(
            "2027-03-13T07:00-05:00",
            timeAt("2027-03-12T08:00", "time" to "07:00", zone = newYorkZone).data["at"],
        )
        assertEquals(
            "2027-03-14T07:00-04:00",
            timeAt("2027-03-13T08:00", "time" to "07:00", zone = newYorkZone).data["at"],
        )
        assertEquals(
            "2027-03-14T03:30-04:00",
            timeAt("2027-03-13T08:00", "time" to "02:30", zone = newYorkZone).data["at"],
        )
        assertEquals(
            "2027-11-07T07:00-05:00",
            timeAt("2027-11-06T08:00", "time" to "07:00", zone = newYorkZone).data["at"],
        )
    }

    @Test
    fun `Shabbat candle lighting each week across daylight saving time in Jerusalem, Tel Aviv and New York`() {
        // Jerusalem, 40 minutes before sunset: 17:09:34 +02, then 18:14:19 +03 on the Friday the clock moves.
        assertEquals(
            listOf("2027-03-19T17:09+02:00", "2027-03-26T18:14+03:00"),
            firings("candle_lighting", jerusalem, "2027-03-18T12:00", 2),
        )
        // 17:12:35 +03, then 16:06:33 +02 after the clock moved back on Sunday.
        assertEquals(
            listOf("2027-10-29T17:12+03:00", "2027-11-05T16:06+02:00"),
            firings("candle_lighting", jerusalem, "2027-10-28T12:00", 2),
        )
        // Tel Aviv, 18 minutes: 17:33:23, 18:38:13, 17:35:59 and 16:29:53.
        assertEquals(
            listOf("2027-03-19T17:33+02:00", "2027-03-26T18:38+03:00"),
            firings("candle_lighting", telAviv, "2027-03-18T12:00", 2),
        )
        assertEquals(
            listOf("2027-10-29T17:35+03:00", "2027-11-05T16:29+02:00"),
            firings("candle_lighting", telAviv, "2027-10-28T12:00", 2),
        )
        // New York, 18 minutes, where the clock moves on the Sunday between: 17:41:20 -05, 18:48:52 -04, then
        // 17:29:50 -04 and 16:22:44 -05.
        assertEquals(
            listOf("2027-03-12T17:41-05:00", "2027-03-19T18:48-04:00"),
            firings("candle_lighting", newYork, "2027-03-11T12:00", 2),
        )
        assertEquals(
            listOf("2027-11-05T17:29-04:00", "2027-11-12T16:22-05:00"),
            firings("candle_lighting", newYork, "2027-11-04T12:00", 2),
        )
    }

    @Test
    fun `the end of Shabbat across daylight saving time`() {
        // Jerusalem 18:26:23 and 19:31:18, Tel Aviv 18:28:20 and 19:33:20, New York 18:40:55 and 19:48:33.
        assertEquals(
            listOf("2027-03-20T18:27+02:00", "2027-03-27T19:32+03:00"),
            firings("havdalah", jerusalem, "2027-03-19T12:00", 2),
        )
        assertEquals(
            listOf("2027-03-20T18:29+02:00", "2027-03-27T19:34+03:00"),
            firings("havdalah", telAviv, "2027-03-19T12:00", 2),
        )
        assertEquals(
            listOf("2027-03-13T18:41-05:00", "2027-03-20T19:49-04:00"),
            firings("havdalah", newYork, "2027-03-12T12:00", 2),
        )
        // Jerusalem 18:28:43 and 17:23:17, Tel Aviv 18:30:15 and 17:24:44, New York 18:29:06 and 17:22:52.
        assertEquals(
            listOf("2027-10-30T18:29+03:00", "2027-11-06T17:24+02:00"),
            firings("havdalah", jerusalem, "2027-10-29T12:00", 2),
        )
        assertEquals(
            listOf("2027-10-30T18:31+03:00", "2027-11-06T17:25+02:00"),
            firings("havdalah", telAviv, "2027-10-29T12:00", 2),
        )
        assertEquals(
            listOf("2027-11-06T18:30-04:00", "2027-11-13T17:23-05:00"),
            firings("havdalah", newYork, "2027-11-05T12:00", 2),
        )
    }

    @Test
    fun `a city in another time zone answers in the device's`() = runTest {
        // New York's candle lighting, 18:48 there on Friday 19.3.2027, is 00:48 the next night in Israel.
        val data = zmanim("2027-03-19T12:00", "event" to "candle_lighting", "city" to "ניו יורק").data
        assertEquals("2027-03-20T00:48+02:00", data["at"])
        assertEquals("2027-03-20T00:48", data["next"])
        assertEquals("מחר ב-00:48", data["nextText"])
        assertEquals("18:48", data["time"])
        assertEquals("2027-03-19", data["date"])
        assertEquals("ניו יורק", data["city"])
    }

    @Test
    fun `an offset moves the trigger before or after the zman`() = runTest {
        val thursday = "2027-03-18T12:00"
        val before = zmanim(thursday, "event" to "candle_lighting", "offset" to "-PT5M").data
        assertEquals("2027-03-19T17:04+02:00", before["at"])
        assertEquals("מחר ב-17:04", before["nextText"])
        assertEquals("5 דקות לפני הדלקת הנרות", before["text"])
        assertEquals("17:09", before["time"])
        assertEquals("2027-03-19", before["date"])
        assertEquals("הדלקת נרות", before["name"])
        assertEquals("candle_lighting", before["event"])
        assertEquals("ירושלים", before["city"])
        assertEquals(
            "2027-03-19T17:04+02:00",
            zmanim(thursday, "event" to "candle_lighting", "offset" to -300).data["at"],
        )
        // Once the offset time has passed, the trigger is next week's, although this week's zman has not come yet.
        val late = zmanim("2027-03-19T17:06", "event" to "candle_lighting", "offset" to "-PT5M").data
        assertEquals("2027-03-26T18:09+03:00", late["at"])
        // After the zman itself, the offset time can still be ahead.
        val after = zmanim("2027-03-20T18:40", "event" to "havdalah", "offset" to "PT30M").data
        assertEquals("2027-03-20T18:57+02:00", after["at"])
        assertEquals("חצי שעה אחרי צאת השבת", after["text"])
        assertEquals("צאת השבת", after["name"])
        assertEquals("בהדלקת הנרות", zmanim(thursday, "event" to "candle_lighting").data["text"])
        assertEquals("בשקיעה", zmanim(thursday, "event" to "sunset").data["text"])
        val fridays = zmanim(thursday, "event" to "candle_lighting", "days" to listOf(6)).data
        assertEquals("כל יום שישי, בהדלקת הנרות", fridays["text"])
    }

    @Test
    fun `a zman of one date comes once`() = runTest {
        val thursday = "2027-03-18T12:00"
        val friday = zmanim(thursday, "event" to "sunset", "date" to "2027-03-19", "before" to 1200).data
        assertEquals("2027-03-19", friday["date"])
        assertEquals("ב-19 במרץ, 20 דקות לפני השקיעה", friday["text"])
        // It has passed, or the date has none: it does not come on another day instead.
        assertFalse(zmanim("2027-03-19T20:00", "event" to "sunset", "date" to "2027-03-19").ok)
        assertFalse(zmanim(thursday, "event" to "candle_lighting", "date" to "2027-03-18").ok)
        assertTrue(zmanim(thursday, "event" to "candle_lighting", "date" to "2027-03-19").ok)
        // Yom Kippur starts on its eve, which is the date of its start.
        val fast = zmanim("2027-10-01T12:00", "event" to "fast_start", "date" to "2027-10-10")
        assertEquals("2027-10-10", fast.data["date"])
    }

    @Test
    @Suppress("UNCHECKED_CAST")
    fun `an hour can last until another, on the next day too`() = runTest {
        val night = timeAt("2026-12-16T08:00", "time" to "23:00", "until" to "07:00").data
        assertEquals("2026-12-16T23:00+02:00", night["at"])
        assertEquals("מ-23:00 עד 07:00", night["text"])
        val end = night["end"] as Map<String, Any?>
        assertEquals("2026-12-17T07:00+02:00", end["at"])
        assertEquals("ב-07:00", end["text"])
        val work = timeAt("2026-12-17T08:00", "time" to "09:00", "until" to "17:00", "days" to (1..5).toList()).data
        assertEquals("בימי חול מ-09:00 עד 17:00", work["text"])
        assertEquals(null, timeAt("2026-12-16T08:00", "time" to "23:00").data["end"])
        assertFalse(timeAt("2026-12-16T08:00", "time" to "23:00", "until" to "23:00").ok)
    }

    @Test
    @Suppress("UNCHECKED_CAST")
    fun `a zman can last until another, over a holiday next to Shabbat`() = runTest {
        fun end(result: BuiltinResult) = result.data["end"] as Map<String, Any?>
        val shabbat = zmanim("2027-03-18T12:00", "event" to "candle_lighting", "until" to "havdalah")
        assertEquals("מהדלקת הנרות עד צאת השבת", shabbat.data["text"])
        assertEquals("2027-03-20T18:27+02:00", end(shabbat)["at"])
        assertEquals("בצאת השבת", end(shabbat)["text"])
        // Rosh Hashana 5788 is on Shabbat and Sunday: one stretch from Friday to Sunday night, whichever lighting it is.
        val friday = zmanim("2027-10-01T12:00", "event" to "candle_lighting", "until" to "havdalah")
        assertTrue(friday.data["at"].toString().startsWith("2027-10-01T"))
        assertTrue(end(friday)["at"].toString().startsWith("2027-10-03T"))
        val second = zmanim("2027-10-02T12:00", "event" to "candle_lighting", "until" to "havdalah")
        assertTrue(second.data["at"].toString().startsWith("2027-10-02T"))
        assertEquals(end(friday)["at"], end(second)["at"])
        assertFalse(zmanim("2027-03-18T12:00", "event" to "sunset", "until" to "sunset").ok)
        assertFalse(zmanim("2027-03-18T12:00", "event" to "sunset", "until" to "noon").ok)
    }

    @Test
    fun `the candles of every Shabbat are lit on its eve`() = runTest {
        val every = zmanim("2027-03-18T12:00", "event" to "candle_lighting", "days" to listOf(7)).data
        assertEquals("2027-03-19T17:09+02:00", every["at"])
        assertEquals("כל יום שישי, בהדלקת הנרות", every["text"])
    }

    @Test
    fun `before and after are durations on either side of the zman`() = runTest {
        val thursday = "2027-03-18T12:00"
        // As a pack's duration param gives them: seconds, as a number or as text.
        val before = zmanim(thursday, "event" to "candle_lighting", "before" to 1800).data
        assertEquals("2027-03-19T16:39+02:00", before["at"])
        assertEquals("חצי שעה לפני הדלקת הנרות", before["text"])
        assertEquals("17:09", before["time"])
        assertEquals(before["at"], zmanim(thursday, "event" to "candle_lighting", "before" to "1800").data["at"])
        assertEquals(before["at"], zmanim(thursday, "event" to "candle_lighting", "before" to "PT30M").data["at"])
        val after = zmanim("2027-03-20T18:40", "event" to "havdalah", "after" to "PT30M").data
        assertEquals("2027-03-20T18:57+02:00", after["at"])
        assertEquals("חצי שעה אחרי צאת השבת", after["text"])
        // They add to offset; a missing or empty one is nothing.
        assertEquals(
            "2027-03-19T16:39+02:00",
            zmanim(
                thursday,
                "event" to "candle_lighting",
                "offset" to "-PT20M",
                "before" to 600,
                "after" to "",
            ).data["at"],
        )
        assertEquals("בהדלקת הנרות", zmanim(thursday, "event" to "candle_lighting", "before" to null).data["text"])
        assertFalse(zmanim(thursday, "event" to "candle_lighting", "before" to "soon").ok)
    }

    @Test
    fun `candle lighting and havdalah on holidays`() = runTest {
        // Pesach 5787 in Jerusalem: its eve on Wednesday 21.4.2027 (18:31:55), the Shabbat of Chol HaMoed (18:33:18),
        // the eve of the seventh day (18:36:06) and the Shabbat after it (18:38:12).
        assertEquals(
            listOf(
                "2027-04-21T18:31+03:00",
                "2027-04-23T18:33+03:00",
                "2027-04-27T18:36+03:00",
                "2027-04-30T18:38+03:00",
            ),
            firings("candle_lighting", jerusalem, "2027-04-19T12:00", 4),
        )
        // Fridays only: Shabbat, not a holiday on a weekday.
        assertEquals(
            listOf("2027-04-23T18:33+03:00", "2027-04-30T18:38+03:00"),
            firings("candle_lighting", jerusalem, "2027-04-19T12:00", 2, days = setOf(6)),
        )
        // The end of the holiday (19:50:29), of Shabbat (19:52:03) and of the seventh day (19:55:13).
        assertEquals(
            listOf("2027-04-22T19:51+03:00", "2027-04-24T19:53+03:00", "2027-04-28T19:56+03:00"),
            firings("havdalah", jerusalem, "2027-04-19T12:00", 3),
        )
        assertEquals("צאת החג", zmanim("2027-04-19T12:00", "event" to "havdalah").data["name"])
        assertEquals("צאת השבת", zmanim("2027-04-23T12:00", "event" to "havdalah").data["name"])
        // Shavuot on Friday 11.6.2027: its eve (19:04:00), then Shabbat's candles before sunset on the holiday (19:04:26).
        assertEquals(
            listOf("2027-06-10T19:04+03:00", "2027-06-11T19:04+03:00"),
            firings("candle_lighting", jerusalem, "2027-06-09T12:00", 2),
        )
        // Rosh Hashana 5787 on Shabbat and Sunday: the second night's candles after nightfall, and one havdalah, at the
        // end of Sunday.
        assertEquals("2026-09-12T19:26+03:00", zmanim("2026-09-11T20:00", "event" to "candle_lighting").data["at"])
        val roshHashana = zmanim("2026-09-11T12:00", "event" to "havdalah").data
        assertEquals("2026-09-13", roshHashana["date"])
        assertEquals("צאת החג", roshHashana["name"])
    }

    @Test
    fun `fasts start and end`() = runTest {
        // Asara B'Tevet, Sunday 20.12.2026: from dawn (05:16:28) until 6.45 degrees (17:08:06).
        val start = zmanim("2026-12-16T12:00", "event" to "fast_start").data
        assertEquals("2026-12-20T05:16+02:00", start["at"])
        assertEquals("תחילת צום עשרה בטבת", start["name"])
        val end = zmanim("2026-12-16T12:00", "event" to "fast_end").data
        assertEquals("2026-12-20T17:09+02:00", end["at"])
        assertEquals("סוף צום עשרה בטבת", end["name"])
        // Tisha B'Av starts at sunset the evening before: 19:27:08 on Wednesday 11.8.2027.
        assertEquals("2027-08-11T19:27+03:00", zmanim("2027-08-01T12:00", "event" to "fast_start").data["at"])
        // Yom Kippur 5788 starts with candle lighting on Sunday 10.10.2027 (17:33:18) and ends at 18:48:18.
        val kippur = zmanim("2027-10-05T12:00", "event" to "fast_start").data
        assertEquals("2027-10-10T17:33+03:00", kippur["at"])
        assertEquals("2027-10-10", kippur["date"])
        assertEquals("כניסת יום כיפור", kippur["name"])
        val kippurEnd = zmanim("2027-10-05T12:00", "event" to "fast_end").data
        assertEquals("2027-10-11T18:49+03:00", kippurEnd["at"])
        assertEquals("צאת יום כיפור", kippurEnd["name"])
    }

    @Test
    fun `daily zmanim, both opinions, and midnight on a summer night`() = runTest {
        val wednesday = "2026-12-16T05:00"
        // Sunset 16:41:50; the latest Shema by the Magen Avraham 08:24:25, by the Gra 09:03:18.
        assertEquals("2026-12-16T16:41+02:00", zmanim(wednesday, "event" to "sunset").data["at"])
        val mga = zmanim(wednesday, "event" to "sof_shma").data
        assertEquals("2026-12-16T08:24+02:00", mga["at"])
        assertEquals("בסוף זמן קריאת שמע לפי המג״א", mga["text"])
        val gra = zmanim(wednesday, "event" to "sof_shma", "opinion" to "gra").data
        assertEquals("2026-12-16T09:03+02:00", gra["at"])
        assertEquals("בסוף זמן קריאת שמע לפי הגר״א", gra["text"])
        // Sunrise moves an hour with the clock: Friday 26.3.2027 06:31:36 +03, Sunday 31.10.2027 05:49:48 +02.
        assertEquals("2027-03-26T06:32+03:00", zmanim("2027-03-25T12:00", "event" to "sunrise").data["at"])
        assertEquals("2027-10-31T05:50+02:00", zmanim("2027-10-30T12:00", "event" to "sunrise").data["at"])
        // Midnight is 23:34:52 in winter; on summer time 00:42:59 the next date, still the night of its own date, so
        // Thursday's midnight is Thursday's for `days`.
        assertEquals("2026-12-16T23:35+02:00", zmanim("2026-12-16T12:00", "event" to "chatzot_layla").data["at"])
        val summer = zmanim("2027-07-01T12:00", "event" to "chatzot_layla", "days" to listOf(5)).data
        assertEquals("2027-07-02T00:43+03:00", summer["at"])
        assertEquals("2027-07-01", summer["date"])
        assertEquals("00:43", summer["time"])
        assertEquals("2027-07-02T00:43+03:00", zmanim("2027-07-02T00:30", "event" to "chatzot_layla").data["at"])
    }

    @Test
    fun `unknown zmanim, cities and opinions fail`() = runTest {
        val now = "2026-12-16T12:00"
        assertFalse(zmanim(now).ok)
        assertFalse(zmanim(now, "event" to "noon").ok)
        assertFalse(zmanim(now, "event" to "sunset", "city" to "אטלנטיס").ok)
        assertFalse(zmanim(now, "event" to "sof_shma", "opinion" to "rt").ok)
        assertFalse(zmanim(now, "event" to "sunset", "offset" to "soon").ok)
        assertFalse(zmanim(now, "event" to "sunset", "days" to listOf(0)).ok)
        assertNull(TriggerTimes.zman("noon", after = LocalDateTime.parse(now).atZone(israel)))
    }
}

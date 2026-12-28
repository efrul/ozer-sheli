package io.github.efrul.ozersheli.builtins

import io.github.efrul.ozersheli.engine.BuiltinContext
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.time.LocalDateTime
import java.time.ZoneId

/** The pure conditions. Shabbat times were checked against KosherJava directly, as in [TriggersTest]. */
class ConditionsTest {
    private val israel = ZoneId.of("Asia/Jerusalem")

    private fun at(now: String, zone: ZoneId = israel) = BuiltinContext(LocalDateTime.parse(now), zone = zone)

    @Test
    fun `between two times, also across midnight`() = runTest {
        suspend fun between(from: String, to: String, now: String) =
            ConditionTimeBetween().invoke(mapOf("from" to from, "to" to to), at(now)).data["value"]

        val night = ConditionTimeBetween().invoke(mapOf("from" to "22:00", "to" to "06:00"), at("2026-12-16T23:00"))
        assertEquals(true, night.data["value"])
        assertEquals("בין 22:00 ל-06:00", night.data["text"])
        assertEquals(true, between("22:00", "06:00", "2026-12-16T22:00"))
        assertEquals(true, between("22:00", "06:00", "2026-12-16T05:59"))
        assertEquals(false, between("22:00", "06:00", "2026-12-16T06:00"))
        assertEquals(false, between("22:00", "06:00", "2026-12-16T12:00"))
        assertEquals(true, between("09:00", "17:00", "2026-12-16T09:00"))
        assertEquals(false, between("09:00", "17:00", "2026-12-16T17:00"))
        assertEquals(false, between("09:00", "17:00", "2026-12-16T08:59"))
        // The same time twice is all day.
        assertEquals(true, between("08:00", "08:00", "2026-12-16T03:00"))
        assertFalse(ConditionTimeBetween().invoke(emptyMap(), at("2026-12-16T12:00")).ok)
        assertFalse(ConditionTimeBetween().invoke(mapOf("from" to "22:00", "to" to "late"), at("2026-12-16T12:00")).ok)
    }

    @Test
    fun `after an hour, and before one`() = runTest {
        suspend fun hours(end: Pair<String, String>, now: String) =
            ConditionTimeBetween().invoke(mapOf(end), at("2026-12-16T$now")).data

        assertEquals("בין 20:00 ל-06:00", hours("from" to "20:00", "21:00")["text"])
        assertEquals("בין 00:00 ל-07:00", hours("to" to "07:00", "06:30")["text"])
        // The evening goes on until the morning, and the morning until midnight.
        assertEquals(true, hours("from" to "20:00", "02:00")["value"])
        assertEquals(false, hours("from" to "20:00", "07:00")["value"])
        assertEquals(false, hours("from" to "20:00", "19:59")["value"])
        assertEquals(true, hours("from" to "10:00", "23:59")["value"])
        assertEquals(false, hours("from" to "10:00", "02:00")["value"])
        assertEquals(true, hours("to" to "07:00", "06:59")["value"])
        assertEquals(false, hours("to" to "07:00", "12:00")["value"])
        // "לפני שמונה בערב" is not at two in the night.
        assertEquals(true, hours("to" to "20:00", "12:00")["value"])
        assertEquals(false, hours("to" to "20:00", "02:00")["value"])
    }

    @Test
    fun `a part of the day`() = runTest {
        suspend fun period(name: String, now: String, vararg more: Pair<String, Any?>) =
            ConditionTimeBetween().invoke(mapOf("period" to name, *more), at(now))

        val night = period("night", "2026-12-16T23:00").data
        assertEquals(true, night["value"])
        assertEquals("בלילה", night["text"])
        assertEquals(true, period("night", "2026-12-17T05:59").data["value"])
        assertEquals(false, period("night", "2026-12-17T06:00").data["value"])
        assertEquals(true, period("morning", "2026-12-17T06:00").data["value"])
        assertEquals(false, period("morning", "2026-12-17T12:00").data["value"])
        assertEquals(true, period("noon", "2026-12-17T12:00").data["value"])
        assertEquals("בערב", period("Evening", "2026-12-17T21:59").data["text"])
        assertEquals(true, period("evening", "2026-12-17T21:59").data["value"])
        // A time given with it replaces that end of the part of the day.
        val late = period("evening", "2026-12-17T22:30", "to" to "23:00").data
        assertEquals(true, late["value"])
        assertEquals("בין 17:00 ל-23:00", late["text"])
        assertEquals(true, period("night", "2026-12-17T22:30", "from" to "", "to" to null).data["value"])
        assertFalse(period("lunch", "2026-12-17T12:00").ok)
    }

    @Test
    fun `on days of the week`() = runTest {
        val friday = at("2026-12-18T12:00")
        val weekend = ConditionWeekday().invoke(mapOf("days" to listOf(6, 7)), friday).data
        assertEquals(true, weekend["value"])
        assertEquals("בסופי שבוע", weekend["text"])
        assertEquals(false, ConditionWeekday().invoke(mapOf("days" to "1,2,3,4,5"), friday).data["value"])
        assertEquals(true, ConditionWeekday().invoke(mapOf("days" to "6"), at("2026-12-18T23:59")).data["value"])
        assertFalse(ConditionWeekday().invoke(emptyMap(), friday).ok)
        assertFalse(ConditionWeekday().invoke(mapOf("days" to listOf(9)), friday).ok)
        // Days by name, as a pack's list gives them, alone or with days.
        val one = ConditionWeekday().invoke(mapOf("day" to "friday"), friday).data
        assertEquals(true, one["value"])
        assertEquals("ביום שישי", one["text"])
        assertEquals("בשבת", ConditionWeekday().invoke(mapOf("day" to "Saturday"), friday).data["text"])
        assertEquals(false, ConditionWeekday().invoke(mapOf("day" to 7), friday).data["value"])
        val weekendByName = ConditionWeekday().invoke(mapOf("day" to "weekend"), friday).data
        assertEquals(true, weekendByName["value"])
        assertEquals("בסופי שבוע", weekendByName["text"])
        assertEquals("בימי חול", ConditionWeekday().invoke(mapOf("day" to "weekdays"), friday).data["text"])
        assertEquals(false, ConditionWeekday().invoke(mapOf("day" to "weekdays"), friday).data["value"])
        assertEquals(true, ConditionWeekday().invoke(mapOf("days" to "1", "day" to "6"), friday).data["value"])
        assertEquals(true, ConditionWeekday().invoke(mapOf("days" to null, "day" to "friday"), friday).data["value"])
        assertFalse(ConditionWeekday().invoke(mapOf("day" to "שישי"), friday).ok)
    }

    @Test
    fun `on days of the month`() = runTest {
        suspend fun month(date: String, vararg args: Pair<String, Any?>) =
            ConditionMonthDay().invoke(mapOf(*args), at("${date}T12:00"))
        assertEquals(mapOf("value" to true, "text" to "ב-10 לחודש"), month("2026-12-10", "day" to 10).data)
        assertEquals(false, month("2026-12-11", "day" to "10").data["value"])
        assertEquals("בין ה-1 ל-10 לחודש", month("2026-12-10", "day" to 1, "to" to 10).data["text"])
        assertEquals(true, month("2026-12-10", "day" to 1, "to" to 10).data["value"])
        // Over the end of the month.
        val over = listOf("2026-12-25", "2026-12-31", "2026-12-05", "2026-12-06", "2026-12-24")
        assertEquals(
            listOf(true, true, true, false, false),
            over.map { month(it, "day" to 25, "to" to 5).data["value"] },
        )
        assertEquals(true, month("2027-02-28", "period" to "last").data["value"])
        assertEquals(false, month("2026-12-28", "period" to "last").data["value"])
        assertEquals(mapOf("value" to true, "text" to "בסוף החודש"), month("2026-12-28", "period" to "end").data)
        listOf("day" to 0, "day" to 32, "day" to "עשר", "period" to "week").forEach {
            assertFalse(month("2026-12-10", it).ok)
        }
        assertFalse(month("2026-12-10").ok)
    }

    @Test
    fun `Shabbat from candle lighting until havdalah`() = runTest {
        suspend fun shabbat(now: String, vararg args: Pair<String, Any?>) =
            ConditionIsShabbat().invoke(mapOf(*args), at(now)).data

        // Jerusalem, Friday 18.12.2026: candles at 15:57 (15:57:57), Shabbat ends at 17:19 (17:18:07).
        assertEquals(false, shabbat("2026-12-18T15:56")["value"])
        val friday = shabbat("2026-12-18T15:57")
        assertEquals(true, friday["value"])
        assertEquals("בשבת או בחג", friday["text"])
        assertEquals("2026-12-19T17:19", friday["until"])
        assertEquals("צאת השבת", friday["name"])
        assertEquals(true, shabbat("2026-12-19T17:18")["value"])
        val after = shabbat("2026-12-19T17:19")
        assertEquals(false, after["value"])
        assertNull(after["until"])
        // A holiday on a weekday: Pesach 5787 in Jerusalem is Thursday 22.4.2027 and ends at 19:51 (19:50:29); the
        // next day is Chol HaMoed.
        val pesach = shabbat("2027-04-22T12:00")
        assertEquals(true, pesach["value"])
        assertEquals("2027-04-22T19:51", pesach["until"])
        assertEquals("צאת החג", pesach["name"])
        assertEquals(false, shabbat("2027-04-23T12:00")["value"])
        // New York's Shabbat on a phone in Israel: candles at 16:12 there (16:12:30) are 23:12 here, and it ends at
        // 17:17 there (17:16:25), 00:17 here.
        assertEquals(false, shabbat("2026-12-18T23:11", "city" to "ניו יורק")["value"])
        val newYork = shabbat("2026-12-18T23:12", "city" to "ניו יורק")
        assertEquals(true, newYork["value"])
        assertEquals("2026-12-20T00:17", newYork["until"])
        assertFalse(ConditionIsShabbat().invoke(mapOf("city" to "אטלנטיס"), at("2026-12-18T12:00")).ok)
    }

    @Test
    fun `after and before the zmanim`() = runTest {
        suspend fun zmanim(now: String, vararg args: Pair<String, Any?>) =
            ConditionZmanim().invoke(mapOf(*args), at(now)).data

        // Jerusalem, Friday 18.12.2026: sunrise at about 06:31, candles at 15:57, sunset at about 16:38.
        val after = zmanim("2026-12-18T17:00", "after" to "sunset")
        assertEquals(true, after["value"])
        assertEquals("אחרי השקיעה", after["text"])
        assertEquals(false, zmanim("2026-12-18T16:00", "after" to "sunset")["value"])
        // The whole night is after sunset, and the morning is not.
        assertEquals(true, zmanim("2026-12-19T02:00", "after" to "sunset")["value"])
        assertEquals(false, zmanim("2026-12-19T08:00", "after" to "sunset")["value"])
        assertEquals(true, zmanim("2026-12-18T12:00", "before" to "sunset")["value"])
        assertEquals(false, zmanim("2026-12-18T02:00", "before" to "sunset")["value"])
        assertEquals("לפני השקיעה", zmanim("2026-12-18T12:00", "before" to "sunset")["text"])
        // A zman of the day holds until midnight, and before it from midnight.
        assertEquals(true, zmanim("2026-12-18T23:59", "after" to "chatzot")["value"])
        assertEquals(false, zmanim("2026-12-19T00:01", "after" to "chatzot")["value"])
        assertEquals(true, zmanim("2026-12-18T00:01", "before" to "sunrise")["value"])
        assertEquals(false, zmanim("2026-12-18T23:00", "before" to "sunrise")["value"])
        // Between the two, across midnight or not.
        val night = arrayOf<Pair<String, Any?>>("after" to "sunset", "before" to "sunrise")
        assertEquals("בין השקיעה לזריחה", zmanim("2026-12-18T17:00", *night)["text"])
        assertEquals(true, zmanim("2026-12-19T05:00", *night)["value"])
        assertEquals(false, zmanim("2026-12-19T12:00", *night)["value"])
        val candles = zmanim("2026-12-18T12:00", "after" to "sunrise", "before" to "candle_lighting")
        assertEquals("בין הזריחה להדלקת הנרות", candles["text"])
        assertEquals(true, candles["value"])
        // Only on a day that has it.
        assertEquals(false, zmanim("2026-12-17T12:00", "before" to "candle_lighting")["value"])
        assertEquals(true, zmanim("2026-12-20T01:00", "after" to "havdalah")["value"])
        assertEquals(false, zmanim("2026-12-20T20:00", "after" to "havdalah")["value"])
        // Tisha B'Av, Thursday 23.7.2026, and Yom Kippur, Monday 21.9.2026, begin on the evening before.
        assertEquals(false, zmanim("2026-07-22T12:00", "after" to "fast_start")["value"])
        assertEquals(true, zmanim("2026-07-22T21:00", "after" to "fast_start")["value"])
        assertEquals(true, zmanim("2026-07-23T12:00", "after" to "fast_start")["value"])
        assertEquals(true, zmanim("2026-09-20T20:00", "after" to "fast_start")["value"])
        assertEquals(false, zmanim("2026-09-22T12:00", "after" to "fast_start")["value"])
    }

    @Test
    fun `dark outside, or light`() = runTest {
        suspend fun light(now: String, light: String) = ConditionZmanim().invoke(mapOf("light" to light), at(now))
        assertEquals(true, light("2026-12-18T20:00", "dark").data["value"])
        assertEquals(true, light("2026-12-19T03:00", "dark").data["value"])
        assertEquals(false, light("2026-12-18T12:00", "dark").data["value"])
        assertEquals("כשחשוך בחוץ", light("2026-12-18T12:00", "dark").data["text"])
        assertEquals(true, light("2026-12-18T12:00", "light").data["value"])
        assertFalse(light("2026-12-18T12:00", "dim").ok)
        assertFalse(ConditionZmanim().invoke(emptyMap(), at("2026-12-18T12:00")).ok)
        assertFalse(ConditionZmanim().invoke(mapOf("after" to "lunch"), at("2026-12-18T12:00")).ok)
    }

    @Test
    fun `a day of the month, a month, and a special day`() = runTest {
        suspend fun date(now: String, vararg args: Pair<String, Any?>) =
            ConditionDate().invoke(mapOf(*args), at("${now}T12:00")).data

        assertEquals(
            mapOf("value" to true, "text" to "ב-15 בדצמבר"),
            date(
                "2026-12-15",
                "day" to 15,
                "month" to "december",
            ),
        )
        assertEquals(
            mapOf("value" to false, "text" to "ב-15 בדצמבר"),
            date(
                "2026-11-15",
                "day" to 15,
                "month" to "december",
            ),
        )
        // 2026-12-11 is the first of Tevet 5787, the second day of Rosh Chodesh, in Chanukah.
        assertEquals(mapOf("value" to true, "text" to "בחודש טבת"), date("2026-12-11", "month" to "tevet"))
        assertEquals(mapOf("value" to true, "text" to "בא׳ בטבת"), date("2026-12-11", "month" to "tevet", "day" to 1))
        assertEquals(true, date("2026-12-11", "kind" to "rosh_chodesh")["value"])
        assertEquals(true, date("2026-12-11", "kind" to "chanukah")["value"])
        assertEquals(false, date("2026-12-13", "kind" to "rosh_chodesh")["value"])
        // The tenth of Tevet, the eve of Pesach 5787, a day of its Chol HaMoed, and the Omer.
        assertEquals(true, date("2026-12-20", "kind" to "fast")["value"])
        assertEquals(true, date("2027-04-21", "kind" to "holiday_eve")["value"])
        assertEquals(false, date("2026-12-18", "kind" to "holiday_eve")["value"])
        assertEquals(true, date("2027-04-25", "kind" to "chol_hamoed")["value"])
        assertEquals(true, date("2027-04-25", "kind" to "omer")["value"])
        // Purim is the 14th of Adar, and in Jerusalem the 15th too. 5787 is a leap year, and either Adar is "אדר".
        assertEquals(true, date("2027-03-23", "kind" to "purim", "city" to "תל אביב")["value"])
        assertEquals(false, date("2027-03-24", "kind" to "purim", "city" to "תל אביב")["value"])
        assertEquals(true, date("2027-03-24", "kind" to "purim")["value"])
        assertEquals(
            listOf(true, true),
            listOf("2027-02-15", "2027-03-15").map {
                date(it, "month" to "adar")["value"]
            },
        )

        assertFalse(ConditionDate().invoke(mapOf("day" to 5), at("2026-12-15T12:00")).ok)
        assertFalse(ConditionDate().invoke(emptyMap(), at("2026-12-15T12:00")).ok)
        assertFalse(ConditionDate().invoke(mapOf("day" to 32, "month" to "may"), at("2026-12-15T12:00")).ok)
        assertFalse(ConditionDate().invoke(mapOf("month" to "smarch"), at("2026-12-15T12:00")).ok)
    }
}

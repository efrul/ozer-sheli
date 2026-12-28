package io.github.efrul.ozersheli.builtins

import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.Scope
import io.github.efrul.ozersheli.engine.Template
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/**
 * Expected values were checked against KosherJava directly (JewishCalendar, HebrewDateFormatter, YomiCalculator and
 * ZmanimCalendar with the same coordinates), not taken from the spec's examples.
 */
class CalendarTest {
    private val wednesday = BuiltinContext(LocalDateTime.of(2026, 12, 16, 14, 0))
    private val dates = HebrewDates()

    @Test
    fun `hebrew dates with gershayim`() {
        assertEquals("ו׳ בטבת תשפ״ז", dates.format(LocalDate.of(2026, 12, 16), withYear = true))
        assertEquals("ו׳ בטבת", dates.format(LocalDate.of(2026, 12, 16), withYear = false))
        assertEquals("ט״ו בטבת", dates.format(LocalDate.of(2026, 12, 25), withYear = false))
        assertEquals("כ״ז בטבת", dates.format(LocalDate.of(2027, 1, 6), withYear = false))
        // 5787 is a leap year: Purim is in Adar II.
        assertEquals("י״ד באדר ב׳ תשפ״ז", dates.format(LocalDate.of(2027, 3, 23), withYear = true))
        assertEquals("ל׳ באב", dates.format(LocalDate.of(2027, 9, 2), withYear = false))
        assertEquals("תשפ״ז", dates.year(5787))
        assertEquals("ט״ז", dates.number(16))
    }

    @Test
    fun `hebcal today`() = runTest {
        val data = HebcalToday().invoke(emptyMap(), wednesday).data
        assertEquals("ו׳ בטבת תשפ״ז", data["hebrew"])
        assertEquals("ו׳ בטבת תשפ״ז", data["text"])
        assertEquals("ויגש", data["parsha"])
        assertNull(data["holiday"])
        assertNull(data["omer"])
        assertEquals("ערכין כ״ט", data["dafYomi"])
        assertEquals("רביעי", data["weekday"])
        assertEquals(6L, data["day"])
        assertEquals(5787L, data["year"])
        assertEquals("טבת", data["month"])
        // On a holiday the text names it.
        val purim = HebcalConvert().invoke(mapOf("date" to "2027-03-23"), wednesday).data
        assertEquals("י״ד באדר ב׳ תשפ״ז, פורים", purim["text"]) // 5787 is a leap year
    }

    @Test
    fun `a day's zmanim are listed in order, with both opinions and the same times as zmanim get`() = runTest {
        val wednesday = LocalDate.of(2026, 12, 16)
        val day = DayZmanim.day(wednesday)
        assertEquals(
            listOf(
                "alot", "misheyakir", "sunrise", "sof_shma", "sof_tefila", "chatzot", "mincha_gedola", "mincha_ketana",
                "plag", "sunset", "tzeit", "tzeit_rt", "chatzot_layla",
            ),
            day.map { it.id },
        )
        assertTrue(day.zipWithNext().all { (a, b) -> !a.first.isAfter(b.first) })
        val tefila = day.single { it.id == "sof_tefila" }
        assertEquals(listOf("מג״א", "גר״א"), tefila.times.map { it.by })
        val given = ZmanimGet().invoke(mapOf("which" to "sof_tefila"), BuiltinContext(wednesday.atTime(5, 0))).data
        assertEquals(given["mga"], tefila.times[0].time.toString())
        assertEquals(given["gra"], tefila.times[1].time.toString())
        assertEquals("16:41", day.single { it.id == "sunset" }.first.toString())
        // A Friday has candle lighting, before sunset.
        val friday = DayZmanim.day(LocalDate.of(2026, 12, 18)).map { it.id }
        assertTrue(friday.indexOf("candle_lighting") in 0 until friday.indexOf("sunset"), "$friday")
    }

    @Test
    fun `a zman beside, of a week, of a holiday, and one that was`() = runTest {
        suspend fun text(vararg args: Pair<String, Any?>): Any? =
            ZmanimGet().invoke(mapOf("which" to "sunset") + args, wednesday).data["text"]
        assertEquals("שקיעה ב-16:41", text())
        assertEquals("חצי שעה לפני השקיעה ב-16:11", text("before" to 1800))
        // It is 14:00, and three hours before the sunset are over.
        assertEquals("3 שעות לפני השקיעה מחר ב-13:42", text("before" to "10800"))
        assertEquals("20 דקות אחרי השקיעה מחרתיים ב-17:02", text("after" to 1200, "date" to "2026-12-18"))
        assertEquals("שקיעה, אתמול ב-16:41 (לפני 21 שעות ו-19 דקות)", text("past" to true))
        assertEquals("זריחה, היום ב-06:28 (לפני 7 שעות ו-32 דקות)", text("which" to "sunrise", "past" to true))
        val week = text("range" to "week").toString()
        assertTrue(week.startsWith("שקיעה: היום 16:41, מחר 16:42, יום שישי 16:42, שבת 16:43, יום ראשון "), week)
        assertEquals(7, week.split(", ").size)
        val shma = text("which" to "sof_shma", "range" to "week").toString()
        assertTrue(shma.startsWith("סוף זמן קריאת שמע לפי המג״א ולפי הגר״א: היום 08:"), shma)
        // Candles do not come every day: "השבוע" is the next ones.
        assertEquals("הדלקת נרות מחרתיים ב-15:57", text("which" to "candle_lighting", "range" to "week"))
    }

    @Test
    fun `the candles of a holy day are lit on its eve`() = runTest {
        suspend fun date(which: String, vararg args: Pair<String, Any?>): Any? =
            ZmanimGet().invoke(mapOf("which" to which) + args, wednesday).data["date"]
        assertEquals("2026-12-18", date("candle_lighting", "date" to "2026-12-19"))
        assertEquals("2026-12-25", date("candle_lighting", "date" to "2026-12-20"))
        assertEquals("2027-03-05", date("candle_lighting", "event" to "vayakhel"))
        assertEquals("2027-03-13", date("havdalah", "event" to "pekudei"))
        assertEquals("2027-10-10", date("candle_lighting", "event" to "yom_kippur"))
        assertEquals("2027-10-01", date("candle_lighting", "event" to "rosh_hashana"))
        assertEquals("2027-04-28", date("sunrise", "event" to "shvii_pesach"))
        assertEquals("2026-12-12", date("havdalah", "past" to true))
    }

    @Test
    fun `the day of a portion, and the holiday that was`() = runTest {
        suspend fun next(vararg args: Pair<String, Any?>) = HebcalNext().invoke(mapOf(*args), wednesday).data
        val noach = next("event" to "noach")
        assertEquals(listOf("פרשת נח", "2027-11-06"), listOf(noach["name"], noach["date"]))
        val gadol = next("event" to "shabbat_hagadol")
        assertEquals(listOf("שבת הגדול", "2027-04-17"), listOf(gadol["name"], gadol["date"]))
        val last = next("event" to "holiday", "back" to true)
        assertEquals(listOf("חנוכה", "2026-12-12", "לפני 4 ימים"), listOf(last["name"], last["date"], last["text"]))
        assertEquals("2026-04-08", next("event" to "pesach", "back" to true)["date"])
        // Every portion of the pack is read within a year, and has its Shabbat.
        for (parsha in Parsha.entries) {
            val date = LocalDate.parse(next("event" to parsha.id)["date"].toString())
            assertEquals(DayOfWeek.SATURDAY, date.dayOfWeek, parsha.id)
        }
    }

    /** KosherJava has these days only when asked for, so they were never found. */
    @Test
    fun `the days from Yom HaShoah to Yom Yerushalayim are found by their names`() = runTest {
        suspend fun date(event: String) = HebcalNext().invoke(mapOf("event" to event), wednesday).data["date"]
        assertEquals("2027-05-04", date("yom_hashoah"))
        assertEquals("2027-05-11", date("yom_hazikaron"))
        assertEquals("2027-05-12", date("יום העצמאות"))
        assertEquals("2027-06-04", date("yom_yerushalayim"))
    }

    @Test
    fun `on the Shabbat of a holiday the reading is the holiday's`() = runTest {
        suspend fun read(date: String) = HebcalConvert().invoke(mapOf("date" to date), wednesday).data["parshaText"]
        assertEquals("וארא", read("2027-01-09"))
        // Chol HaMoed Pesach; the portion itself is read a week later.
        assertEquals("הקריאה של חול המועד פסח. הפרשה הבאה: אחרי מות", read("2027-04-24"))
        assertTrue(read("2027-09-28").toString().startsWith("הקריאה של ראש השנה"), "${read("2027-09-28")}")
    }

    @Test
    fun `the pack lists the portions that there are`() {
        val pack = File("../../skills/core.hebcal/pack.yaml").readLines()
        val ids = pack.drop(pack.indexOf("  parsha:") + 1).takeWhile { it.startsWith("    ") }
            .mapNotNull { Regex("- id: (\\w+)").find(it)?.groupValues?.get(1) }
        assertEquals(Parsha.entries.map { it.id }, ids)
    }

    @Test
    fun `the Hebrew day begins at sunset`() = runTest {
        val wednesday = LocalDate.of(2026, 12, 16)
        // Sunset in Jerusalem, rounded down as zmanim.get gives it.
        val sunset = LocalTime.of(16, 41)
        val given = ZmanimGet().invoke(mapOf("which" to "sunset"), BuiltinContext(wednesday.atTime(8, 0))).data
        assertEquals("16:41", given["time"])
        assertEquals(wednesday, DayZmanim.hebrewDay(wednesday.atTime(sunset.minusMinutes(1))))
        assertEquals(wednesday.plusDays(1), DayZmanim.hebrewDay(wednesday.atTime(sunset)))
        assertEquals(wednesday.atTime(sunset), DayZmanim.nextSunset(wednesday.atTime(8, 30)))
        assertEquals(wednesday.plusDays(1), DayZmanim.nextSunset(wednesday.atTime(sunset))?.toLocalDate())

        suspend fun today(at: LocalDateTime, place: ZmanimPlace = ZmanimPlaces.JERUSALEM) =
            HebcalToday { place }.invoke(emptyMap(), BuiltinContext(at)).data
        val day = today(wednesday.atTime(14, 0))
        assertEquals(false, day["evening"])
        assertNull(day["tonight"])
        val evening = today(wednesday.atTime(20, 0))
        assertEquals(true, evening["evening"])
        assertEquals("ו׳ בטבת תשפ״ז", evening["hebrew"], "the fields stay those of the day's date")
        assertEquals("ז׳ בטבת תשפ״ז", evening["tonight"])
        assertNull(evening["tonightHoliday"])
        assertEquals("ו׳ בטבת תשפ״ז, ומהשקיעה כבר ז׳ בטבת", evening["text"])
        // Hanukkah 5787 begins on Friday evening, 4.12.2026.
        val hanukkah = today(LocalDateTime.of(2026, 12, 4, 18, 0))
        assertEquals("כ״ד בכסלו תשפ״ז, ומהשקיעה כבר כ״ה בכסלו, א׳ חנוכה", hanukkah["text"])
        assertEquals("א׳ חנוכה", hanukkah["tonightHoliday"])
        // Rosh Hashana 5787 begins on Friday evening, 11.9.2026: the new year is named.
        val roshHashana = today(LocalDateTime.of(2026, 9, 11, 20, 0))
        assertEquals(
            "כ״ט באלול תשפ״ו, ערב ראש השנה, ומהשקיעה כבר א׳ בתשרי תשפ״ז, ראש השנה",
            roshHashana["text"],
        )
        // Sunset is the chosen city's, at its own time: 16:35 is after it in New York and before it in Jerusalem.
        assertEquals(true, today(wednesday.atTime(16, 35), ZmanimPlaces.find("ניו יורק")!!)["evening"])
        assertEquals(false, today(wednesday.atTime(16, 35))["evening"])
    }

    @Test
    fun `hebcal today follows the city's calendar and the end of Shabbat`() = runTest {
        suspend fun today(at: LocalDateTime, place: ZmanimPlace = ZmanimPlaces.JERUSALEM) =
            HebcalToday { place }.invoke(emptyMap(), BuiltinContext(at)).data
        // Vayigash is read on 19.12.2026, and Shabbat ends at 17:19 in Jerusalem.
        assertEquals("ויגש", today(LocalDateTime.of(2026, 12, 19, 12, 0))["parsha"])
        assertEquals("ויגש", today(LocalDateTime.of(2026, 12, 19, 17, 0))["parsha"], "after sunset, before havdalah")
        assertEquals("ויחי", today(LocalDateTime.of(2026, 12, 19, 17, 30))["parsha"])
        // The eighth day of Pesach 5787 is kept only abroad.
        val newYork = ZmanimPlaces.find("ניו יורק")!!
        val eighthDay = LocalDateTime.of(2027, 4, 29, 12, 0)
        assertEquals("פסח", today(eighthDay, newYork)["holiday"])
        assertEquals("אסרו חג", today(eighthDay)["holiday"])
    }

    @Test
    fun `holidays, omer and rosh chodesh`() {
        assertEquals("פורים", dates.holiday(LocalDate.of(2027, 3, 23)))
        assertEquals("ל״ג בעומר", dates.holiday(LocalDate.of(2027, 5, 25)))
        assertEquals(33, dates.omer(LocalDate.of(2027, 5, 25)))
        assertEquals("ראש חודש אלול", dates.holiday(LocalDate.of(2027, 9, 2)))
        assertEquals("ויחי", dates.parsha(LocalDate.of(2026, 12, 25)))
        assertEquals("תמורה ה׳", dates.dafYomi(LocalDate.of(2026, 12, 25)))
    }

    @Test
    fun `the Omer count, from the evening`() = runTest {
        suspend fun omer(at: LocalDateTime) = HebcalOmer().invoke(emptyMap(), BuiltinContext(at))

        // 10.5.2027 is the 18th day; after sunset in Jerusalem the 19th is counted.
        val day = omer(LocalDateTime.of(2027, 5, 10, 12, 0)).data
        assertEquals(18L, day["day"])
        assertEquals("היום 18 לעומר, שהם שני שבועות וארבעה ימים", day["text"])
        assertEquals("י״ח בעומר", day["hebrew"])
        assertEquals(false, day["evening"])
        val evening = omer(LocalDateTime.of(2027, 5, 10, 20, 30)).data
        assertEquals(19L, evening["day"])
        assertEquals("הערב סופרים 19 לעומר, שהם שני שבועות וחמישה ימים", evening["text"])
        assertEquals(true, evening["evening"])

        // The count starts on the evening after the first day of Pesach (22.4.2027), and ends before Shavuot.
        assertFalse(omer(LocalDateTime.of(2027, 4, 22, 12, 0)).ok)
        assertEquals("הערב סופרים יום אחד לעומר", omer(LocalDateTime.of(2027, 4, 22, 20, 0)).data["text"])
        assertEquals("היום 3 לעומר", omer(LocalDateTime.of(2027, 4, 25, 12, 0)).data["text"])
        assertEquals("היום 14 לעומר, שהם שני שבועות", omer(LocalDateTime.of(2027, 5, 6, 12, 0)).data["text"])
        assertEquals(49L, omer(LocalDateTime.of(2027, 6, 10, 12, 0)).data["day"])
        assertFalse(omer(LocalDateTime.of(2027, 6, 10, 21, 0)).ok)
        assertFalse(omer(LocalDateTime.of(2026, 12, 16, 12, 0)).ok)
    }

    @Test
    fun `the daf yomi of any date`() = runTest {
        suspend fun daf(date: String) = HebcalConvert().invoke(mapOf("date" to date), wednesday).data["dafYomi"]

        // The 14th cycle began with Berachot 2 on 5.1.2020, and reached Arachin 2 on 19.11.2026.
        assertEquals("ערכין ב׳", daf("2026-11-19"))
        assertEquals("ערכין ל׳", daf("2026-12-17"))
        assertEquals("ערכין ל״א", daf("2026-12-18"))
        assertEquals("תמורה ה׳", daf("2026-12-25"))
    }

    @Test
    fun `hebcal convert and next`() = runTest {
        val converted = HebcalConvert().invoke(mapOf("date" to "2026-12-25"), wednesday).data
        assertEquals("ט״ו בטבת תשפ״ז", converted["hebrew"])
        assertEquals("ט״ו בטבת", converted["short"])
        assertFalse(HebcalConvert().invoke(mapOf("date" to "מחר בערב"), wednesday).ok)

        val shabbat = HebcalNext().invoke(mapOf("event" to "שבת"), wednesday).data
        assertEquals("2026-12-19", shabbat["date"])
        assertEquals(3L, shabbat["daysLeft"])
        assertEquals("עוד 3 ימים", shabbat["text"])
        val purim = HebcalNext().invoke(mapOf("event" to "purim"), wednesday).data
        assertEquals("2027-03-23", purim["date"])
        assertEquals("פורים", purim["name"])
        assertEquals("2027-05-25", HebcalNext().invoke(mapOf("event" to "ל\"ג בעומר"), wednesday).data["date"])
        assertFalse(HebcalNext().invoke(mapOf("event" to "יום הולדת"), wednesday).ok)
        // Asara BeTevet and Tu BiShvat come first, but neither is a festival.
        val holiday = HebcalNext().invoke(mapOf("event" to "החג"), wednesday).data
        assertEquals("2027-03-23", holiday["date"])
        assertEquals("פורים", holiday["name"])
        // Tevet always has 29 days, so Rosh Chodesh Shvat is one day: 1 Shvat, Shabbat 9.1.2027.
        val chodesh = HebcalNext().invoke(mapOf("event" to "rosh_chodesh"), wednesday).data
        assertEquals("2027-01-09", chodesh["date"])
        assertEquals("ראש חודש שבט", chodesh["name"])
    }

    @Test
    fun `hebcal next finds a day of a Hebrew month`() = runTest {
        // 2026-12-16 is ו׳ בטבת תשפ״ז, and 5787 is a leap year.
        val shvat = HebcalNext().invoke(mapOf("event" to "23 shvat"), wednesday).data
        assertEquals("2027-01-31", shvat["date"])
        assertEquals("כ״ג בשבט", shvat["name"])
        assertEquals("עוד 46 ימים", shvat["text"])
        assertEquals("2027-01-31", HebcalNext().invoke(mapOf("event" to "כ״ג בשבט"), wednesday).data["date"])
        assertEquals("2027-01-31", HebcalNext().invoke(mapOf("event" to "כג שבט"), wednesday).data["date"])
        // In a leap year Adar is Adar II, where Purim falls; "אדר א" is the first.
        assertEquals("ז׳ באדר ב׳", HebcalNext().invoke(mapOf("event" to "7 adar"), wednesday).data["name"])
        assertEquals("ז׳ באדר א׳", HebcalNext().invoke(mapOf("event" to "ז׳ באדר א"), wednesday).data["name"])
        // A day that has passed this year is next year's.
        val tevet = HebcalNext().invoke(mapOf("event" to "3 tevet"), wednesday).data
        assertEquals("ג׳ בטבת", tevet["name"])
        assertTrue((tevet["daysLeft"] as Long) > 300)
        // A named event keeps its name: ט״ו בשבט is Tu BiShvat.
        assertEquals("ט״ו בשבט", HebcalNext().invoke(mapOf("event" to "ט״ו בשבט"), wednesday).data["name"])
        assertFalse(HebcalNext().invoke(mapOf("event" to "40 shvat"), wednesday).ok)
        assertFalse(HebcalNext().invoke(mapOf("event" to "יום הולדת"), wednesday).ok)
    }

    @Test
    fun `hebdate filter and fields`() {
        val scope = Scope.of(mapOf("d" to "2026-12-25"), LocalDateTime.of(2026, 12, 16, 14, 0), PureBuiltins.fields())
        val filters = PureBuiltins.filters()
        assertEquals("ט״ו בטבת", Template.parse("{d|hebdate}").render(scope, filters))
        assertEquals("ו׳ בטבת תשפ״ז", Template.parse("{now|hebdate:year}").render(scope, filters))
        assertEquals("ט״ו בטבת תשפ״ז", Template.parse("{d.hebrew}").render(scope, filters))
    }

    @Test
    fun `zmanim in Jerusalem by default`() = runTest {
        suspend fun zman(which: String, vararg more: Pair<String, Any?>, context: BuiltinContext = wednesday) =
            ZmanimGet().invoke(mapOf("which" to which) + more, context)

        // Friday 18.12.2026: the sunset of a plain 16:37:57, candle lighting 40 minutes before it.
        val candles = zman("candle_lighting")
        assertEquals("15:57", candles.data["time"])
        assertEquals("2026-12-18", candles.data["date"])
        assertEquals("הדלקת נרות מחרתיים", candles.data["label"])
        assertEquals("ירושלים", candles.data["city"])
        // Saturday 19.12.2026: 8.5° below the horizon at 17:18:07, rounded up.
        val havdalah = zman("havdalah", "date" to "")
        assertEquals("17:19", havdalah.data["time"])
        assertEquals("צאת השבת", havdalah.data["label"])
        assertEquals("2026-12-19", havdalah.data["date"])
        // From the height of Jerusalem: 06:28:33, rounded up, and 16:42:37, rounded down.
        assertEquals("06:29", zman("sunrise", "date" to "2026-12-18").data["time"])
        assertEquals("16:42", zman("sunset", "date" to "2026-12-18").data["time"])
        assertEquals("זריחה מחר", zman("sunrise", "date" to "2026-12-17").data["label"])
        assertEquals("שקיעה", zman("sunset").data["label"])
        assertFalse(zman("midnight").ok)
    }

    @Test
    fun `every zman, and both opinions for shma and tefila`() = runTest {
        // Before dawn, so that every zman is still ahead today.
        val early = BuiltinContext(LocalDateTime.of(2026, 12, 16, 4, 0))
        suspend fun zman(which: String) = ZmanimGet().invoke(mapOf("which" to which), early).data

        // Wednesday 16.12.2026 in Jerusalem, checked against ComprehensiveZmanimCalendar directly.
        assertEquals("05:15", zman("alot")["time"]) // 16.1°: 05:14:14, rounded up
        assertEquals("05:38", zman("misheyakir")["time"]) // 11.5°: 05:37:09
        val shma = zman("sof_shma")
        assertEquals("08:24", shma["mga"]) // dawn to 16.1° in the evening: 08:24:25, rounded down
        assertEquals("09:03", shma["gra"]) // sunrise to sunset, as on a plain: 09:03:18
        assertEquals("08:24", shma["time"])
        assertEquals("סוף זמן קריאת שמע לפי המג״א: 08:24, ולפי הגר״א: 09:03", shma["text"])
        val tefila = zman("sof_tefila")
        assertEquals("09:27", tefila["mga"]) // 09:27:48
        assertEquals("09:53", tefila["gra"]) // 09:53:44
        // Half an hour after midday (11:34:37), later than 6.5 hours of the Gra (11:59:49) in winter.
        assertEquals("12:05", zman("mincha_gedola")["time"])
        assertEquals("14:32", zman("mincha_ketana")["time"]) // 14:31:06, rounded up
        assertEquals("15:34", zman("plag")["time"]) // 15:34:08, rounded to the nearest minute
        assertEquals("17:54", zman("tzeit_rt")["time"]) // 72 minutes after sunset (16:41:50)
        assertEquals("23:35", zman("chatzot_layla")["time"]) // 23:34:52
        assertEquals("שקיעה ב-16:41", zman("sunset")["text"])
        assertEquals("משיכיר ב-05:38", zman("misheyakir")["text"])
    }

    @Test
    fun `sunrise and sunset are by the height of the place, or as on a plain`() = runTest {
        val wednesday = LocalDate.of(2026, 12, 16)
        fun day(place: ZmanimPlace): Map<String, List<String>> =
            DayZmanim.day(wednesday, place).associate { zman -> zman.id to zman.times.map { it.time.toString() } }
        val high = day(ZmanimPlaces.JERUSALEM)
        val plain = day(ZmanimPlaces.JERUSALEM.copy(byElevation = false))
        // 06:27:21 and 16:41:50 from 754 meters; 06:32:01 and 16:37:11 on a plain.
        assertEquals(listOf("06:28"), high["sunrise"])
        assertEquals(listOf("06:33"), plain["sunrise"])
        assertEquals(listOf("16:41"), high["sunset"])
        assertEquals(listOf("16:37"), plain["sunset"])
        assertEquals(listOf("17:54"), high["tzeit_rt"])
        assertEquals(listOf("17:50"), plain["tzeit_rt"])
        // Nothing else follows the height, and candle lighting does not either.
        val moved = setOf("sunrise", "sunset", "tzeit_rt")
        assertEquals(plain - moved, high - moved)
        val friday = wednesday.plusDays(2)
        assertEquals(LocalTime.of(15, 57), DayZmanim.candleLighting(friday))
        // A height of the user's own: Haifa on the Carmel, 300 meters above the sea.
        val haifa = ZmanimPlaces.find("חיפה")!!
        assertEquals(LocalTime.of(16, 37), DayZmanim.sunset(wednesday, haifa))
        assertEquals(LocalTime.of(16, 38), DayZmanim.sunset(wednesday, haifa.copy(elevation = 300.0)))

        // Another city that a request names has a height of its own, and the user's choice.
        val args = mapOf("which" to "sunset", "city" to "צפת")
        val context = BuiltinContext(wednesday.atTime(8, 0))
        assertEquals("16:38", ZmanimGet().invoke(args, context).data["time"]) // 16:38:02
        val onPlain = ZmanimGet { ZmanimPlaces.JERUSALEM.copy(byElevation = false) }
        assertEquals("16:33", onPlain.invoke(args, context).data["time"]) // 16:33:14
    }

    @Test
    fun `every place on the list has all its zmanim`() {
        // Tiberias, below the sea, had none.
        for (place in ZmanimPlaces.ALL) {
            assertEquals(13, DayZmanim.day(LocalDate.of(2026, 12, 16), place).size, place.name)
        }
        val tiberias = ZmanimPlaces.find("טבריה")!!
        assertTrue(tiberias.elevation < 0)
        // 16:33:31, as at the sea.
        assertEquals(LocalTime.of(16, 33), DayZmanim.sunset(LocalDate.of(2026, 12, 16), tiberias))
    }

    @Test
    fun `without a date, a zman that has passed is tomorrow's`() = runTest {
        suspend fun zman(which: String, at: LocalDateTime) =
            ZmanimGet().invoke(mapOf("which" to which), BuiltinContext(at)).data

        // Asked at 23:00, the latest Shema is tomorrow morning's; asked at 08:00 it is today's.
        val night = zman("sof_shma", LocalDateTime.of(2026, 12, 16, 23, 0))
        assertEquals("2026-12-17", night["date"])
        assertEquals("סוף זמן קריאת שמע מחר", night["label"])
        assertEquals("2026-12-16", zman("sof_shma", LocalDateTime.of(2026, 12, 16, 8, 0))["date"])
        // Between the two opinions the day's times stand: the Gra's is still ahead.
        assertEquals("2026-12-16", zman("sof_shma", LocalDateTime.of(2026, 12, 16, 8, 40))["date"])
        // A date that was said is kept, even when its time has passed.
        val said = ZmanimGet().invoke(
            mapOf("which" to "sunset", "date" to "2026-12-16"),
            BuiltinContext(LocalDateTime.of(2026, 12, 16, 23, 0)),
        ).data
        assertEquals("2026-12-16", said["date"])
    }

    @Test
    fun `fast days start and end`() = runTest {
        suspend fun zman(which: String, at: LocalDate) =
            ZmanimGet().invoke(mapOf("which" to which), BuiltinContext(at.atTime(10, 0))).data

        // Asara B'Tevet, Sunday 20.12.2026: from dawn (05:16:28, down) until 6.45° (17:08:06, up).
        val start = zman("fast_start", LocalDate.of(2026, 12, 16))
        assertEquals("05:16", start["time"])
        assertEquals("2026-12-20", start["date"])
        assertEquals("תחילת צום עשרה בטבת ביום ראשון", start["label"])
        val end = zman("fast_end", LocalDate.of(2026, 12, 20))
        assertEquals("17:09", end["time"])
        assertEquals("סוף צום עשרה בטבת ב-17:09", end["text"])
        // Tisha B'Av, Thursday 12.8.2027: from sunset the evening before, the earlier one, of a plain (19:27:08).
        val av = zman("fast_start", LocalDate.of(2027, 8, 1))
        assertEquals("19:27", av["time"])
        assertEquals("2027-08-11", av["date"])
        assertEquals("19:55", zman("fast_end", LocalDate.of(2027, 8, 12))["time"]) // 19:54:17
        // Yom Kippur, Monday 11.10.2027: candle lighting in Jerusalem (40 minutes) until havdalah (8.5°).
        val kippur = zman("fast_start", LocalDate.of(2027, 10, 5))
        assertEquals("17:33", kippur["time"])
        assertEquals("2027-10-10", kippur["date"])
        assertEquals("כניסת יום כיפור ביום ראשון", kippur["label"])
        val kippurEnd = zman("fast_end", LocalDate.of(2027, 10, 11))
        assertEquals("18:49", kippurEnd["time"])
        assertEquals("צאת יום כיפור", kippurEnd["label"])
    }

    /** From the 10th of Tevet to the Fast of Esther there are months without one. */
    @Test
    fun `the next fast is found also when it is far`() = runTest {
        val now = BuiltinContext(LocalDateTime.of(2026, 12, 28, 10, 0))
        assertEquals("2027-03-22", ZmanimGet().invoke(mapOf("which" to "fast_end"), now).data["date"])
    }

    @Test
    fun `one day's zmanim for the app's surfaces`() {
        val friday = LocalDate.of(2026, 12, 18)
        assertEquals(LocalTime.of(15, 57), DayZmanim.candleLighting(friday))
        assertNull(DayZmanim.candleLighting(friday.minusDays(2)), "no candles on a Wednesday")
        assertEquals(NamedTime("זריחה", friday.atTime(6, 29)), DayZmanim.next(friday.atTime(6, 0)))
        assertEquals(NamedTime("שקיעה", friday.atTime(16, 42)), DayZmanim.next(friday.atTime(16, 0)))
        assertNull(DayZmanim.next(friday.atTime(23, 58)), "nothing left after midnight's zman")
    }

    /** From the trial of 2026-12-25: only sunrise, midday, sunset and nightfall came up in the home screen's chip. */
    @Test
    fun `the next zman goes over all of the day's, by both opinions`() {
        val friday = LocalDate.of(2026, 12, 18)
        val next = generateSequence(DayZmanim.next(friday.atStartOfDay())) { DayZmanim.next(it.at) }.toList()
        assertEquals(
            listOf(
                "עלות השחר", "משיכיר", "זריחה", "סוף שמע מג״א", "סוף שמע גר״א", "סוף תפילה מג״א", "סוף תפילה גר״א",
                "חצות היום", "מנחה גדולה", "מנחה קטנה", "פלג המנחה", "הדלקת נרות", "שקיעה", "צאת הכוכבים",
                "צאת לרבנו תם", "חצות הלילה",
            ),
            next.map { it.name },
        )
        val listed = DayZmanim.day(friday).flatMap { zman -> zman.times.map { it.time } }.sorted()
        assertEquals(listed, next.map { it.at.toLocalTime() })
    }

    @Test
    fun `the next candle lighting and the end of Shabbat`() {
        val friday = LocalDate.of(2026, 12, 18)
        val saturday = friday.plusDays(1)
        val havdalah = NamedTime("צאת השבת", saturday.atTime(17, 19))
        assertEquals(friday.atTime(15, 57), DayZmanim.nextCandleLighting(friday.minusDays(2).atTime(8, 30)))
        assertEquals(friday.atTime(15, 57), DayZmanim.nextCandleLighting(friday.atTime(15, 0)))
        assertEquals(friday.plusWeeks(1), DayZmanim.nextCandleLighting(friday.atTime(16, 0))?.toLocalDate())
        assertNull(DayZmanim.nextCandleLighting(friday.atTime(16, 0), days = 3), "none in the next three days")
        // Shabbat starts at candle lighting and ends at havdalah.
        assertNull(DayZmanim.havdalah(friday.atTime(15, 0)))
        assertEquals(havdalah, DayZmanim.havdalah(friday.atTime(16, 0)))
        assertEquals(havdalah, DayZmanim.havdalah(saturday.atTime(12, 0)))
        assertNull(DayZmanim.havdalah(saturday.atTime(17, 30)))
        assertNull(DayZmanim.havdalah(friday.minusDays(2).atTime(20, 0)))
        // Rosh Hashana 5787 on Saturday and Sunday: from Friday's candles to the end of the second day.
        val roshHashana = DayZmanim.havdalah(LocalDate.of(2026, 9, 11).atTime(19, 0))
        assertEquals("צאת החג", roshHashana?.name)
        assertEquals(LocalDate.of(2026, 9, 13), roshHashana?.at?.toLocalDate())
        assertEquals(roshHashana, DayZmanim.havdalah(LocalDate.of(2026, 9, 12).atTime(19, 0)))
    }

    @Test
    fun `on a holiday that falls on Friday, Shabbat candles are lit before sunset`() = runTest {
        // Shavuot 5787 is on Friday 11.6.2027. Shabbat begins at sunset, so its candles are lit before it, as on any
        // Friday (sunset 19:44:26 less 40 minutes in Jerusalem), and not after nightfall as on a holiday's second night.
        val friday = LocalDate.of(2027, 6, 11)
        assertEquals(LocalTime.of(19, 4), DayZmanim.candleLighting(friday))
        val morning = BuiltinContext(friday.atTime(10, 0))
        val candles = ZmanimGet().invoke(mapOf("which" to "candle_lighting"), morning).data
        assertEquals("19:04", candles["time"])
        assertEquals("2027-06-11", candles["date"])
        // In New York Shavuot is Friday and Shabbat, and Friday's candles are still before sunset (20:27:08 less 18).
        val newYork = ZmanimGet { ZmanimPlaces.find("ניו יורק")!! }
            .invoke(mapOf("which" to "candle_lighting", "date" to "2027-06-11"), morning).data
        assertEquals("20:09", newYork["time"])
    }

    @Test
    fun `on a holiday's second night, candles are lit after nightfall, rounded up`() = runTest {
        // Rosh Hashana 5787's first day is Saturday 12.9.2026: the second night's candles wait for nightfall (8.5°,
        // 19:25:32), so the minute is rounded up, the side on which it is already night.
        assertEquals(LocalTime.of(19, 26), DayZmanim.candleLighting(LocalDate.of(2026, 9, 12)))
        // In New York, the first day of Pesach 5787 is Thursday 22.4.2027 (nightfall 20:25:58).
        val newYork = ZmanimGet { ZmanimPlaces.find("ניו יורק")!! }.invoke(
            mapOf("which" to "candle_lighting", "date" to "2027-04-22"),
            BuiltinContext(LocalDateTime.of(2027, 4, 22, 10, 0)),
        ).data
        assertEquals("20:26", newYork["time"])
    }

    @Test
    fun `a Shabbat of Hanukkah or Rosh Chodesh still ends as a Shabbat`() = runTest {
        // Saturday 5.12.2026 is the first day of Hanukkah 5787.
        val thursday = BuiltinContext(now = LocalDateTime.of(2026, 12, 3, 12, 0))
        val havdalah = ZmanimGet().invoke(mapOf("which" to "havdalah"), thursday).data
        assertEquals("2026-12-05", havdalah["date"])
        assertEquals("צאת השבת", havdalah["label"])
        val sukkot = BuiltinContext(now = LocalDateTime.of(2026, 9, 24, 12, 0))
        assertEquals("צאת החג", ZmanimGet().invoke(mapOf("which" to "havdalah"), sukkot).data["label"])
    }

    @Test
    fun `zmanim in other cities`() = runTest {
        suspend fun zman(which: String, city: String) =
            ZmanimGet().invoke(mapOf("which" to which, "city" to city), wednesday).data
        // Tel Aviv lights 18 minutes before sunset.
        assertEquals("16:21", zman("candle_lighting", "תל אביב")["time"])
        assertEquals("17:20", zman("havdalah", "בתל אביב")["time"])
        assertEquals("tel_aviv", ZmanimPlaces.find("תל-אביב")?.id)
        assertEquals("haifa", ZmanimPlaces.find("לחיפה")?.id)
        assertEquals(30, ZmanimPlaces.find("haifa")?.candleLightingMinutes)
        assertNull(ZmanimPlaces.find("אטלנטיס"))
        val newYork = ZmanimGet { ZmanimPlaces.find("ניו יורק")!! }
            .invoke(mapOf("which" to "candle_lighting"), wednesday).data
        assertEquals("ניו יורק", newYork["city"])
        assertEquals("2026-12-18", newYork["date"])
    }
}

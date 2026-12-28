package io.github.efrul.ozersheli.builtins

import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/** The prayers of the user's synagogues: when each comes, and what is said of it (ADR-0024). */
class MinyanimTest {
    private val zone = ZoneId.of("Asia/Jerusalem")
    private val place = ZmanimPlaces.JERUSALEM
    private val weekdays = (1..5).toSet()

    private fun rule(
        id: Long,
        shul: String,
        prayer: Prayer,
        days: Set<Int> = weekdays,
        time: String? = null,
        zman: String? = null,
        offset: Int = 0,
    ) = MinyanRule(id, shul.length.toLong(), shul, prayer, days, time?.let(LocalTime::parse), zman, offset)

    private val rules = listOf(
        rule(1, "אוהל משה", Prayer.SHACHARIT, time = "06:30"),
        rule(2, "אוהל משה", Prayer.MINCHA, time = "13:15"),
        rule(3, "אוהל משה", Prayer.ARVIT, time = "20:15"),
        rule(4, "בית הכנסת הגדול", Prayer.MINCHA, setOf(1, 2, 3, 4, 5, 6), zman = "sunset", offset = -20),
        rule(5, "בית הכנסת הגדול", Prayer.ARVIT, time = "21:30"),
        rule(6, "בית הכנסת הגדול", Prayer.SHACHARIT, setOf(7), time = "08:30"),
    )
    private val next = MinyanNext({ rules })
    private val trigger = TriggerMinyan({ rules })

    private suspend fun Builtin.at(now: String, vararg args: Pair<String, Any?>): BuiltinResult =
        invoke(mapOf(*args), BuiltinContext(LocalDateTime.parse(now), dryRun = true, zone = zone))

    // Sunday, 20 December 2026: the sun sets in Jerusalem at 16:39.
    private val sunday = "2026-12-20"

    @Test
    fun `the next minyan of all, with those after it on that day`() = runTest {
        val answer = next.at("${sunday}T12:50").data
        assertEquals("13:15", answer["time"])
        assertEquals("mincha", answer["prayer"])
        assertEquals("אוהל משה", answer["shul"])
        assertEquals(4L, answer["count"])
        val text = answer["text"] as String
        assertTrue(
            text.startsWith("המניין הקרוב: מנחה היום ב-13:15, באוהל משה, בעוד 25 דקות. אחר כך: מנחה ב-16:"),
            text,
        )
        assertTrue(text.endsWith("ועוד 1."), text)
        val items = answer["items"] as List<*>
        assertEquals("אוהל משה", (items.first() as Map<*, *>)["title"])
        assertEquals("מנחה · בעוד 25 דקות", (items.first() as Map<*, *>)["detail"])
    }

    @Test
    fun `one prayer of one synagogue is said alone, however its name is said`() = runTest {
        for (said in listOf("הגדול", "בית כנסת הגדול", "15")) {
            val answer = next.at("${sunday}T12:50", "prayer" to "arvit", "shul" to said).data
            assertEquals("ערבית הקרובה: היום ב-21:30, בבית הכנסת הגדול, בעוד 8 שעות ו-40 דקות.", answer["text"], said)
            assertNull(answer["items"])
        }
    }

    @Test
    fun `an hour is of the half of the day that the prayer is in`() = runTest {
        // "איפה יש ערבית אחרי תשע", also when nine was read as the morning's.
        val answer = next.at("${sunday}T12:50", "prayer" to "arvit", "after" to "09:00").data
        assertEquals("21:30", answer["time"])
        assertEquals(LocalTime.of(6, 30), Prayer.SHACHARIT.at(LocalTime.of(18, 30)))
        assertEquals(LocalTime.of(13, 15), Prayer.MINCHA.at(LocalTime.of(1, 15)))
        assertEquals(LocalTime.of(12, 30), Prayer.MINCHA.at(LocalTime.of(12, 30)))
        assertEquals(LocalTime.of(0, 15), Prayer.ARVIT.at(LocalTime.of(0, 15)))
    }

    @Test
    fun `a day that has no more of it gives the next one that has`() = runTest {
        val tomorrow = next.at("${sunday}T22:00").data
        assertEquals(
            "המניין הקרוב: שחרית מחר ב-06:30, באוהל משה.",
            (tomorrow["text"] as String).substringBefore(" אחר"),
        )
        val shabbat = next.at("${sunday}T22:00", "prayer" to "shacharit", "shul" to "הגדול").data
        assertEquals("2026-12-26", shabbat["date"])
        val asked = next.at("${sunday}T12:00", "prayer" to "mincha", "date" to "2026-12-25").data
        assertEquals("2026-12-25", asked["date"])
        assertEquals("הגדול", ShulNames.bare(asked["shul"] as String))
        assertEquals(1L, asked["count"])
    }

    @Test
    fun `a holiday is as Shabbat and its eve as Friday`() {
        // Pesach 5787: Thursday 22 April 2027, so its eve is a Wednesday; then Friday is Chol HaMoed in Israel.
        assertEquals(6, MinyanTimes.dayOf(LocalDate.parse("2027-04-21"), place))
        assertEquals(7, MinyanTimes.dayOf(LocalDate.parse("2027-04-22"), place))
        assertEquals(6, MinyanTimes.dayOf(LocalDate.parse("2027-04-23"), place))
        assertEquals(1, MinyanTimes.dayOf(LocalDate.parse("2027-04-25"), place))
        // A minor holiday and a fast are what they are.
        assertEquals(1, MinyanTimes.dayOf(LocalDate.parse("2026-12-20"), place))
    }

    @Test
    fun `a zman moves with the day, a clock of another place does not`() {
        val mincha = listOf(rules[3])
        val winter = MinyanTimes.on(LocalDate.parse("2026-12-20"), mincha, place, zone).single()
        val summer = MinyanTimes.on(LocalDate.parse("2027-06-20"), mincha, place, zone).single()
        assertTrue(winter.time < LocalTime.of(16, 30) && summer.time > LocalTime.of(19, 0), "$winter $summer")
        assertEquals("20 דקות לפני השקיעה", mincha.single().timeText)
        assertEquals("ב-13:15", rules[1].timeText)
        assertEquals("בימי חול", rules[1].daysText)
        // A day without the zman has no such prayer.
        val candles = listOf(rule(9, "אוהל משה", Prayer.MINCHA, emptySet(), zman = "candle_lighting", offset = 10))
        assertTrue(MinyanTimes.on(LocalDate.parse("2026-12-20"), candles, place, zone).isEmpty())
        assertEquals(1, MinyanTimes.on(LocalDate.parse("2026-12-25"), candles, place, zone).size)
    }

    @Test
    fun `an evening prayer after midnight is of the evening before`() {
        val late = listOf(rule(1, "אוהל משה", Prayer.ARVIT, time = "00:30"))
        fun after(now: String) =
            MinyanTimes.after(LocalDateTime.parse(now).atZone(zone), late, place).first().at.toLocalDateTime()
        // Thursday's, and after Shabbat Sunday's.
        assertEquals(LocalDateTime.parse("2027-01-01T00:30"), after("2026-12-31T20:00"))
        assertEquals(LocalDateTime.parse("2027-01-04T00:30"), after("2027-01-02T20:00"))
    }

    /** For another app that is asked in its place: the hours that were meant, and a name and not the id of a synagogue. */
    @Test
    fun `with nothing to say it says what was wanted`() = runTest {
        val none = next.at(
            "${sunday}T12:00",
            "prayer" to "arvit",
            "after" to "11:00",
            "shul" to rules.first().shulId.toString(),
        ).data
        assertEquals(0L, none["count"])
        assertEquals("23:00", none["after"])
        assertEquals(null, none["until"])
        assertEquals("אוהל משה", none["wanted"])
        assertEquals("היכל דוד", next.at("${sunday}T12:00", "shul" to "היכל דוד").data["wanted"])
    }

    /** One that was saved with no prayers is in the packs' list, and its id must not go to the other app as its name. */
    @Test
    fun `a synagogue with no prayers is told by its name`() = runTest {
        val saved = object : Minyanim {
            override suspend fun all() = rules
            override suspend fun name(id: String) = "גבעת האלון".takeIf { id == "99" }
        }
        val none = MinyanNext(saved) { place }.at("${sunday}T12:00", "shul" to "99").data
        assertEquals("גבעת האלון" to "בגבעת האלון לא שמורות תפילות.", none["wanted"] to none["text"])
    }

    @Test
    fun `with nothing to say it says why`() = runTest {
        suspend fun none(vararg args: Pair<String, Any?>) = next.at("${sunday}T12:00", *args).data
            .also { assertEquals(0L, it["count"]) }["text"]
        assertEquals("בהיכל דוד לא שמורות תפילות.", none("shul" to "היכל דוד"))
        assertEquals("לא מצאתי ערבית אחרי 23:00.", none("prayer" to "arvit", "after" to "23:00"))
        val saved = MinyanNext({ rules.filter { it.prayer == Prayer.ARVIT } })
        val answer = saved.at("${sunday}T12:00", "prayer" to "mincha", "shul" to "אוהל משה")
        assertEquals("לא שמורה תפילת מנחה באוהל משה.", answer.data["text"])
        assertTrue(
            (
                MinyanNext({
                    emptyList()
                }).at("${sunday}T12:00").data["text"] as String
                ).startsWith("עוד לא שמורים"),
        )
        assertFalse(next.at("${sunday}T12:00", "prayer" to "musaf").ok)
    }

    @Test
    fun `a reminder before it skips a prayer that is too near`() = runTest {
        val answer = next.at("${sunday}T13:05", "shul" to "אוהל משה", "before" to 900).data
        assertEquals("20:15", answer["time"])
        assertEquals("2026-12-20T20:00", answer["remindAt"])
        assertEquals("כיוונתי השכמה: היום ב-20:00, רבע שעה לפני ערבית באוהל משה.", answer["wakeText"])
    }

    @Test
    fun `a reminder of days or of many hours before comes at its time`() {
        val now = LocalDateTime.parse("2026-12-28T10:00").atZone(zone)
        val days = listOf(rules[0].copy(remindBefore = 2880))
        val next = checkNotNull(MinyanTimes.nextReminder(now, days, place))
        assertEquals(LocalDateTime.parse("2026-12-29T06:30"), next.at.toLocalDateTime())
        assertEquals(listOf(next), MinyanTimes.reminders(now, next.at, days, place))
        // Ten hours before the prayer of tomorrow morning is before a quarter of an hour before tonight's.
        val hours = listOf(rules[0].copy(remindBefore = 600), rules[4].copy(remindBefore = 15))
        assertEquals(LocalTime.of(20, 30), MinyanTimes.nextReminder(now, hours, place)?.at?.toLocalTime())
    }

    @Test
    fun `the trigger fires before every prayer it waits for`() = runTest {
        val first = trigger.at("${sunday}T12:50", "prayer" to "mincha", "shul" to "אוהל משה", "before" to 900)
        assertEquals("רבע שעה לפני מנחה באוהל משה", first.data["text"])
        assertEquals("2026-12-20T13:00", first.data["next"])
        assertEquals("13:15", first.data["time"])
        // Asked when it fired, it is tomorrow's.
        val second = trigger.at("${sunday}T13:00", "prayer" to "mincha", "shul" to "אוהל משה", "before" to 900)
        assertEquals("2026-12-21T13:00", second.data["next"])
        assertEquals("בשעה של מניין", trigger.at("${sunday}T12:50").data["text"])
        assertFalse(TriggerMinyan({ emptyList() }).at("${sunday}T12:50").ok)
    }

    @Test
    fun `the days of the trigger count a holiday as a Shabbat`() = runTest {
        // Pesach 5787 begins on the evening of Wednesday, 21 April 2027; its first day is a Thursday.
        val args = arrayOf<Pair<String, Any?>>("prayer" to "shacharit", "before" to 600)
        val weekday = trigger.at("2027-04-21T20:00", *args, "days" to "1,2,3,4,5").data
        assertEquals("2027-04-25T06:20", weekday["next"])
        assertEquals("בימי חול, 10 דקות לפני שחרית", weekday["text"])
        assertEquals("2027-04-22T08:20", trigger.at("2027-04-21T20:00", *args, "days" to "7").data["next"])
    }

    @Test
    fun `a name is said after ב as it is spoken`() {
        assertEquals("באוהל משה", ShulNames.at("אוהל משה"))
        assertEquals("בבית הכנסת הגדול", ShulNames.at("הגדול"))
        assertEquals("במניין המרכזי", ShulNames.at("המניין המרכזי"))
        assertEquals("ב-Chabad", ShulNames.at("Chabad"))
        assertEquals("אוהל משה", ShulNames.bare("בית הכנסת אוהל משה"))
        assertEquals("בית הכנסת אוהל משה", ShulNames.place("אוהל משה"))
        assertEquals("המניין המרכזי", ShulNames.place("המניין המרכזי"))
    }

    // One in each of two neighborhoods, about 400 meters and 1.7 kilometers from [here], and one that is far away.
    private val here = arrayOf<Pair<String, Any?>>("lat" to "31.7800", "lon" to "35.2000")
    private val placed = rules.map {
        if (it.shul == "אוהל משה") {
            it.copy(area = "גבעת הזית", position = ShulPosition(31.7950, 35.2000))
        } else {
            it.copy(area = "הרובע הצפוני", position = ShulPosition(31.7836, 35.2000))
        }
    } + rule(7, "היכל שלום", Prayer.MINCHA, time = "12:55").copy(position = ShulPosition(32.8, 35.0))

    @Test
    fun `the times of a synagogue are as they were saved`() = runTest {
        val times = MinyanimTimes { rules.map { it.copy(note = "פרטי") } }
        val one = times.at("${sunday}T12:50", "shul" to "אוהל משה").data
        assertEquals(
            "זמני התפילות באוהל משה:\nשחרית: בימי חול ב-06:30\nמנחה: בימי חול ב-13:15\nערבית: בימי חול ב-20:15",
            one["text"],
        )
        assertEquals(3L, one["count"])
        val all = times.at("${sunday}T12:50").data["text"] as String
        assertEquals(2, all.split("\n\n").size, all)
        assertTrue("מנחה: כל יום חוץ משבת 20 דקות לפני השקיעה" in all, all)
        assertEquals(0L, times.at("${sunday}T12:50", "shul" to "היכל שלום").data["count"])
        assertEquals(0L, MinyanimTimes { emptyList() }.at("${sunday}T12:50").data["count"])
    }

    @Test
    fun `the last one of the day`() = runTest {
        val answer = next.at("${sunday}T12:50", "prayer" to "arvit", "last" to "true").data
        assertEquals("ערבית האחרונה: היום ב-21:30, בבית הכנסת הגדול, בעוד 8 שעות ו-40 דקות.", answer["text"])
        assertEquals("21:30", answer["time"])
        assertEquals(1L, answer["count"])
        val all = next.at("${sunday}T12:50", "last" to "true").data["text"] as String
        assertTrue(all.startsWith("המניין האחרון: ערבית היום ב-21:30"), all)
    }

    @Test
    fun `a neighborhood is all the synagogues in it`() = runTest {
        val near = MinyanNext({ placed })
        val answer = near.at("${sunday}T12:50", "prayer" to "mincha", "shul" to "גבעת הזית").data
        assertEquals("מנחה הקרובה בגבעת הזית: היום ב-13:15, באוהל משה, בעוד 25 דקות.", answer["text"])
        val other = near.at("${sunday}T17:00", "shul" to "הרובע הצפוני").data["text"] as String
        assertTrue(other.startsWith("המניין הקרוב ברובע הצפוני: ערבית היום ב-21:30, בבית הכנסת הגדול"), other)
        val every = TriggerMinyan({ placed }).at("${sunday}T12:50", "prayer" to "mincha", "shul" to "גבעת הזית")
        assertEquals("בשעה של מנחה בגבעת הזית", every.data["text"])
    }

    @Test
    fun `near the phone it is the next one of each, the nearest first`() = runTest {
        val near = MinyanNext({ placed })
        val answer = near.at("${sunday}T12:50", "prayer" to "mincha", *here).data
        assertEquals("בית הכנסת הגדול", answer["shul"])
        assertEquals(400L, answer["meters"])
        assertEquals(2L, answer["count"])
        assertEquals(
            "הכי קרוב: מנחה בבית הכנסת הגדול, 400 מטר מכאן, היום ב-16:23, בעוד 3 שעות ו-33 דקות. " +
                "עוד: באוהל משה ב-13:15 (1.7 ק״מ).",
            answer["text"],
        )
    }

    @Test
    fun `without a place, or with none that is near, it says so`() = runTest {
        assertEquals("position", next.at("${sunday}T12:50", *here).data["none"])
        val far = MinyanNext({
            placed
        }).at("${sunday}T12:50", "prayer" to "mincha", "lat" to 29.55, "lon" to 34.95).data
        assertEquals("near", far["none"])
        assertEquals("בבתי הכנסת ששמרתם אין מנחה קרובה לכאן.", far["text"])
    }
}

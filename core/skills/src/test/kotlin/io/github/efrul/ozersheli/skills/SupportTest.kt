package io.github.efrul.ozersheli.skills

import io.github.efrul.ozersheli.nlu.SaidCalendar
import io.github.efrul.ozersheli.nlu.SlotType
import io.github.efrul.ozersheli.nlu.SlotValue
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

class SentenceSyntaxTest {
    @Test
    fun `collects references`() {
        val a = SentenceSyntax.analyze("~set_alarm <alarm_word> [ל|ב]{time} (מחר|היום) [{label}]")
        assertEquals(listOf("time", "label"), a.slots)
        assertEquals(listOf("set_alarm"), a.verbs)
        assertEquals(listOf("alarm_word"), a.rules)
        assertTrue(a.errors.isEmpty(), a.errors.toString())
        assertNull(a.minimalPathSlots)
    }

    @Test
    fun `reads the mark of what must be said`() {
        val a = SentenceSyntax.analyze("~open {work!} {place} (ב|עם) <library!>")
        assertEquals(listOf("work", "place"), a.slots)
        assertEquals(listOf("library"), a.rules)
        assertTrue(a.errors.isEmpty(), a.errors.toString())
        assertTrue(a.mustBeSaid)
        assertFalse(SentenceSyntax.analyze("~open {work} {place} <library>").mustBeSaid)
        assertTrue(SentenceSyntax.analyze("~open {!}").errors.isNotEmpty())
        assertTrue(SentenceSyntax.analyze("~open {work!!}").errors.isNotEmpty())
    }

    @Test
    fun `reports unbalanced groups and bad names`() {
        assertTrue(SentenceSyntax.analyze("(תגיד שלום").errors.isNotEmpty())
        assertTrue(SentenceSyntax.analyze("תגיד שלום]").errors.isNotEmpty())
        assertTrue(SentenceSyntax.analyze("(תגיד] שלום").errors.isNotEmpty())
        assertTrue(SentenceSyntax.analyze("תגיד {1x}").errors.isNotEmpty())
        assertTrue(SentenceSyntax.analyze("תגיד {text").errors.isNotEmpty())
        assertTrue(SentenceSyntax.analyze("~ שלום").errors.isNotEmpty())
        assertTrue(SentenceSyntax.analyze("<rule שלום").errors.isNotEmpty())
        assertTrue(SentenceSyntax.analyze("תגיד שלום}").errors.isNotEmpty())
    }

    @Test
    fun `finds ways through the template without literal words`() {
        assertEquals(listOf("text"), SentenceSyntax.analyze("[תגיד] {text}").minimalPathSlots)
        assertEquals(emptyList<String>(), SentenceSyntax.analyze("[תגיד]").minimalPathSlots)
        assertEquals(listOf("a", "b"), SentenceSyntax.analyze("{a} [ו]{b}").minimalPathSlots)
        assertNull(SentenceSyntax.analyze("תגיד {text}").minimalPathSlots)
        assertNull(SentenceSyntax.analyze("(תגיד|תאמר) {text}").minimalPathSlots)
    }

    @Test
    fun `warns about top level alternatives and empty groups`() {
        assertTrue(SentenceSyntax.analyze("תגיד | תאמר").warnings.isNotEmpty())
        assertTrue(SentenceSyntax.analyze("תגיד () שלום").warnings.isNotEmpty())
    }
}

class VersionsTest {
    @Test
    fun `semver order`() {
        val versions =
            listOf(
                "1.0.0-alpha", "1.0.0-alpha.1", "1.0.0-alpha.beta", "1.0.0-beta", "1.0.0-beta.2", "1.0.0-beta.11",
                "1.0.0-rc.1", "1.0.0", "1.0.1", "1.1.0", "2.0.0",
            )
        val parsed = versions.map { SemVer.parse(it)!! }
        assertEquals(parsed, parsed.shuffled(java.util.Random(7)).sorted())
        assertEquals("1.2.3-beta.1+build.5", SemVer.parse("1.2.3-beta.1+build.5").toString())
        assertNull(SemVer.parse("1.0"))
        assertNull(SemVer.parse("01.0.0"))
    }

    @Test
    fun `ranges`() {
        val range = VersionRange.parse(">=0.2.0 <1.0.0")!!
        assertTrue(SemVer.parse("0.2.0")!! in range)
        assertTrue(SemVer.parse("0.9.9")!! in range)
        assertFalse(SemVer.parse("1.0.0")!! in range)
        assertFalse(SemVer.parse("0.1.9")!! in range)
        assertTrue(SemVer.parse("5.0.0")!! in VersionRange.parse("*")!!)
        assertTrue(SemVer.parse("1.2.3")!! in VersionRange.parse("1.2.3")!!)
        assertTrue(SemVer.parse("1.2.3")!! in VersionRange.parse(">= 1.0.0")!!)
        assertNull(VersionRange.parse("newest"))
        assertNull(VersionRange.parse(""))
    }

    @Test
    fun `the oldest release a range admits`() {
        fun lowest(range: String) = VersionRange.parse(range)!!.lowestRelease()?.toString()
        assertEquals("0.1.0", lowest(">=0.1.0"))
        assertEquals("0.2.0", lowest(">=0.1.0 >=0.2.0 <1.0.0"))
        assertEquals("0.0.0", lowest("*"))
        assertEquals("0.0.0", lowest("<0.3.0"))
        assertEquals("0.1.1", lowest(">0.1.0"))
        assertEquals("1.2.3", lowest("1.2.3"))
        // Apps count as their release version, so 0.2.0-beta.1 is an app 0.2.0.
        assertEquals("0.2.0", lowest(">=0.2.0-beta.1"))
        assertEquals("0.2.0", lowest(">0.2.0-beta.1"))
        assertNull(lowest("=0.2.0-beta.1"), "no release is 0.2.0-beta.1")
        assertNull(lowest(">=0.3.0 <0.2.0"), "an empty range")
    }

    @Test
    fun `pre-release engines satisfy their release`() {
        val alpha = SemVer.parse("0.1.0-alpha.1")!!
        assertTrue(EngineVersion.isCompatible(VersionRange.parse(">=0.1.0")!!, alpha))
        assertFalse(EngineVersion.isCompatible(VersionRange.parse(">=0.2.0")!!, alpha))
    }

    @Test
    fun `engine version comes from the VERSION file`() {
        assertNotNull(SemVer.parse(EngineVersion.current))
        assertTrue(EngineVersion.current != "0.0.0", "engine.properties was not generated")
    }
}

class CategoriesTest {
    @Test
    fun `tree from the categories file`() {
        val tree = TestEnv.categories
        assertEquals(listOf("tools", "time", "communication", "productivity"), tree.roots.map { it.id })
        assertEquals("time", tree.parent("time/alarms")!!.id)
        assertEquals(listOf("time/alarms"), tree.children("time").map { it.id })
        assertEquals(listOf("time/alarms", "time"), tree.lineage("time/alarms").map { it.id })
        assertEquals("alarm", tree["time/alarms"]!!.icon)
        assertEquals("Alarms", tree["time/alarms"]!!.en)
        assertTrue(tree.isWithin("time/alarms", "time"))
        assertFalse(tree.isWithin("timers", "time"))
        assertEquals(1, tree["time/alarms"]!!.depth)
    }

    @Test
    fun `problems in the categories file`() {
        val text =
            """
            format: ozer-categories/1
            categories:
              - { id: a, he: "א" }
              - { id: a, he: "א" }
              - { id: b/c, he: "ב", icon: Bad-Icon }
            """.trimIndent()
        val parsed = CategoriesLoader.parse(text)
        val messages = parsed.issues.map { it.rule to it.message }
        assertTrue(
            messages.any {
                it.first == "category" && it.second.contains("duplicate category 'a'")
            },
            messages.toString(),
        )
        assertTrue(
            messages.any {
                it.first == "category" && it.second.contains("has no parent 'b'")
            },
            messages.toString(),
        )
        assertTrue(messages.any { it.first == "schema" }, messages.toString())
    }
}

class ParamValuesTest {
    private val now = LocalDateTime.of(2026, 12, 16, 18, 0)

    @Test
    fun `slot values become plan arguments`() {
        assertEquals(JsonPrimitive("07:30"), ParamValues.toJson(SlotValue.Time(LocalTime.of(7, 30), "שבע וחצי")))
        val eight = SlotValue.Time(LocalTime.of(8, 0), "לשמונה", other = LocalTime.of(20, 0))
        assertEquals(JsonPrimitive("08:00/20:00"), ParamValues.toJson(eight))
        assertEquals(listOf(LocalTime.of(8, 0), LocalTime.of(20, 0)), ParamValues.parseTimes("08:00/20:00"))
        assertEquals(LocalTime.of(8, 0), ParamValues.parseTime("08:00/20:00"))
        assertEquals(null, ParamValues.parseTime("08:00/"))
        assertEquals(JsonPrimitive("2026-12-17"), ParamValues.toJson(SlotValue.Date(LocalDate.of(2026, 12, 17), "מחר")))
        assertEquals(
            JsonPrimitive("2026-12-17T08:00"),
            ParamValues.toJson(SlotValue.DateTime(LocalDateTime.of(2026, 12, 17, 8, 0), "מחר בשמונה")),
        )
        assertEquals(JsonPrimitive(600L), ParamValues.toJson(SlotValue.Duration(600, "עשר דקות")))
        assertEquals(JsonPrimitive(3L), ParamValues.toJson(SlotValue.Number(3.0, "שלוש")))
        assertEquals(JsonPrimitive(2.5), ParamValues.toJson(SlotValue.Number(2.5, "שתיים וחצי")))
        assertEquals(
            JsonArray(listOf(JsonPrimitive(1), JsonPrimitive(6))),
            ParamValues.toJson(SlotValue.Weekdays(setOf(DayOfWeek.FRIDAY, DayOfWeek.SUNDAY), "ראשון ושישי")),
        )
        assertEquals(
            buildJsonObject {
                put("query", "אמא")
            },
            ParamValues.toJson(SlotValue.Entity(SlotType.CONTACT, "אמא")),
        )
        assertEquals(JsonPrimitive("wifi"), ParamValues.toJson(SlotValue.Enum("wifi", "וויפי")))
    }

    @Test
    fun `a date as it was said is a day alone, with the calendar it was said by`() {
        val fast = LocalDateTime.of(2027, 7, 22, 9, 0)
        fun json(day: Boolean, calendar: SaidCalendar?) =
            (ParamValues.toJson(SlotValue.DateTime(fast, "x", day, calendar)) as JsonPrimitive).content
        assertEquals("2027-07-22[u-ca=hebrew]", json(true, SaidCalendar.HEBREW))
        assertEquals("2027-07-22T09:00[u-ca=gregory]", json(false, SaidCalendar.GREGORIAN))
        assertEquals("2027-07-22", json(true, null))

        assertEquals(SaidCalendar.HEBREW, ParamValues.calendarOf("2027-07-22[u-ca=hebrew]"))
        assertEquals(null, ParamValues.calendarOf("2027-07-22"))
        assertEquals(LocalDate.of(2027, 7, 22), ParamValues.parseDate("2027-07-22[u-ca=hebrew]", now))
        assertEquals(fast, ParamValues.parseDateTime("2027-07-22T09:00[u-ca=gregory]", now))

        // An example writes the day alone; it is not that day at nine.
        fun matches(expected: String, actual: String) =
            ParamValues.matches(JsonPrimitive(expected), JsonPrimitive(actual), ParamType.DATETIME, now)
        assertTrue(matches("2027-07-22", "2027-07-22[u-ca=hebrew]"))
        assertTrue(matches("2027-07-22T09:00", "2027-07-22T09:00[u-ca=gregory]"))
        assertFalse(matches("2027-07-22T09:00", "2027-07-22[u-ca=hebrew]"))
        assertFalse(matches("2027-07-23", "2027-07-22"))
    }

    @Test
    fun `expected values match recognized values`() {
        assertTrue(ParamValues.matches(JsonPrimitive("7:00"), JsonPrimitive("07:00"), ParamType.TIME, now))
        assertTrue(
            ParamValues.matches(JsonPrimitive("+PT15M"), JsonPrimitive("2026-12-16T18:15"), ParamType.DATETIME, now),
        )
        assertTrue(ParamValues.matches(JsonPrimitive("+P1D"), JsonPrimitive("2026-12-17"), ParamType.DATE, now))
        assertTrue(ParamValues.matches(JsonPrimitive("PT10M"), JsonPrimitive(600), ParamType.DURATION, now))
        assertTrue(ParamValues.matches(JsonPrimitive(600), JsonPrimitive("PT10M"), ParamType.DURATION, now))
        assertTrue(
            ParamValues.matches(
                JsonPrimitive("אמא"),
                buildJsonObject {
                    put("query", "אמא")
                },
                ParamType.CONTACT,
                now,
            ),
        )
        assertTrue(ParamValues.matches(JsonPrimitive("לקנות חלב"), JsonPrimitive("לקנות חלב."), ParamType.TEXT, now))
        assertTrue(ParamValues.matches(JsonPrimitive("שלום"), JsonPrimitive("שָׁלוֹם"), ParamType.TEXT, now))
        assertTrue(ParamValues.matches(JsonPrimitive(20), JsonPrimitive(20.0), ParamType.PERCENT, now))
        assertTrue(
            ParamValues.matches(
                JsonArray(listOf(JsonPrimitive(6), JsonPrimitive(1))),
                JsonArray(listOf(JsonPrimitive(1), JsonPrimitive(6))),
                ParamType.WEEKDAYS,
                now,
            ),
        )
        assertFalse(ParamValues.matches(JsonPrimitive("08:00"), JsonPrimitive("20:00"), ParamType.TIME, now))
        assertFalse(ParamValues.matches(JsonPrimitive("לקנות חלב"), null, ParamType.TEXT, now))
        assertFalse(ParamValues.matches(JsonPrimitive(true), JsonPrimitive(false), ParamType.BOOLEAN, now))
    }

    @Test
    fun `weekday numbers start on Sunday`() {
        assertEquals(1, ParamValues.weekdayNumber(DayOfWeek.SUNDAY))
        assertEquals(7, ParamValues.weekdayNumber(DayOfWeek.SATURDAY))
        assertEquals(DayOfWeek.FRIDAY, ParamValues.weekdayOf(6))
        assertEquals(DayOfWeek.SUNDAY, ParamValues.weekdayOf(1))
    }

    @Test
    fun `durations`() {
        assertEquals(600L, ParamValues.parseDurationSeconds(JsonPrimitive("PT10M")))
        assertEquals(-300L, ParamValues.parseDurationSeconds(JsonPrimitive("-PT5M")))
        assertEquals(86_400L, ParamValues.parseDurationSeconds(JsonPrimitive("P1D")))
        assertEquals(90L, ParamValues.parseDurationSeconds(JsonPrimitive(90)))
        assertNull(ParamValues.parseDurationSeconds(JsonPrimitive("soon")))
    }
}

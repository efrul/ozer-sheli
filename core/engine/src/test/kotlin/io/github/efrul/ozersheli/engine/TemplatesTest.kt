package io.github.efrul.ozersheli.engine

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.ZoneId

class TemplatesTest {
    private val scope = Scope.of(
        mapOf(
            "text" to "לקנות חלב",
            "when" to "2026-12-17T08:00",
            "time" to "07:30",
            "duration" to 600L,
            "contact" to EntityValue("אמא"),
            "destination" to EntityValue("דיזנגוף סנטר"),
            "phone" to "+972 50-123-4567",
            "c" to mapOf("found" to true, "name" to "אמא", "phone" to "050-1234567"),
            "result" to mapOf("summary" to "", "count" to 3L),
            "empty" to null,
        ),
        EngineFixtures.NOW,
    )

    private fun render(text: String) = Template.parse(text).render(scope)

    private fun value(text: String) = Template.parse(text).evaluate(scope)

    @Test
    fun `placeholders render as text`() {
        assertEquals("רשמתי: לקנות חלב", render("רשמתי: {text}"))
        assertEquals("פתחתי חיוג לאמא.", render("פתחתי חיוג ל{contact}."))
        assertEquals("אמא / אמא / 050-1234567", render("{contact.query} / {c.name} / {c.phone}"))
        assertEquals("972501234567 0501234567", render("{c.intl} {c.phoneDigits}"))
        assertEquals("7 30 07:30", render("{time.hour} {time.minute} {time.hm}"))
        assertEquals("", render("{missing.field}{empty}"))
        assertEquals("{literal} }", render("{{literal}} }}"))
    }

    @Test
    fun `a text that the app puts into a plan says itself, braces and all`() {
        val text = "{text} {{x}} }{ 100%"
        assertEquals(text, render(Template.literal(text)))
        assertEquals(text, Template.plain(Template.literal(text)))
        assertEquals("", Template.plain(""))
        assertNull(Template.plain("רשמתי: {text}"))
        assertNull(Template.plain("{broken"))
    }

    @Test
    fun `a complete render needs a value for every placeholder`() {
        fun complete(text: String) = Template.parse(text).renderComplete(scope, prose = true)
        assertEquals("להתקשר לאמא", complete("להתקשר ל-{contact}"))
        assertNull(complete("{text} {empty}"))
        assertNull(complete("{text}{result.summary}"))
        assertNull(complete("{missing.field}"))
        assertEquals("לקנות חלב -", complete("{text} {empty|default:-}"))
        assertEquals("בלי מצייני מקום", complete("בלי מצייני מקום"))
    }

    @Test
    fun `day is the day alone, relative to now`() {
        // EngineFixtures.NOW is Wednesday 16 December 2026.
        fun day(value: Any?) = Template.parse("{d|day}").render(Scope.of(mapOf("d" to value), EngineFixtures.NOW))
        assertEquals("מחר", render("{when|day}"))
        assertEquals("היום", day("2026-12-16T20:00"))
        assertEquals("מחרתיים", day(LocalDate.of(2026, 12, 18)))
        assertEquals("בשבת", day("2026-12-19"))
        assertEquals("ביום שני", day("2026-12-21T07:00"))
        assertEquals("ב-28 בדצמבר", day("2026-12-28T08:00"))
        assertEquals("לא תאריך", day("לא תאריך"))
    }

    @Test
    fun `in replies a maqaf after a prefix letter stays only before digits`() {
        fun prose(text: String, vararg values: Pair<String, Any?>) =
            Template.parse(text).render(Scope.of(mapOf(*values), EngineFixtures.NOW), prose = true)
        assertEquals("הפעלתי טיימר לרבע שעה", prose("הפעלתי טיימר ל-{d}", "d" to "רבע שעה"))
        assertEquals("הפעלתי טיימר ל-10 דקות", prose("הפעלתי טיימר ל-{d}", "d" to "10 דקות"))
        val mixed = prose("וב-{a}, ב-{b}, ל-{c}", "a" to "רבע שעה", "b" to "08:00", "c" to "WiFi")
        assertEquals("וברבע שעה, ב-08:00, ל-WiFi", mixed)
        // Only a prefix written as a word of its own: a hyphen inside a word or a range stays.
        assertEquals("קו-רבע, 5-שש", prose("קו-{a}, 5-{b}", "a" to "רבע", "b" to "שש"))
        // Not outside replies (intent data, URIs).
        assertEquals("ל-רבע", Template.parse("ל-{d}").render(Scope(mapOf("d" to "רבע"))))
    }

    @Test
    fun `in replies an empty value leaves no space of its own`() {
        fun prose(text: String, value: String) =
            Template.parse(text).render(Scope(mapOf("to" to value, "n" to "3")), prose = true)
        assertEquals("פתחתי ניווט.", prose("פתחתי ניווט {to|default:}.", ""))
        assertEquals("פתחתי ניווט הביתה.", prose("פתחתי ניווט {to|default:}.", "הביתה"))
        assertEquals("נשארו 3, אתמול", prose("נשארו {n} {to}, אתמול", ""))
        assertEquals("יש 3 פתקים", prose("יש {n} {to} פתקים", ""))
        assertEquals("יש  פתקים", Template.parse("יש {to} פתקים").render(Scope(mapOf("to" to ""))), "only in replies")
    }

    @Test
    fun `whole-value templates keep their type, but entities are text`() {
        assertEquals(600L, value("{duration}"))
        assertEquals(3L, value("{result.count}"))
        assertEquals(7L, value("{time.hour}"))
        assertEquals(true, value("{c.found}"))
        assertEquals(mapOf("found" to true, "name" to "אמא", "phone" to "050-1234567"), value("{c}"))
        assertEquals("אמא", value("{contact}"))
        assertNull(value("{empty}"))
        assertEquals("600 שניות", value("{duration} שניות"))
    }

    @Test
    fun `filters`() {
        val encoded = "%D7%93%D7%99%D7%96%D7%A0%D7%92%D7%95%D7%A3%20%D7%A1%D7%A0%D7%98%D7%A8"
        assertEquals(encoded, render("{destination.query|url}"))
        assertEquals("a%20b%26c%3Dd~-_.", Template.parse("{v|url}").render(Scope(mapOf("v" to "a b&c=d~-_."))))
        assertEquals("972501234567", render("{phone|digits}"))
        for (number in listOf("0541234567", "+972 54-123-4567", "00972541234567", "972541234567")) {
            assertEquals("972541234567", TemplateFilters.international(number), number)
        }
        assertEquals("ABC abc", Template.parse("{a|upper} {a|lower}").render(Scope(mapOf("a" to "aBc"))))
        assertEquals("08:00 · 17 בדצמבר", render("{when|hm} · {when|date}"))
        assertEquals("מחר ב-08:00 · מחר", render("{when|relative} · {when.date|relative}"))
        val newYear = Scope.of(mapOf("d" to "2027-01-01"), EngineFixtures.NOW)
        assertEquals("ב-1 בינואר 2027", Template.parse("{d|relative}").render(newYear))
        assertEquals("10 דקות", render("{duration|human}"))
        assertEquals("10 דקות", render("{duration.human}"))
        assertEquals("הרשימה ריקה.", render("{result.summary|default:הרשימה ריקה.}"))
        assertEquals("אין: a|b", render("{empty|default:אין: a|b}"))
        assertEquals("", value("{empty|default:}"))
        assertEquals("לקנות חלב", render("{text|default:כלום}"))
        assertEquals("לקנות חלב", render("{text|nosuchfilter}"))
    }

    @Test
    fun `days says when a weekdays value repeats`() {
        fun days(vararg numbers: Long) = Template.parse("{d|days}").render(Scope(mapOf("d" to numbers.toList())))
        assertEquals("כל יום", days(1, 2, 3, 4, 5, 6, 7))
        assertEquals("בימי חול", days(1, 2, 3, 4, 5))
        assertEquals("בסופי שבוע", days(6, 7))
        assertEquals("כל יום ראשון", days(1))
        assertEquals("כל שבת", days(7))
        assertEquals("בימי ראשון ושלישי", days(3, 1))
        assertEquals("בימי שני, רביעי ושבת", days(2, 4, 7))
        assertEquals("", days())
        assertEquals("מחר", Template.parse("{d|days}").render(Scope(mapOf("d" to "מחר"))))
    }

    @Test
    fun `hebdate comes from the Hebrew date formatter`() {
        val filters = TemplateFilters.STANDARD.withHebrewDates { date, withYear ->
            if (withYear) "ז׳ בטבת תשפ״ז" else "ז׳ בטבת ($date)"
        }
        assertEquals("ז׳ בטבת (2026-12-17)", Template.parse("{when|hebdate}").render(scope, filters))
        assertEquals("ז׳ בטבת תשפ״ז", Template.parse("{when|hebdate:year}").render(scope, filters))
        val fields = ValueFields(hebrewDates = { _, withYear -> if (withYear) "full" else "short" })
        val withFields = Scope.of(emptyMap(), EngineFixtures.NOW, fields)
        assertEquals("full short", Template.parse("{now.hebrew} {now.hebdate}").render(withFields))
        assertTrue("hebdate" in filters && "hebdate" !in TemplateFilters.STANDARD)
    }

    @Test
    fun `placeholders, filters and errors are reported`() {
        val template = Template.parse("{a.b|url} x {c|default:y}")
        assertEquals(listOf(listOf("a", "b"), listOf("c")), template.placeholders.map { it.path })
        assertEquals(listOf("url"), template.placeholders[0].filters.map { it.name })
        assertEquals("y", template.placeholders[1].filters.single().arg)
        assertFalse(template.isWholeValue)
        assertTrue(Template.parse(" {a}".trim()).isWholeValue)
        assertEquals(0, assertThrows(TemplateException::class.java) { Template.parse("{open") }.position)
        assertNotNull(Template.check("a } b"))
        assertNotNull(Template.check("{a b}"))
        assertNotNull(Template.check("{a|Bad Filter}"))
        assertNull(Template.check("{a.0.b|lower|default:x}"))
        assertTrue(Template.isPlain("שלום"))
    }

    @Test
    fun `values of dates and durations`() {
        val fields = ValueFields()
        assertEquals(2026L, fields.field("2026-12-17", "year"))
        assertEquals(5L, fields.field("2026-12-17", "weekday"))
        assertEquals("חמישי", fields.field("2026-12-17T08:00", "weekdayName"))
        assertEquals("08:00", fields.field("2026-12-17T08:00", "time"))
        assertEquals("2026-12-17", fields.field("2026-12-17T08:00", "date"))
        assertEquals(10L, fields.field(600L, "minutes"))
        assertEquals(3L, fields.field(listOf(1, 2, 3), "size"))
        assertEquals("אמא", fields.field(EntityValue("אמא"), "name"))
        assertEquals("רבע שעה", HebrewText.duration(900))
        assertEquals("שעה וחצי", HebrewText.duration(5400))
        assertEquals("שעתיים ו-5 דקות", HebrewText.duration(7500))
        assertEquals("דקה ו-30 שניות", HebrewText.duration(90))
        assertEquals("יומיים", HebrewText.duration(172_800))
        assertEquals("מחר ב-08:00", HebrewText.dateTime(EngineFixtures.NOW.plusHours(18), EngineFixtures.NOW))
        assertEquals("ביום שישי", HebrewText.relativeDay(LocalDate.of(2026, 12, 18), LocalDate.of(2026, 12, 15)))
        assertEquals("1 בינואר 2027", HebrewText.date(LocalDate.of(2027, 1, 1), LocalDate.of(2026, 12, 16)))
        assertEquals("972501234567", Phones.international("050-1234567"))
        assertEquals("15551234567", Phones.international("+1 555 123 4567"))
        assertEquals("441234567890", Phones.international("00441234567890"))
        assertEquals("3", Values.text(3.0))
        assertEquals("2.5, אמא", Values.text(listOf(2.5, EntityValue("אמא"))))
        assertEquals(mapOf("query" to "אמא"), Values.plain(EntityValue("אמא"), keepEntities = true))
        assertEquals("2026-12-16T14:00", Values.plain(NowValue(EngineFixtures.NOW)))
    }

    @Test
    fun `a date as it was said has the fields and filters of any date`() {
        val fields = ValueFields(zone = { ZoneId.of("Asia/Jerusalem") })
        val day = "2026-12-20[u-ca=hebrew]"
        val hour = "2026-12-20T08:00[u-ca=gregory]"
        assertEquals(true, fields.field(day, "dayOnly"))
        assertEquals(false, fields.field(hour, "dayOnly"))
        // The noon of the day: 10:00 in UTC, on the same day there.
        assertEquals(1_797_760_800_000L, fields.field(day, "epochMillis"))
        assertEquals(1_797_746_400_000L, fields.field(hour, "epochMillis"))
        assertEquals("08:00", fields.field(hour, "time"))
        assertEquals(java.time.LocalDate.of(2026, 12, 20), Values.parseDate(day))
        assertEquals(null, Values.parseDateTime(day))
    }

    @Test
    fun `epoch fields follow the time zone as it is when they are read`() {
        var zone = ZoneId.of("Asia/Jerusalem")
        val fields = ValueFields(zone = { zone })
        assertEquals(1_797_746_400_000L, fields.field("2026-12-20T08:00", "epochMillis"))
        // The phone moved to another time zone, and the engine was built before.
        zone = ZoneId.of("America/New_York")
        assertEquals(1_797_771_600_000L, fields.field("2026-12-20T08:00", "epochMillis"))
        assertEquals(1_797_771_600L, fields.withHebrewDates { _, _ -> "" }.field("2026-12-20T08:00", "epochSeconds"))
        assertEquals(ZoneId.of("UTC"), ValueFields(zone = ZoneId.of("UTC")).zone)
    }
}

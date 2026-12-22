package io.github.efrul.ozersheli.builtins

import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.IntentLauncher
import io.github.efrul.ozersheli.engine.LaunchResult
import io.github.efrul.ozersheli.engine.ResolvedIntent
import io.github.efrul.ozersheli.engine.ToolInvoker
import io.github.efrul.ozersheli.skills.InstalledPack
import io.github.efrul.ozersheli.skills.PackLoader
import io.github.efrul.ozersheli.skills.SkillRegistry
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDateTime

class TextAndDatesTest {
    private val context = BuiltinContext(LocalDateTime.of(2026, 12, 16, 14, 0))

    @Test
    fun `fuzzy hebrew matching`() = runTest {
        val items = listOf("חלב", "חלב סויה", "לחם", "ביצים", "מלפפונים")
        val result = TextMatch().invoke(mapOf("query" to "החלב", "items" to items), context).data
        assertEquals(listOf("חלב", "חלב סויה"), result["matches"])
        assertEquals("חלב", result["best"])
        assertEquals(true, result["found"])
        assertEquals("מלפפונים", TextMatch().invoke(mapOf("query" to "מלפפון", "items" to items), context).data["best"])
        assertEquals(
            "ביצים",
            TextMatch().invoke(mapOf("query" to "ביצם", "items" to "חלב, ביצים"), context).data["best"],
        )
        val none = TextMatch().invoke(mapOf("query" to "שוקולד", "items" to items, "limit" to 2), context).data
        assertEquals(false, none["found"])
        assertEquals(1.0, FuzzyMatch.score("שָׁלוֹם", "שלום"))
        assertEquals(0.95, FuzzyMatch.score("ולחם", "לחם"))
    }

    @Test
    fun `the time and date of the request`() = runTest {
        val now = TimeNow().invoke(emptyMap(), BuiltinContext(LocalDateTime.of(2026, 12, 16, 8, 5))).data
        assertEquals("08:05", now["time"])
        assertEquals("2026-12-16", now["date"])
        assertEquals("2026-12-16T08:05", now["datetime"])
        assertEquals("רביעי", now["weekday"])
        assertEquals("יום רביעי, 16 בדצמבר", now["text"])
        val shabbat = TimeNow().invoke(emptyMap(), BuiltinContext(LocalDateTime.of(2026, 12, 19, 21, 30))).data
        assertEquals("יום שבת, 19 בדצמבר", shabbat["text"])
    }

    @Test
    fun `date difference and addition`() = runTest {
        val diff = DateDiff().invoke(mapOf("to" to "2026-12-28"), context).data
        assertEquals(12L, diff["days"])
        assertEquals("עוד 12 ימים", diff["text"])
        assertEquals("מחר", DateDiff().invoke(mapOf("to" to "2026-12-17"), context).data["text"])
        assertEquals(
            "לפני 3 ימים",
            DateDiff().invoke(mapOf("from" to "2026-12-16", "to" to "2026-12-13"), context).data["text"],
        )
        assertEquals("יומיים", DayCounts.count(2))
        assertFalse(DateDiff().invoke(emptyMap(), context).ok)

        assertEquals(
            "2026-12-19",
            DateAdd().invoke(mapOf("date" to "2026-12-16", "duration" to "P3D"), context).data["date"],
        )
        val inTwoHours = DateAdd().invoke(mapOf("duration" to 7200L), context).data
        assertEquals("2026-12-16T16:00", inTwoHours["datetime"])
        assertEquals("היום", inTwoHours["text"])
        assertEquals(
            "2026-12-09",
            DateAdd().invoke(mapOf("date" to "2026-12-16", "duration" to "-P1W"), context).data["date"],
        )
        assertEquals(
            "2026-12-17T10:30",
            DateAdd().invoke(mapOf("date" to "2026-12-16T08:00", "duration" to "P1DT2H30M"), context).data["datetime"],
        )
        assertFalse(DateAdd().invoke(mapOf("duration" to "שבוע"), context).ok)
        // A question about what was: a weekday ahead is last week's, another date ahead last year's (U76).
        suspend fun past(date: String) =
            DateAdd().invoke(mapOf("date" to date, "duration" to 0, "past" to true), context).data["date"]
        assertEquals("2026-12-13", past("2026-12-20"))
        assertEquals("2026-12-16", past("2026-12-16"))
        assertEquals("2026-12-10", past("2026-12-10"))
        assertEquals("2026-01-15", past("2027-01-15"))
    }

    @Test
    fun `the catalog covers every builtin the pure list implements`() {
        val implemented = PureBuiltins.all().map { it.id }.toSet()
        assertEquals(implemented, PureBuiltins.specs.map { it.id }.toSet())
        assertTrue(PureBuiltins.specs.all { it.pure })
        assertTrue(implemented.all { it in PureBuiltins.catalog })
        assertEquals(
            setOf("android.permission.READ_CONTACTS"),
            PureBuiltins.catalog.getValue("contacts.find").permissions,
        )
        assertTrue(PureBuiltins.catalog.getValue("phone.dial").permissions.isEmpty())
        val calendar = PureBuiltins.catalog.getValue("calendar.events")
        assertTrue(calendar.permissions.isEmpty(), "the assistant's own calendar needs no permission")
        assertEquals("0.3", calendar.since)
        assertEquals(
            setOf("android.permission.READ_CALL_LOG"),
            PureBuiltins.catalog.getValue("calllog.last").permissions,
        )
        assertEquals(setOf("android.permission.SEND_SMS"), PureBuiltins.catalog.getValue("sms.send").permissions)
        assertEquals(PureBuiltins.catalog.size, PureBuiltins.catalog.values.map { it.id }.distinct().size)
    }

    @Test
    fun `pure builtins run inside the engine`() = runTest {
        val yaml =
            """
            format: ozer-pack/1
            id: test.calendar
            version: 1.0.0
            engine: ">=0.1.0"
            name: { he: "בדיקה" }
            tools:
              - id: hebcal.convert
                name: { he: "המרה" }
                params:
                  date: { type: date, required: true }
                run: { builtin: hebcal.convert, args: { date: "{date}" } }
                say: { he: "{date|date} הוא {result.hebrew}, {date|hebdate}." }
            """.trimIndent()
        val pack = PackLoader.parsePack(yaml).pack!!
        val registry = SkillRegistry.build(listOf(InstalledPack(pack)), builtins = PureBuiltins.catalog)
        val invoker = ToolInvoker(
            registry,
            PureBuiltins.all().associateBy { it.id },
            object : IntentLauncher {
                override suspend fun launch(intent: ResolvedIntent) = LaunchResult.Launched
            },
            filters = PureBuiltins.filters(),
            fields = PureBuiltins.fields(),
        )
        val outcome = invoker.invoke("hebcal.convert", mapOf("date" to "2026-12-25"), context)
        assertEquals("25 בדצמבר הוא ט״ו בטבת תשפ״ז, ט״ו בטבת.", outcome.say)
        val zmanim = invoker.invoke("zmanim.get", mapOf("which" to "candle_lighting", "date" to ""), context)
        assertEquals("15:57", zmanim.data["time"])
    }
}

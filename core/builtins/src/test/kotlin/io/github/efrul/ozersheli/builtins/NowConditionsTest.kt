package io.github.efrul.ozersheli.builtins

import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.LocalDateTime

/** The conditions of what is there now: an event, a notification, an app on the screen. */
class NowConditionsTest {
    private fun at(time: String, dryRun: Boolean = false) = BuiltinContext(LocalDateTime.parse(time), dryRun = dryRun)

    private val now = at("2026-12-20T10:00")
    private val dry = at("2026-12-20T10:00", dryRun = true)

    private fun calendar(vararg slots: CalendarSlot, needs: List<String> = emptyList()) = object : CalendarTimes {
        override suspend fun on(day: LocalDate) = slots.filter { it.start.toLocalDate() == day }

        override suspend fun permissions() = needs
    }

    private fun slot(title: String, start: String, end: String? = null) =
        CalendarSlot(title, LocalDateTime.parse(start), end?.let(LocalDateTime::parse))

    private suspend fun Builtin.value(context: BuiltinContext, vararg args: Pair<String, Any?>) =
        invoke(mapOf(*args), context).data["value"]

    @Test
    fun `during an event, also one that began last night`() = runTest {
        val event = ConditionEvent(
            calendar(
                slot("ישיבת צוות", "2026-12-20T09:30", "2026-12-20T11:00"),
                slot("תורנות", "2026-12-20T22:00", "2026-12-21T02:00"),
                slot("רופא", "2026-12-21T08:00"),
            ),
        )
        assertEquals(
            mapOf("value" to true, "title" to "ישיבת צוות", "text" to "כשיש עכשיו אירוע ביומן"),
            event.invoke(emptyMap(), now).data,
        )
        assertEquals(true, event.value(now, "words" to "צוות"))
        assertEquals(false, event.value(now, "words" to "רופא"))
        // The end itself is out.
        assertEquals(false, event.value(at("2026-12-20T11:00")))
        assertEquals(true, event.value(at("2026-12-21T01:00")))
        // Without an end it is an hour long.
        assertEquals(true, event.value(at("2026-12-21T08:59")))
        assertEquals(false, event.value(at("2026-12-21T09:00")))
    }

    @Test
    fun `without the phone's calendar only an event that is seen is known`() = runTest {
        val needs = listOf("android.permission.READ_CALENDAR")
        val none = ConditionEvent(calendar(needs = needs))
        assertEquals("permission android.permission.READ_CALENDAR", none.invoke(emptyMap(), now).error)
        assertEquals(needs, none.invoke(emptyMap(), dry).data["permissions"])
        assertFalse("value" in none.invoke(emptyMap(), dry).data)
        val seen = ConditionEvent(calendar(slot("חוג", "2026-12-20T09:30", "2026-12-20T11:00"), needs = needs))
        assertEquals(true, seen.value(now))
    }

    private val apps = PhoneApps { name ->
        mapOf("וייז" to PhoneApp("com.waze", "וייז"), "waze" to PhoneApp("com.waze", "Waze"))[name]
            ?: PhoneApp("com.whatsapp", "וואטסאפ").takeIf { name == "וואטסאפ" }
    }

    private fun screen(alerts: Read<List<AlertNow>> = Read.Value(emptyList()), app: Read<String?> = Read.Value(null)) =
        object : PhoneScreen {
            override suspend fun alerts() = alerts

            override suspend fun app() = app
        }

    @Test
    fun `a notification that waits, by its app, its sender or its words`() = runTest {
        val alert = ConditionAlert(
            apps,
            screen(Read.Value(listOf(AlertNow("com.whatsapp", "אמא ❤️", "אני בדרך"), AlertNow("bank", null, "חיוב")))),
        )
        assertEquals(true, alert.value(now))
        assertEquals(true, alert.value(now, "app" to "וואטסאפ"))
        assertEquals(false, alert.value(now, "app" to "וייז"))
        assertEquals(true, alert.value(now, "from" to "אימא", "app" to "וואטסאפ"))
        assertEquals(false, alert.value(now, "from" to "דני"))
        assertEquals(true, alert.value(now, "words" to "חיוב"))
        // All of them of one notification.
        assertEquals(false, alert.value(now, "words" to "חיוב", "app" to "וואטסאפ"))
        assertEquals("app not found", alert.invoke(mapOf("app" to "אין"), now).error)
        assertEquals(false, ConditionAlert(apps, screen()).value(now))
    }

    @Test
    fun `an app on the screen`() = runTest {
        val waze = ConditionApp(apps, screen(app = Read.Value("com.waze")))
        assertEquals(true, waze.value(now, "app" to "וייז"))
        assertEquals(false, waze.value(now, "app" to "וואטסאפ"))
        assertEquals(false, ConditionApp(apps, screen()).value(now, "app" to "וייז"))
        assertFalse(waze.invoke(emptyMap(), now).ok)
        val denied = ConditionApp(apps, screen(app = Read.Denied(PhoneEvents.USAGE_ACCESS)))
        assertEquals("permission ${PhoneEvents.USAGE_ACCESS}", denied.invoke(mapOf("app" to "וייז"), now).error)
    }

    @Test
    fun `each says itself without reading the phone`() = runTest {
        suspend fun said(builtin: Builtin, vararg args: Pair<String, Any?>) =
            builtin.invoke(mapOf(*args), dry).data["text"]
        val alert = ConditionAlert(apps, PhoneScreen.NONE)
        assertEquals("כשיש התראה", said(alert))
        assertEquals("כשיש התראה מוואטסאפ", said(alert, "app" to "וואטסאפ"))
        assertEquals("כשיש הודעה מאמא בוואטסאפ", said(alert, "from" to "אמא", "app" to "וואטסאפ"))
        assertEquals("כשיש התראה עם המילים \"משלוח\"", said(alert, "words" to "משלוח"))
        assertEquals("כשוייז על המסך", said(ConditionApp(apps, PhoneScreen.NONE), "app" to "וייז"))
        assertEquals("כש-Waze על המסך", said(ConditionApp(apps, PhoneScreen.NONE), "app" to "waze"))
        assertEquals("כשיש עכשיו אירוע ביומן עם המילים \"צוות\"", said(ConditionEvent(), "words" to "צוות"))
    }
}

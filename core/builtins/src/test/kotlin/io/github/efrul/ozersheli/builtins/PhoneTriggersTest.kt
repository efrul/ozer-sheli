package io.github.efrul.ozersheli.builtins

import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDateTime
import java.time.ZoneId

/** The triggers of the phone in use and of people: what they say, and which events are theirs. */
class PhoneTriggersTest {
    private val context =
        BuiltinContext(LocalDateTime.parse("2026-12-18T10:00"), dryRun = true, zone = ZoneId.of("Asia/Jerusalem"))

    private val apps = PhoneApps { name ->
        listOf(PhoneApp("com.waze", "וייז"), PhoneApp("com.bank", "הבנק"), PhoneApp("com.whatsapp", "WhatsApp"))
            .firstOrNull { name == it.label || name == it.packageName }
    }

    private suspend fun armed(trigger: Builtin, vararg args: Pair<String, Any?>): Map<String, Any?> {
        val result = trigger.invoke(mapOf(*args), context)
        assertTrue(result.ok, result.error)
        return result.data
    }

    private suspend fun said(trigger: Builtin, vararg args: Pair<String, Any?>) = armed(trigger, *args)["text"]

    private fun Map<String, Any?>.on(watch: String, vararg event: Pair<String, Any?>) =
        DeviceEvents.matches(this, mapOf("watch" to watch) + event)

    @Test
    fun `a mode of the phone that changed`() = runTest {
        val airplane = armed(TriggerMode(), "state" to "airplane_on")
        assertEquals("כשמצב טיסה נדלק", airplane["text"])
        assertTrue(airplane.on("mode", "state" to "airplane_on"))
        assertFalse(airplane.on("mode", "state" to "airplane_off"))
        assertFalse(TriggerMode().invoke(mapOf("state" to "loud"), context).ok)
    }

    @Test
    fun `music begins, and has an end`() = runTest {
        val begins = armed(TriggerMusic())
        assertEquals("כשמתחילה להתנגן מוזיקה", begins["text"])
        assertTrue(begins.on("music", "state" to "started"))
        assertFalse(begins.on("music", "state" to "stopped"))
        assertEquals("כשהמוזיקה נעצרת", (begins["end"] as Map<*, *>)["text"])
        val stops = armed(TriggerMusic(), "state" to "stopped")
        assertTrue(stops.on("music", "state" to "stopped"))
        assertFalse("end" in stops)
    }

    @Test
    fun `an app is installed or removed`() = runTest {
        assertTrue(armed(TriggerInstalls()).on("installs", "state" to "installed", "app" to "com.film"))
        val removed = armed(TriggerInstalls(), "state" to "removed")
        assertEquals("כשמוסרת אפליקציה", removed["text"])
        assertFalse(removed.on("installs", "state" to "installed"))
        assertFalse(TriggerInstalls().invoke(mapOf("state" to "updated"), context).ok)
    }

    @Test
    fun `an NFC tag, by its name or any`() = runTest {
        val kitchen = armed(TriggerNfc(), "tag" to "המטבח")
        assertEquals("כשמצמידים את הטלפון לתג \"המטבח\"", kitchen["text"])
        assertTrue(kitchen.on("nfc", "tag" to "מטבח"))
        assertFalse(kitchen.on("nfc", "tag" to "אוטו"))
        assertFalse(kitchen.on("nfc", "tag" to null))
        assertTrue(armed(TriggerNfc()).on("nfc", "tag" to null))
        assertFalse(TriggerNfc { false }.invoke(emptyMap(), context).ok)
    }

    @Test
    fun `the phone is unlocked, or its screen turns on or off`() = runTest {
        val unlocked = armed(TriggerScreen())
        assertEquals("כשפותחים את הטלפון", unlocked["text"])
        assertTrue(unlocked.on("screen", "state" to "unlocked"))
        assertFalse(unlocked.on("screen", "state" to "on"))
        assertFalse(unlocked.on("boot"))
        assertTrue(armed(TriggerScreen(), "state" to "off").on("screen", "state" to "off"))
        assertFalse(TriggerScreen().invoke(mapOf("state" to "broken"), context).ok)
    }

    @Test
    fun `an app comes to the front or goes from it`() = runTest {
        val waze = "app" to "וייז"
        val opened = armed(TriggerApp(apps), waze)
        assertEquals("כשפותחים את וייז", opened["text"])
        assertEquals(listOf(PhoneEvents.USAGE_ACCESS), opened["permissions"])
        assertTrue(opened.on("app", "app" to "com.waze", "state" to "opened"))
        assertFalse(opened.on("app", "app" to "com.waze", "state" to "closed"))
        assertFalse(opened.on("app", "app" to "com.other", "state" to "opened"))
        assertEquals("כשיוצאים מוייז", said(TriggerApp(apps), waze, "state" to "closed"))
        assertFalse(TriggerApp(apps).invoke(emptyMap(), context).ok)
        assertEquals("app not found", TriggerApp(apps).invoke(mapOf("app" to "אין כזאת"), context).error)
    }

    @Test
    fun `a message from somebody, by the name the notification shows`() = runTest {
        val mom = armed(TriggerNotification(apps), "kind" to "message", "from" to "אמא")
        assertEquals("כשמגיעה הודעה מאמא", mom["text"])
        assertTrue(mom.on("notification", "kind" to "message", "from" to "אמא ❤️", "message" to "אני בדרך"))
        assertTrue(mom.on("notification", "kind" to "message", "from" to "Mom"))
        assertTrue(mom.on("notification", "kind" to "message", "from" to "דני", "chat" to "אמא והילדים"))
        assertFalse(mom.on("notification", "kind" to "message", "from" to "אמאל'ה"))
        assertFalse(mom.on("notification", "from" to "אמא"))
        assertFalse(mom.on("notification", "kind" to "message"))
    }

    @Test
    fun `a notification of an app, or one with some words`() = runTest {
        val app = armed(TriggerNotification(apps), "app" to "הבנק")
        assertEquals("כשמגיעה התראה מהבנק", app["text"])
        assertTrue(app.on("notification", "app" to "com.bank", "message" to "זיכוי"))
        assertFalse(app.on("notification", "app" to "com.shop"))
        val words = armed(TriggerNotification(apps), "words" to "קוד אימות")
        assertEquals("כשמגיעה התראה עם המילים \"קוד אימות\"", words["text"])
        assertTrue(words.on("notification", "message" to "זה קוד-אימות: 1234"))
        assertFalse(words.on("notification", "message" to "שלום"))
        val heart = armed(TriggerNotification(apps), "words" to "❤️")
        assertTrue(heart.on("notification", "message" to "לילה טוב ❤️"))
        assertFalse(heart.on("notification", "message" to "לילה טוב"))
        assertEquals(
            "כשמגיעה הודעה מדני ב-WhatsApp",
            said(TriggerNotification(apps), "from" to "דני", "app" to "com.whatsapp"),
        )
        assertFalse(TriggerNotification(apps).invoke(mapOf("kind" to "mail"), context).ok)
    }

    @Test
    fun `a call from anybody, from one person or from a number that is not a contact's`() = runTest {
        val any = armed(TriggerCall())
        assertEquals("כשיש שיחה נכנסת", any["text"])
        assertEquals(listOf(PhoneEvents.PHONE_STATE), any["permissions"])
        assertTrue(any.on("call", "state" to "ringing"))
        assertFalse(any.on("call", "state" to "ended"))

        val dad = armed(TriggerCall(), "from" to "אבא", "number" to "+972-50-123-4567")
        assertEquals("כשיש שיחה נכנסת מאבא", dad["text"])
        assertEquals(3, (dad["permissions"] as List<*>).size)
        assertTrue(dad.on("call", "state" to "ringing", "number" to "0501234567"))
        assertTrue(dad.on("call", "state" to "ringing", "number" to "0520000000", "from" to "אבא"))
        assertFalse(dad.on("call", "state" to "ringing", "number" to "0520000000"))
        assertFalse(dad.on("call", "state" to "ringing"))

        val stranger = armed(TriggerCall(), "who" to "unknown")
        assertEquals("כשיש שיחה נכנסת ממספר לא מוכר", stranger["text"])
        assertTrue(stranger.on("call", "state" to "ringing", "number" to "0520000000"))
        assertFalse(stranger.on("call", "state" to "ringing", "from" to "דני"))
        assertFalse(stranger.on("call", "state" to "ringing", "number" to "0520000000", "unsure" to true))
        assertTrue(stranger.on("call", "state" to "ringing", "number" to "0520000000", "unsure" to false))
        assertEquals("כשמסתיימת שיחה עם דני", said(TriggerCall(), "state" to "ended", "from" to "דני"))
        assertEquals("כשמתקשרים לדני", said(TriggerCall(), "state" to "outgoing", "from" to "דני"))
    }

    @Test
    fun `somebody else's father, or one called Avi, is not Dad`() = runTest {
        suspend fun calls(from: String, shown: String) =
            armed(TriggerCall(), "from" to from).on("call", "state" to "ringing", "from" to shown)
        for (dad in listOf("אבא", "אבא 💙", "אבא נייד", "אבא שלי", "Dad")) assertTrue(calls("אבא", dad), dad)
        for (other in listOf("אבי לוי", "אבא של יונתן")) assertFalse(calls("אבא", other), other)
        assertFalse(calls("אמא", "אמי כהן"))
        assertTrue(calls("אבי", "אבי לוי"))
        assertFalse(calls("אבי", "אבא"))
        assertTrue(calls("אבא של יונתן", "אבא של יונתן ❤️"))
        assertFalse(calls("יונתן", "אבא של יונתן"))
        assertTrue(calls("יונתן", "הנייד של יונתן"))
    }

    @Test
    fun `an opened app and an answered call have an end`() = runTest {
        for (trigger in listOf(
            armed(TriggerScreen()),
            armed(TriggerApp(apps), "app" to "וייז"),
            armed(TriggerCall(), "state" to "answered"),
        )) {
            assertNotNull(trigger["end"])
        }
        assertNull(armed(TriggerCall())["end"])
    }

    @Test
    fun `the phone starts up`() = runTest {
        assertTrue(armed(TriggerBoot()).on("boot"))
    }
}

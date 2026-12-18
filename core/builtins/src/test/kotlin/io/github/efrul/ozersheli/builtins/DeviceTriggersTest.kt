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
import java.time.LocalDateTime
import java.time.ZoneId

/** The device triggers answer what the app watches, never a time, and the permissions it needs to see it. */
class DeviceTriggersTest {
    private val context =
        BuiltinContext(LocalDateTime.parse("2026-12-18T10:00"), dryRun = true, zone = ZoneId.of("Asia/Jerusalem"))

    private suspend fun Builtin.answer(vararg args: Pair<String, Any?>): BuiltinResult = invoke(mapOf(*args), context)

    @Test
    fun `the battery falls to a percentage, 15 when none is said`() = runTest {
        val low = TriggerBatteryBelow().answer("percent" to 20)
        assertTrue(low.ok)
        assertEquals(
            mapOf("watch" to "battery_low", "percent" to 20L, "text" to "כשהסוללה יורדת ל-20%"),
            low.data,
        )
        assertEquals(15L, TriggerBatteryBelow().answer().data["percent"])
        // As a pack's percent param may give it, or as a number said in words.
        assertEquals(30L, TriggerBatteryBelow().answer("percent" to "30%").data["percent"])
        assertEquals(10L, TriggerBatteryBelow().answer("percent" to "עשר").data["percent"])
        assertEquals(15L, TriggerBatteryBelow().answer("percent" to "").data["percent"])
        assertNull(TriggerBatteryBelow().answer().data["at"], "a device trigger never answers a time")
        assertFalse(TriggerBatteryBelow().answer("percent" to 0).ok)
        assertFalse(TriggerBatteryBelow().answer("percent" to 100).ok)
        assertFalse(TriggerBatteryBelow().answer("percent" to "חצי").ok)
        assertFalse(TriggerBatteryBelow().answer("percent" to 19.5).ok)
    }

    @Test
    fun `charging is put on, taken off, or full`() = runTest {
        val on = TriggerCharging().answer().data
        assertEquals(mapOf("watch" to "power", "state" to "connected", "text" to "כשמחברים את הטלפון לטעינה"), on)
        assertEquals("כשמנתקים את הטלפון מהטעינה", TriggerCharging().answer("state" to "disconnected").data["text"])
        assertEquals("כשהסוללה מתמלאת", TriggerCharging().answer("state" to "FULL").data["text"])
        assertEquals("full", TriggerCharging().answer("state" to "full").data["state"])
        assertFalse(TriggerCharging().answer("state" to "half").ok)
    }

    @Test
    fun `headphones are connected or disconnected`() = runTest {
        assertEquals(
            mapOf("watch" to "headphones", "state" to "connected", "text" to "כשמחברים אוזניות"),
            TriggerHeadphones().answer().data,
        )
        assertEquals("כשמנתקים אוזניות", TriggerHeadphones().answer("state" to "disconnected").data["text"])
        // Full is a charging state, not a headphones one.
        assertFalse(TriggerHeadphones().answer("state" to "full").ok)
    }

    @Test
    fun `bluetooth by any device, a kind of device or a name, with its permission`() = runTest {
        val any = TriggerBluetooth().answer().data
        assertEquals("bluetooth", any["watch"])
        assertEquals("connected", any["state"])
        assertEquals("כשהטלפון מתחבר לבלוטות'", any["text"])
        assertEquals(listOf("android.permission.BLUETOOTH_CONNECT"), any["permissions"])
        assertFalse("kind" in any || "device" in any, "what was not said is not in the answer")

        val car = TriggerBluetooth().answer("kind" to "Car").data
        assertEquals("car", car["kind"])
        assertEquals("כשהטלפון מתחבר לרכב בבלוטות'", car["text"])
        assertEquals(
            "כשהטלפון מתנתק מהרכב",
            TriggerBluetooth().answer("state" to "disconnected", "kind" to "car").data["text"],
        )
        assertEquals("כשהטלפון מתחבר לשעון בבלוטות'", TriggerBluetooth().answer("kind" to "watch").data["text"])
        assertEquals("כשהטלפון מתנתק מהבלוטות'", TriggerBluetooth().answer("state" to "disconnected").data["text"])

        // A device's name wins over its kind in the text; both are kept for matching.
        val named = TriggerBluetooth().answer("device" to "JBL Flip", "kind" to "speaker").data
        assertEquals("כשהטלפון מתחבר ל-JBL Flip", named["text"])
        assertEquals("JBL Flip", named["device"])
        assertEquals("speaker", named["kind"])
        assertEquals(
            "כשהטלפון מתנתק מ-JBL Flip",
            TriggerBluetooth().answer("state" to "disconnected", "device" to "JBL Flip").data["text"],
        )
        assertFalse(TriggerBluetooth().answer("kind" to "tv").ok)
        assertFalse(TriggerBluetooth().answer("state" to "full").ok)
    }

    @Test
    fun `wifi needs location only to know a network's name`() = runTest {
        val any = TriggerWifi().answer().data
        assertEquals(mapOf("watch" to "wifi", "state" to "connected", "text" to "כשהטלפון מתחבר לוויפי"), any)
        assertEquals("כשהטלפון מתנתק מהוויפי", TriggerWifi().answer("state" to "disconnected").data["text"])

        val home = TriggerWifi().answer("network" to "Home").data
        assertEquals("Home", home["network"])
        assertEquals("כשהטלפון מתחבר לרשת Home", home["text"])
        assertEquals(
            listOf("android.permission.ACCESS_FINE_LOCATION", "android.permission.ACCESS_BACKGROUND_LOCATION"),
            home["permissions"],
        )
        assertEquals(
            "כשהטלפון מתנתק מהרשת Home",
            TriggerWifi().answer("state" to "disconnected", "network" to " Home ").data["text"],
        )
    }

    @Test
    fun `every device trigger is pure, in the catalog, and declares the permissions it answers`() = runTest {
        val all = PureBuiltins.all().associateBy { it.id }
        val ids =
            listOf(
                "trigger.battery.below",
                "trigger.charging",
                "trigger.headphones",
                "trigger.bluetooth",
                "trigger.wifi",
            )
        for (id in ids) {
            val spec = PureBuiltins.catalog.getValue(id)
            assertTrue(spec.pure, id)
            assertEquals("0.4", spec.since, id)
            assertTrue(id in all, id)
        }
        assertEquals(
            setOf("android.permission.BLUETOOTH_CONNECT"),
            PureBuiltins.catalog.getValue("trigger.bluetooth").permissions,
        )
        val wifi = all.getValue("trigger.wifi").invoke(mapOf("network" to "Home"), context)
        @Suppress("UNCHECKED_CAST")
        assertEquals(
            PureBuiltins.catalog.getValue("trigger.wifi").permissions,
            (wifi.data["permissions"] as List<String>).toSet(),
        )
    }
}

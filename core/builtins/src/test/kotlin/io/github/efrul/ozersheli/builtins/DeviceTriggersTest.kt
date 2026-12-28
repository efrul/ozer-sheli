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
        val unplugged = mapOf("watch" to "power", "state" to "disconnected", "text" to "כשמנתקים את הטלפון מהטעינה")
        assertEquals(
            mapOf(
                "watch" to "power",
                "state" to "connected",
                "text" to "כשמחברים את הטלפון לטעינה",
                "end" to unplugged,
            ),
            on,
        )
        assertNull(TriggerCharging().answer("state" to "full").data["end"], "a full battery has no end")
        assertEquals("כשמנתקים את הטלפון מהטעינה", TriggerCharging().answer("state" to "disconnected").data["text"])
        assertEquals("כשהסוללה מתמלאת", TriggerCharging().answer("state" to "FULL").data["text"])
        assertEquals("full", TriggerCharging().answer("state" to "full").data["state"])
        assertFalse(TriggerCharging().answer("state" to "half").ok)
    }

    @Test
    fun `headphones are connected or disconnected`() = runTest {
        val out = mapOf("watch" to "headphones", "state" to "disconnected", "text" to "כשמנתקים אוזניות")
        assertEquals(
            mapOf("watch" to "headphones", "state" to "connected", "text" to "כשמחברים אוזניות", "end" to out),
            TriggerHeadphones().answer().data,
        )
        assertEquals("כשמנתקים אוזניות", TriggerHeadphones().answer("state" to "disconnected").data["text"])
        assertNull(TriggerHeadphones().answer("state" to "disconnected").data["end"], "disconnecting has no end")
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
            mapOf("watch" to "bluetooth", "state" to "disconnected", "kind" to "car", "text" to "כשהטלפון מתנתק מהרכב"),
            car["end"],
        )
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
        assertEquals(
            mapOf(
                "watch" to "wifi",
                "state" to "connected",
                "text" to "כשהטלפון מתחבר לוויפי",
                "end" to mapOf("watch" to "wifi", "state" to "disconnected", "text" to "כשהטלפון מתנתק מהוויפי"),
            ),
            any,
        )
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
    fun `the internet is back or gone, each the end of the other`() = runTest {
        val gone = TriggerInternet().answer("state" to "disconnected").data
        assertEquals("כשאין אינטרנט", gone["text"])
        assertEquals(mapOf("watch" to "internet", "state" to "connected", "text" to "כשיש אינטרנט"), gone["end"])
        assertEquals("כשיש אינטרנט", TriggerInternet().answer().data["text"])
        assertTrue(DeviceEvents.matches(gone, mapOf("watch" to "internet", "state" to "disconnected")))
        assertFalse(DeviceEvents.matches(gone, mapOf("watch" to "internet", "state" to "connected")))
        assertFalse(TriggerInternet().answer("state" to "full").ok)
    }

    @Test
    fun `every device trigger is pure, in the catalog, and declares the permissions it answers`() = runTest {
        val all = PureBuiltins.all().associateBy { it.id }
        val ids =
            listOf(
                "trigger.battery.below",
                "trigger.battery.above",
                "trigger.charging",
                "trigger.headphones",
                "trigger.bluetooth",
                "trigger.wifi",
                "trigger.internet",
            )
        for (id in ids) {
            val spec = PureBuiltins.catalog.getValue(id)
            assertTrue(spec.pure, id)
            assertEquals(if (id in setOf("trigger.internet", "trigger.battery.above")) "0.6" else "0.4", spec.since, id)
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

    @Test
    fun `the battery rises to a percentage, and one it reaches is on its way down when it is low`() = runTest {
        val high = TriggerBatteryAbove().answer("percent" to 80)
        assertEquals(
            mapOf("watch" to "battery_high", "percent" to 80L, "text" to "כשהסוללה עולה ל-80%"),
            high.data,
        )
        assertEquals(
            "כשהסוללה עולה ל-80%",
            TriggerBatteryAbove().answer("percent" to 80, "reaches" to true).data["text"],
        )
        val low = TriggerBatteryAbove().answer("percent" to 20, "reaches" to true).data
        assertEquals("battery_low", low["watch"])
        assertEquals("כשהסוללה יורדת ל-20%", low["text"])

        fun rises(level: Int, previous: Int?) = DeviceEvents.matches(
            high.data,
            mapOf("watch" to "battery_high", "level" to level, "previous" to previous),
        )
        assertTrue(rises(80, 79))
        assertTrue(rises(90, 60), "a rise past it in one step")
        assertFalse(rises(81, 80), "already at it")
        assertFalse(rises(79, 78))
        assertFalse(rises(80, null), "the rise was not seen")
    }

    @Test
    fun `the battery event is the one only when the level falls past the percentage`() = runTest {
        val armed = TriggerBatteryBelow().answer("percent" to 20).data
        fun battery(level: Any?, previous: Any?) = mapOf(
            "watch" to "battery_low",
            "level" to level,
            "previous" to previous,
        )
        assertTrue(DeviceEvents.matches(armed, battery(20, 21)))
        assertTrue(DeviceEvents.matches(armed, battery(15L, 30L)), "a fall past it in one step")
        assertFalse(DeviceEvents.matches(armed, battery(19, 20)), "already at it: it came when it fell to 20")
        assertFalse(DeviceEvents.matches(armed, battery(21, 22)))
        assertFalse(DeviceEvents.matches(armed, battery(21, 20)), "rising")
        assertFalse(DeviceEvents.matches(armed, battery(15, null)), "the fall was not seen")
        // As stored: the answer through JSON, where a whole number may come back as a double.
        assertTrue(DeviceEvents.matches(armed + ("percent" to 20.0), battery(20.0, 21.0)))
        assertFalse(DeviceEvents.matches(armed, battery(20, 21) + ("watch" to "power")))
    }

    @Test
    fun `charging and headphones events are the one by their state`() = runTest {
        val on = TriggerCharging().answer().data
        val full = TriggerCharging().answer("state" to "full").data
        val power = mapOf("watch" to "power", "state" to "connected")
        assertTrue(DeviceEvents.matches(on, power))
        assertFalse(DeviceEvents.matches(full, power))
        assertTrue(DeviceEvents.matches(full, power + ("state" to "full")))
        assertFalse(DeviceEvents.matches(on, mapOf("watch" to "power")), "an event without a state")

        val off = TriggerHeadphones().answer("state" to "disconnected").data
        assertTrue(DeviceEvents.matches(off, mapOf("watch" to "headphones", "state" to "disconnected")))
        assertFalse(DeviceEvents.matches(off, mapOf("watch" to "headphones", "state" to "connected")))
        assertFalse(DeviceEvents.matches(off, mapOf("watch" to "power", "state" to "disconnected")))
        // An answer without a state is the default one, connected.
        assertTrue(
            DeviceEvents.matches(
                mapOf("watch" to "headphones"),
                mapOf("watch" to "headphones", "state" to "connected"),
            ),
        )
    }

    @Test
    fun `a bluetooth event is the one by any device, its kind or its name`() = runTest {
        val carClass = 0x0420
        val speakerClass = 0x0414
        fun bt(state: String, name: String?, deviceClass: Number?) =
            mapOf("watch" to "bluetooth", "state" to state, "device" to name, "class" to deviceClass)
        val any = TriggerBluetooth().answer().data
        assertTrue(DeviceEvents.matches(any, bt("connected", null, null)), "any device, even one Android does not name")
        assertFalse(DeviceEvents.matches(any, bt("disconnected", "Mazda", carClass)))

        val car = TriggerBluetooth().answer("kind" to "car").data
        assertTrue(DeviceEvents.matches(car, bt("connected", "Mazda", carClass)))
        assertTrue(DeviceEvents.matches(car, bt("connected", "Mazda", carClass.toLong())), "the class as stored")
        assertFalse(DeviceEvents.matches(car, bt("connected", "JBL Flip 5", speakerClass)))
        assertFalse(DeviceEvents.matches(car, bt("connected", "Mazda", null)), "a device of no known kind")
        val leaving = TriggerBluetooth().answer("state" to "disconnected", "kind" to "car").data
        assertTrue(DeviceEvents.matches(leaving, bt("disconnected", "Mazda", carClass)))

        // A name wins over the kind, and is found in the device's name, case and spaces aside.
        val named = TriggerBluetooth().answer("device" to "jbl  flip", "kind" to "car").data
        assertTrue(DeviceEvents.matches(named, bt("connected", "JBL Flip 5", speakerClass)))
        assertFalse(DeviceEvents.matches(named, bt("connected", "Mazda", carClass)))
        assertFalse(DeviceEvents.matches(named, bt("connected", null, speakerClass)))
    }

    @Test
    fun `a wifi event is the one for any network, or for the network it names`() = runTest {
        fun wifi(state: String, network: String?) = mapOf("watch" to "wifi", "state" to state, "network" to network)
        val any = TriggerWifi().answer().data
        assertTrue(DeviceEvents.matches(any, wifi("connected", null)))
        assertTrue(DeviceEvents.matches(any, wifi("connected", "Home")))
        assertFalse(DeviceEvents.matches(any, wifi("disconnected", "Home")))

        val home = TriggerWifi().answer("network" to "home").data
        assertTrue(DeviceEvents.matches(home, wifi("connected", "\"Home\"")), "Android quotes the name")
        assertFalse(DeviceEvents.matches(home, wifi("connected", "Office")))
        assertFalse(DeviceEvents.matches(home, wifi("connected", null)), "Android did not tell the name")
        val left = TriggerWifi().answer("state" to "disconnected", "network" to "Home").data
        assertTrue(DeviceEvents.matches(left, wifi("disconnected", "Home")))
        assertFalse(DeviceEvents.matches(left, wifi("connected", "Home")))
    }

    @Test
    fun `an answer that is not a device trigger's matches nothing`() {
        assertFalse(DeviceEvents.matches(emptyMap(), mapOf("watch" to "power", "state" to "connected")))
        assertFalse(
            DeviceEvents.matches(
                mapOf("watch" to "place", "state" to "connected"),
                mapOf("watch" to "place", "state" to "connected"),
            ),
        )
    }
}

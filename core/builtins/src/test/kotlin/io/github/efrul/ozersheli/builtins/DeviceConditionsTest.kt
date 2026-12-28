package io.github.efrul.ozersheli.builtins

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

/** The device conditions say themselves without reading the phone in a dry run, and read it when they run. */
class DeviceConditionsTest {
    private val now = LocalDateTime.parse("2026-12-18T10:00")
    private val zone = ZoneId.of("Asia/Jerusalem")
    private val dry = BuiltinContext(now, dryRun = true, zone = zone)
    private val real = BuiltinContext(now, dryRun = false, zone = zone)

    /** A phone whose answers the tests set; it counts the reads, which a dry run must not make. */
    private class Phone : DeviceState {
        var battery: Read<Battery> = Read.Value(Battery(50, charging = false))
        var headphones: Read<Boolean> = Read.Value(false)
        var bluetooth: Read<List<BluetoothDevice>> = Read.Value(emptyList())
        var wifiConnected: Read<Boolean> = Read.Value(false)
        var internet: Read<Boolean> = Read.Value(false)
        var wifiNetwork: Read<String?> = Read.Value(null)
        var ringer: Read<String> = Read.Value("normal")
        var states: Set<String> = emptySet()
        var reads = 0

        override suspend fun battery() = battery.also { reads++ }

        override suspend fun headphones() = headphones.also { reads++ }

        override suspend fun bluetooth() = bluetooth.also { reads++ }

        override suspend fun wifiConnected() = wifiConnected.also { reads++ }

        override suspend fun internet() = internet.also { reads++ }

        override suspend fun wifiNetwork() = wifiNetwork.also { reads++ }

        override suspend fun ringer() = ringer.also { reads++ }

        override suspend fun phone(state: String) = Read.Value(state in states).also { reads++ }
    }

    private val phone = Phone()
    private val conditions = DeviceConditions.all(phone).associateBy { it.id }

    private suspend fun check(id: String, vararg args: Pair<String, Any?>): BuiltinResult =
        conditions.getValue(id).invoke(mapOf(*args), real)

    private suspend fun dryRun(id: String, vararg args: Pair<String, Any?>): BuiltinResult =
        conditions.getValue(id).invoke(mapOf(*args), dry)

    private fun BuiltinResult.value(): Any? = data["value"].also { assertTrue(ok, error) }

    @Test
    fun `a dry run says the condition and its permissions, and reads nothing`() = runTest {
        assertEquals(mapOf("text" to "כשהסוללה ב-20% או פחות"), dryRun("condition.battery.below", "percent" to 20).data)
        assertEquals(mapOf("text" to "כשהסוללה ב-15% או פחות"), dryRun("condition.battery.below").data)
        assertEquals(mapOf("text" to "בזמן טעינה"), dryRun("condition.charging").data)
        assertEquals(mapOf("text" to "כשאוזניות מחוברות"), dryRun("condition.headphones").data)
        assertEquals(
            mapOf(
                "text" to "כשהטלפון מחובר לרכב בבלוטות'",
                "permissions" to listOf("android.permission.BLUETOOTH_CONNECT"),
            ),
            dryRun("condition.bluetooth", "kind" to "car").data,
        )
        assertEquals("כשהטלפון מחובר ל-JBL Flip", dryRun("condition.bluetooth", "device" to " JBL Flip ").data["text"])
        assertEquals("כשהטלפון מחובר לבלוטות'", dryRun("condition.bluetooth").data["text"])
        assertEquals(mapOf("text" to "כשהטלפון מחובר לוויפי"), dryRun("condition.wifi").data)
        assertEquals(
            mapOf(
                "text" to "כשהטלפון מחובר לרשת Home",
                "permissions" to listOf(
                    "android.permission.ACCESS_FINE_LOCATION",
                    "android.permission.ACCESS_BACKGROUND_LOCATION",
                ),
            ),
            dryRun("condition.wifi", "network" to "Home").data,
        )
        assertEquals(mapOf("text" to "במצב שקט"), dryRun("condition.ringer", "mode" to "silent").data)
        assertEquals("במצב רטט", dryRun("condition.ringer", "mode" to "VIBRATE").data["text"])
        assertEquals("במצב צלצול", dryRun("condition.ringer", "mode" to "normal").data["text"])
        assertEquals(0, phone.reads)
    }

    @Test
    fun `arguments a condition cannot check fail in a dry run too`() = runTest {
        assertFalse(dryRun("condition.battery.below", "percent" to 0).ok)
        assertFalse(dryRun("condition.battery.below", "percent" to 100).ok)
        assertFalse(dryRun("condition.bluetooth", "kind" to "fridge").ok)
        assertFalse(dryRun("condition.ringer", "mode" to "loud").ok)
        assertFalse(dryRun("condition.ringer").ok)
        assertEquals(0, phone.reads)
    }

    @Test
    fun `the battery is at the percentage or below, and the phone is charging when it is on power`() = runTest {
        phone.battery = Read.Value(Battery(20, charging = false))
        val low = check("condition.battery.below", "percent" to 20)
        assertEquals(true, low.value())
        assertEquals(20L, low.data["level"])
        assertEquals("כשהסוללה ב-20% או פחות", low.data["text"])
        assertEquals(false, check("condition.battery.below", "percent" to "19%").value())
        assertEquals(false, check("condition.battery.below").value(), "15 when none is said")
        assertEquals(false, check("condition.charging").value())

        phone.battery = Read.Value(Battery(100, charging = true))
        assertEquals(true, check("condition.charging").value())
        assertEquals(false, check("condition.battery.below", "percent" to 99).value())
        assertEquals(true, check("condition.battery.above", "percent" to 80).value())
        assertEquals("כשהסוללה מעל 50%", check("condition.battery.above").data["text"])
    }

    @Test
    fun `headphones and the ringer`() = runTest {
        assertEquals(false, check("condition.headphones").value())
        phone.headphones = Read.Value(true)
        assertEquals(true, check("condition.headphones").value())

        assertEquals(true, check("condition.ringer", "mode" to "normal").value())
        assertEquals(false, check("condition.ringer", "mode" to "silent").value())
        phone.ringer = Read.Value("vibrate")
        assertEquals(true, check("condition.ringer", "mode" to "vibrate").value())
        assertEquals(false, check("condition.ringer", "mode" to "silent").value(), "vibrate is not silent")
    }

    @Test
    fun `Bluetooth matches any device, a kind by its class, or a name, which wins over the kind`() = runTest {
        assertEquals(false, check("condition.bluetooth").value())
        phone.bluetooth = Read.Value(
            listOf(BluetoothDevice("Galaxy Watch5 (A1B2)", 0x0704), BluetoothDevice("MAZDA", 0x0408)),
        )
        assertEquals(true, check("condition.bluetooth").value())
        assertEquals(true, check("condition.bluetooth", "kind" to "car").value())
        assertEquals(true, check("condition.bluetooth", "kind" to "watch").value())
        assertEquals(false, check("condition.bluetooth", "kind" to "speaker").value())
        assertEquals(true, check("condition.bluetooth", "device" to "galaxy  watch5").value())
        assertEquals(true, check("condition.bluetooth", "kind" to "speaker", "device" to "Mazda").value())
        assertEquals(false, check("condition.bluetooth", "kind" to "car", "device" to "Bose").value())
        // A device whose name Android does not tell is still a device of its kind.
        phone.bluetooth = Read.Value(listOf(BluetoothDevice(null, 0x0414)))
        assertEquals(true, check("condition.bluetooth", "kind" to "speaker").value())
        assertEquals(false, check("condition.bluetooth", "device" to "JBL").value())
    }

    @Test
    fun `Wi-Fi matches being connected, or a network by its name`() = runTest {
        assertEquals(false, check("condition.wifi").value())
        assertEquals(false, check("condition.wifi", "network" to "Home").value())
        phone.wifiConnected = Read.Value(true)
        phone.wifiNetwork = Read.Value("\"Home\"")
        assertEquals(true, check("condition.wifi").value())
        assertEquals(true, check("condition.wifi", "network" to "home").value())
        assertEquals(false, check("condition.wifi", "network" to "Office").value())
    }

    @Test
    fun `a condition that cannot read the phone fails, naming the permission that would let it`() = runTest {
        phone.bluetooth = Read.Denied(DeviceEvents.BLUETOOTH_CONNECT)
        val bluetooth = check("condition.bluetooth", "kind" to "car")
        assertFalse(bluetooth.ok)
        assertEquals("permission android.permission.BLUETOOTH_CONNECT", bluetooth.error)

        phone.wifiConnected = Read.Value(true)
        phone.wifiNetwork = Read.Denied(DeviceEvents.BACKGROUND_LOCATION)
        val home = check("condition.wifi", "network" to "Home")
        assertEquals("permission android.permission.ACCESS_BACKGROUND_LOCATION", home.error)
        assertEquals(true, check("condition.wifi").value(), "being on Wi-Fi needs no permission")
        // Off Wi-Fi, no network's name is needed to know the phone is not on Home.
        phone.wifiConnected = Read.Value(false)
        assertEquals(false, check("condition.wifi", "network" to "Home").value())

        phone.battery = Read.Unknown("no battery")
        assertEquals("no battery", check("condition.charging").error)
        assertNull(check("condition.charging").data["value"])
    }

    @Test
    fun `what the phone is doing`() = runTest {
        phone.states = setOf("call", "screen_on")
        assertEquals(true, check("condition.phone", "state" to "call").value())
        assertEquals(false, check("condition.phone", "state" to "locked").value())
        assertEquals(mapOf("text" to "בזמן שיחה"), dryRun("condition.phone", "state" to "call").data)
        assertFalse(dryRun("condition.phone", "state" to "asleep").ok)
        assertFalse(dryRun("condition.phone").ok)
    }

    @Test
    fun `the internet is there or not, over any network`() = runTest {
        assertEquals(mapOf("text" to "כשיש אינטרנט"), dryRun("condition.internet").data)
        assertEquals(false, check("condition.internet").value())
        phone.internet = Read.Value(true)
        assertEquals(true, check("condition.internet").value())
    }

    @Test
    fun `NONE says nothing, and the device conditions are in the catalog, not pure, with automations`() = runTest {
        assertEquals(Read.Unknown("no phone"), DeviceState.NONE.battery())
        assertEquals(
            setOf(
                "condition.battery.below",
                "condition.battery.above",
                "condition.charging",
                "condition.headphones",
                "condition.bluetooth",
                "condition.wifi",
                "condition.internet",
                "condition.ringer",
                "condition.phone",
            ),
            DeviceConditions.ids,
        )
        val pure = PureBuiltins.all().map { it.id }.toSet()
        val since6 = setOf("condition.phone", "condition.internet", "condition.battery.above")
        for (id in DeviceConditions.ids) {
            val spec = PureBuiltins.catalog.getValue(id)
            assertFalse(spec.pure, id)
            assertFalse(id in pure, id)
            assertEquals(if (id in since6) "0.6" else "0.4", spec.since, id)
        }
        assertEquals(
            setOf("android.permission.BLUETOOTH_CONNECT"),
            PureBuiltins.catalog.getValue("condition.bluetooth").permissions,
        )
        @Suppress("UNCHECKED_CAST")
        val wifi = DeviceConditions.all(DeviceState.NONE).single { it.id == "condition.wifi" }
            .invoke(mapOf("network" to "Home"), dry).data["permissions"] as List<String>
        assertEquals(PureBuiltins.catalog.getValue("condition.wifi").permissions, wifi.toSet())
    }

    @Test
    fun `Bluetooth kinds by the class of device`() {
        assertEquals("car", DeviceEvents.bluetoothKind(0x0420))
        assertEquals("car", DeviceEvents.bluetoothKind(0x0408))
        assertEquals("speaker", DeviceEvents.bluetoothKind(0x0414))
        assertEquals("watch", DeviceEvents.bluetoothKind(0x0704))
        assertEquals("headphones", DeviceEvents.bluetoothKind(0x0418))
        assertNull(DeviceEvents.bluetoothKind(0x0204), "a phone")
        assertNull(DeviceEvents.bluetoothKind(null))
        assertTrue(DeviceEvents.isNetwork(" \"Home Net\" ".trim(), "home  net"))
        assertFalse(DeviceEvents.isNetwork("Home", "Home 5G"))
    }
}

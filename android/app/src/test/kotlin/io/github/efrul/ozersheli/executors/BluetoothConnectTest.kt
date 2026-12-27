package io.github.efrul.ozersheli.executors

import android.Manifest
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import io.github.efrul.ozersheli.platform.BluetoothDevices
import io.github.efrul.ozersheli.platform.BluetoothRoot
import io.github.efrul.ozersheli.platform.MissingAccess
import io.github.efrul.ozersheli.platform.PairedDevice
import io.github.efrul.ozersheli.platform.Screens
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

/** `bluetooth.connect` and `bluetooth.devices`: "תתחברו לאוזניות", as the owner asked after the trial of 2026-12-25. */
class BluetoothConnectTest {
    private val context = BuiltinContext(LocalDateTime.parse("2026-12-25T16:00"))

    private class Phone(var devices: List<PairedDevice>) : BluetoothDevices {
        var exists = true
        var allowed = true
        var on = true
        var turnsOn = true
        var connects = true
        var root = false
        var answers = true
        val asked = mutableListOf<String>()

        override fun exists() = exists

        override fun allowed() = allowed

        override fun isOn() = on

        override suspend fun turnOn(): Boolean {
            on = turnsOn
            return on
        }

        override suspend fun paired() = devices.takeIf { on }.orEmpty()

        override suspend fun canConnect() = connects

        override fun rootWouldHelp() = root

        override suspend fun connect(device: PairedDevice, on: Boolean): Boolean {
            asked += (if (on) "+" else "-") + device.name
            return answers
        }
    }

    private val phone = Phone(
        listOf(
            PairedDevice("11:22:33:44:55:01", "JBL Flip 5", "speaker", connected = false),
            PairedDevice("11:22:33:44:55:02", "הסלון", "speaker", connected = false),
            PairedDevice("11:22:33:44:55:03", "האוזניות של נועם", "headphones", connected = false),
            PairedDevice("11:22:33:44:55:04", "Car Multimedia", "car", connected = true),
            PairedDevice("11:22:33:44:55:05", "Keyboard K380", null, connected = false),
        ),
    )
    private var opened = Screens.Opened.NOW
    private var panels = 0
    private val connect = BluetoothConnect(phone) {
        panels++
        opened
    }

    private suspend fun ask(device: String? = null, kind: String? = null, on: String = "on"): BuiltinResult =
        connect.invoke(mapOf("device" to device, "kind" to kind, "on" to on), context)

    private fun BuiltinResult.names() = (data["items"] as List<*>).map { (it as Map<*, *>)["name"] }

    @Test
    fun `by its name, as it is written or as it sounds`() = runTest {
        val flip = ask("ג'יי בי אל")
        assertEquals("התחברתי ל-JBL Flip 5.", flip.data["text"])
        assertEquals(true, flip.data["done"])
        assertEquals("התחברתי לסלון.", ask("הסלון").data["text"])
        ask("רמקול הסלון")
        ask("הרמקול של הסלון")
        ask("אוזניות של נועם")
        assertEquals(listOf("+JBL Flip 5", "+הסלון", "+הסלון", "+הסלון", "+האוזניות של נועם"), phone.asked)
    }

    @Test
    fun `by what it is, and several of a kind are a question`() = runTest {
        assertEquals("התחברתי לאוזניות של נועם.", ask(kind = "headphones").data["text"])
        val speakers = ask(kind = "speaker")
        assertEquals("לאיזה מכשיר להתחבר?", speakers.data["text"])
        assertEquals(listOf("JBL Flip 5", "הסלון"), speakers.names())
        val row = (speakers.data["items"] as List<*>).first() as Map<*, *>
        assertEquals("להתחבר ל-JBL Flip 5", row["request"])
        assertEquals("רמקול", row["detail"])
        assertEquals("a speaker has none of its own", "bluetooth", row["icon"])
        // Of two, the one that is not connected yet is the one that is meant.
        phone.devices = phone.devices.map { if (it.name == "הסלון") it.copy(connected = true) else it }
        assertEquals("התחברתי ל-JBL Flip 5.", ask(kind = "speaker").data["text"])
    }

    @Test
    fun `headphones that are called by their brand are the ones of that name, before the others`() = runTest {
        phone.devices += PairedDevice("11:22:33:44:55:06", "AirPods Pro", "headphones", connected = false)
        assertEquals("התחברתי ל-AirPods Pro.", ask(kind = "airpods").data["text"])
        assertEquals(
            "the word alone is not one of them",
            listOf("האוזניות של נועם", "AirPods Pro"),
            ask(kind = "headphones").names(),
        )
        assertEquals("whose they are says more", "האוזניות של נועם", ask("נועם", "airpods").data["name"])
        // Nobody is called so: any headphones, and a question among several.
        assertEquals(listOf("האוזניות של נועם", "AirPods Pro"), ask(kind = "buds").names())
        phone.devices = phone.devices.filter { it.kind != "headphones" }
        assertEquals("לא מצאתי אוזניות בין המכשירים שמותאמים לטלפון.", ask(kind = "buds").data["text"])
    }

    @Test
    fun `with neither, it asks which, and disconnecting takes the only one that is connected`() = runTest {
        val which = ask()
        assertEquals("לאיזה מכשיר להתחבר?", which.data["text"])
        assertEquals("not the one that is connected", 4, which.names().size)
        assertEquals("להתחבר לסלון", ((which.data["items"] as List<*>)[1] as Map<*, *>)["request"])
        assertEquals("התנתקתי מ-Car Multimedia.", ask(on = "off").data["text"])
        assertEquals(listOf("-Car Multimedia"), phone.asked)
    }

    @Test
    fun `what is so already stays as it is`() = runTest {
        val car = ask(kind = "car")
        assertEquals("הטלפון כבר מחובר ל-Car Multimedia.", car.data["text"])
        assertEquals(true, car.data["done"])
        assertEquals("הטלפון לא מחובר ל-JBL Flip 5.", ask("JBL", on = "off").data["text"])
        assertEquals(emptyList<String>(), phone.asked)
    }

    @Test
    fun `a name that no device has offers the ones there are`() = runTest {
        val none = ask("הגפן")
        assertEquals("לא מצאתי מכשיר מותאם בשם הגפן.", none.data["text"])
        assertEquals("לאיזה מכשיר להתחבר?", none.data["ask"])
        assertEquals(5, none.names().size)
        assertEquals("לא מצאתי שעון בין המכשירים שמותאמים לטלפון.", ask(kind = "watch").data["text"])
        assertEquals(
            "שום מכשיר לא מחובר עכשיו.",
            run {
                phone.devices = phone.devices.map { it.copy(connected = false) }
                ask(on = "off")
            }.data["text"],
        )
    }

    @Test
    fun `a device that does not answer is told of as it is`() = runTest {
        phone.answers = false
        val none = ask("JBL")
        assertTrue(none.ok)
        assertEquals(false, none.data["done"])
        assertEquals(
            "לא הצלחתי להתחבר ל-JBL Flip 5. אולי המכשיר כבוי, רחוק, או מחובר לטלפון אחר.",
            none.data["text"],
        )
        assertEquals("לא הצלחתי להתנתק מ-Car Multimedia.", ask(kind = "car", on = "off").data["text"])
    }

    @Test
    fun `where only the user may connect, the settings open and say which`() = runTest {
        phone.connects = false
        val by = ask("JBL")
        assertEquals("panel", by.data["via"])
        assertEquals(1, panels)
        assertEquals(
            "פתחתי את הגדרות הבלוטות׳, ושם נוגעים ב-JBL Flip 5. אנדרואיד לא נותן לאפליקציה לעשות את זה לבד.",
            by.data["text"],
        )
        phone.root = true
        assertTrue(
            (ask("JBL").data["text"] as String).endsWith("אחרי שמפעילים \"פעולות רוט\" בהגדרות העוזר, זה קורה לבד."),
        )
        // Nobody looks at the assistant: the settings wait for a tap.
        opened = Screens.Opened.BY_TAP
        assertTrue(ask("JBL").waiting)
        opened = Screens.Opened.NO
        assertFalse(ask("JBL").ok)
    }

    @Test
    fun `Bluetooth that is off is turned on first, or its settings open`() = runTest {
        phone.on = false
        assertEquals("הבלוטות׳ כבוי, ושום מכשיר לא מחובר.", ask("JBL", on = "off").data["text"])
        assertEquals("התחברתי ל-JBL Flip 5.", ask("JBL").data["text"])
        phone.on = false
        phone.turnsOn = false
        val off = ask("JBL")
        assertEquals("panel", off.data["via"])
        assertTrue((off.data["text"] as String).startsWith("הבלוטות׳ כבוי."))
    }

    @Test
    fun `without access, or without Bluetooth, it fails with the reason`() = runTest {
        phone.allowed = false
        assertEquals(Manifest.permission.BLUETOOTH_CONNECT, MissingAccess.permission(ask("JBL").error))
        assertEquals(
            Manifest.permission.BLUETOOTH_CONNECT,
            MissingAccess.permission(BluetoothList(phone).invoke(emptyMap(), context).error),
        )
        phone.exists = false
        assertFalse(ask("JBL").ok)
        phone.exists = true
        phone.allowed = true
        phone.devices = emptyList()
        assertTrue((ask("JBL").data["text"] as String).startsWith("אין מכשיר שמותאם לטלפון."))
    }

    @Test
    fun `an automation is checked without connecting`() = runTest {
        assertTrue(connect.invoke(mapOf("device" to "JBL"), context.copy(dryRun = true)).ok)
        assertEquals(emptyList<String>(), phone.asked)
        assertEquals(0, panels)
    }

    @Test
    fun `what is connected, and whether to connect another`() = runTest {
        suspend fun list() = BluetoothList(phone).invoke(emptyMap(), context).data
        assertEquals("מחובר עכשיו: Car Multimedia.", list()["text"])
        assertEquals("להתחבר לאחד מהם?", list()["ask"])
        val first = (list()["items"] as List<*>).first() as Map<*, *>
        assertEquals("רכב · מחובר", first["detail"])
        assertEquals("car", first["icon"])
        assertEquals("להתנתק מ-Car Multimedia", first["request"])
        phone.devices = phone.devices.filter { it.kind == "headphones" }
        assertEquals("שום מכשיר לא מחובר עכשיו. מותאמים לטלפון: האוזניות של נועם.", list()["text"])
        assertEquals("להתחבר לאוזניות של נועם?", list()["ask"])
        phone.on = false
        assertEquals("הבלוטות׳ כבוי.", list()["text"])
        assertNull(list()["ask"])
    }

    @Test
    fun `the root command takes an address and nothing else`() {
        val apk = "/data/app/~~a1==/io.github.efrul.ozersheli-b2==/base.apk"
        assertEquals(
            "CLASSPATH='$apk' app_process /system/bin io.github.efrul.ozersheli.platform.BluetoothRoot connect " +
                "11:22:33:44:55:01",
            BluetoothRoot.command(apk, "11:22:33:44:55:01", on = true),
        )
        for (bad in listOf("11:22:33:44:55", "11:22:33:44:55:01; reboot", "")) {
            assertThrows(IllegalArgumentException::class.java) { BluetoothRoot.command(apk, bad, on = true) }
        }
        assertThrows(IllegalArgumentException::class.java) {
            BluetoothRoot.command("/data/app/x'; reboot; '", "11:22:33:44:55:01", on = true)
        }
    }
}

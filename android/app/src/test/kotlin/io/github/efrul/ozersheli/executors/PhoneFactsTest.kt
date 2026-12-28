package io.github.efrul.ozersheli.executors

import android.Manifest
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.builtins.DeviceState
import io.github.efrul.ozersheli.builtins.Read
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.platform.BluetoothDevices
import io.github.efrul.ozersheli.platform.MissingAccess
import io.github.efrul.ozersheli.platform.PairedDevice
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowBuild
import java.lang.reflect.Proxy
import java.time.Duration
import java.time.LocalDateTime
import java.time.ZoneId

/** "כמה סוללה יש לאוזניות", "לאיזה וויפי אני מחובר" and "כמה זמן הטלפון דולק". */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = android.app.Application::class)
class PhoneFactsTest {
    private val context = BuiltinContext(LocalDateTime.parse("2026-12-28T16:00"))

    private class Phone(val devices: List<PairedDevice>, val on: Boolean = true) : BluetoothDevices {
        override fun exists() = true

        override fun allowed() = true

        override fun isOn() = on

        override suspend fun turnOn() = on

        override suspend fun paired() = devices

        override suspend fun canConnect() = false

        override fun rootWouldHelp() = false

        override suspend fun connect(device: PairedDevice, on: Boolean) = false
    }

    private val buds = PairedDevice("1", "Buds", "headphones", connected = true, battery = 80)
    private val car = PairedDevice("2", "Car Multimedia", "car", connected = true)
    private val speaker = PairedDevice("3", "JBL Flip 5", "speaker", connected = false)

    private suspend fun battery(devices: List<PairedDevice>, device: String? = null, kind: String? = null) =
        BluetoothBattery(Phone(devices)).invoke(mapOf("device" to device, "kind" to kind), context).data

    @Test
    fun `the battery of the headphones that are connected, and not of the phone`() = runTest {
        val said = battery(listOf(buds, car, speaker), kind = "headphones")
        assertEquals("הסוללה של Buds ב-80%.", said["text"])
        assertEquals(80, said["percent"])
        assertEquals("הסוללה של Buds ב-80%.", battery(listOf(buds, car), device = "Buds")["text"])
    }

    @Test
    fun `a device that is not connected, or that does not tell`() = runTest {
        assertEquals(
            "JBL Flip 5: לא מחובר עכשיו, ולכן אי אפשר לדעת כמה סוללה נשארה.",
            battery(listOf(buds, speaker), kind = "speaker")["text"],
        )
        assertEquals(
            "Car Multimedia: המכשיר הזה לא מוסר לטלפון כמה סוללה נשארה.",
            battery(listOf(buds, car), kind = "car")["text"],
        )
        assertEquals("רמקול: שום מכשיר כזה לא מחובר עכשיו.", battery(listOf(buds), kind = "speaker")["text"])
    }

    @Test
    fun `without a name it is each of the connected ones`() = runTest {
        assertEquals(
            "הסוללה של Buds ב-80%. Car Multimedia: המכשיר הזה לא מוסר לטלפון כמה סוללה נשארה.",
            battery(listOf(buds, car, speaker))["text"],
        )
        assertEquals("שום מכשיר לא מחובר עכשיו.", battery(listOf(speaker))["text"])
        val off = BluetoothBattery(Phone(listOf(buds), on = false)).invoke(emptyMap(), context)
        assertEquals("הבלוטות׳ כבוי, ושום מכשיר לא מחובר.", off.data["text"])
    }

    private fun wifi(read: Read<String?>) = WifiNetwork(
        Proxy.newProxyInstance(javaClass.classLoader, arrayOf(DeviceState::class.java)) { _, method, _ ->
            check(method.name == "wifiNetwork")
            read
        } as DeviceState,
    )

    @Test
    fun `the name of the network, and what is missing to know it`() = runTest {
        assertEquals("הטלפון מחובר לוויפי \"בית\".", wifi(Read.Value("בית")).invoke(emptyMap(), context).data["text"])
        assertEquals("הטלפון לא מחובר לוויפי.", wifi(Read.Value(null)).invoke(emptyMap(), context).data["text"])
        val denied = wifi(Read.Denied(Manifest.permission.ACCESS_FINE_LOCATION)).invoke(emptyMap(), context)
        assertFalse(denied.ok)
        assertEquals(MissingAccess.reason(Manifest.permission.ACCESS_FINE_LOCATION), denied.error)
        assertEquals(
            "הטלפון מחובר לוויפי, אבל אנדרואיד מוסר את השם של הרשת רק כשהמיקום דלוק.",
            wifi(Read.Unknown("off")).invoke(emptyMap(), context).data["text"],
        )
    }

    @Test
    fun `the version, the model, and since when the phone is on`() = runTest {
        ShadowBuild.setVersionRelease("16")
        ShadowBuild.setVersionSecurityPatch("2026-11-05")
        ShadowBuild.setManufacturer("samsung")
        ShadowBuild.setModel("SM-S911B")
        val about = PhoneAbout { Duration.ofHours(26) }
        suspend fun ask(what: String) = about.invoke(mapOf("what" to what), context).data["text"]
        assertEquals("אנדרואיד 16, עם עדכון אבטחה מ-5 בנובמבר 2026.", ask("version"))
        assertEquals("הדגם: Samsung SM-S911B.", ask("model"))
        assertEquals("הטלפון דולק מאז אתמול ב-14:00.", ask("uptime"))
    }

    @Test
    fun `since when the phone is on, over the night that the clock changed`() = runTest {
        // Turned on on Thursday at 20:00; on Friday at 2:00 the summer time began.
        val saturday = BuiltinContext(LocalDateTime.parse("2026-03-28T12:00"), zone = ZoneId.of("Asia/Jerusalem"))
        val said = PhoneAbout { Duration.ofHours(39) }.invoke(mapOf("what" to "uptime"), saturday).data["text"]
        assertTrue("$said", "$said".endsWith(" ב-20:00."))
    }
}

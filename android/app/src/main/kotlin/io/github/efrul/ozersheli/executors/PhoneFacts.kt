package io.github.efrul.ozersheli.executors

import android.Manifest
import android.os.Build
import android.os.SystemClock
import io.github.efrul.ozersheli.builtins.DeviceEvents
import io.github.efrul.ozersheli.builtins.DeviceState
import io.github.efrul.ozersheli.builtins.Read
import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import io.github.efrul.ozersheli.platform.BluetoothDevices
import io.github.efrul.ozersheli.platform.HebrewDates
import io.github.efrul.ozersheli.platform.MissingAccess
import io.github.efrul.ozersheli.platform.PairedDevice
import java.time.Duration
import java.time.LocalDate

/**
 * `bluetooth.battery { device?, kind? }`: how much battery the connected Bluetooth device has, or each of them when none
 * was named → `percent` (of the only one), `name` and `text` ("הסוללה של JBL Flip 5 ב-80%."). Many devices tell it to the
 * phone, and of one that does not the answer says so. Without BLUETOOTH_CONNECT it fails, and the card asks for it.
 */
class BluetoothBattery(private val devices: BluetoothDevices) : Builtin {
    override val id = "bluetooth.battery"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        BluetoothLines.closed(devices)?.let { return it }
        if (!devices.isOn()) return said("הבלוטות׳ כבוי, ושום מכשיר לא מחובר.")
        val device = Args.string(args, "device")
        val kind = Args.string(args, "kind")
        val paired = devices.paired()
        val connected = paired.filter { it.connected }
        val found = BluetoothLines.find(connected, device, kind, on = false)
        if (found.isNotEmpty()) return said(found.joinToString(" ", transform = ::lineOf), found.singleOrNull())
        val away = if (device == null && kind == null) null else BluetoothLines.find(paired, device, kind, on = true)
        val what = kind?.let { DeviceEvents.BLUETOOTH_KINDS[BluetoothLines.kindOf(it)] }
        return said(
            when {
                away?.size == 1 -> "${away.single().name}: לא מחובר עכשיו, ולכן אי אפשר לדעת כמה סוללה נשארה."
                device != null -> "לא מצאתי מכשיר מחובר בשם $device."
                what != null -> "$what: שום מכשיר כזה לא מחובר עכשיו."
                else -> "שום מכשיר לא מחובר עכשיו."
            },
        )
    }

    private fun lineOf(device: PairedDevice): String = device.battery?.let { "הסוללה של ${device.name} ב-$it%." }
        ?: "${device.name}: המכשיר הזה לא מוסר לטלפון כמה סוללה נשארה."

    private fun said(text: String, device: PairedDevice? = null) =
        BuiltinResult(data = mapOf("name" to device?.name, "percent" to device?.battery, "text" to text))
}

/**
 * `wifi.network`: the Wi-Fi that the phone is on → `connected`, `name` and `text` ("הטלפון מחובר ל-Home."). Android tells
 * the name only to an app that may know the location, while location is on: without it this fails, and the card asks.
 */
class WifiNetwork(private val state: DeviceState) : Builtin {
    override val id = "wifi.network"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult =
        when (val network = state.wifiNetwork()) {
            is Read.Value -> {
                val name = network.value
                val text = if (name == null) "הטלפון לא מחובר לוויפי." else "הטלפון מחובר לוויפי \"$name\"."
                BuiltinResult(data = mapOf("connected" to (name != null), "name" to name, "text" to text))
            }

            is Read.Denied -> if (network.permission == Manifest.permission.ACCESS_FINE_LOCATION) {
                BuiltinResult.fail(MissingAccess.reason(network.permission))
            } else {
                nameless()
            }

            is Read.Unknown -> nameless()
        }

    private fun nameless() = BuiltinResult(
        data = mapOf(
            "connected" to true,
            "name" to null,
            "text" to "הטלפון מחובר לוויפי, אבל אנדרואיד מוסר את השם של הרשת רק כשהמיקום דלוק.",
        ),
    )
}

/**
 * `phone.about { what }`: `version` of Android, with the date of its security update, `model` of the phone, or for how
 * long it is on (`uptime`) → `text`.
 */
class PhoneAbout(private val onFor: () -> Duration = { Duration.ofMillis(SystemClock.elapsedRealtime()) }) : Builtin {
    override val id = "phone.about"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val text = when (val what = Args.string(args, "what")) {
            "version" -> "אנדרואיד ${Build.VERSION.RELEASE}${patch()}."
            "model" -> "הדגם: ${model()}."
            "uptime" -> uptime(context)
            else -> return BuiltinResult.fail("unknown: $what")
        }
        return BuiltinResult(data = mapOf("text" to text))
    }

    private fun patch(): String {
        val date = runCatching { LocalDate.parse(Build.VERSION.SECURITY_PATCH) }.getOrNull() ?: return ""
        return ", עם עדכון אבטחה מ-${HebrewDates.dayMonth(date)} ${date.year}"
    }

    /** "Samsung SM-S911B": the maker is not said twice when the name of the model begins with it. */
    private fun model(): String {
        val maker = Build.MANUFACTURER.replaceFirstChar(Char::uppercase)
        return if (Build.MODEL.startsWith(maker, ignoreCase = true)) Build.MODEL else "$maker ${Build.MODEL}"
    }

    private fun uptime(context: BuiltinContext): String {
        val since = context.zoned.minus(onFor())
        val day = Agenda.dayLabel(since.toLocalDate(), context.now.toLocalDate())
        return "הטלפון דולק מאז $day ב-${HebrewDates.time(since.toLocalTime())}."
    }
}

package io.github.efrul.ozersheli.builtins

import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import io.github.efrul.ozersheli.engine.Values
import kotlin.math.floor

/*
 * Device triggers (docs/platform/automation.md §3). The app watches the device and runs the automation when the event
 * comes. Asked like a query (when the automation is saved, and again when the app arms it), a device trigger answers
 * what to watch instead of a time: `watch` (one of [DeviceEvents]), its arguments read and normalized, which the app
 * matches each event against, `text`, how the automation card says it, and `permissions` when the app needs one to
 * see the event. The engine asks for those permissions before it offers to save the automation.
 */

/** The events device triggers watch (`watch`), and the values their `state` takes. */
object DeviceEvents {
    /** The battery level falls to `percent` or below. */
    const val BATTERY_LOW = "battery_low"

    /** The phone is put on charge, taken off it, or the battery is full while charging: `state`. */
    const val POWER = "power"

    /** Headphones are connected or disconnected, wired or Bluetooth: `state`. */
    const val HEADPHONES = "headphones"

    /** A Bluetooth device connects or disconnects: `state`, and `kind` or `device` to keep to one. */
    const val BLUETOOTH = "bluetooth"

    /** The phone joins or leaves Wi-Fi: `state`, and `network` to keep to one network. */
    const val WIFI = "wifi"

    const val CONNECTED = "connected"
    const val DISCONNECTED = "disconnected"
    const val FULL = "full"

    /** Kinds of Bluetooth device (`kind`), by the class the device reports, and how the card names each. */
    val BLUETOOTH_KINDS: Map<String, String> = linkedMapOf(
        "car" to "רכב",
        "speaker" to "רמקול",
        "watch" to "שעון",
        "headphones" to "אוזניות",
    )

    const val BLUETOOTH_CONNECT = "android.permission.BLUETOOTH_CONNECT"
    const val FINE_LOCATION = "android.permission.ACCESS_FINE_LOCATION"
    const val BACKGROUND_LOCATION = "android.permission.ACCESS_BACKGROUND_LOCATION"
}

/** Reading the arguments of device triggers, and their answer. */
internal object DeviceArgs {
    /** `state`: one of [allowed], [DeviceEvents.CONNECTED] when missing. */
    fun state(args: Map<String, Any?>, vararg allowed: String): String {
        val state = Args.text(args, "state")?.lowercase() ?: return DeviceEvents.CONNECTED
        if (state !in allowed) throw ArgumentException("'state' is ${allowed.joinToString(" or ")}, not '$state'")
        return state
    }

    /** A whole percentage 1–99, as a number or as text ("20", "20%", "עשרים"); [default] when missing. */
    fun percent(args: Map<String, Any?>, name: String, default: Int): Int {
        val value = args[name]?.let { if (it is Number) it else Values.text(it).replace("%", "").trim() }
        val number = Args.number(mapOf(name to value), name) ?: return default
        if (number != floor(number) || number !in 1.0..99.0) {
            throw ArgumentException("'$name' is a whole percentage from 1 to 99, not ${Numbers.format(number)}")
        }
        return number.toInt()
    }

    /** The answer of a device trigger: `watch`, [values], `text` and, when the app needs any, `permissions`. */
    fun answer(
        watch: String,
        text: String,
        values: Map<String, Any?> = emptyMap(),
        permissions: List<String> = emptyList(),
    ) = BuiltinResult(
        data = buildMap {
            put("watch", watch)
            putAll(values.filterValues { it != null })
            put("text", text)
            if (permissions.isNotEmpty()) put("permissions", permissions)
        },
    )
}

/**
 * `trigger.battery.below { percent }`: when the battery level falls to `percent` or below (1–99,
 * [DEFAULT_PERCENT] when missing), once each time it does: the level has to rise above `percent` before it fires again.
 * Answers `watch: battery_low`, `percent` and `text` ("כשהסוללה יורדת ל-20%").
 */
class TriggerBatteryBelow : Builtin {
    override val id: String = "trigger.battery.below"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult = guarded {
        val percent = DeviceArgs.percent(args, "percent", DEFAULT_PERCENT)
        DeviceArgs.answer(DeviceEvents.BATTERY_LOW, "כשהסוללה יורדת ל-$percent%", mapOf("percent" to percent.toLong()))
    }

    companion object {
        /** Android's own low battery warning comes at 15%. */
        const val DEFAULT_PERCENT = 15
    }
}

/**
 * `trigger.charging { state }`: when the phone is put on charge (`connected`, the default), taken off it
 * (`disconnected`), or its battery is full while it charges (`full`). Answers `watch: power`, `state` and `text`
 * ("כשמחברים את הטלפון לטעינה").
 */
class TriggerCharging : Builtin {
    override val id: String = "trigger.charging"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult = guarded {
        val state = DeviceArgs.state(args, DeviceEvents.CONNECTED, DeviceEvents.DISCONNECTED, DeviceEvents.FULL)
        val text = when (state) {
            DeviceEvents.CONNECTED -> "כשמחברים את הטלפון לטעינה"
            DeviceEvents.DISCONNECTED -> "כשמנתקים את הטלפון מהטעינה"
            else -> "כשהסוללה מתמלאת"
        }
        DeviceArgs.answer(DeviceEvents.POWER, text, mapOf("state" to state))
    }
}

/**
 * `trigger.headphones { state }`: when headphones or a headset are connected (`connected`, the default) or
 * disconnected (`disconnected`), wired, USB or Bluetooth. Answers `watch: headphones`, `state` and `text`
 * ("כשמחברים אוזניות").
 */
class TriggerHeadphones : Builtin {
    override val id: String = "trigger.headphones"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult = guarded {
        val state = DeviceArgs.state(args, DeviceEvents.CONNECTED, DeviceEvents.DISCONNECTED)
        val text = if (state == DeviceEvents.CONNECTED) "כשמחברים אוזניות" else "כשמנתקים אוזניות"
        DeviceArgs.answer(DeviceEvents.HEADPHONES, text, mapOf("state" to state))
    }
}

/**
 * `trigger.bluetooth { state, kind, device }`: when a Bluetooth device connects (`connected`, the default) or
 * disconnects (`disconnected`): any device, a device of `kind` ([DeviceEvents.BLUETOOTH_KINDS]: `car`, `speaker`,
 * `watch`, `headphones`), or the device whose name contains `device`, which wins over `kind`. Answers
 * `watch: bluetooth`, `state`, `kind`, `device`, `text` ("כשהטלפון מתחבר לרכב בבלוטות'") and `permissions`:
 * `BLUETOOTH_CONNECT`, which Android 12 and later ask for before an app sees Bluetooth connections.
 */
class TriggerBluetooth : Builtin {
    override val id: String = "trigger.bluetooth"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult = guarded {
        val state = DeviceArgs.state(args, DeviceEvents.CONNECTED, DeviceEvents.DISCONNECTED)
        val kind = Args.text(args, "kind")?.lowercase()?.also {
            if (it !in DeviceEvents.BLUETOOTH_KINDS) {
                throw ArgumentException("unknown kind '$it' (${DeviceEvents.BLUETOOTH_KINDS.keys.joinToString(", ")})")
            }
        }
        val device = Args.text(args, "device")
        val noun = kind?.let { DeviceEvents.BLUETOOTH_KINDS.getValue(it) }
        val connected = state == DeviceEvents.CONNECTED
        val text = when {
            device != null -> if (connected) "כשהטלפון מתחבר ל-$device" else "כשהטלפון מתנתק מ-$device"
            noun != null -> if (connected) "כשהטלפון מתחבר ל$noun בבלוטות'" else "כשהטלפון מתנתק מה$noun"
            else -> if (connected) "כשהטלפון מתחבר לבלוטות'" else "כשהטלפון מתנתק מהבלוטות'"
        }
        DeviceArgs.answer(
            DeviceEvents.BLUETOOTH,
            text,
            mapOf("state" to state, "kind" to kind, "device" to device),
            listOf(DeviceEvents.BLUETOOTH_CONNECT),
        )
    }
}

/**
 * `trigger.wifi { state, network }`: when the phone joins Wi-Fi (`connected`, the default) or leaves it
 * (`disconnected`): any network, or the network named `network`. Answers `watch: wifi`, `state`, `network`, `text`
 * ("כשהטלפון מתחבר לרשת Home") and, with a `network`, `permissions`: Android gives an app the name of a network only
 * with precise location, and in the background with location all the time.
 */
class TriggerWifi : Builtin {
    override val id: String = "trigger.wifi"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult = guarded {
        val state = DeviceArgs.state(args, DeviceEvents.CONNECTED, DeviceEvents.DISCONNECTED)
        val network = Args.text(args, "network")
        val connected = state == DeviceEvents.CONNECTED
        val text = when {
            network != null -> if (connected) "כשהטלפון מתחבר לרשת $network" else "כשהטלפון מתנתק מהרשת $network"
            else -> if (connected) "כשהטלפון מתחבר לוויפי" else "כשהטלפון מתנתק מהוויפי"
        }
        val permissions =
            if (network != null) listOf(DeviceEvents.FINE_LOCATION, DeviceEvents.BACKGROUND_LOCATION) else emptyList()
        DeviceArgs.answer(DeviceEvents.WIFI, text, mapOf("state" to state, "network" to network), permissions)
    }
}

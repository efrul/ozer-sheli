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

    /** The battery level rises to `percent` or above. */
    const val BATTERY_HIGH = "battery_high"

    /** The phone is put on charge, taken off it, or the battery is full while charging: `state`. */
    const val POWER = "power"

    /** Headphones are connected or disconnected, wired or Bluetooth: `state`. */
    const val HEADPHONES = "headphones"

    /** A Bluetooth device connects or disconnects: `state`, and `kind` or `device` to keep to one. */
    const val BLUETOOTH = "bluetooth"

    /** The phone joins or leaves Wi-Fi: `state`, and `network` to keep to one network. */
    const val WIFI = "wifi"

    /** The internet comes back or is gone, over Wi-Fi or mobile data: `state`. */
    const val INTERNET = "internet"

    /** The phone arrives at a saved place or leaves it ([TriggerPlace]): `place` and `state`. */
    const val PLACE = "place"

    const val CONNECTED = "connected"
    const val DISCONNECTED = "disconnected"
    const val FULL = "full"

    /** The phone came into a place's circle ([PLACE]). */
    const val ARRIVE = "arrive"

    /** The phone went out of a place's circle ([PLACE]). */
    const val LEAVE = "leave"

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

    /**
     * The kinds of [BLUETOOTH_KINDS] by the Bluetooth class of device a device reports (major and minor class, as
     * Android's `BluetoothClass.getDeviceClass` gives it; Bluetooth SIG assigned numbers). A hands-free device is
     * counted as a car: car kits report it, and headsets usually report "wearable headset".
     */
    private val KIND_OF_CLASS: Map<Int, String> = mapOf(
        0x0420 to "car", // audio/video: car audio
        0x0408 to "car", // audio/video: hands-free
        0x0414 to "speaker", // audio/video: loudspeaker
        0x041C to "speaker", // audio/video: portable audio
        0x0428 to "speaker", // audio/video: hi-fi audio
        0x0704 to "watch", // wearable: wrist watch
        0x0404 to "headphones", // audio/video: wearable headset
        0x0418 to "headphones", // audio/video: headphones
    )

    /** The kind of [BLUETOOTH_KINDS] a device of [deviceClass] is, or null for any other device. */
    fun bluetoothKind(deviceClass: Int?): String? = deviceClass?.let { KIND_OF_CLASS[it] }

    /**
     * Whether a Bluetooth device named [name], of [deviceClass], is the one a trigger or condition asks about: any
     * device, one of [kind], or one whose name contains [device], which wins over [kind] (case and spaces aside).
     */
    fun isBluetoothDevice(name: String?, deviceClass: Int?, kind: String?, device: String?): Boolean = when {
        device != null -> name != null && fold(name).contains(fold(device))
        kind != null -> bluetoothKind(deviceClass) == kind
        else -> true
    }

    /** Whether a Wi-Fi network named [name] is [network], case and spaces aside. Android quotes names; quotes go. */
    fun isNetwork(name: String, network: String): Boolean = fold(name.removeSurrounding("\"")) == fold(network)

    /**
     * Whether [event], what the app saw on the phone, is the one a device trigger waits for: [armed] is the trigger's
     * answer when the automation was armed (`watch` and the values it keeps). The event says what happened, by its
     * `watch`:
     * - [BATTERY_LOW]: `level`, and `previous`, the level before it. It is the one when the level falls to `percent`
     *   or below from above it, so it comes once each time the battery runs down. Without `previous` (the first
     *   reading after the app started) the fall was not seen, and it is not.
     * - [BATTERY_HIGH]: the same, when the level rises to `percent` or above from below it.
     * - [POWER]: `state`, [CONNECTED], [DISCONNECTED] or [FULL].
     * - [HEADPHONES]: `state`.
     * - [BLUETOOTH]: `state`, and the device's name (`device`) and Bluetooth class of device (`class`), when Android
     *   tells them.
     * - [WIFI]: `state`, and the name of the network joined or left (`network`), when Android tells it. A trigger for
     *   one network is not the one for an event that does not name it.
     * - [PLACE]: `place` and `state`, [ARRIVE] or [LEAVE], once [PlacePresence] has made a proximity alert an event,
     *   and the `radius` of the circle it came from: a trigger with another radius waits for another circle.
     *
     * The events of the phone in use and of people are [PhoneEvents]', and those of the calendar [CalendarWatch]'s.
     */
    fun matches(armed: Map<String, Any?>, event: Map<String, Any?>): Boolean {
        val watch = text(armed["watch"]) ?: return false
        if (text(event["watch"]) != watch) return false
        if (watch == CalendarWatch.CHANGE) return CalendarWatch.matches(armed, event)
        if (watch in PhoneEvents.WATCHES) return PhoneEvents.matches(armed, event)
        if (watch == BATTERY_LOW) {
            val percent = number(armed["percent"]) ?: return false
            val level = number(event["level"]) ?: return false
            val previous = number(event["previous"]) ?: return false
            return previous > percent && level <= percent
        }
        if (watch == BATTERY_HIGH) {
            val percent = number(armed["percent"]) ?: return false
            val level = number(event["level"]) ?: return false
            val previous = number(event["previous"]) ?: return false
            return previous < percent && level >= percent
        }
        if (watch == PLACE) {
            val place = text(armed["place"]) ?: return false
            if (text(event["place"]) != place || text(event["state"]) != (text(armed["state"]) ?: ARRIVE)) return false
            val radius = number(event["radius"]) ?: return true
            return radius == (number(armed["radius"]) ?: TriggerPlace.DEFAULT_RADIUS.toDouble())
        }
        if ((text(event["state"]) ?: return false) != (text(armed["state"]) ?: CONNECTED)) return false
        return when (watch) {
            POWER, HEADPHONES, INTERNET -> true

            BLUETOOTH -> isBluetoothDevice(
                name = text(event["device"]),
                deviceClass = number(event["class"])?.toInt(),
                kind = text(armed["kind"]),
                device = text(armed["device"]),
            )

            WIFI -> {
                val network = text(armed["network"]) ?: return true
                val name = text(event["network"]) ?: return false
                isNetwork(name, network)
            }

            else -> false
        }
    }

    private fun text(value: Any?): String? = value?.toString()?.trim()?.ifEmpty { null }

    private fun number(value: Any?): Double? = when (value) {
        is Number -> value.toDouble()
        is String -> value.trim().toDoubleOrNull()
        else -> null
    }

    private fun fold(text: String): String = text.trim().lowercase().replace(Regex("\\s+"), " ")
}

/** Reading the arguments of device triggers, and their answer. */
internal object DeviceArgs {
    /** `state`: one of [allowed], [DeviceEvents.CONNECTED] when missing. */
    fun state(args: Map<String, Any?>, vararg allowed: String): String {
        val state = Args.text(args, "state")?.lowercase() ?: return DeviceEvents.CONNECTED
        if (state !in allowed) throw ArgumentException("'state' is ${allowed.joinToString(" or ")}, not '$state'")
        return state
    }

    /** `kind`: one of [DeviceEvents.BLUETOOTH_KINDS], or null when missing. */
    fun kind(args: Map<String, Any?>): String? = Args.text(args, "kind")?.lowercase()?.also {
        if (it !in DeviceEvents.BLUETOOTH_KINDS) {
            throw ArgumentException("unknown kind '$it' (${DeviceEvents.BLUETOOTH_KINDS.keys.joinToString(", ")})")
        }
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

    /**
     * The answer of a device trigger: `watch`, [values], `text` and, when the app needs any, `permissions`. A trigger
     * that has an end (the headphones are disconnected again, the phone leaves the place it came to) answers it too,
     * as `end`: the answer of the trigger for that end, with its `state` and `text` ("כשמנתקים אוזניות"), which
     * [DeviceEvents.matches] reads like the trigger's own (docs/platform/automation.md §3.1).
     */
    fun answer(
        watch: String,
        text: String,
        values: Map<String, Any?> = emptyMap(),
        permissions: List<String> = emptyList(),
        end: TriggerEnd? = null,
    ) = BuiltinResult(
        data = buildMap {
            put("watch", watch)
            putAll(values.filterValues { it != null })
            put("text", text)
            if (permissions.isNotEmpty()) put("permissions", permissions)
            if (end != null) {
                put(
                    "end",
                    buildMap {
                        put("watch", watch)
                        putAll(values.filterValues { it != null })
                        put("state", end.state)
                        put("text", end.text)
                    },
                )
            }
        },
    )

    /** How a trigger ends: the `state` of the event that ends it, and the words for it. */
    data class TriggerEnd(val state: String, val text: String)

    fun bluetoothText(connected: Boolean, kind: String?, device: String?): String {
        val noun = kind?.let { DeviceEvents.BLUETOOTH_KINDS.getValue(it) }
        return when {
            device != null -> if (connected) "כשהטלפון מתחבר ל-$device" else "כשהטלפון מתנתק מ-$device"
            noun != null -> if (connected) "כשהטלפון מתחבר ל$noun בבלוטות'" else "כשהטלפון מתנתק מה$noun"
            else -> if (connected) "כשהטלפון מתחבר לבלוטות'" else "כשהטלפון מתנתק מהבלוטות'"
        }
    }

    fun wifiText(connected: Boolean, network: String?): String = when {
        network != null -> if (connected) "כשהטלפון מתחבר לרשת $network" else "כשהטלפון מתנתק מהרשת $network"
        else -> if (connected) "כשהטלפון מתחבר לוויפי" else "כשהטלפון מתנתק מהוויפי"
    }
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
 * `trigger.battery.above { percent, reaches }`: when the battery level rises to `percent` or above (1–99,
 * [DEFAULT_PERCENT] when missing), once each time it does. `reaches: true` is of "מגיעה ל-20", which does not say
 * which way: under [HALF] percent the battery falls to it, and it is [TriggerBatteryBelow]. Answers `watch:
 * battery_high`, `percent` and `text` ("כשהסוללה עולה ל-80%").
 */
class TriggerBatteryAbove : Builtin {
    override val id: String = "trigger.battery.above"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult = guarded {
        val percent = DeviceArgs.percent(args, "percent", DEFAULT_PERCENT)
        val falls = args["reaches"]?.toString() == "true" && percent < HALF
        if (falls) return@guarded TriggerBatteryBelow().invoke(mapOf("percent" to percent), context)
        DeviceArgs.answer(DeviceEvents.BATTERY_HIGH, "כשהסוללה עולה ל-$percent%", mapOf("percent" to percent.toLong()))
    }

    companion object {
        /** Where chargers stop to spare the battery. */
        const val DEFAULT_PERCENT = 80
        const val HALF = 50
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
        val end = DeviceArgs.TriggerEnd(DeviceEvents.DISCONNECTED, "כשמנתקים את הטלפון מהטעינה")
            .takeIf { state == DeviceEvents.CONNECTED }
        DeviceArgs.answer(DeviceEvents.POWER, text, mapOf("state" to state), end = end)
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
        val end = DeviceArgs.TriggerEnd(DeviceEvents.DISCONNECTED, "כשמנתקים אוזניות")
            .takeIf { state == DeviceEvents.CONNECTED }
        DeviceArgs.answer(DeviceEvents.HEADPHONES, text, mapOf("state" to state), end = end)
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
        val kind = DeviceArgs.kind(args)
        val device = Args.text(args, "device")
        val connected = state == DeviceEvents.CONNECTED
        val end = DeviceArgs.TriggerEnd(DeviceEvents.DISCONNECTED, DeviceArgs.bluetoothText(false, kind, device))
            .takeIf { connected }
        DeviceArgs.answer(
            DeviceEvents.BLUETOOTH,
            DeviceArgs.bluetoothText(connected, kind, device),
            mapOf("state" to state, "kind" to kind, "device" to device),
            listOf(DeviceEvents.BLUETOOTH_CONNECT),
            end,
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
        val permissions =
            if (network != null) listOf(DeviceEvents.FINE_LOCATION, DeviceEvents.BACKGROUND_LOCATION) else emptyList()
        val end = DeviceArgs.TriggerEnd(DeviceEvents.DISCONNECTED, DeviceArgs.wifiText(false, network))
            .takeIf { connected }
        DeviceArgs.answer(
            DeviceEvents.WIFI,
            DeviceArgs.wifiText(connected, network),
            mapOf("state" to state, "network" to network),
            permissions,
            end,
        )
    }
}

/**
 * `trigger.internet { state }`: when the internet comes back (`connected`, the default) or is gone (`disconnected`),
 * over Wi-Fi or mobile data. Each is the end of the other. Answers `watch: internet`, `state` and `text`
 * ("כשאין אינטרנט").
 */
class TriggerInternet : Builtin {
    override val id: String = "trigger.internet"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult = guarded {
        val state = DeviceArgs.state(args, DeviceEvents.CONNECTED, DeviceEvents.DISCONNECTED)
        val connected = state == DeviceEvents.CONNECTED
        val other = if (connected) DeviceEvents.DISCONNECTED else DeviceEvents.CONNECTED
        DeviceArgs.answer(
            DeviceEvents.INTERNET,
            text(connected),
            mapOf("state" to state),
            end = DeviceArgs.TriggerEnd(other, text(!connected)),
        )
    }

    private fun text(connected: Boolean) = if (connected) "כשיש אינטרנט" else "כשאין אינטרנט"
}

package io.github.efrul.ozersheli.builtins

import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult

/*
 * Device conditions (docs/platform/automation.md §4): the battery, the charger, headphones, Bluetooth, Wi-Fi and the
 * ringer, checked when an automation's trigger fires, or when a request with "אם" runs. Each answers `value` and
 * `text`, as the pure conditions do. The logic is here, in the JVM; the app reads the phone ([DeviceState]).
 *
 * In a dry run (the question before saving an automation, and `ozer`) a device condition reads nothing: it answers its
 * `text`, `permissions` when the app needs one to read the phone, and no `value`, so a dry run goes on as if it held.
 * A condition that cannot read the phone fails, with "permission <name>" when a permission would let it, and the plan
 * runner then counts it as not checked (plan-ir.md §4).
 */

/** A read of the phone: [Value], or why there is none. */
sealed interface Read<out T> {
    data class Value<out T>(val value: T) : Read<T>

    /** Android tells this only with [permission], which is not granted. */
    data class Denied(val permission: String) : Read<Nothing>

    /** The phone could not say: [reason] (no battery service, location turned off…). */
    data class Unknown(val reason: String) : Read<Nothing>
}

/** The battery: its level, 0–100, and whether the phone is connected to power (also when it is full). */
data class Battery(val percent: Int, val charging: Boolean)

/** A connected Bluetooth device: its [name], when Android tells it, and its class ([DeviceEvents.bluetoothKind]). */
data class BluetoothDevice(val name: String?, val deviceClass: Int?)

/** What the phone is doing now, as device conditions read it. The app reads it from Android; tests give it. */
interface DeviceState {
    suspend fun battery(): Read<Battery>

    /** Whether headphones or a headset are connected: wired, USB or Bluetooth. */
    suspend fun headphones(): Read<Boolean>

    /** The Bluetooth devices connected now; none when Bluetooth is off. */
    suspend fun bluetooth(): Read<List<BluetoothDevice>>

    /** Whether the phone is connected to Wi-Fi. */
    suspend fun wifiConnected(): Read<Boolean>

    /** The name of the Wi-Fi network the phone is connected to, or null when it is not connected to one. */
    suspend fun wifiNetwork(): Read<String?>

    /** The ringer mode: one of [DeviceConditions.RINGER_MODES]. */
    suspend fun ringer(): Read<String>

    /** Whether the phone is in [state], one of [DeviceConditions.PHONE_STATES]. */
    suspend fun phone(state: String): Read<Boolean> = Read.Unknown("the phone does not say")

    /** The package of the app in front now, or that was before the assistant came over it; null when none was lately. */
    suspend fun appInFront(): Read<String?> = Read.Unknown("the phone does not say")

    /** The notifications that are on the phone now, each with the values of a [PhoneEvents.NOTIFICATION] event. */
    suspend fun notifications(): Read<List<Map<String, Any?>>> = Read.Unknown("the phone does not say")

    companion object {
        /** A phone that says nothing: for `ozer`, where device conditions only run dry. */
        val NONE: DeviceState = object : DeviceState {
            private val none = Read.Unknown("no phone")

            override suspend fun battery() = none

            override suspend fun headphones() = none

            override suspend fun bluetooth() = none

            override suspend fun wifiConnected() = none

            override suspend fun wifiNetwork() = none

            override suspend fun ringer() = none
        }
    }
}

/** The device conditions, and what they share. */
object DeviceConditions {
    /** Ringer modes (`mode` of `condition.ringer`, as of `ringer.set`), and how the card says each. */
    val RINGER_MODES: Map<String, String> = linkedMapOf(
        "silent" to "במצב שקט",
        "vibrate" to "במצב רטט",
        "normal" to "במצב צלצול",
    )

    /** The states of `condition.phone`, and how the card says each. */
    val PHONE_STATES: Map<String, String> = linkedMapOf(
        "locked" to "כשהטלפון נעול",
        "unlocked" to "כשהטלפון פתוח",
        "screen_on" to "כשהמסך דלוק",
        "screen_off" to "כשהמסך כבוי",
        "call" to "בזמן שיחה",
        "music" to "כשמתנגנת מוזיקה",
        "airplane" to "במצב טיסה",
        "saver" to "כשחיסכון בסוללה פועל",
        "dnd" to "כש\"נא לא להפריע\" פועל",
    )

    /** The device conditions, reading [device]; [apps] are those that a condition names. */
    fun all(device: DeviceState, apps: PhoneApps = PhoneApps.ANY): List<Builtin> = listOf(
        ConditionBatteryBelow(device),
        ConditionCharging(device),
        ConditionHeadphones(device),
        ConditionBluetooth(device),
        ConditionWifi(device),
        ConditionRinger(device),
        ConditionPhone(device),
        ConditionApp(device, apps),
        ConditionNotification(device, apps),
    )

    /** The ids of [all]. */
    val ids: Set<String> = all(DeviceState.NONE).map { it.id }.toSet()

    /**
     * A condition's answer: `value` when it was read (a dry run reads nothing), `text`, the [values] read, and
     * `permissions` when the app needs any to read the phone.
     */
    internal fun answer(
        value: Boolean?,
        text: String,
        values: Map<String, Any?> = emptyMap(),
        permissions: List<String> = emptyList(),
    ) = BuiltinResult(
        data = buildMap {
            if (value != null) put("value", value)
            putAll(values.filterValues { it != null })
            put("text", text)
            if (permissions.isNotEmpty()) put("permissions", permissions)
        },
    )

    /**
     * [read], answered by [answer] when there is a value, or the failure of a condition that cannot read the phone:
     * "permission <name>", as platform builtins say it, so the result card offers to ask for it.
     */
    internal inline fun <T> checked(read: Read<T>, answer: (T) -> BuiltinResult): BuiltinResult = when (read) {
        is Read.Value -> answer(read.value)
        is Read.Denied -> BuiltinResult.fail("permission ${read.permission}")
        is Read.Unknown -> BuiltinResult.fail(read.reason)
    }
}

/**
 * `condition.battery.below { percent }`: whether the battery is at `percent` or below (1–99,
 * [TriggerBatteryBelow.DEFAULT_PERCENT] when missing). Answers `value`, `level` (the battery level read) and `text`
 * ("כשהסוללה ב-20% או פחות").
 */
class ConditionBatteryBelow(private val device: DeviceState) : Builtin {
    override val id: String = "condition.battery.below"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult = guarded {
        val percent = DeviceArgs.percent(args, "percent", TriggerBatteryBelow.DEFAULT_PERCENT)
        val text = "כשהסוללה ב-$percent% או פחות"
        if (context.dryRun) return@guarded DeviceConditions.answer(null, text)
        DeviceConditions.checked(device.battery()) { battery ->
            DeviceConditions.answer(battery.percent <= percent, text, mapOf("level" to battery.percent.toLong()))
        }
    }
}

/** `condition.charging`: whether the phone is connected to power, charging or full. Answers `value` and `text`. */
class ConditionCharging(private val device: DeviceState) : Builtin {
    override val id: String = "condition.charging"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val text = "בזמן טעינה"
        if (context.dryRun) return DeviceConditions.answer(null, text)
        return DeviceConditions.checked(device.battery()) { DeviceConditions.answer(it.charging, text) }
    }
}

/** `condition.headphones`: whether headphones or a headset are connected, wired, USB or Bluetooth. */
class ConditionHeadphones(private val device: DeviceState) : Builtin {
    override val id: String = "condition.headphones"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val text = "כשאוזניות מחוברות"
        if (context.dryRun) return DeviceConditions.answer(null, text)
        return DeviceConditions.checked(device.headphones()) { DeviceConditions.answer(it, text) }
    }
}

/**
 * `condition.bluetooth { kind, device }`: whether a Bluetooth device is connected: any, one of `kind`
 * ([DeviceEvents.BLUETOOTH_KINDS], by the class it reports), or one whose name contains `device`, which wins over
 * `kind`. Answers `value`, `text` ("כשהטלפון מחובר לרכב בבלוטות'") and `permissions`: `BLUETOOTH_CONNECT`, which
 * Android 12 and later ask for before an app sees Bluetooth devices.
 */
class ConditionBluetooth(private val device: DeviceState) : Builtin {
    override val id: String = "condition.bluetooth"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult = guarded {
        val kind = DeviceArgs.kind(args)
        val name = Args.text(args, "device")
        val noun = kind?.let { DeviceEvents.BLUETOOTH_KINDS.getValue(it) }
        val text = when {
            name != null -> "כשהטלפון מחובר ל-$name"
            noun != null -> "כשהטלפון מחובר ל$noun בבלוטות'"
            else -> "כשהטלפון מחובר לבלוטות'"
        }
        val permissions = listOf(DeviceEvents.BLUETOOTH_CONNECT)
        if (context.dryRun) return@guarded DeviceConditions.answer(null, text, permissions = permissions)
        DeviceConditions.checked(device.bluetooth()) { devices ->
            val value = devices.any { DeviceEvents.isBluetoothDevice(it.name, it.deviceClass, kind, name) }
            DeviceConditions.answer(value, text, permissions = permissions)
        }
    }
}

/**
 * `condition.wifi { network }`: whether the phone is connected to Wi-Fi, or to the network named `network`. Answers
 * `value`, `text` ("כשהטלפון מחובר לרשת Home") and, with a `network`, `permissions`: Android gives an app the name of
 * a network only with precise location, and in the background with location all the time.
 */
class ConditionWifi(private val device: DeviceState) : Builtin {
    override val id: String = "condition.wifi"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val network = Args.text(args, "network")
        val text = if (network != null) "כשהטלפון מחובר לרשת $network" else "כשהטלפון מחובר לוויפי"
        val permissions =
            if (network != null) listOf(DeviceEvents.FINE_LOCATION, DeviceEvents.BACKGROUND_LOCATION) else emptyList()
        if (context.dryRun) return DeviceConditions.answer(null, text, permissions = permissions)
        if (network == null) {
            return DeviceConditions.checked(device.wifiConnected()) { DeviceConditions.answer(it, text) }
        }
        // Not being on Wi-Fi says enough, even without the permission that tells the network's name.
        val connected = device.wifiConnected()
        if (connected is Read.Value && !connected.value) {
            return DeviceConditions.answer(false, text, permissions = permissions)
        }
        return DeviceConditions.checked(device.wifiNetwork()) { name ->
            val value = name != null && DeviceEvents.isNetwork(name, network)
            DeviceConditions.answer(value, text, permissions = permissions)
        }
    }
}

/**
 * `condition.ringer { mode }`: whether the ringer is in `mode` ([DeviceConditions.RINGER_MODES]: `silent`, `vibrate`,
 * `normal`). Answers `value` and `text` ("במצב שקט").
 */
class ConditionRinger(private val device: DeviceState) : Builtin {
    override val id: String = "condition.ringer"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult = guarded {
        val modes = DeviceConditions.RINGER_MODES
        val mode = Args.requireText(args, "mode").lowercase()
        val text = modes[mode] ?: throw ArgumentException("unknown mode '$mode' (${modes.keys.joinToString(", ")})")
        if (context.dryRun) return@guarded DeviceConditions.answer(null, text)
        DeviceConditions.checked(device.ringer()) { DeviceConditions.answer(it == mode, text) }
    }
}

/**
 * `condition.phone { state }`: whether the phone is in `state` ([DeviceConditions.PHONE_STATES]: `locked`, `call`,
 * `music`…). Answers `value` and `text` ("כשהטלפון נעול"). Android tells all of them without a permission.
 */
class ConditionPhone(private val device: DeviceState) : Builtin {
    override val id: String = "condition.phone"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult = guarded {
        val states = DeviceConditions.PHONE_STATES
        val state = Args.requireText(args, "state").lowercase()
        val text =
            states[state] ?: throw ArgumentException("unknown state '$state' (${states.keys.joinToString(", ")})")
        if (context.dryRun) return@guarded DeviceConditions.answer(null, text)
        DeviceConditions.checked(device.phone(state)) { DeviceConditions.answer(it, text) }
    }
}

/**
 * `condition.app { app }`: whether `app` (its name or its package) is the one in use now, also under the assistant. Fails
 * with `app not found` when [apps] has none by that name. Answers `value`, `text` ("כשהאפליקציה וייז פתוחה") and `permissions`: usage
 * access, which tells which app is in front.
 */
class ConditionApp(private val device: DeviceState, private val apps: PhoneApps) : Builtin {
    override val id: String = "condition.app"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult = guarded {
        val app = apps.find(Args.requireText(args, "app")) ?: throw ArgumentException("app not found")
        val text = "כשהאפליקציה ${app.label} פתוחה"
        val permissions = listOf(PhoneEvents.USAGE_ACCESS)
        if (context.dryRun) return@guarded DeviceConditions.answer(null, text, permissions = permissions)
        DeviceConditions.checked(device.appInFront()) { front ->
            DeviceConditions.answer(front == app.packageName, text, permissions = permissions)
        }
    }
}

/**
 * `condition.notification { kind, from, app, words }`: whether a notification is on the phone now: any, a message that
 * somebody wrote (`kind: message`), one from a person or a group (`from`), of `app`, or with `words`, as
 * `trigger.notification` reads them. Answers `value`, `text` ("כשיש הודעה
 * מאמא") and `permissions`: notification access.
 */
class ConditionNotification(private val device: DeviceState, private val apps: PhoneApps) : Builtin {
    override val id: String = "condition.notification"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult = guarded {
        val kind = Args.text(args, "kind")?.lowercase()
        if (kind != null && kind != PhoneEvents.MESSAGE) {
            throw ArgumentException("'kind' is ${PhoneEvents.MESSAGE}, not '$kind'")
        }
        val from = Args.text(args, "from")
        val app = Args.text(args, "app")?.let { apps.find(it) ?: throw ArgumentException("app not found") }
        val words = Args.text(args, "words")
        val text = buildString {
            append(if (kind != null || from != null) "כשיש הודעה" else "כשיש התראה")
            if (from != null) append(" ${PhoneArgs.prefixed('מ', from)}")
            if (app != null) append(" ${PhoneArgs.prefixed(if (from == null) 'מ' else 'ב', app.label)}")
            if (words != null) append(" עם המילים \"$words\"")
        }
        val permissions = listOf(PhoneEvents.NOTIFICATION_ACCESS)
        if (context.dryRun) return@guarded DeviceConditions.answer(null, text, permissions = permissions)
        val wanted = mapOf(
            "watch" to PhoneEvents.NOTIFICATION,
            "kind" to kind,
            "from" to from,
            "app" to app?.packageName,
            "words" to words,
        )
        DeviceConditions.checked(device.notifications()) { all ->
            DeviceConditions.answer(all.any { PhoneEvents.matches(wanted, it) }, text, permissions = permissions)
        }
    }
}

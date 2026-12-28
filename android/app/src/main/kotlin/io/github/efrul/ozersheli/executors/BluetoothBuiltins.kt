package io.github.efrul.ozersheli.executors

import android.Manifest
import android.annotation.SuppressLint
import io.github.efrul.ozersheli.builtins.DeviceEvents
import io.github.efrul.ozersheli.data.repo.HebrewText
import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import io.github.efrul.ozersheli.platform.BluetoothDevices
import io.github.efrul.ozersheli.platform.MissingAccess
import io.github.efrul.ozersheli.platform.PairedDevice
import io.github.efrul.ozersheli.platform.SaidName
import io.github.efrul.ozersheli.platform.Screens

/**
 * `bluetooth.connect { device?, kind?, on? }`: connects a paired Bluetooth device, or with `on: off` disconnects it →
 * `done` (whether it is so now), `name`, `on`, `via` (`phone`, `panel`, or `none` when it was so already) and `text`
 * ("התחברתי ל-JBL Flip 5."). `device` is the name that was said ("ג׳יי בי אל", "רמקול הסלון") and `kind` what it is
 * ([DeviceEvents.BLUETOOTH_KINDS]: "אוזניות", "רכב", and headphones that are called by their brand, `airpods` and
 * `buds`); with neither, it is the only one there is. When several fit, or none does, `items` are the ones to choose
 * from, each with a request that connects it.
 *
 * Where Android leaves connecting to the user ([BluetoothDevices.canConnect]), it opens the Bluetooth settings
 * ([openPanel]) and says which device to tap. Without BLUETOOTH_CONNECT it fails, and the card asks for it.
 */
class BluetoothConnect(private val devices: BluetoothDevices, private val openPanel: suspend () -> Screens.Opened) :
    Builtin {
    override val id = "bluetooth.connect"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        BluetoothLines.closed(devices)?.let { return it }
        val on = Args.bool(args, "on") ?: true
        if (context.dryRun) return result(done = true, on, via = PHONE, text = if (on) "התחברתי." else "התנתקתי.")
        if (!devices.isOn()) {
            if (!on) return result(done = true, on, NONE, "הבלוטות׳ כבוי, ושום מכשיר לא מחובר.")
            if (!devices.turnOn()) {
                return panel(on, null, "הבלוטות׳ כבוי. פתחתי את ההגדרות שלו: מדליקים אותו שם, ומבקשים שוב.")
            }
        }
        val paired = devices.paired()
        if (paired.isEmpty()) {
            return panel(on, null, "אין מכשיר שמותאם לטלפון. פתחתי את הגדרות הבלוטות׳, ושם מתאימים מכשיר חדש.")
        }
        val found = BluetoothLines.find(paired, Args.string(args, "device"), Args.string(args, "kind"), on)
        val device = found.singleOrNull() ?: return which(found, paired, args, on)
        if (device.connected == on) return result(done = true, on, NONE, already(device), device)
        if (!devices.canConnect()) return panel(on, device, byHand(device))
        val done = devices.connect(device, on)
        return result(done, on, PHONE, if (done) didIt(device, on) else didNot(device, on), device)
    }

    private fun already(device: PairedDevice): String =
        (if (device.connected) "הטלפון כבר מחובר " else "הטלפון לא מחובר ") + BluetoothLines.after("ל", device.name) +
            "."

    private fun didIt(device: PairedDevice, on: Boolean): String = if (on) {
        "התחברתי ${BluetoothLines.after(
            "ל",
            device.name,
        )}."
    } else {
        "התנתקתי ${BluetoothLines.after("מ", device.name)}."
    }

    private fun didNot(device: PairedDevice, on: Boolean): String = if (on) {
        "לא הצלחתי להתחבר ${BluetoothLines.after("ל", device.name)}. אולי המכשיר כבוי, רחוק, או מחובר לטלפון אחר."
    } else {
        "לא הצלחתי להתנתק ${BluetoothLines.after("מ", device.name)}."
    }

    private fun byHand(device: PairedDevice): String {
        val root = " בטלפון הזה יש רוט: אחרי שמפעילים \"פעולות רוט\" בהגדרות העוזר, זה קורה לבד."
        return "פתחתי את הגדרות הבלוטות׳, ושם נוגעים ${BluetoothLines.after("ב", device.name)}. " +
            "אנדרואיד לא נותן לאפליקציה לעשות את זה לבד." + if (devices.rootWouldHelp()) root else ""
    }

    private suspend fun panel(on: Boolean, device: PairedDevice?, text: String): BuiltinResult {
        val opened = openPanel()
        if (opened == Screens.Opened.NO) return BuiltinResult.fail("bluetooth.connect: no_panel")
        return result(false, on, PANEL, text, device).copy(waiting = opened == Screens.Opened.BY_TAP)
    }

    /** What there is to choose from, when no one device is the one that was meant. */
    private fun which(
        found: List<PairedDevice>,
        paired: List<PairedDevice>,
        args: Map<String, Any?>,
        on: Boolean,
    ): BuiltinResult {
        val question = if (on) "לאיזה מכשיר להתחבר?" else "מאיזה מכשיר להתנתק?"
        if (found.isNotEmpty()) return result(false, on, NONE, question).with(found, on, paired)
        val said = Args.string(args, "device")
        val kind = Args.string(args, "kind")?.let { DeviceEvents.BLUETOOTH_KINDS[BluetoothLines.kindOf(it)] }
        val none = when {
            said != null -> "לא מצאתי מכשיר מותאם בשם $said."
            kind != null -> "לא מצאתי $kind בין המכשירים שמותאמים לטלפון."
            else -> "שום מכשיר לא מחובר עכשיו."
        }
        val others = paired.filter { on || it.connected }
        val data = result(false, on, NONE, none)
        return if (others.isEmpty()) data else data.with(others, on, paired, question)
    }

    private fun result(done: Boolean, on: Boolean, via: String, text: String, device: PairedDevice? = null) =
        BuiltinResult(
            data = buildMap {
                put("done", done)
                put("on", on)
                put("via", via)
                device?.let { put("name", it.name) }
                put("items", emptyList<Any>())
                put("text", text)
            },
        )

    private fun BuiltinResult.with(
        choice: List<PairedDevice>,
        on: Boolean,
        paired: List<PairedDevice>,
        ask: String? = null,
    ) = copy(data = data + ("items" to BluetoothLines.rows(choice, on, paired)) + ("ask" to ask))

    private companion object {
        const val PHONE = "phone"
        const val PANEL = "panel"
        const val NONE = "none"
    }
}

/**
 * `bluetooth.devices`: the paired Bluetooth devices → `count`, `connected` (their names), `items` and `text` ("מחובר
 * עכשיו: JBL Flip 5."), and `ask`, whether to connect one of the others.
 */
class BluetoothList(private val devices: BluetoothDevices) : Builtin {
    override val id = "bluetooth.devices"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        BluetoothLines.closed(devices)?.let { return it }
        val paired = devices.paired().sortedByDescending { it.connected }
        val connected = paired.filter { it.connected }.map { it.name }
        val free = paired.filterNot { it.connected }
        val text = when {
            !devices.isOn() -> "הבלוטות׳ כבוי."
            paired.isEmpty() -> "אין מכשיר שמותאם לטלפון בבלוטות׳."
            connected.isEmpty() -> "שום מכשיר לא מחובר עכשיו. מותאמים לטלפון: ${hebrewJoin(free.map { it.name })}."
            else -> "מחובר עכשיו: ${hebrewJoin(connected)}."
        }
        return BuiltinResult(
            data = mapOf(
                "count" to paired.size,
                "connected" to connected,
                "items" to BluetoothLines.rows(paired),
                "ask" to when {
                    !devices.isOn() || free.isEmpty() -> null
                    free.size > 1 -> "להתחבר לאחד מהם?"
                    else -> "להתחבר ${BluetoothLines.after("ל", free.single().name)}?"
                },
                "text" to text,
            ),
        )
    }
}

/** Which device was meant, and how devices are told of. */
internal object BluetoothLines {
    /** Why the devices cannot be read at all, or null. */
    @SuppressLint("InlinedApi")
    fun closed(devices: BluetoothDevices): BuiltinResult? = when {
        !devices.exists() -> BuiltinResult.fail("bluetooth: none")
        !devices.allowed() -> BuiltinResult.fail(MissingAccess.reason(Manifest.permission.BLUETOOTH_CONNECT))
        else -> null
    }

    /**
     * The devices of [paired] that [said] and [kind] name. The name wins, and then what it is: "רמקול הסלון" is the
     * speaker that is called "הסלון", and when none is, the speaker. A word that several names share is of the kind that
     * was said with it: "איירפודס פרו" are not the "Buds Pro". The whole name of a device is that device, whatever others
     * share with it. With neither, and among several of one kind, it is what the request would change: the ones that are
     * not connected, to connect.
     */
    fun find(paired: List<PairedDevice>, said: String?, kind: String?, on: Boolean): List<PairedDevice> {
        val words = said?.let(HebrewText::contentWords).orEmpty()
        val what = kind?.let(::kindOf) ?: words.firstNotNullOfOrNull(KINDS::get)
        val ofKind = if (what == null) paired else paired.filter { it.kind == what }
        val called = called(paired)
        if (said != null) {
            val full = HebrewText.normalize(said)
            paired.filter { HebrewText.normalize(called.getValue(it)) == full }.ifEmpty { null }?.let { return it }
            if (kind in BRANDS) {
                val branded = SaidName.best("$kind $said", ofKind) { listOf(it.name) }
                if (branded.size == 1) return branded
            }
            SaidName.best(said, paired) { listOf(it.name) }.ifEmpty { null }?.let { found ->
                return found.filter { it in ofKind }.ifEmpty { found }
            }
            val name = words.filterNot { it in KINDS }.joinToString(" ")
            if (name.isNotEmpty()) return SaidName.best(name, ofKind) { listOf(it.name) }
        }
        if (kind in BRANDS) {
            SaidName.best(kind.orEmpty(), ofKind) { listOf(it.name) }.ifEmpty { null }?.let { return it }
        }
        val changes = ofKind.filter { it.connected != on }
        return if (changes.isEmpty() && (said != null || kind != null)) ofKind.take(1) else changes
    }

    /** What each of [devices] is called: its name, and with the end of its address when another one has the same name. */
    private fun called(devices: List<PairedDevice>): Map<PairedDevice, String> {
        val times = devices.groupingBy { HebrewText.normalize(it.name) }.eachCount()
        return devices.associateWith { device ->
            val alone = times[HebrewText.normalize(device.name)] == 1
            if (alone) device.name else "${device.name} ${device.address.takeLast(ADDRESS_END)}"
        }
    }

    /**
     * A row for each of [devices], out of all the [paired] ones; a tap connects it, or with [on] false disconnects it, or
     * what it is not now. The request says the whole name, and says that it is a name when a word of it is also what a
     * device is: "להתחבר ל-AirPods Pro" is heard as headphones called "Pro", and the same question came again.
     */
    fun rows(
        devices: List<PairedDevice>,
        on: Boolean? = null,
        paired: List<PairedDevice> = devices,
    ): List<Map<String, Any?>> = devices.map { device ->
        val connects = on ?: !device.connected
        val name = called(paired).getValue(device)
        val isKind = HebrewText.contentWords(name).any { it in KINDS || it in KIND_NAMES }
        mapOf(
            "name" to name,
            "icon" to (device.kind?.takeIf { it in ICONS } ?: "bluetooth"),
            "detail" to listOfNotNull(
                DeviceEvents.BLUETOOTH_KINDS[device.kind],
                "מחובר".takeIf { device.connected },
                device.battery?.let { "$it%" },
            ).joinToString(" · "),
            "request" to when {
                connects -> "להתחבר " + if (isKind) "למכשיר שנקרא $name" else after("ל", name)
                else -> "להתנתק " + if (isKind) "ממכשיר שנקרא $name" else after("מ", name)
            },
        )
    }

    /** What the devices are that a request calls [kind]: "איירפודס" are headphones. */
    fun kindOf(kind: String): String = BRANDS[kind] ?: kind

    /** "ל-JBL Flip 5", "לאוזניות של נועם", "מהאוזניות של נועם": [letter] before the name of a device. */
    fun after(letter: String, name: String): String {
        val article = letter != "מ" && name.startsWith("ה") && name.substringBefore(' ').length > MIN_WITH_ARTICLE
        return hebrewPrefix(letter, if (article) name.drop(1) else name)
    }

    /** "הסלון" is "the living room", and a word as short as "הדר" is a name. */
    private const val MIN_WITH_ARTICLE = 3

    /** Kinds that are first of all a name, as the devices of that brand call themselves, and what they are. */
    private val BRANDS = mapOf("airpods" to "headphones", "buds" to "headphones")

    /** Words for a kind that devices have in their own names. */
    private val KIND_NAMES =
        setOf("airpods", "buds", "headphones", "headset", "earbuds", "speaker", "car", "watch", "band")

    /** "55:01" */
    private const val ADDRESS_END = 5

    /** The kinds that have an icon of their own. */
    private val ICONS = setOf("headphones", "car")

    /** The words for what a device is, as they may be a part of its name ("רמקול הסלון"), without "ה". */
    private val KINDS: Map<String, String> = mapOf(
        "speaker" to listOf("רמקול", "רמקולים", "בידורית", "סאונדבר", "ספיקר"),
        "headphones" to listOf("אוזניות", "אוזניה", "אוזנייה", "אזניות", "אירפודס", "איירפודס", "באדס"),
        "car" to listOf("רכב", "אוטו", "מכונית", "דיבורית"),
        "watch" to listOf("שעון", "צמיד"),
    ).flatMap { (kind, words) -> words.map { it to kind } }.toMap()
}

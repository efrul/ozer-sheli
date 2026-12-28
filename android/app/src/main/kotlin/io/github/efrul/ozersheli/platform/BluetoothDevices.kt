package io.github.efrul.ozersheli.platform

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.os.Build
import io.github.efrul.ozersheli.builtins.DeviceEvents
import kotlinx.coroutines.delay
import java.lang.reflect.InvocationTargetException

/** A Bluetooth device that is paired with the phone. */
data class PairedDevice(
    val address: String,
    /** As the user calls it on the phone, or else as it calls itself. */
    val name: String,
    /** A kind of [DeviceEvents.BLUETOOTH_KINDS] ("car", "headphones"…), or null when it does not say. */
    val kind: String?,
    val connected: Boolean,
    /** How much battery it has left, in percent: only of a connected device that tells it to the phone. */
    val battery: Int? = null,
)

/** The paired Bluetooth devices, and connecting them: the phone's, or a fake in tests. */
interface BluetoothDevices {
    /** Whether the phone has Bluetooth. */
    fun exists(): Boolean

    /** Whether the assistant may see the paired devices: BLUETOOTH_CONNECT, from Android 12. */
    fun allowed(): Boolean

    fun isOn(): Boolean

    /** Turns Bluetooth on, and waits until it is; false when Android leaves that to the user. */
    suspend fun turnOn(): Boolean

    suspend fun paired(): List<PairedDevice>

    /** Whether the assistant can connect a device by itself here, and not only open the phone's settings. */
    suspend fun canConnect(): Boolean

    /** Whether the phone has root, and with "פעולות רוט" turned on the assistant could connect a device by itself. */
    fun rootWouldHelp(): Boolean

    /** Connects [device], or with [on] false disconnects it, and waits until it is; whether it is so in the end. */
    suspend fun connect(device: PairedDevice, on: Boolean): Boolean
}

/**
 * [BluetoothDevices] of the phone. Up to Android 10 an app may connect a paired device through its audio profiles. From
 * Android 11 only the system may, so there it takes root ([BluetoothRoot]), once the user turned "פעולות רוט" on.
 */
@SuppressLint("MissingPermission")
class PhoneBluetooth(
    private val context: Context,
    private val root: RootShell,
    private val rootEnabled: suspend () -> Boolean,
    private val capabilities: CapabilityChecker = CapabilityChecker(context),
) : BluetoothDevices {
    private val profiles = BluetoothProfiles(context)
    private val adapter get() = context.getSystemService(BluetoothManager::class.java)?.adapter

    override fun exists(): Boolean = adapter != null

    // BLUETOOTH_CONNECT is only a name before Android 12, where the capability checker counts it as granted.
    @SuppressLint("InlinedApi")
    override fun allowed(): Boolean = capabilities.hasPermission(Manifest.permission.BLUETOOTH_CONNECT)

    override fun isOn(): Boolean = adapter?.isEnabled == true

    override suspend fun turnOn(): Boolean {
        if (isOn()) return true
        // From Android 13 an app may not turn it on, and enable() does nothing.
        @Suppress("DEPRECATION")
        val asked = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU && attempt { adapter?.enable() == true }
        val command = DeviceActions.ALL["bluetooth"]?.root
        if (!asked && !(command != null && asRoot() && root.run(command(true)).ok)) return false
        return waitUntil(TURN_ON_MS) { isOn() }
    }

    override suspend fun paired(): List<PairedDevice> = try {
        val connected = connected()
        adapter?.bondedDevices.orEmpty()
            .map { device ->
                val on = device.address in connected
                PairedDevice(device.address, nameOf(device), kindOf(device), on, if (on) batteryOf(device) else null)
            }
            .sortedBy { it.name }
    } catch (_: SecurityException) {
        emptyList()
    }

    override suspend fun canConnect(): Boolean = byProfiles || asRoot()

    override fun rootWouldHelp(): Boolean = root.available()

    override suspend fun connect(device: PairedDevice, on: Boolean): Boolean {
        val asked = when {
            byProfiles -> askProfiles(device.address, on)
            asRoot() -> root.run(BluetoothRoot.command(context.applicationInfo.sourceDir, device.address, on)).ok
            else -> false
        }
        return asked && waitUntil(CONNECT_MS) { (device.address in connected()) == on }
    }

    private val byProfiles get() = Build.VERSION.SDK_INT <= Build.VERSION_CODES.Q

    private suspend fun asRoot(): Boolean = rootEnabled() && root.available()

    private suspend fun askProfiles(address: String, on: Boolean): Boolean {
        val device = adapter?.getRemoteDevice(address) ?: return false
        return BluetoothProfiles.AUDIO.map { profile ->
            profiles.with(profile) { proxy -> ask(proxy, if (on) "connect" else "disconnect", device) } == true
        }.any { it }
    }

    /** `connect` and `disconnect` of the audio profiles are not in the SDK, and until Android 10 are open to apps. */
    private fun ask(proxy: BluetoothProfile, method: String, device: BluetoothDevice): Boolean = try {
        proxy.javaClass.getMethod(method, BluetoothDevice::class.java).invoke(proxy, device) == true
    } catch (_: ReflectiveOperationException) {
        false
    }

    /** The addresses of what is connected now. A keyboard or a mouse is on no profile that can be asked. */
    private suspend fun connected(): Set<String> {
        val known = profiles.connected().mapTo(HashSet()) { it.address }
        adapter?.bondedDevices.orEmpty().filter { kindOf(it) == null && hasLink(it) }.forEach { known += it.address }
        return known
    }

    private fun hasLink(device: BluetoothDevice): Boolean = try {
        BluetoothDevice::class.java.getMethod("isConnected").invoke(device) == true
    } catch (_: InvocationTargetException) {
        false
    } catch (_: ReflectiveOperationException) {
        false
    }

    /** `getBatteryLevel` is not in the SDK, and is open to apps with BLUETOOTH_CONNECT. Below 0 it is not known. */
    private fun batteryOf(device: BluetoothDevice): Int? = try {
        (BluetoothDevice::class.java.getMethod("getBatteryLevel").invoke(device) as? Int)?.takeIf { it in 0..100 }
    } catch (_: ReflectiveOperationException) {
        null
    }

    private fun nameOf(device: BluetoothDevice): String {
        val given = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) device.alias else null
        return given?.ifBlank { null } ?: device.name?.ifBlank { null } ?: device.address
    }

    private fun kindOf(device: BluetoothDevice): String? =
        DeviceEvents.bluetoothKind(device.bluetoothClass?.deviceClass)

    private inline fun attempt(block: () -> Boolean): Boolean = try {
        block()
    } catch (_: SecurityException) {
        false
    }

    private suspend fun waitUntil(ms: Long, isSo: suspend () -> Boolean): Boolean {
        repeat((ms / STEP_MS).toInt()) {
            if (isSo()) return true
            delay(STEP_MS)
        }
        return isSo()
    }

    private companion object {
        const val STEP_MS = 400L
        const val TURN_ON_MS = 6_000L

        /** A speaker that is near answers within a few seconds; one that is off never does. */
        const val CONNECT_MS = 12_000L
    }
}

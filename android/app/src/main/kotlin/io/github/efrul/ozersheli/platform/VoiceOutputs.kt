package io.github.efrul.ozersheli.platform

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.builtins.DeviceEvents
import io.github.efrul.ozersheli.data.prefs.VoiceReplies
import kotlinx.coroutines.flow.first

/** An output "תשובה בקול" can be limited to (U29): a paired Bluetooth device, or any wired headphones. */
data class VoiceOutput(
    /** As [VoiceReplies.WIRED] and [VoiceReplies.bluetoothKey] name it. */
    val key: String,
    /** The device's name; null for [VoiceReplies.WIRED], which the screen names. */
    val name: String?,
    /** A kind of [DeviceEvents.BLUETOOTH_KINDS] ("car", "headphones", …), or null when the device does not say. */
    val kind: String?,
    val connected: Boolean,
)

/**
 * The audio outputs for "תשובה בקול" (U29, docs/platform/speech.md §8): which are connected now, read at the moment of
 * the answer, and which can be chosen. Paired Bluetooth devices need BLUETOOTH_CONNECT from Android 12; without it the
 * list has only wired headphones, and a connected Bluetooth output is not known by its address.
 */
class VoiceOutputs(
    private val context: Context,
    private val capabilities: CapabilityChecker = CapabilityChecker(context),
) {
    /** Whether the paired devices can be listed: false from Android 12 until BLUETOOTH_CONNECT is granted. */
    @SuppressLint("InlinedApi")
    fun canListBluetooth(): Boolean = capabilities.hasPermission(Manifest.permission.BLUETOOTH_CONNECT)

    /**
     * Whether a connected Bluetooth output can be told apart: Android gives its address from Android 9. Before that a
     * paired device could be chosen but would never count as connected, so none is offered.
     */
    fun canMatchBluetooth(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P

    /** The keys of the outputs connected now. */
    fun connected(): Set<String> {
        val audio = context.getSystemService(AudioManager::class.java) ?: return emptySet()
        return audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).mapNotNullTo(LinkedHashSet()) { output ->
            when (output.type) {
                in WIRED_TYPES -> VoiceReplies.WIRED
                in BLUETOOTH_TYPES -> output.bluetoothAddress()?.let(VoiceReplies::bluetoothKey)
                else -> null
            }
        }
    }

    /** Wired headphones first, then the paired Bluetooth devices by name; each says whether it is connected now. */
    @SuppressLint("MissingPermission")
    fun choices(): List<VoiceOutput> {
        val connected = connected()
        val wired = VoiceOutput(VoiceReplies.WIRED, null, "headphones", VoiceReplies.WIRED in connected)
        if (!canMatchBluetooth() || !canListBluetooth()) return listOf(wired)
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter ?: return listOf(wired)
        val paired = try {
            adapter.bondedDevices.orEmpty()
        } catch (_: SecurityException) {
            emptySet()
        }
        return listOf(wired) + paired
            .map { device ->
                val key = VoiceReplies.bluetoothKey(device.address)
                VoiceOutput(
                    key,
                    device.name,
                    DeviceEvents.bluetoothKind(device.bluetoothClass?.deviceClass),
                    key in connected,
                )
            }
            .sortedBy { it.name.orEmpty() }
    }

    /** Android gives the address from Android 9; it hides it without BLUETOOTH_CONNECT. */
    private fun AudioDeviceInfo.bluetoothAddress(): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return null
        return address.takeIf { it.isNotBlank() && it != HIDDEN_ADDRESS }
    }

    private companion object {
        const val HIDDEN_ADDRESS = "00:00:00:00:00:00"

        val WIRED_TYPES = setOf(
            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_USB_HEADSET,
        )

        val BLUETOOTH_TYPES: Set<Int> = buildSet {
            add(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP)
            add(AudioDeviceInfo.TYPE_BLUETOOTH_SCO)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) add(AudioDeviceInfo.TYPE_HEARING_AID)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                add(AudioDeviceInfo.TYPE_BLE_HEADSET)
                add(AudioDeviceInfo.TYPE_BLE_SPEAKER)
            }
        }
    }
}

/**
 * Whether to read an answer aloud now, by "תשובה בקול", whether the conversation is a [spoken] one, and the outputs
 * connected at this moment (U29).
 */
suspend fun AppGraph.voiceReplies(spoken: Boolean): Boolean {
    val settings = settings.assistant.first()
    if (settings.voiceReplies != VoiceReplies.DEVICES) return settings.voiceReplies.speaks(spoken)
    return settings.voiceReplies.speaks(spoken, settings.voiceDevices, voiceOutputs.connected())
}

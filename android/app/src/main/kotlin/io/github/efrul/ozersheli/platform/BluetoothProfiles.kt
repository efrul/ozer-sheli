package io.github.efrul.ozersheli.platform

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * What is connected over the Bluetooth profiles. Callers check BLUETOOTH_CONNECT first, and still have to expect a
 * [SecurityException]: the permission can be taken away at any moment.
 */
@SuppressLint("MissingPermission")
internal class BluetoothProfiles(private val context: Context) {
    private val manager: BluetoothManager? get() = context.getSystemService(BluetoothManager::class.java)

    /** The devices that are connected for sound or calls, and those that talk to the phone over GATT, as watches do. */
    suspend fun connected(): List<BluetoothDevice> {
        val manager = manager ?: return emptyList()
        val adapter = manager.adapter?.takeIf { it.isEnabled } ?: return emptyList()
        val devices = LinkedHashMap<String, BluetoothDevice>()
        for (profile in AUDIO) {
            // The proxy of a profile with no device connected is not asked at all.
            if (adapter.getProfileConnectionState(profile) != BluetoothAdapter.STATE_CONNECTED) continue
            with(profile) { it.connectedDevices }.orEmpty().forEach { devices[it.address] = it }
        }
        manager.getConnectedDevices(BluetoothProfile.GATT).forEach { devices[it.address] = it }
        return devices.values.toList()
    }

    /** What [use] makes of the proxy of [profile], which comes back through a callback; null when none came in time. */
    suspend fun <T> with(profile: Int, use: (BluetoothProfile) -> T): T? {
        val adapter = manager?.adapter ?: return null
        return withTimeoutOrNull(PROXY_TIMEOUT_MS) {
            suspendCancellableCoroutine { continuation ->
                val listener = object : BluetoothProfile.ServiceListener {
                    override fun onServiceConnected(connected: Int, proxy: BluetoothProfile) {
                        val result = try {
                            use(proxy)
                        } catch (_: SecurityException) {
                            null
                        }
                        adapter.closeProfileProxy(connected, proxy)
                        if (continuation.isActive) continuation.resume(result)
                    }

                    override fun onServiceDisconnected(disconnected: Int) = Unit
                }
                if (!adapter.getProfileProxy(context, listener, profile)) continuation.resume(null)
            }
        }
    }

    companion object {
        /** A2DP: music; headset: calls, as car kits and headsets connect. */
        val AUDIO = listOf(BluetoothProfile.A2DP, BluetoothProfile.HEADSET)

        private const val PROXY_TIMEOUT_MS = 2_000L
    }
}

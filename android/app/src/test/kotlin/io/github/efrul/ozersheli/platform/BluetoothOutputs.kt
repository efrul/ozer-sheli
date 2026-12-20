package io.github.efrul.ozersheli.platform

import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothManager
import android.content.Context
import android.media.AudioDeviceInfo
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.AudioDeviceInfoBuilder
import org.robolectric.util.ReflectionHelpers

/** A Bluetooth class of device, which has no public constructor. */
fun bluetoothClass(deviceClass: Int): BluetoothClass = ReflectionHelpers.callConstructor(
    BluetoothClass::class.java,
    ReflectionHelpers.ClassParameter.from(Int::class.javaPrimitiveType, deviceClass),
)

/**
 * A Bluetooth audio output at [address], whose device reports [deviceClass]. The adapter keeps one device per address,
 * so the class set here is the one the app reads; the builder leaves every output's address empty.
 */
fun bluetoothOutput(context: Context, address: String, deviceClass: Int): AudioDeviceInfo {
    val device = context.getSystemService(BluetoothManager::class.java).adapter.getRemoteDevice(address)
    shadowOf(device).setBluetoothClass(bluetoothClass(deviceClass))
    return AudioDeviceInfoBuilder.newBuilder().setType(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP).build().also {
        ReflectionHelpers.setField(ReflectionHelpers.getField<Any>(it, "mPort"), "mAddress", address)
    }
}

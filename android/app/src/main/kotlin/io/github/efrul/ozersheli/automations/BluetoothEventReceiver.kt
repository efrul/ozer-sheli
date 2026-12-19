package io.github.efrul.ozersheli.automations

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.content.IntentCompat
import io.github.efrul.ozersheli.OzerApp
import io.github.efrul.ozersheli.builtins.DeviceEvents
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * A Bluetooth device connected or disconnected (`ACTION_ACL_CONNECTED`, `ACTION_ACL_DISCONNECTED`): hands the event to
 * the automations that wait for it ([AutomationEvents.dispatch]). In the manifest, since Android delivers these
 * broadcasts there also while the app is not running, and turned on only while an automation waits for Bluetooth
 * ([enable], from [PhoneEventWatcher]), so that other connections do not wake the app. From Android 12 they come only
 * with `BLUETOOTH_CONNECT`, which the assistant asks for before it saves such an automation.
 */
class BluetoothEventReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != BluetoothDevice.ACTION_ACL_CONNECTED &&
            intent.action != BluetoothDevice.ACTION_ACL_DISCONNECTED
        ) {
            return
        }
        val event = event(intent) ?: return
        val graph = (context.applicationContext as? OzerApp)?.graph ?: return
        val pending = goAsync()
        scope.launch {
            try {
                graph.automationEvents.dispatch(event)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

        /**
         * The event [intent] says: `state`, and the device's name (`device`) and Bluetooth class of device (`class`)
         * when Android tells them. Null for any other broadcast.
         */
        fun event(intent: Intent): Map<String, Any?>? {
            val state = when (intent.action) {
                BluetoothDevice.ACTION_ACL_CONNECTED -> DeviceEvents.CONNECTED
                BluetoothDevice.ACTION_ACL_DISCONNECTED -> DeviceEvents.DISCONNECTED
                else -> return null
            }
            val device =
                IntentCompat.getParcelableExtra(intent, BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
            return mapOf(
                "watch" to DeviceEvents.BLUETOOTH,
                "state" to state,
                "device" to device?.let(::name),
                "class" to device?.let(::deviceClass),
            )
        }

        // From Android 12 both need BLUETOOTH_CONNECT, without which the broadcast does not come at all.
        @SuppressLint("MissingPermission")
        private fun name(device: BluetoothDevice): String? = try {
            device.name
        } catch (_: SecurityException) {
            null
        }

        @SuppressLint("MissingPermission")
        private fun deviceClass(device: BluetoothDevice): Int? = try {
            device.bluetoothClass?.deviceClass
        } catch (_: SecurityException) {
            null
        }

        /** Turns the receiver on while an automation waits for Bluetooth, and off when none does. */
        fun enable(context: Context, on: Boolean) {
            val component = ComponentName(context, BluetoothEventReceiver::class.java)
            val state = if (on) {
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            } else {
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            }
            val packages = context.packageManager
            if (packages.getComponentEnabledSetting(component) == state) return
            packages.setComponentEnabledSetting(component, state, PackageManager.DONT_KILL_APP)
        }
    }
}

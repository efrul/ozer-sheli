package io.github.efrul.ozersheli.platform

import android.Manifest
import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.app.NotificationManager
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.location.LocationManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import io.github.efrul.ozersheli.automations.AppInFront
import io.github.efrul.ozersheli.automations.NotificationEvents
import io.github.efrul.ozersheli.builtins.Battery
import io.github.efrul.ozersheli.builtins.BluetoothDevice
import io.github.efrul.ozersheli.builtins.DeviceEvents
import io.github.efrul.ozersheli.builtins.DeviceState
import io.github.efrul.ozersheli.builtins.PhoneEvents
import io.github.efrul.ozersheli.builtins.Read

/**
 * The phone as device conditions read it (docs/skills-system/builtins.md, "תנאים של המכשיר"): the battery and the
 * charger from the battery broadcast, headphones from the audio outputs, Bluetooth devices from the audio profiles and
 * GATT, Wi-Fi from the networks and the Wi-Fi service, and the ringer. Read on demand, with the permissions
 * [capabilities] says are granted; nothing leaves the device.
 */
class AndroidDeviceState(
    private val context: Context,
    private val capabilities: CapabilityChecker = CapabilityChecker(context),
) : DeviceState {
    override suspend fun battery(): Read<Battery> {
        val sticky = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            ?: return Read.Unknown("the phone did not say how its battery is")
        val level = sticky.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = sticky.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        val percent = if (level >= 0 && scale > 0) {
            level * 100 / scale
        } else {
            context.getSystemService(BatteryManager::class.java)
                ?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
        }
        if (percent !in 0..100) return Read.Unknown("the phone did not say how full its battery is")
        // Connected to power, also when it is full or the charger is too weak to charge: what "בטעינה" means to people.
        val plugged = sticky.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
        return Read.Value(Battery(percent, plugged))
    }

    override suspend fun headphones(): Read<Boolean> {
        val audio = context.getSystemService(AudioManager::class.java) ?: return Read.Unknown("no audio service")
        return Read.Value(headphonesConnected(audio))
    }

    /**
     * Whether headphones or a headset are among [audio]'s outputs: wired, USB or Bluetooth. A Bluetooth output that
     * reports itself as a car, a speaker or a watch is not headphones, so getting into the car is not "connecting
     * headphones"; one whose kind Android does not tell (see [bluetoothKind]) still is.
     */
    fun headphonesConnected(audio: AudioManager): Boolean =
        audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { output ->
            when (output.type) {
                !in HEADPHONE_TYPES -> false
                AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> bluetoothKind(output).let { it == null || it == HEADPHONES }
                else -> true
            }
        }

    /**
     * The kind of Bluetooth device ([DeviceEvents.BLUETOOTH_KINDS]) behind [output], by the class of device it
     * reports, or null when Android does not tell: before Android 9, which gives no address, without
     * BLUETOOTH_CONNECT from Android 12, or when the address is hidden.
     */
    @SuppressLint("MissingPermission", "InlinedApi")
    private fun bluetoothKind(output: AudioDeviceInfo): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return null
        if (!capabilities.hasPermission(Manifest.permission.BLUETOOTH_CONNECT)) return null
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter ?: return null
        return try {
            DeviceEvents.bluetoothKind(adapter.getRemoteDevice(output.address).bluetoothClass?.deviceClass)
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: SecurityException) {
            null
        }
    }

    // BLUETOOTH_CONNECT is only a name before Android 12, where the capability checker counts it as granted.
    @SuppressLint("InlinedApi")
    override suspend fun bluetooth(): Read<List<BluetoothDevice>> {
        if (!capabilities.hasPermission(Manifest.permission.BLUETOOTH_CONNECT)) {
            return Read.Denied(Manifest.permission.BLUETOOTH_CONNECT)
        }
        return try {
            Read.Value(
                BluetoothProfiles(context).connected().map {
                    BluetoothDevice(it.name, it.bluetoothClass?.deviceClass)
                },
            )
        } catch (_: SecurityException) {
            Read.Denied(Manifest.permission.BLUETOOTH_CONNECT)
        }
    }

    override suspend fun wifiConnected(): Read<Boolean> {
        val connectivity =
            context.getSystemService(ConnectivityManager::class.java) ?: return Read.Unknown("no connectivity service")
        val active = connectivity.activeNetwork?.let(connectivity::getNetworkCapabilities)
        if (active?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true) return Read.Value(true)
        // Wi-Fi without internet is not the active network, and the phone is still on it.
        @Suppress("DEPRECATION")
        val any = connectivity.allNetworks.any {
            connectivity.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        }
        return Read.Value(any)
    }

    // ACCESS_BACKGROUND_LOCATION is only a name before Android 10, where the capability checker counts it as granted.
    @SuppressLint("InlinedApi")
    override suspend fun wifiNetwork(): Read<String?> {
        when (val connected = wifiConnected()) {
            is Read.Value -> if (!connected.value) return Read.Value(null)
            is Read.Denied -> return connected
            is Read.Unknown -> return connected
        }
        val wifi = context.getSystemService(WifiManager::class.java) ?: return Read.Unknown("no Wi-Fi service")

        @Suppress("DEPRECATION")
        val ssid = wifi.connectionInfo?.ssid?.removeSurrounding("\"")
        if (!ssid.isNullOrBlank() && ssid != WifiManager.UNKNOWN_SSID.removeSurrounding("\"") && ssid != HIDDEN) {
            return Read.Value(ssid)
        }
        // Android hides the name without location, without location all the time in the background, and while
        // location is turned off.
        return when {
            !capabilities.hasPermission(Manifest.permission.ACCESS_FINE_LOCATION) ->
                Read.Denied(Manifest.permission.ACCESS_FINE_LOCATION)

            !locationOn() -> Read.Unknown("location is turned off, and Android tells a network's name only with it")

            !capabilities.hasPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION) ->
                Read.Denied(Manifest.permission.ACCESS_BACKGROUND_LOCATION)

            else -> Read.Unknown("the phone did not say which network it is on")
        }
    }

    override suspend fun phone(state: String): Read<Boolean> {
        val power = context.getSystemService(PowerManager::class.java)
        val keyguard = context.getSystemService(KeyguardManager::class.java)
        val audio = context.getSystemService(AudioManager::class.java)
        val now = when (state) {
            "locked" -> keyguard?.isKeyguardLocked

            "unlocked" -> keyguard?.isKeyguardLocked?.not()

            "screen_on" -> power?.isInteractive

            "screen_off" -> power?.isInteractive?.not()

            // A call of the phone, or of an app such as WhatsApp.
            "call" -> audio?.mode?.let { it == AudioManager.MODE_IN_CALL || it == AudioManager.MODE_IN_COMMUNICATION }

            "music" -> audio?.isMusicActive

            "airplane" -> Settings.Global.getInt(context.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) == 1

            "saver" -> power?.isPowerSaveMode

            "dnd" -> context.getSystemService(NotificationManager::class.java)?.currentInterruptionFilter?.let {
                it != NotificationManager.INTERRUPTION_FILTER_ALL &&
                    it != NotificationManager.INTERRUPTION_FILTER_UNKNOWN
            }

            else -> null
        }
        return now?.let { Read.Value(it) } ?: Read.Unknown("the phone does not say '$state'")
    }

    override suspend fun appInFront(): Read<String?> {
        if (!capabilities.hasPermission(PhoneEvents.USAGE_ACCESS)) return Read.Denied(PhoneEvents.USAGE_ACCESS)
        return Read.Value(AppInFront.now(context, System.currentTimeMillis()))
    }

    override suspend fun notifications(): Read<List<Map<String, Any?>>> {
        if (!capabilities.hasPermission(PhoneEvents.NOTIFICATION_ACCESS)) {
            return Read.Denied(PhoneEvents.NOTIFICATION_ACCESS)
        }
        val listener = OzerNotificationListener.current
            ?: return Read.Unknown("Android has not connected the notifications yet")
        val all = runCatching { listener.activeNotifications }.getOrNull()
            ?: return Read.Unknown("the phone did not say which notifications it shows")
        val read = NotificationEvents(context.packageName) { it }
        return Read.Value(all.mapNotNull(read::event))
    }

    private fun locationOn(): Boolean {
        val location = context.getSystemService(LocationManager::class.java) ?: return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            location.isLocationEnabled
        } else {
            location.isProviderEnabled(LocationManager.GPS_PROVIDER) ||
                location.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
        }
    }

    override suspend fun ringer(): Read<String> {
        val audio = context.getSystemService(AudioManager::class.java) ?: return Read.Unknown("no audio service")
        return Read.Value(
            when (audio.ringerMode) {
                AudioManager.RINGER_MODE_SILENT -> "silent"
                AudioManager.RINGER_MODE_VIBRATE -> "vibrate"
                else -> "normal"
            },
        )
    }

    companion object {
        /** The kind ([DeviceEvents.BLUETOOTH_KINDS]) a Bluetooth output has to be to count as headphones. */
        private const val HEADPHONES = "headphones"

        /** How Android names a network it does not tell, before the quotes come off. */
        private const val HIDDEN = "<unknown ssid>"

        private val HEADPHONE_TYPES: Set<Int> = buildSet {
            add(AudioDeviceInfo.TYPE_WIRED_HEADSET)
            add(AudioDeviceInfo.TYPE_WIRED_HEADPHONES)
            add(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP)
            add(AudioDeviceInfo.TYPE_USB_HEADSET)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) add(AudioDeviceInfo.TYPE_BLE_HEADSET)
        }
    }
}

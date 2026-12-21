package io.github.efrul.ozersheli.platform

import android.app.UiModeManager
import android.bluetooth.BluetoothManager
import android.content.Context
import android.location.LocationManager
import android.net.wifi.WifiManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings

/**
 * Whether a setting of [DeviceActions] is on right now, so that "וויפי" alone switches it over (U8) and a tile can say
 * its state (docs/adr/0019-one-action-model.md). Null when it can't be read: then nothing guesses.
 */
fun interface SwitchStates {
    fun isOn(setting: String): Boolean?
}

/**
 * Reads each switch from its own manager. These are the switches themselves ("Wi-Fi is on"), not whether anything is
 * connected, which is what `AndroidDeviceState` answers for the conditions of automations.
 */
class AndroidSwitchStates(private val context: Context) : SwitchStates {
    override fun isOn(setting: String): Boolean? = try {
        when (setting) {
            "wifi" -> context.getSystemService(WifiManager::class.java)?.isWifiEnabled

            "bluetooth" -> context.getSystemService(BluetoothManager::class.java)?.adapter?.isEnabled

            "airplane" -> global(Settings.Global.AIRPLANE_MODE_ON)

            "location" -> context.getSystemService(LocationManager::class.java)?.let {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) it.isLocationEnabled else null
            }

            "dark_mode" -> context.getSystemService(UiModeManager::class.java)?.nightMode?.let {
                when (it) {
                    UiModeManager.MODE_NIGHT_YES -> true
                    UiModeManager.MODE_NIGHT_NO -> false
                    else -> null
                }
            }

            "battery_saver" -> context.getSystemService(PowerManager::class.java)?.isPowerSaveMode

            "night_light" -> Settings.Secure.getInt(context.contentResolver, "night_display_activated", 0) == 1

            else -> null
        }
    } catch (_: SecurityException) {
        null
    }

    private fun global(name: String): Boolean = Settings.Global.getInt(context.contentResolver, name, 0) == 1
}

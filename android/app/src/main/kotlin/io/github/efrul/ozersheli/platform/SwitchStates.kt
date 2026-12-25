package io.github.efrul.ozersheli.platform

import android.app.UiModeManager
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.res.Configuration
import android.location.LocationManager
import android.net.wifi.WifiManager
import android.nfc.NfcAdapter
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager

/**
 * Whether a setting of [DeviceActions] is on right now, so that "וויפי" alone switches it over (U8) and a tile can say
 * its state (docs/adr/0019-one-action-model.md). Null when it can't be read: then nothing guesses.
 */
fun interface SwitchStates {
    fun isOn(setting: String): Boolean?

    /** Whether the phone switches [setting] over by itself, by the hours of the day. Switched by hand, it no longer does. */
    fun isScheduled(setting: String): Boolean = false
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

            "dark_mode" -> when (nightMode()) {
                UiModeManager.MODE_NIGHT_YES -> true

                UiModeManager.MODE_NIGHT_NO -> false

                // By the hours of the day (sunset to sunrise, or chosen ones): as the screen is now.
                else -> isNightNow()
            }

            "battery_saver" -> context.getSystemService(PowerManager::class.java)?.isPowerSaveMode

            "internet" -> context.getSystemService(TelephonyManager::class.java)?.let { phone ->
                val sim = SubscriptionManager.getDefaultDataSubscriptionId()
                // Below 0 there is none, and the largest is "whichever it is": isUsableSubscriptionId, from Android 10.
                (if (sim in 0 until Int.MAX_VALUE) phone.createForSubscriptionId(sim) else phone).isDataEnabled
            }

            "nfc" -> NfcAdapter.getDefaultAdapter(context)?.isEnabled

            "night_light" -> Settings.Secure.getInt(context.contentResolver, "night_display_activated", 0) == 1

            else -> null
        }
    } catch (_: SecurityException) {
        null
    }

    override fun isScheduled(setting: String): Boolean = setting == "dark_mode" &&
        nightMode().let { it != null && it != UiModeManager.MODE_NIGHT_YES && it != UiModeManager.MODE_NIGHT_NO }

    private fun nightMode(): Int? = context.getSystemService(UiModeManager::class.java)?.nightMode

    private fun isNightNow(): Boolean? =
        when (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) {
            Configuration.UI_MODE_NIGHT_YES -> true
            Configuration.UI_MODE_NIGHT_NO -> false
            else -> null
        }

    private fun global(name: String): Boolean = Settings.Global.getInt(context.contentResolver, name, 0) == 1
}

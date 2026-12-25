package io.github.efrul.ozersheli.platform

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons

private val Q = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q

/**
 * The screens of the phone's settings, for `settings.open` ([id] is its `panel`) and to choose one from as a step of an
 * automation. [own] are the actions of the screen itself, the best first: a panel that floats over what is open, where
 * Android has one. [near] is what is opened on a phone without it.
 */
@SuppressLint("InlinedApi")
enum class PhoneSetting(
    val id: String,
    @param:StringRes val label: Int,
    @param:DrawableRes val icon: Int,
    val own: List<String>,
    val near: List<String> = emptyList(),
) {
    WIFI(
        "wifi",
        R.string.phone_wifi,
        OzerIcons.Wifi,
        listOfNotNull(if (Q) Settings.Panel.ACTION_WIFI else null, Settings.ACTION_WIFI_SETTINGS),
    ),
    BLUETOOTH("bluetooth", R.string.phone_bluetooth, OzerIcons.Bluetooth, listOf(Settings.ACTION_BLUETOOTH_SETTINGS)),
    INTERNET(
        "internet",
        R.string.phone_internet,
        OzerIcons.Web,
        listOfNotNull(
            if (Q) Settings.Panel.ACTION_INTERNET_CONNECTIVITY else null,
            Settings.ACTION_DATA_ROAMING_SETTINGS,
        ),
        listOf(Settings.ACTION_WIRELESS_SETTINGS),
    ),
    DATA_USAGE(
        "data_usage",
        R.string.phone_data_usage,
        OzerIcons.DataUsage,
        listOf(Settings.ACTION_DATA_USAGE_SETTINGS),
    ),
    AIRPLANE("airplane", R.string.phone_airplane, OzerIcons.Flight, listOf(Settings.ACTION_AIRPLANE_MODE_SETTINGS)),

    // Tethering has no public action; the settings app of AOSP and of most phones answers this one.
    HOTSPOT(
        "hotspot",
        R.string.phone_hotspot,
        OzerIcons.Hotspot,
        listOf("android.settings.TETHER_SETTINGS"),
        listOf(Settings.ACTION_WIRELESS_SETTINGS),
    ),
    NFC(
        "nfc",
        R.string.phone_nfc,
        OzerIcons.Nfc,
        listOfNotNull(if (Q) Settings.Panel.ACTION_NFC else null, Settings.ACTION_NFC_SETTINGS),
    ),
    PAYMENT("payment", R.string.phone_payment, OzerIcons.Money, listOf(Settings.ACTION_NFC_PAYMENT_SETTINGS)),
    VPN("vpn", R.string.phone_vpn, OzerIcons.Vpn, listOf(Settings.ACTION_VPN_SETTINGS)),
    SIM(
        "sim",
        R.string.phone_sim,
        OzerIcons.Sim,
        listOf(Settings.ACTION_MANAGE_ALL_SIM_PROFILES_SETTINGS, Settings.ACTION_NETWORK_OPERATOR_SETTINGS),
    ),
    CAST("cast", R.string.phone_cast, OzerIcons.Cast, listOf(Settings.ACTION_CAST_SETTINGS)),
    VOLUME(
        "volume",
        R.string.phone_volume,
        OzerIcons.Volume,
        listOfNotNull(if (Q) Settings.Panel.ACTION_VOLUME else null),
        listOf(Settings.ACTION_SOUND_SETTINGS),
    ),
    SOUND("sound", R.string.phone_sound, OzerIcons.Music, listOf(Settings.ACTION_SOUND_SETTINGS)),
    DO_NOT_DISTURB(
        "do_not_disturb",
        R.string.phone_do_not_disturb,
        OzerIcons.DoNotDisturb,
        listOf("android.settings.ZEN_MODE_SETTINGS", Settings.ACTION_ZEN_MODE_PRIORITY_SETTINGS),
        listOf(Settings.ACTION_SOUND_SETTINGS),
    ),
    NOTIFICATIONS(
        "notifications",
        R.string.phone_notifications,
        OzerIcons.Notifications,
        listOf("android.settings.NOTIFICATION_SETTINGS", Settings.ACTION_ALL_APPS_NOTIFICATION_SETTINGS),
    ),
    DISPLAY("display", R.string.phone_display, OzerIcons.Brightness, listOf(Settings.ACTION_DISPLAY_SETTINGS)),

    // Not public either, since Android 10 (AOSP's DarkThemeSettingsActivity).
    DARK_MODE(
        "dark_mode",
        R.string.phone_dark_mode,
        OzerIcons.DarkMode,
        listOf("android.settings.DARK_THEME_SETTINGS"),
        listOf(Settings.ACTION_DISPLAY_SETTINGS),
    ),
    NIGHT_LIGHT(
        "night_light",
        R.string.phone_night_light,
        OzerIcons.Moon,
        listOf(Settings.ACTION_NIGHT_DISPLAY_SETTINGS),
        listOf(Settings.ACTION_DISPLAY_SETTINGS),
    ),
    WALLPAPER("wallpaper", R.string.phone_wallpaper, OzerIcons.Wallpaper, listOf(Intent.ACTION_SET_WALLPAPER)),
    HOME_APP("home_app", R.string.phone_home_app, OzerIcons.Home, listOf(Settings.ACTION_HOME_SETTINGS)),
    BATTERY(
        "battery",
        R.string.phone_battery,
        OzerIcons.Battery,
        listOf(Intent.ACTION_POWER_USAGE_SUMMARY),
        listOf(Settings.ACTION_BATTERY_SAVER_SETTINGS),
    ),
    BATTERY_SAVER(
        "battery_saver",
        R.string.phone_battery_saver,
        OzerIcons.Charging,
        listOf(Settings.ACTION_BATTERY_SAVER_SETTINGS),
        listOf(Intent.ACTION_POWER_USAGE_SUMMARY),
    ),
    STORAGE("storage", R.string.phone_storage, OzerIcons.Storage, listOf(Settings.ACTION_INTERNAL_STORAGE_SETTINGS)),
    APPS("apps", R.string.phone_apps, OzerIcons.Apps, listOf(Settings.ACTION_APPLICATION_SETTINGS)),
    DEFAULT_APPS(
        "default_apps",
        R.string.phone_default_apps,
        OzerIcons.CheckCircle,
        listOf(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS),
    ),
    LOCATION("location", R.string.phone_location, OzerIcons.Place, listOf(Settings.ACTION_LOCATION_SOURCE_SETTINGS)),
    SECURITY("security", R.string.phone_security, OzerIcons.Lock, listOf(Settings.ACTION_SECURITY_SETTINGS)),
    PRIVACY("privacy", R.string.phone_privacy, OzerIcons.Shield, listOf(Settings.ACTION_PRIVACY_SETTINGS)),
    ACCOUNTS("accounts", R.string.phone_accounts, OzerIcons.Person, listOf(Settings.ACTION_SYNC_SETTINGS)),
    ACCESSIBILITY(
        "accessibility",
        R.string.phone_accessibility,
        OzerIcons.Accessibility,
        listOf(Settings.ACTION_ACCESSIBILITY_SETTINGS),
    ),
    KEYBOARD("keyboard", R.string.phone_keyboard, OzerIcons.Keyboard, listOf(Settings.ACTION_INPUT_METHOD_SETTINGS)),
    LANGUAGE("language", R.string.phone_language, OzerIcons.Translate, listOf(Settings.ACTION_LOCALE_SETTINGS)),
    SPEECH("speech", R.string.phone_speech, OzerIcons.Speak, listOf("com.android.settings.TTS_SETTINGS")),
    DATE("date", R.string.phone_date, OzerIcons.Schedule, listOf(Settings.ACTION_DATE_SETTINGS)),
    PRINT("print", R.string.phone_print, OzerIcons.Print, listOf(Settings.ACTION_PRINT_SETTINGS)),
    DEVELOPER(
        "developer",
        R.string.phone_developer,
        OzerIcons.Code,
        listOf(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS),
    ),
    UPDATE("update", R.string.phone_update, OzerIcons.Update, listOf("android.settings.SYSTEM_UPDATE_SETTINGS")),
    ABOUT("about", R.string.phone_about, OzerIcons.Info, listOf(Settings.ACTION_DEVICE_INFO_SETTINGS)),
    ALL("settings", R.string.phone_settings, OzerIcons.Settings, listOf(Settings.ACTION_SETTINGS)),
    ;

    /** How it is called away from the other settings: "הגדרות: וויפי". */
    fun title(context: Context): String = context.getString(label).let {
        if (this == ALL) it else context.getString(R.string.phone_setting_title, it)
    }

    /** The screen itself on this phone, or null when it has none. */
    fun screen(context: Context): Intent? =
        own.map(::Intent).firstOrNull { it.resolveActivity(context.packageManager) != null }

    companion object {
        /** The other names that `settings.open` takes. */
        private val ALIASES = mapOf(
            "data" to INTERNET,
            "mobile_data" to INTERNET,
            "brightness" to DISPLAY,
            "time" to DATE,
        )

        /** The setting that `settings.open` calls [panel], or null. */
        fun of(panel: String): PhoneSetting? = entries.firstOrNull { it.id == panel } ?: ALIASES[panel]

        /** The setting whose screen [action] opens, or null. */
        fun byAction(action: String?): PhoneSetting? = entries.firstOrNull { action in it.own }
    }
}

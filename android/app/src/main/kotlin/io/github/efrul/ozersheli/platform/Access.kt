package io.github.efrul.ozersheli.platform

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.core.app.NotificationManagerCompat
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons

/**
 * What the user can allow the app, in the words the screens use for it: a runtime permission, which has a dialog, or a
 * special access, which has a screen of its own in the system's settings ([screen]). Packs name them by [permission]
 * (docs/platform/assistant.md §4).
 */
@SuppressLint("InlinedApi")
enum class Access(val permission: String, @StringRes val label: Int, @DrawableRes val icon: Int) {
    CONTACTS(Manifest.permission.READ_CONTACTS, R.string.access_contacts, OzerIcons.Contacts),
    CALL_LOG(Manifest.permission.READ_CALL_LOG, R.string.access_call_log, OzerIcons.History),
    SMS(Manifest.permission.SEND_SMS, R.string.access_sms, OzerIcons.Chat),
    PHONE(Manifest.permission.CALL_PHONE, R.string.access_phone, OzerIcons.Call),
    END_CALL(Manifest.permission.ANSWER_PHONE_CALLS, R.string.access_end_call, OzerIcons.Call),
    PHONE_STATE(Manifest.permission.READ_PHONE_STATE, R.string.access_phone_state, OzerIcons.Call),
    CALENDAR(Manifest.permission.READ_CALENDAR, R.string.access_calendar, OzerIcons.Month),
    LOCATION(Manifest.permission.ACCESS_FINE_LOCATION, R.string.access_location, OzerIcons.Place),
    BACKGROUND_LOCATION(
        Manifest.permission.ACCESS_BACKGROUND_LOCATION,
        R.string.access_background_location,
        OzerIcons.Place,
    ),
    BLUETOOTH(Manifest.permission.BLUETOOTH_CONNECT, R.string.access_bluetooth, OzerIcons.Bluetooth),
    MUSIC(PhoneSongs.ACCESS, R.string.access_music, OzerIcons.Music),
    PHOTOS(MediaAccess.PHOTOS, R.string.access_photos, OzerIcons.Camera),
    VIDEOS(MediaAccess.VIDEOS, R.string.access_videos, OzerIcons.Camera),
    NOTIFICATIONS(Manifest.permission.POST_NOTIFICATIONS, R.string.access_notifications, OzerIcons.Notifications),
    MICROPHONE(Manifest.permission.RECORD_AUDIO, R.string.access_microphone, OzerIcons.Mic),
    DO_NOT_DISTURB(
        Manifest.permission.ACCESS_NOTIFICATION_POLICY,
        R.string.access_do_not_disturb,
        OzerIcons.DoNotDisturb,
    ),
    WRITE_SETTINGS(Manifest.permission.WRITE_SETTINGS, R.string.access_write_settings, OzerIcons.Brightness),
    READ_NOTIFICATIONS(AndroidNotifications.ACCESS, R.string.access_read_notifications, OzerIcons.Notifications),
    USAGE(Manifest.permission.PACKAGE_USAGE_STATS, R.string.access_usage, OzerIcons.Apps),

    /** Only for the screens that an automation opens by itself ([Screens]). */
    OVERLAY(Manifest.permission.SYSTEM_ALERT_WINDOW, R.string.access_overlay, OzerIcons.OpenInNew),
    ;

    /** Whether the app has it now. */
    fun granted(context: Context, capabilities: CapabilityChecker): Boolean = when (this) {
        DO_NOT_DISTURB ->
            context.getSystemService(NotificationManager::class.java)?.isNotificationPolicyAccessGranted == true

        WRITE_SETTINGS -> Settings.System.canWrite(context)

        READ_NOTIFICATIONS -> context.packageName in NotificationManagerCompat.getEnabledListenerPackages(context)

        NOTIFICATIONS -> capabilities.canPostNotifications()

        OVERLAY -> Settings.canDrawOverlays(context)

        else -> capabilities.hasPermission(permission)
    }

    /** The system screen that turns a special access on: no dialog asks for it. */
    fun screen(context: Context): Intent? = when (this) {
        DO_NOT_DISTURB -> Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
        WRITE_SETTINGS -> Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:" + context.packageName))
        READ_NOTIFICATIONS -> AndroidNotifications.accessIntent(context)
        USAGE -> Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
        OVERLAY -> Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + context.packageName))
        else -> null
    }

    companion object {
        /** Null too for a permission that this Android does not have, such as that of the photos before Android 13. */
        fun of(permission: String): Access? = entries.firstOrNull { it.permission == permission }

        /** The [permissions] of a pack that the user decides on, in its order: install-time ones are left out. */
        fun of(permissions: Collection<String>): List<Access> = permissions.mapNotNull(::of).distinct()
    }
}

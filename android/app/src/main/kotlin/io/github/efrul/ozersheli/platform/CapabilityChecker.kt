package io.github.efrul.ozersheli.platform

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationManager
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.speech.SpeechRecognizer
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

/**
 * What this device and these grants allow (docs/platform/assistant.md §4). Tools check here before running, and
 * screens use it to show what is missing ("הגדרה כעוזר ברירת מחדל", microphone, notifications).
 */
class CapabilityChecker(private val context: Context) : io.github.efrul.ozersheli.engine.CapabilityChecker {
    private val pm: PackageManager get() = context.packageManager

    /**
     * True for install-time permissions the app declares, for runtime permissions the user granted, and for the special
     * accesses that automations wait with (notifications, usage) when the user turned them on.
     */
    override fun hasPermission(permission: String): Boolean = isImplicitlyGranted(permission) ||
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    /**
     * Whether [packageName] is installed (a pack's `requires.apps`). Apps with a launcher activity are visible through
     * the manifest's `<queries>`; others read as not installed on Android 11 and later.
     */
    override fun isInstalled(packageName: String): Boolean = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(packageName, 0)
        }
        true
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }

    override val sdkInt: Int get() = Build.VERSION.SDK_INT

    fun missingPermissions(permissions: Collection<String>): List<String> = permissions.filterNot { hasPermission(it) }

    val hasTorch: Boolean get() = pm.hasSystemFeature(PackageManager.FEATURE_CAMERA_FLASH)
    val hasTelephony: Boolean get() = pm.hasSystemFeature(PackageManager.FEATURE_TELEPHONY)
    val hasMicrophone: Boolean get() = pm.hasSystemFeature(PackageManager.FEATURE_MICROPHONE)

    fun canRecordAudio(): Boolean = hasPermission(Manifest.permission.RECORD_AUDIO)

    fun hasSpeechRecognizer(): Boolean = SpeechRecognizer.isRecognitionAvailable(context)

    fun canPostNotifications(): Boolean = NotificationManagerCompat.from(context).areNotificationsEnabled() &&
        (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || hasPermission(Manifest.permission.POST_NOTIFICATIONS))

    /** Whether an alert may take the whole screen: always before Android 14, and then only when it was allowed. */
    fun canShowFullScreen(): Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE ||
        context.getSystemService(NotificationManager::class.java).canUseFullScreenIntent()

    fun canScheduleExactAlarms(): Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
        context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()

    /** True when the user chose this app as the default digital assistant. */
    fun isDefaultAssistant(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val roles = context.getSystemService(RoleManager::class.java)
            if (roles != null && roles.isRoleAvailable(RoleManager.ROLE_ASSISTANT)) {
                return roles.isRoleHeld(RoleManager.ROLE_ASSISTANT)
            }
        }
        val assistant = Settings.Secure.getString(context.contentResolver, "assistant").orEmpty()
        val voice = Settings.Secure.getString(context.contentResolver, "voice_interaction_service").orEmpty()
        return assistant.startsWith(context.packageName + "/") || voice.startsWith(context.packageName + "/")
    }

    fun canResolve(intent: Intent): Boolean = pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY) != null

    private fun isImplicitlyGranted(permission: String): Boolean = when (permission) {
        // Normal (install-time) permissions the app declares.
        Manifest.permission.RECEIVE_BOOT_COMPLETED,
        Manifest.permission.ACCESS_WIFI_STATE,
        "com.android.alarm.permission.SET_ALARM",
        -> true

        // Special accesses: no runtime permission, so checkSelfPermission does not tell them.
        AndroidNotifications.ACCESS ->
            context.packageName in
                NotificationManagerCompat.getEnabledListenerPackages(context)

        Manifest.permission.PACKAGE_USAGE_STATS -> ScreenTime.granted(context)

        Manifest.permission.POST_NOTIFICATIONS -> Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU

        // Before Android 12, Bluetooth needs only the install-time BLUETOOTH, declared up to Android 11.
        Manifest.permission.BLUETOOTH_CONNECT -> Build.VERSION.SDK_INT < Build.VERSION_CODES.S

        // Before Android 10, location in the background comes with location itself.
        Manifest.permission.ACCESS_BACKGROUND_LOCATION ->
            Build.VERSION.SDK_INT < Build.VERSION_CODES.Q && hasPermission(Manifest.permission.ACCESS_FINE_LOCATION)

        else -> false
    }
}

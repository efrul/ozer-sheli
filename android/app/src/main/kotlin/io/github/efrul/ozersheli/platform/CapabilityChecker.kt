package io.github.efrul.ozersheli.platform

import android.Manifest
import android.app.AlarmManager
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
 * screens use it to show what is missing ("הגדרה כעוזר דיפולטי", microphone, notifications).
 */
class CapabilityChecker(private val context: Context) {
    private val pm: PackageManager get() = context.packageManager

    fun hasPermission(permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    fun missingPermissions(permissions: Collection<String>): List<String> =
        permissions.filterNot { isImplicitlyGranted(it) || hasPermission(it) }

    val hasTorch: Boolean get() = pm.hasSystemFeature(PackageManager.FEATURE_CAMERA_FLASH)
    val hasTelephony: Boolean get() = pm.hasSystemFeature(PackageManager.FEATURE_TELEPHONY)
    val hasMicrophone: Boolean get() = pm.hasSystemFeature(PackageManager.FEATURE_MICROPHONE)

    fun canRecordAudio(): Boolean = hasPermission(Manifest.permission.RECORD_AUDIO)

    fun hasSpeechRecognizer(): Boolean = SpeechRecognizer.isRecognitionAvailable(context)

    fun canPostNotifications(): Boolean = NotificationManagerCompat.from(context).areNotificationsEnabled() &&
        (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || hasPermission(Manifest.permission.POST_NOTIFICATIONS))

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
        "com.android.alarm.permission.SET_ALARM",
        -> true

        Manifest.permission.POST_NOTIFICATIONS -> Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU

        else -> false
    }
}

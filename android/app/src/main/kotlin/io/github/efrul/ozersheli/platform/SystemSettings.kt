package io.github.efrul.ozersheli.platform

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.AlarmClock
import android.provider.Settings

/** System settings screens the app sends the user to. Each has fallbacks, because OEMs hide or rename screens. */
object SystemSettings {
    /**
     * Where the user picks the default digital assistant (docs/platform/assistant.md §2). The assistant role cannot be
     * requested with `RoleManager.createRequestRoleIntent`, so this opens settings: voice input, then default apps.
     */
    fun openDefaultAssistant(context: Context): Boolean = open(
        context,
        Intent(Settings.ACTION_VOICE_INPUT_SETTINGS),
        Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS),
        Intent(Settings.ACTION_SETTINGS),
    )

    fun openAppNotifications(context: Context): Boolean = open(
        context,
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)),
    )

    /** The list of apps and their battery optimization, where the user can exempt this app (reminders on time). */
    fun openBatteryOptimization(context: Context): Boolean = open(
        context,
        Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)),
    )

    /** Battery use, from the dashboard's battery chip. */
    fun openBattery(context: Context): Boolean = open(
        context,
        Intent(Intent.ACTION_POWER_USAGE_SUMMARY),
        Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS),
        Intent(Settings.ACTION_SETTINGS),
    )

    /**
     * An app's own page in the system settings. For this app: where a permission refused for good ("don't ask again") can
     * still be allowed (the result card's access buttons, `AccessPrompt`).
     */
    fun openAppDetails(context: Context, packageName: String = context.packageName): Boolean = open(
        context,
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)),
        Intent(Settings.ACTION_SETTINGS),
    )

    /** The clock app's alarms, from the dashboard's alarm chip and the alarm in "הבא בתור". */
    fun openAlarms(context: Context): Boolean = open(context, Intent(AlarmClock.ACTION_SHOW_ALARMS))

    private fun open(context: Context, vararg intents: Intent): Boolean {
        for (intent in intents) {
            if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try {
                context.startActivity(intent)
                return true
            } catch (_: ActivityNotFoundException) {
                // Try the next screen.
            } catch (_: SecurityException) {
                // Some OEM builds protect these screens; try the next one.
            }
        }
        return false
    }
}

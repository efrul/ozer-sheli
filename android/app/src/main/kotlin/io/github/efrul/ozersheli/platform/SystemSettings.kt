package io.github.efrul.ozersheli.platform

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.AlarmClock
import android.provider.CallLog
import android.provider.Settings
import android.speech.tts.TextToSpeech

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

    /** Whether this app may show an alert over the whole screen (from Android 14, before it nothing asks). */
    fun openFullScreenAlerts(context: Context): Boolean {
        val app = Uri.fromParts("package", context.packageName, null)
        val asked = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT
        } else {
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS
        }
        return open(context, Intent(asked, app), Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, app))
    }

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

    /**
     * Whether this phone has Unihertz's "App blocker", which stops by force every app whose window closes and that is
     * not excluded there, whatever Android's own battery setting says (docs/platform/automation.md §2).
     */
    fun hasAppBlocker(context: Context): Boolean = context.packageManager.resolveActivity(appBlocker(), 0) != null

    /** Opens "App blocker", where the user excludes this app. */
    fun openAppBlocker(context: Context): Boolean = open(
        context,
        appBlocker(),
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)),
    )

    private fun appBlocker() = Intent(Intent.ACTION_MAIN).setClassName(APP_BLOCKER, "$APP_BLOCKER.MainActivity")

    private const val APP_BLOCKER = "com.agui.appblock"

    /** The phone's text-to-speech: its engine and the voices it has, where a Hebrew one is added. */
    fun openSpeechOutput(context: Context): Boolean = open(
        context,
        Intent(TTS_SETTINGS),
        Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA),
        Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS),
    )

    /** Android's own page of text-to-speech, which has no name in the SDK. */
    private const val TTS_SETTINGS = "com.android.settings.TTS_SETTINGS"

    /** The clock app's alarms, from the dashboard's alarm chip and the alarm in "הבא בתור". */
    fun openAlarms(context: Context): Boolean = open(context, Intent(AlarmClock.ACTION_SHOW_ALARMS))

    /** Storage: what takes the space, for the storage tile of "נתונים". */
    fun openStorage(context: Context): Boolean = open(
        context,
        Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS),
        Intent(Settings.ACTION_SETTINGS),
    )

    /**
     * Screen time: while usage access is off, its screen, where the tile of "נתונים" gets what it needs to count; then
     * Digital Wellbeing, where the phone has it.
     */
    fun openScreenTime(context: Context, granted: Boolean): Boolean = if (granted) {
        open(context, Intent(DIGITAL_WELLBEING), Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
    } else {
        open(context, Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS), Intent(Settings.ACTION_SETTINGS))
    }

    /** Digital Wellbeing's dashboard, on phones that have it (Pixel, Samsung, and others with Google's app). */
    private const val DIGITAL_WELLBEING = "android.settings.DIGITAL_WELLBEING_SETTINGS"

    /** The phone app's call log, for the missed calls tile of "נתונים". */
    fun openCallLog(context: Context): Boolean = open(
        context,
        Intent(Intent.ACTION_VIEW, CallLog.Calls.CONTENT_URI),
        Intent(Intent.ACTION_DIAL),
    )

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

package io.github.efrul.ozersheli.ui.onboarding

import android.Manifest
import android.os.Build
import android.os.PowerManager
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.designsystem.theme.PresetId
import io.github.efrul.ozersheli.platform.SystemSettings

/** What the onboarding steps check, read from the system on every resume (a grant happens in another screen). */
data class OnboardingGrants(
    val isDefaultAssistant: Boolean,
    val micGranted: Boolean,
    val notificationsGranted: Boolean,
    val contactsGranted: Boolean,
    val batteryExempt: Boolean,
    val batteryNeeded: Boolean,
    val appBlocker: Boolean,
) {
    fun toUiState(preset: PresetId, dark: Boolean) = OnboardingUiState(
        isDefaultAssistant = isDefaultAssistant,
        micGranted = micGranted,
        notificationsGranted = notificationsGranted,
        contactsGranted = contactsGranted,
        batteryExempt = batteryExempt,
        batteryNeeded = batteryNeeded,
        appBlocker = appBlocker,
        preset = preset,
        dark = dark,
    )

    companion object {
        fun read(graph: AppGraph): OnboardingGrants {
            val capabilities = graph.capabilities
            val power = graph.context.getSystemService(PowerManager::class.java)
            return OnboardingGrants(
                isDefaultAssistant = capabilities.isDefaultAssistant(),
                micGranted = capabilities.canRecordAudio(),
                notificationsGranted = capabilities.canPostNotifications(),
                contactsGranted = capabilities.hasPermission(Manifest.permission.READ_CONTACTS),
                batteryExempt = power?.isIgnoringBatteryOptimizations(graph.context.packageName) == true,
                batteryNeeded = needsBatteryExemption(Build.MANUFACTURER, graph.lastExit.wasForceStop()),
                appBlocker = SystemSettings.hasAppBlocker(graph.context),
            )
        }

        /**
         * Whether reminders need the battery exemption on this phone: its maker is known to stop apps in the
         * background (the makers of dontkillmyapp.com that do so by default), or this app was already stopped by force
         * (U1). Elsewhere exact alarms come on time without it, and the onboarding does not ask (U30).
         */
        fun needsBatteryExemption(manufacturer: String?, forceStopped: Boolean): Boolean =
            forceStopped || manufacturer?.lowercase()?.trim() in STOPPING_MAKERS

        private val STOPPING_MAKERS = setOf(
            "xiaomi", "redmi", "poco", "huawei", "honor", "oneplus", "oppo", "realme", "vivo", "samsung", "meizu",
            "asus", "lenovo", "motorola", "sony", "nokia", "hmd global", "wiko", "tecno", "infinix", "itel",
            "blackview", "ulefone", "doogee", "zte", "nubia", "unihertz",
        )
    }
}

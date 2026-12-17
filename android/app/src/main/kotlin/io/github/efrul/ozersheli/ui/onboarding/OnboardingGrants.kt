package io.github.efrul.ozersheli.ui.onboarding

import android.Manifest
import android.os.PowerManager
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.designsystem.theme.PresetId

/** What the onboarding steps check, read from the system on every resume (a grant happens in another screen). */
data class OnboardingGrants(
    val isDefaultAssistant: Boolean,
    val micGranted: Boolean,
    val notificationsGranted: Boolean,
    val contactsGranted: Boolean,
    val batteryExempt: Boolean,
) {
    fun toUiState(preset: PresetId, dark: Boolean) = OnboardingUiState(
        isDefaultAssistant = isDefaultAssistant,
        micGranted = micGranted,
        notificationsGranted = notificationsGranted,
        contactsGranted = contactsGranted,
        batteryExempt = batteryExempt,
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
            )
        }
    }
}

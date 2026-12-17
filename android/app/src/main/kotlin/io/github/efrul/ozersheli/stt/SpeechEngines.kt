package io.github.efrul.ozersheli.stt

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import android.speech.RecognitionService

/** An installed speech recognition service. */
data class SpeechEngine(val component: ComponentName, val label: String) {
    val flattened: String get() = component.flattenToString()
}

/**
 * Finds speech engines (docs/platform/speech.md §2). The user's choice comes first; otherwise Klomos if installed,
 * then the system default. Our own [RecognitionProxyService] is never chosen, so requests cannot loop.
 */
class SpeechEngines(private val context: Context) {
    /** The engine chosen in settings (flattened component), kept in sync by the app. */
    @Volatile
    var preferred: String? = null

    fun installed(): List<SpeechEngine> {
        val pm = context.packageManager
        return pm.queryIntentServices(Intent(RecognitionService.SERVICE_INTERFACE), PackageManager.GET_META_DATA)
            .map { info ->
                SpeechEngine(
                    component = ComponentName(info.serviceInfo.packageName, info.serviceInfo.name),
                    label = info.loadLabel(pm).toString(),
                )
            }
            .filterNot { isSelf(it.component) }
            .distinctBy { it.component }
            .sortedBy { it.label }
    }

    /** The system's default recognizer, if set. On Android 11 and lower this may be us (the assistant's service). */
    fun systemDefault(): ComponentName? =
        Settings.Secure.getString(context.contentResolver, "voice_recognition_service")
            ?.takeIf { it.isNotBlank() }
            ?.let(ComponentName::unflattenFromString)

    /**
     * The engine to use, or null when none is usable. Null for "system default" is never returned when the system
     * default is us, so the caller always gets a real engine (or none).
     */
    fun choose(preferredEngine: String? = preferred): ComponentName? {
        val engines = installed()
        fun installedOrNull(name: ComponentName?): ComponentName? =
            name?.takeIf { c -> !isSelf(c) && engines.any { it.component == c } }

        installedOrNull(preferredEngine?.let(ComponentName::unflattenFromString))?.let { return it }
        engines.firstOrNull { isKlomos(it) }?.let { return it.component }
        installedOrNull(systemDefault())?.let { return it }
        return engines.firstOrNull()?.component
    }

    fun isSelf(component: ComponentName): Boolean = component.packageName == context.packageName

    private fun isKlomos(engine: SpeechEngine): Boolean {
        val text = (engine.component.packageName + " " + engine.label).lowercase()
        return "klomos" in text || "קלומוס" in text
    }
}

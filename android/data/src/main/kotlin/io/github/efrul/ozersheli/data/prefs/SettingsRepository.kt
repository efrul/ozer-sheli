package io.github.efrul.ozersheli.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** Light/dark preference (docs/design/screens.md §10). */
enum class DarkMode { SYSTEM, LIGHT, DARK }

/** Update channel (docs/platform/updates.md). */
enum class UpdateChannel { STABLE, BETA }

/**
 * Appearance. [presetId] and [shapeFamily] are design-system enum names, stored as strings so this module does not
 * depend on the design system; unknown values fall back to the defaults there.
 */
data class AppearanceSettings(
    val presetId: String = "DYNAMIC",
    val shapeFamily: String? = null,
    val darkMode: DarkMode = DarkMode.SYSTEM,
    val seedColor: Int? = null,
)

data class AssistantSettings(
    /** Flattened ComponentName of the chosen RecognitionService; null = system default. */
    val speechEngine: String? = null,
    /** Start listening when the assistant opens by voice gesture. */
    val autoListen: Boolean = true,
    val historyEnabled: Boolean = true,
)

val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

class SettingsRepository(private val store: DataStore<Preferences>) {
    private object Keys {
        val preset = stringPreferencesKey("appearance.preset")
        val shapes = stringPreferencesKey("appearance.shapes")
        val darkMode = stringPreferencesKey("appearance.dark_mode")
        val seed = intPreferencesKey("appearance.seed")
        val speechEngine = stringPreferencesKey("speech.engine")
        val autoListen = booleanPreferencesKey("assistant.auto_listen")
        val history = booleanPreferencesKey("assistant.history")
        val updateChannel = stringPreferencesKey("updates.channel")
    }

    val appearance: Flow<AppearanceSettings> = store.data.map { p ->
        AppearanceSettings(
            presetId = p[Keys.preset] ?: "DYNAMIC",
            shapeFamily = p[Keys.shapes],
            darkMode = p[Keys.darkMode]?.let { v -> DarkMode.entries.firstOrNull { it.name == v } } ?: DarkMode.SYSTEM,
            seedColor = p[Keys.seed],
        )
    }.distinctUntilChanged()

    val assistant: Flow<AssistantSettings> = store.data.map { p ->
        AssistantSettings(
            speechEngine = p[Keys.speechEngine],
            autoListen = p[Keys.autoListen] ?: true,
            historyEnabled = p[Keys.history] ?: true,
        )
    }.distinctUntilChanged()

    val updateChannel: Flow<UpdateChannel> = store.data.map { p ->
        p[Keys.updateChannel]?.let { v -> UpdateChannel.entries.firstOrNull { it.name == v } } ?: UpdateChannel.STABLE
    }.distinctUntilChanged()

    /** Choosing a preset resets the shape override, so the preset shows as designed. */
    suspend fun setPreset(presetId: String) = store.edit {
        it[Keys.preset] = presetId
        it.remove(Keys.shapes)
    }

    suspend fun setShapeFamily(family: String?) = store.edit {
        if (family == null) it.remove(Keys.shapes) else it[Keys.shapes] = family
    }

    suspend fun setDarkMode(mode: DarkMode) = store.edit { it[Keys.darkMode] = mode.name }

    suspend fun setSeedColor(argb: Int?) = store.edit {
        if (argb == null) it.remove(Keys.seed) else it[Keys.seed] = argb
    }

    suspend fun setSpeechEngine(flattenedComponent: String?) = store.edit {
        if (flattenedComponent == null) it.remove(Keys.speechEngine) else it[Keys.speechEngine] = flattenedComponent
    }

    suspend fun setAutoListen(enabled: Boolean) = store.edit { it[Keys.autoListen] = enabled }

    suspend fun setHistoryEnabled(enabled: Boolean) = store.edit { it[Keys.history] = enabled }

    suspend fun setUpdateChannel(channel: UpdateChannel) = store.edit { it[Keys.updateChannel] = channel.name }
}

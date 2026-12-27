package io.github.efrul.ozersheli.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

/** The file of [AskedStops]. */
val Context.askedStopsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "asked_stops",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)

/**
 * The names of the bus stops that were asked about and found, as they were said and as Moovidos calls them: from then
 * on such a name alone, or a line's number beside it, is a request ("כיכר השעון", "71 כיכר השעון"). Moovidos finds a
 * stop by its name and gives no list of them, so the assistant learns them this way (docs/nlu/stage1-rules.md §2.4).
 */
class AskedStops(private val store: DataStore<Preferences>) {
    /** The last one first. */
    val names: Flow<List<String>> = store.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map(::read)

    /** Remembers [names], and forgets those that were asked about long ago once there are [MAX]. */
    suspend fun add(names: List<String>) {
        val new = names.map { it.replace('\n', ' ').trim() }.filter { name -> name.any(Char::isLetter) }.distinct()
        if (new.isEmpty()) return
        try {
            store.edit { it[NAMES] = (new + read(it).filterNot(new::contains)).take(MAX).joinToString("\n") }
        } catch (_: IOException) {
            // No room left, or the storage failed: the stop was found all the same.
        }
    }

    private fun read(preferences: Preferences): List<String> =
        preferences[NAMES].orEmpty().split('\n').filter { it.isNotBlank() }

    private companion object {
        val NAMES = stringPreferencesKey("names")

        const val MAX = 200
    }
}

package io.github.efrul.ozersheli.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.data.prefs.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith

/** The writes that screens ask for on the main thread, which is the thread of the test. */
@RunWith(AndroidJUnit4::class)
class SettingsWritesTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val files = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val screen = CoroutineScope(Dispatchers.Main.immediate + SupervisorJob())

    private val settings by lazy {
        SettingsRepository(PreferenceDataStoreFactory.create(scope = files) { tmp.newFile("main.preferences_pb") })
    }

    @After
    fun close() {
        screen.cancel()
        files.cancel()
    }

    @Test
    fun aWriteDoesNotWaitForTheMainThread() {
        screen.launch { settings.hideSuggestion("torch") }
        // The main thread is busy here, so the write above has to end without it.
        val preset = runBlocking {
            withTimeout(5_000) {
                settings.setPreset("NIGHT")
                settings.appearance.first().presetId
            }
        }
        assertEquals("NIGHT", preset)
    }

    @Test
    fun theLastWriteThatWasAskedForWins() {
        val asked = List(50) { "preset-$it" }
        asked.forEach { screen.launch { settings.setPreset(it) } }
        val seen = runBlocking {
            withTimeout(5_000) {
                settings.setAutoListen(false)
                settings.appearance.first().presetId
            }
        }
        assertEquals(asked.last(), seen)
    }
}

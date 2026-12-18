package io.github.efrul.ozersheli.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import io.github.efrul.ozersheli.data.prefs.DarkMode
import io.github.efrul.ozersheli.data.prefs.SettingsRepository
import io.github.efrul.ozersheli.data.prefs.UpdateChannel
import io.github.efrul.ozersheli.data.prefs.UpdateMode
import io.github.efrul.ozersheli.data.prefs.UpdateSettings
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsRepositoryTest {
    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun preReleaseBuildsFollowTheBetaChannelUntilOneIsChosen() = runTest(UnconfinedTestDispatcher()) {
        val scope = TestScope(UnconfinedTestDispatcher(testScheduler))
        val store = PreferenceDataStoreFactory.create(scope = scope.backgroundScope) {
            tmp.newFile("beta.preferences_pb")
        }
        // AppGraph passes beta for a pre-release build such as 0.2.0-beta.1 (docs/platform/updates.md §2).
        val repo = SettingsRepository(store, defaultUpdateChannel = UpdateChannel.BETA)
        assertEquals(UpdateChannel.BETA, repo.updateChannel.first())
        assertEquals(UpdateChannel.BETA, repo.updates.first().channel)

        repo.setUpdateChannel(UpdateChannel.STABLE)
        assertEquals("a choice wins over the default", UpdateChannel.STABLE, repo.updateChannel.first())
        assertEquals(UpdateChannel.STABLE, repo.updates.first().channel)
    }

    @Test
    fun defaultsAndUpdates() = runTest(UnconfinedTestDispatcher()) {
        val scope = TestScope(UnconfinedTestDispatcher(testScheduler))
        val store = PreferenceDataStoreFactory.create(scope = scope.backgroundScope) {
            tmp.newFile("settings.preferences_pb")
        }
        val repo = SettingsRepository(store)

        val defaults = repo.appearance.first()
        assertEquals("DYNAMIC", defaults.presetId)
        assertNull(defaults.shapeFamily)
        assertEquals(DarkMode.SYSTEM, defaults.darkMode)
        assertEquals(UpdateChannel.STABLE, repo.updateChannel.first())

        repo.setShapeFamily("SHARP")
        repo.setDarkMode(DarkMode.DARK)
        assertEquals("SHARP", repo.appearance.first().shapeFamily)

        repo.setPreset("CALM")
        val afterPreset = repo.appearance.first()
        assertEquals("CALM", afterPreset.presetId)
        assertNull("choosing a preset resets the shape override", afterPreset.shapeFamily)
        assertEquals(DarkMode.DARK, afterPreset.darkMode)

        repo.setSpeechEngine("com.example/.Stt")
        assertEquals("com.example/.Stt", repo.assistant.first().speechEngine)
        repo.setUpdateChannel(UpdateChannel.BETA)
        assertEquals(UpdateChannel.BETA, repo.updateChannel.first())

        assertNull("Jerusalem by default", repo.zmanimCity.first())
        repo.setZmanimCity("tel_aviv")
        assertEquals("tel_aviv", repo.zmanimCity.first())
        repo.setZmanimCity(null)
        assertNull(repo.zmanimCity.first())
    }

    @Test
    fun changesOnTopOfAPresetLastUntilAnotherPresetIsChosen() = runTest(UnconfinedTestDispatcher()) {
        val scope = TestScope(UnconfinedTestDispatcher(testScheduler))
        val store = PreferenceDataStoreFactory.create(scope = scope.backgroundScope) {
            tmp.newFile("look.preferences_pb")
        }
        val repo = SettingsRepository(store)
        val red = 0xFFD9443A.toInt()
        assertNull("the preset's colors until something is chosen", repo.appearance.first().colorSource)

        repo.setColor("SEED", red)
        repo.setContrast("HIGH")
        repo.appearance.first().let {
            assertEquals("SEED", it.colorSource)
            assertEquals(red, it.seedColor)
            assertEquals("HIGH", it.contrast)
        }

        repo.setColor("WALLPAPER")
        assertEquals("back to the wallpaper", "WALLPAPER", repo.appearance.first().colorSource)
        repo.setColor("SEED")
        assertEquals("the color chosen before comes back", red, repo.appearance.first().seedColor)

        repo.setFont("RUBIK")
        repo.setDensity("COMPACT")
        repo.setReducedMotion(true)
        repo.appearance.first().let {
            assertEquals("RUBIK", it.font)
            assertEquals("COMPACT", it.density)
            assertEquals(true, it.reducedMotion)
        }

        repo.setDarkMode(DarkMode.DARK)
        repo.setPreset("CLASSIC")
        repo.appearance.first().let {
            assertEquals("CLASSIC", it.presetId)
            assertNull("a preset brings its own colors", it.colorSource)
            assertNull(it.seedColor)
            assertNull("and its own contrast", it.contrast)
            assertNull("font, density and motion", it.font)
            assertNull(it.density)
            assertNull(it.reducedMotion)
            assertEquals("light or dark stays", DarkMode.DARK, it.darkMode)
        }
    }

    @Test
    fun updateSettings() = runTest(UnconfinedTestDispatcher()) {
        val scope = TestScope(UnconfinedTestDispatcher(testScheduler))
        val store = PreferenceDataStoreFactory.create(scope = scope.backgroundScope) {
            tmp.newFile("settings.preferences_pb")
        }
        val repo = SettingsRepository(store)

        // Checked daily and installed when possible, stable channel, big downloads on Wi-Fi only, GitHub Releases.
        assertEquals(UpdateSettings(), repo.updates.first())
        assertEquals(UpdateMode.AUTOMATIC, repo.updates.first().mode)
        assertTrue(repo.updates.first().wifiOnly)

        repo.setUpdateMode(UpdateMode.OFF)
        repo.setUpdateChannel(UpdateChannel.BETA)
        repo.setUpdateWifiOnly(false)
        repo.setUpdateSource("  https://mirror.example.org/ozer/{channel}/update.json ")
        assertEquals(
            UpdateSettings(
                mode = UpdateMode.OFF,
                channel = UpdateChannel.BETA,
                wifiOnly = false,
                sourceUrl = "https://mirror.example.org/ozer/{channel}/update.json",
            ),
            repo.updates.first(),
        )
        assertEquals(UpdateChannel.BETA, repo.updateChannel.first())

        repo.setUpdateSource(" ")
        assertNull("a blank source means the default", repo.updates.first().sourceUrl)
    }

    @Test
    fun pinnedSuggestionsKeepTheirOrder() = runTest(UnconfinedTestDispatcher()) {
        val scope = TestScope(UnconfinedTestDispatcher(testScheduler))
        val store = PreferenceDataStoreFactory.create(scope = scope.backgroundScope) {
            tmp.newFile("pins.preferences_pb")
        }
        val repo = SettingsRepository(store)
        assertEquals(emptyList<String>(), repo.pinnedSuggestions.first())

        repo.setSuggestionPinned("battery", true)
        repo.setSuggestionPinned("say:תתקשר לאמא", true)
        repo.setSuggestionPinned("battery", true)
        assertEquals(listOf("say:תתקשר לאמא", "battery"), repo.pinnedSuggestions.first())

        repo.setSuggestionPinned("say:תתקשר לאמא", false)
        assertEquals(listOf("battery"), repo.pinnedSuggestions.first())
        repo.setSuggestionPinned("battery", false)
        assertEquals(emptyList<String>(), repo.pinnedSuggestions.first())
    }
}

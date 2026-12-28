package io.github.efrul.ozersheli.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import io.github.efrul.ozersheli.data.action.ActionCatalog
import io.github.efrul.ozersheli.data.action.ShowWhen
import io.github.efrul.ozersheli.data.model.AlertStyle
import io.github.efrul.ozersheli.data.prefs.AddedPlaces
import io.github.efrul.ozersheli.data.prefs.AddressForm
import io.github.efrul.ozersheli.data.prefs.CalendarDates
import io.github.efrul.ozersheli.data.prefs.CalendarSettings
import io.github.efrul.ozersheli.data.prefs.DarkMode
import io.github.efrul.ozersheli.data.prefs.HomeLayout
import io.github.efrul.ozersheli.data.prefs.HomeSection
import io.github.efrul.ozersheli.data.prefs.HomeStat
import io.github.efrul.ozersheli.data.prefs.SavedPlace
import io.github.efrul.ozersheli.data.prefs.SavedPosition
import io.github.efrul.ozersheli.data.prefs.SettingsRepository
import io.github.efrul.ozersheli.data.prefs.UpdateChannel
import io.github.efrul.ozersheli.data.prefs.UpdateMode
import io.github.efrul.ozersheli.data.prefs.UpdateSettings
import io.github.efrul.ozersheli.data.prefs.VoiceReplies
import io.github.efrul.ozersheli.data.prefs.ZmanimSettings
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.LocalTime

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
    fun voiceRepliesKeepTheSwitchOfBefore() = runTest(UnconfinedTestDispatcher()) {
        val scope = TestScope(UnconfinedTestDispatcher(testScheduler))
        val store = PreferenceDataStoreFactory.create(scope = scope.backgroundScope) {
            tmp.newFile("voice.preferences_pb")
        }
        val repo = SettingsRepository(store)
        assertEquals(VoiceReplies.SPOKEN, repo.assistant.first().voiceReplies)

        // The switch of 0.4, turned off: "never".
        repo.setSpeakReplies(false)
        assertEquals(VoiceReplies.NEVER, repo.assistant.first().voiceReplies)

        repo.setVoiceReplies(VoiceReplies.DEVICES)
        repo.setVoiceDevice(VoiceReplies.WIRED, chosen = true)
        repo.setVoiceDevice(VoiceReplies.bluetoothKey("00:11:22:aa:bb:cc"), chosen = true)
        repo.setVoiceDevice(VoiceReplies.WIRED, chosen = false)
        val now = repo.assistant.first()
        assertEquals(VoiceReplies.DEVICES, now.voiceReplies)
        assertTrue("an older version reads the switch as on", now.speakReplies)
        assertEquals(setOf("bt:00:11:22:AA:BB:CC"), now.voiceDevices)
    }

    @Test
    fun devicesSpeakOnlyWhileOneOfThemIsConnected() {
        val car = VoiceReplies.bluetoothKey("00:00:00:00:00:01")
        val buds = VoiceReplies.bluetoothKey("00:00:00:00:00:02")
        val chosen = setOf(car, VoiceReplies.WIRED)
        assertFalse("the phone's own speaker", VoiceReplies.DEVICES.speaks(true, chosen, emptySet()))
        assertFalse("headphones that were not chosen", VoiceReplies.DEVICES.speaks(true, chosen, setOf(buds)))
        assertTrue(VoiceReplies.DEVICES.speaks(true, chosen, setOf(buds, car)))
        assertTrue(VoiceReplies.DEVICES.speaks(true, chosen, setOf(VoiceReplies.WIRED)))
        assertFalse("a typed request", VoiceReplies.DEVICES.speaks(false, chosen, setOf(car)))
        assertFalse(VoiceReplies.NEVER.speaks(true, chosen, setOf(car)))
    }

    @Test
    fun alwaysAnswersATypedRequestAloudToo() {
        assertTrue(VoiceReplies.ALWAYS.speaks(spoken = false))
        assertTrue(VoiceReplies.ALWAYS.speaks(spoken = true))
        assertFalse(VoiceReplies.SPOKEN.speaks(spoken = false))
        assertTrue(VoiceReplies.SPOKEN.speaks(spoken = true))
    }

    @Test
    fun theCalendarStartsWithBothDatesAndTheHebrewOneFirst() = runTest(UnconfinedTestDispatcher()) {
        val scope = TestScope(UnconfinedTestDispatcher(testScheduler))
        val store = PreferenceDataStoreFactory.create(scope = scope.backgroundScope) {
            tmp.newFile("calendar.preferences_pb")
        }
        val repo = SettingsRepository(store)
        assertEquals(CalendarSettings(), repo.calendar.first())
        assertTrue(repo.calendar.first().pickHebrew)

        val changed =
            CalendarSettings(
                CalendarDates.HEBREW,
                pickHebrew = false,
                deviceEvents = false,
                reminders = false,
                alert = null,
            )
        repo.editCalendar { changed }
        assertEquals("no alert is a choice too, and not the default", changed, repo.calendar.first())
        repo.editCalendar { it.copy(alert = 10) }
        assertEquals(10, repo.calendar.first().alert)
    }

    @Test
    fun answersAreKeptUntilTheyAreForgotten() = runTest(UnconfinedTestDispatcher()) {
        val scope = TestScope(UnconfinedTestDispatcher(testScheduler))
        val store = PreferenceDataStoreFactory.create(scope = scope.backgroundScope) {
            tmp.newFile("answers.preferences_pb")
        }
        val repo = SettingsRepository(store)
        assertEquals(emptyMap<String, String>(), repo.keptAnswers.first())

        repo.setKeptAnswer("app.sources/reader", "pardes")
        repo.setKeptAnswer("app.players/player", "com.spotify.music")
        repo.setKeptAnswer("app.sources/reader", "sefaria")
        val both = mapOf("app.sources/reader" to "sefaria", "app.players/player" to "com.spotify.music")
        assertEquals(both, repo.keptAnswers.first())

        repo.setKeptAnswer("app.sources/reader", null)
        repo.setKeptAnswer("app.other/list", null)
        assertEquals(both - "app.sources/reader", repo.keptAnswers.first())
        repo.setKeptAnswer("app.players/player", null)
        assertEquals(emptyMap<String, String>(), repo.keptAnswers.first())
    }

    @Test
    fun `the last two hundred picks are kept`() = runTest(UnconfinedTestDispatcher()) {
        val scope = TestScope(UnconfinedTestDispatcher(testScheduler))
        val store = PreferenceDataStoreFactory.create(scope = scope.backgroundScope) {
            tmp.newFile("picks.preferences_pb")
        }
        val repo = SettingsRepository(store)
        for (i in 1..201) repo.setPick("k$i", "date.age")
        repo.setPick("k2", "hebcal.convert")
        assertEquals(200, repo.picks.first().size)
        assertEquals(null, repo.picks.first()["k1"])
        assertEquals("hebcal.convert", repo.picks.first()["k2"])
    }

    @Test
    fun `hearing fixes are kept the newest first, one for each heard word`() = runTest(UnconfinedTestDispatcher()) {
        val scope = TestScope(UnconfinedTestDispatcher(testScheduler))
        val store = PreferenceDataStoreFactory.create(scope = scope.backgroundScope) {
            tmp.newFile("hearing.preferences_pb")
        }
        val repo = SettingsRepository(store)
        repo.setHearing("נועה", "נועם")
        repo.setHearing("מוביט\tאוס", " מוביטוס ")
        repo.setHearing("נועה", "נעה")
        assertEquals(listOf("נועה" to "נעה", "מוביט אוס" to "מוביטוס"), repo.hearing.first().toList())
        repo.setHearing("נועה", null)
        assertEquals(mapOf("מוביט אוס" to "מוביטוס"), repo.hearing.first())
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
        assertFalse("private requests wait for the phone to be unlocked", repo.assistant.first().privateWhileLocked)
        repo.setPrivateWhileLocked(true)
        assertTrue(repo.assistant.first().privateWhileLocked)
        repo.setUpdateChannel(UpdateChannel.BETA)
        assertEquals(UpdateChannel.BETA, repo.updateChannel.first())

        assertEquals("Jerusalem by default, by its height", ZmanimSettings(), repo.zmanim.first())
        repo.setZmanimCity("tel_aviv")
        assertEquals("tel_aviv", repo.zmanim.first().city)
        repo.setZmanimCity(null)
        assertNull(repo.zmanim.first().city)
    }

    @Test
    fun theHeightThatWasWrittenIsOfItsCity() = runTest(UnconfinedTestDispatcher()) {
        val scope = TestScope(UnconfinedTestDispatcher(testScheduler))
        val store = PreferenceDataStoreFactory.create(scope = scope.backgroundScope) {
            tmp.newFile("height.preferences_pb")
        }
        val repo = SettingsRepository(store)
        repo.setZmanimCity("haifa")
        repo.setZmanimElevation(300)
        repo.setZmanimByElevation(false)
        // The same city again changes nothing.
        repo.setZmanimCity("haifa")
        assertEquals(ZmanimSettings("haifa", byElevation = false, elevation = 300), repo.zmanim.first())
        // Another one has a height of its own, and the choice of a plain stays.
        repo.setZmanimCity("safed")
        assertEquals(ZmanimSettings("safed", byElevation = false), repo.zmanim.first())
        repo.setZmanimElevation(850)
        repo.setZmanimElevation(null)
        assertNull(repo.zmanim.first().elevation)
    }

    @Test
    fun eachSignOfListeningHasItsOwnSwitch() = runTest(UnconfinedTestDispatcher()) {
        val scope = TestScope(UnconfinedTestDispatcher(testScheduler))
        val store = PreferenceDataStoreFactory.create(scope = scope.backgroundScope) {
            tmp.newFile("listening.preferences_pb")
        }
        val repo = SettingsRepository(store)
        repo.assistant.first().let {
            assertTrue("a sound, as in the sketch", it.listeningSound)
            assertFalse("no vibration until it is asked for", it.listeningVibration)
            assertTrue("the microphone opens after a question", it.listenAfterQuestion)
        }
        repo.setListeningSound(false)
        repo.setListeningVibration(true)
        repo.setListenAfterQuestion(false)
        repo.assistant.first().let {
            assertFalse(it.listeningSound)
            assertTrue(it.listeningVibration)
            assertFalse(it.listenAfterQuestion)
        }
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

        repo.setAddressForm(AddressForm.FEMININE)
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
            assertEquals("and so does the form of address", AddressForm.FEMININE, it.addressForm)
        }
    }

    @Test
    fun dashboardOrderAndHiddenSections() = runTest(UnconfinedTestDispatcher()) {
        val scope = TestScope(UnconfinedTestDispatcher(testScheduler))
        val store = PreferenceDataStoreFactory.create(scope = scope.backgroundScope) {
            tmp.newFile("home.preferences_pb")
        }
        val repo = SettingsRepository(store)
        assertEquals("every section, in the default order", HomeSection.entries, repo.homeLayout.first().visible)

        val order = listOf(
            HomeSection.NOTES_AND_LISTS,
            HomeSection.UPCOMING,
            HomeSection.SUGGESTED,
            HomeSection.QUICK,
            HomeSection.STATS,
            HomeSection.AUTOMATIONS,
        )
        repo.setHomeOrder(order)
        repo.setHomeSectionShown(HomeSection.STATS, false)
        repo.setHomeSectionShown(HomeSection.SUGGESTED, false)
        repo.homeLayout.first().let {
            assertEquals(order, it.order)
            assertEquals(
                listOf(
                    HomeSection.NOTES_AND_LISTS,
                    HomeSection.UPCOMING,
                    HomeSection.QUICK,
                    HomeSection.AUTOMATIONS,
                ),
                it.visible,
            )
        }
        repo.setHomeSectionShown(HomeSection.SUGGESTED, true)
        assertEquals(setOf(HomeSection.STATS), repo.homeLayout.first().hidden)

        repo.setPreset("CALM")
        assertEquals("a preset does not touch the dashboard", order, repo.homeLayout.first().order)
    }

    @Test
    fun theStatsTilesAreFourInTheirOrder() = runTest(UnconfinedTestDispatcher()) {
        val scope = TestScope(UnconfinedTestDispatcher(testScheduler))
        val store = PreferenceDataStoreFactory.create(scope = scope.backgroundScope) {
            tmp.newFile("stats.preferences_pb")
        }
        val repo = SettingsRepository(store)
        assertEquals(HomeStat.DEFAULT, repo.homeStats.first())
        val chosen = listOf(
            HomeStat.DAF_YOMI,
            HomeStat.BATTERY,
            HomeStat.MISSED_CALLS,
            HomeStat.LIST_ITEMS,
            HomeStat.NOTES,
        )
        repo.setHomeStats(chosen)
        assertEquals("as many as were chosen, in order", chosen, repo.homeStats.first())
        assertEquals(listOf(HomeStat.NOTES), HomeStat.parse("GONE,NOTES,NOTES"))
        assertEquals(HomeStat.DEFAULT, HomeStat.parse("GONE"))
    }

    @Test
    fun aStoredLayoutSurvivesUnknownAndNewSections() {
        val layout = HomeLayout.parse(order = "NOTES_AND_LISTS,GONE,NOTES_AND_LISTS", hidden = "STATS,GONE")
        assertEquals(
            "unknown names are dropped, and sections it did not know go at the end",
            listOf(
                HomeSection.NOTES_AND_LISTS,
                HomeSection.SUGGESTED,
                HomeSection.QUICK,
                HomeSection.UPCOMING,
                HomeSection.STATS,
                HomeSection.AUTOMATIONS,
            ),
            layout.order,
        )
        assertEquals(setOf(HomeSection.STATS), layout.hidden)
        assertEquals(HomeLayout(), HomeLayout.parse(null, null))
        assertEquals(
            "a layout stored before 0.5 gets \"גישה מהירה\" right after the suggested actions",
            listOf(HomeSection.UPCOMING, HomeSection.SUGGESTED, HomeSection.QUICK, HomeSection.NOTES_AND_LISTS),
            HomeLayout.parse(order = "UPCOMING,SUGGESTED,LISTS", hidden = null).order.take(4),
        )
    }

    /** The notes and the lists were two parts, and are one, in the place of the one that came first. */
    @Test
    fun aLayoutFromBeforeHasTheNotesAndTheListsInOnePart() {
        fun order(stored: String) = HomeLayout.parse(order = stored, hidden = null).order.map { it.name }
        assertEquals(
            listOf("QUICK", "NOTES_AND_LISTS", "UPCOMING", "STATS"),
            order("QUICK,NOTES,UPCOMING,LISTS,STATS,SUGGESTED").take(4),
        )
        assertEquals(listOf("NOTES_AND_LISTS", "UPCOMING"), order("LISTS,UPCOMING,NOTES").take(2))
        fun hidden(stored: String) = HomeLayout.parse(order = null, hidden = stored).hidden.map { it.name }
        assertEquals("one of them was wanted", emptyList<String>(), hidden("NOTES"))
        assertEquals("one of them was wanted", listOf("STATS"), hidden("LISTS,STATS"))
        assertEquals("neither was", listOf("NOTES_AND_LISTS"), hidden("LISTS,NOTES"))
    }

    @Test
    fun quickAccessStartsWithThePinsThenTheDefaultsAndIsThePins() = runTest(UnconfinedTestDispatcher()) {
        val scope = TestScope(UnconfinedTestDispatcher(testScheduler))
        val store = PreferenceDataStoreFactory.create(scope = scope.backgroundScope) {
            tmp.newFile("quick.preferences_pb")
        }
        val repo = SettingsRepository(store)
        assertEquals(ActionCatalog.QUICK_DEFAULT, repo.quickActions.first())

        // Pinned before 0.5: it stays in reach, first.
        repo.setSuggestionPinned("say:תתקשר לאמא", true)
        assertEquals(listOf("say:תתקשר לאמא") + ActionCatalog.QUICK_DEFAULT, repo.quickActions.first())

        repo.setQuickActions(listOf("note", "torch", "note"))
        assertEquals(listOf("note", "torch"), repo.quickActions.first())
        // The window and the widget put them first too.
        assertEquals(listOf("note", "torch"), repo.pinnedSuggestions.first())
        repo.setQuickActions(emptyList())
        assertEquals("an empty choice stays empty", emptyList<String>(), repo.quickActions.first())

        assertEquals(listOf<String?>(null, null, null), repo.actionTiles.first())
        repo.setActionTiles(listOf(null, "my:1"))
        assertEquals(listOf(null, "my:1", null), repo.actionTiles.first())

        repo.hideSuggestion("battery")
        repo.hideSuggestion("battery")
        repo.hideSuggestion("torch")
        assertEquals(setOf("battery", "torch"), repo.hiddenSuggestions.first())
        repo.showSuggestion("battery")
        assertEquals("להחזיר", setOf("torch"), repo.hiddenSuggestions.first())

        val evening = ShowWhen.Hours(LocalTime.of(19, 0), LocalTime.of(23, 0))
        val battery = ShowWhen.of("condition.battery.below", buildJsonObject { put("percent", 20) })
        repo.setSuggestionRule("battery", battery)
        repo.setSuggestionRule("torch", evening)
        assertEquals(mapOf("battery" to battery, "torch" to evening), repo.suggestionRules.first())
        repo.setSuggestionRule("battery", ShowWhen.Always)
        assertEquals("back to the habits", mapOf("torch" to evening), repo.suggestionRules.first())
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

    @Test
    fun homeAndWorkAreAlwaysThereAndOthersAreAdded() = runTest(UnconfinedTestDispatcher()) {
        val scope = TestScope(UnconfinedTestDispatcher(testScheduler))
        val store = PreferenceDataStoreFactory.create(scope = scope.backgroundScope) {
            tmp.newFile("places.preferences_pb")
        }
        val repo = SettingsRepository(store)
        assertEquals(listOf(SavedPlace("home"), SavedPlace("work")), repo.places.first())
        assertFalse(repo.places.first().any { it.isKnown || it.isAdded })

        val home =
            SavedPlace("home", address = "הרצל 10, ירושלים", position = SavedPosition(31.778012345, 35.235398765))
        repo.savePlace(home)
        repo.savePlace(SavedPlace("work", address = "  "))
        assertEquals("a blank address is none", listOf(home, SavedPlace("work")), repo.places.first())

        val gym = repo.savePlace(SavedPlace("", name = " חדר כושר ", address = "יפו 3"))
        val spring = repo.savePlace(SavedPlace("", name = "המעיין", position = SavedPosition(31.7, 35.1)))
        assertEquals("חדר כושר", gym.name)
        assertTrue(gym.isAdded && gym.id != spring.id)
        assertEquals(listOf(home, SavedPlace("work"), gym, spring), repo.places.first())

        // Another name keeps the id, which automations and the order know it by.
        val renamed = repo.savePlace(gym.copy(name = "הסטודיו", position = SavedPosition(32.0, 34.8)))
        assertEquals(gym.id, renamed.id)
        assertEquals(listOf("", "", "הסטודיו", "המעיין"), repo.places.first().map { it.name })
        assertEquals("יפו 3", repo.places.first()[2].address)

        repo.removePlace(gym.id)
        repo.removePlace("home")
        assertEquals(listOf(SavedPlace("home"), SavedPlace("work"), spring), repo.places.first())
    }

    @Test
    fun aPositionReadsAsMapAppsCopyIt() {
        assertNull(SavedPosition.parse("31.7,"))
        assertNull(SavedPosition.parse("91,35"))
        assertNull(SavedPosition.parse("הרצל 10, ירושלים"))
        assertEquals(SavedPosition(-33.9, 151.2), SavedPosition.parse("-33.9, 151.2"))
        assertEquals("31.778012345,35.235398765", SavedPosition(31.778012345, 35.235398765).toString())
        assertEquals("what cannot be read is left out", emptyList<SavedPlace>(), AddedPlaces.read("[{\"id\":\"a\"}, 3"))
    }

    @Test
    fun alertsComeWithASoundUntilAnotherWayIsChosen() = runTest(UnconfinedTestDispatcher()) {
        val scope = TestScope(UnconfinedTestDispatcher(testScheduler))
        val store = PreferenceDataStoreFactory.create(scope = scope.backgroundScope) {
            tmp.newFile("alerts.preferences_pb")
        }
        val repo = SettingsRepository(store)
        assertEquals(AlertStyle.SOUND, repo.alertStyle.first())
        for (style in AlertStyle.entries) {
            repo.setAlertStyle(style)
            assertEquals(style, repo.alertStyle.first())
        }
    }

    @Test
    fun listeningInTheBackgroundIsOnUntilTurnedOff() = runTest(UnconfinedTestDispatcher()) {
        val scope = TestScope(UnconfinedTestDispatcher(testScheduler))
        val store = PreferenceDataStoreFactory.create(scope = scope.backgroundScope) {
            tmp.newFile("listen.preferences_pb")
        }
        val repo = SettingsRepository(store)
        assertTrue(repo.listenInBackground.first())
        repo.setListenInBackground(false)
        assertEquals(false, repo.listenInBackground.first())
    }
}

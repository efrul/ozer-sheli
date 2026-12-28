package io.github.efrul.ozersheli.ui.settings

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.PlainApp
import io.github.efrul.ozersheli.assist.newAssistantController
import io.github.efrul.ozersheli.data.db.OzerDatabase
import io.github.efrul.ozersheli.data.model.AlertStyle
import io.github.efrul.ozersheli.data.prefs.HomeZmanChip
import io.github.efrul.ozersheli.data.prefs.SettingsRepository
import io.github.efrul.ozersheli.data.prefs.UpdateChannel
import io.github.efrul.ozersheli.data.prefs.UpdateMode
import io.github.efrul.ozersheli.data.prefs.VoiceReplies
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.designsystem.theme.StylePresets
import io.github.efrul.ozersheli.screenshots.Shots
import io.github.efrul.ozersheli.screenshots.WidgetShots
import io.github.efrul.ozersheli.screenshots.setThemed
import io.github.efrul.ozersheli.tts.HebrewVoice
import io.github.efrul.ozersheli.ui.navigation.OzerNavHost
import io.github.efrul.ozersheli.ui.navigation.ScreenLinks
import io.github.efrul.ozersheli.ui.navigation.SettingsRoute
import io.github.efrul.ozersheli.ui.navigation.UpdatesRoute
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File

/**
 * Settings in a file of [files], and not in the app's own, which is one for all the tests. They take a while to read, as
 * on a slow phone: a window is always drawn before they come.
 */
internal fun slowSettings(files: TemporaryFolder): SettingsRepository {
    val file = PreferenceDataStoreFactory.create { File(files.root, "settings.preferences_pb") }
    val slow = object : DataStore<Preferences> by file {
        override val data = file.data.onStart { delay(100) }.flowOn(Dispatchers.Default)
    }
    return SettingsRepository(slow)
}

/**
 * The settings open as they were set. They once opened with the defaults, and then switches turned, values came and rows
 * moved in front of the user: whatever is written on them stays where and as it was when it was first drawn. On a screen
 * so tall that a page is on it whole, down to its end.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [Shots.SDK], qualifiers = "he-rIL-ldrtl-w411dp-h2000dp-xhdpi", application = PlainApp::class)
class SettingsAsSavedTest {
    @get:Rule
    val compose = createComposeRule()

    @get:Rule
    val files = TemporaryFolder()

    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val scope = CoroutineScope(Dispatchers.Main)
    private val graph = object : AppGraph(app, WidgetShots.clock, OzerDatabase::inMemory) {
        override val settings by lazy { slowSettings(files) }
    }

    @After
    fun close() {
        scope.cancel()
        graph.appScope.cancel()
    }

    private data class Place(val top: Int, val on: String?)

    private fun words(node: SemanticsNode): String = listOfNotNull(
        node.config.getOrNull(SemanticsProperties.Text)?.joinToString { it.text },
        node.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(),
    ).joinToString()

    /** All that is written on the screen, with where it is and whether it is on. */
    private fun shown(): Map<String, Place> = compose.onAllNodes(SemanticsMatcher("any") { true }).fetchSemanticsNodes()
        .groupBy(::words).filterKeys { it.isNotBlank() }
        .flatMap { (words, nodes) -> nodes.mapIndexed { i, node -> "$words ${i + 1}" to node } }
        .associate { (key, node) ->
            val on = node.config.getOrNull(SemanticsProperties.ToggleableState)
                ?: node.config.getOrNull(SemanticsProperties.Selected)
            key to Place(node.boundsInRoot.top.toInt(), on?.toString())
        }

    /**
     * Opens [route] and draws it frame by frame, while what it shows is read on threads of their own, until after [last]
     * came: words that are there only once all the rest was read.
     */
    private fun opensAsItStays(route: Any, last: String) {
        runBlocking {
            with(graph.settings) {
                setAutoListen(false)
                setListeningVibration(true)
                setVoiceReplies(VoiceReplies.ALWAYS)
                setPrivateWhileLocked(true)
                setZmanimCity("haifa")
                setHomeZmanChip(HomeZmanChip.OFF)
                setAlertStyle(AlertStyle.RING)
                setUpdateMode(UpdateMode.OFF)
                setUpdateChannel(UpdateChannel.BETA)
                editCalendar { it.copy(pickHebrew = false, reminders = false) }
            }
            graph.automations.add(plan = "{}", title = "כל יום ב-07:00: פנס: תדליק", id = "torch")
        }
        val assistant = graph.newAssistantController(app, scope, withSpeech = false)
        compose.mainClock.autoAdvance = false
        compose.setContent {
            OzerTheme(preset = StylePresets.Expressive, darkTheme = false, dynamicColor = false) {
                OzerNavHost(graph, assistant, ScreenLinks().apply { open(route) })
            }
        }
        val first = LinkedHashMap<String, Place>()
        var now = emptyMap<String, Place>()
        val end = System.nanoTime() + 30_000_000_000
        var after = 0
        while (after < 20) {
            assertTrue("$last did not come: $now", System.nanoTime() < end)
            Thread.sleep(5)
            compose.mainClock.advanceTimeByFrame()
            now = shown()
            now.forEach { (words, place) -> first.putIfAbsent(words, place) }
            if (now.keys.any { last in it }) after++
        }
        assertEquals(first.toSortedMap().entries.joinToString("\n"), now.toSortedMap().entries.joinToString("\n"))
    }

    @Test
    fun `the topics open with their values, and with the row of the default assistant above them`() =
        opensAsItStays(SettingsRoute, last = "חיפה")

    @Test
    fun `speech opens as it is set`() = opensAsItStays(SettingsTopicRoute("VOICE"), last = "אפשר גם לומר")

    @Test
    fun `the calendar opens as it is set`() = opensAsItStays(SettingsTopicRoute("CALENDAR"), last = "אפשר גם לומר")

    @Test
    fun `privacy opens as it is set`() = opensAsItStays(SettingsTopicRoute("PRIVACY"), last = "אפשר גם לומר")

    @Test
    fun `updates open as they are set`() = opensAsItStays(UpdatesRoute(), last = "ערוץ בטא")

    /** The phone's engine has to start for it, and answers long after the page is open. */
    @Test
    fun `the choices of answers aloud do not move when the phone said that it has a voice`() {
        var voice by mutableStateOf<HebrewVoice?>(null)
        compose.setThemed {
            SettingsScreen(
                state = SettingsUiState(loaded = true, hebrewVoice = voice),
                actions = SettingsActions(),
                onBack = {},
                initialTopic = SettingsTopic.VOICE,
            )
        }
        val spoken = compose.onNodeWithText("כשהבקשה נאמרה בדיבור")
        val before = spoken.getUnclippedBoundsInRoot().top
        voice = HebrewVoice.READY
        compose.waitForIdle()
        compose.onNodeWithText("השמעת דוגמה").assertExists()
        assertEquals(before, spoken.getUnclippedBoundsInRoot().top)
    }
}

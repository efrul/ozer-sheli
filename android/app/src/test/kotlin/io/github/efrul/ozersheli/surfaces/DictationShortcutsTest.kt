package io.github.efrul.ozersheli.surfaces

import android.Manifest
import android.app.Application
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.MainActivity
import io.github.efrul.ozersheli.PlainApp
import io.github.efrul.ozersheli.assist.newAssistantController
import io.github.efrul.ozersheli.data.db.OzerDatabase
import io.github.efrul.ozersheli.data.model.FormerLists
import io.github.efrul.ozersheli.screenshots.Shots
import io.github.efrul.ozersheli.screenshots.WidgetShots
import io.github.efrul.ozersheli.screenshots.setThemed
import io.github.efrul.ozersheli.ui.navigation.ListRoute
import io.github.efrul.ozersheli.ui.navigation.NoteRoute
import io.github.efrul.ozersheli.ui.navigation.OzerNavHost
import io.github.efrul.ozersheli.ui.navigation.ScreenLinks
import io.github.efrul.ozersheli.widgets.WidgetIntents
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** An icon that opens a list or a note and listens, as the owner asked in the trial (docs/platform/assistant.md §6.2). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [Shots.SDK], qualifiers = Shots.PHONE, application = PlainApp::class)
class DictationShortcutsTest {
    @get:Rule
    val compose = createComposeRule()

    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val graph = AppGraph(app, WidgetShots.clock, OzerDatabase::inMemory)
    private val scope = CoroutineScope(Dispatchers.Main)
    private val shortcuts = app.getSystemService(ShortcutManager::class.java)

    @Before
    fun setUp() {
        shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO)
        shadowOf(shortcuts).setIsRequestPinShortcutSupported(true)
    }

    @After
    fun close() {
        scope.cancel()
        graph.appScope.cancel()
    }

    @Test
    fun `the lists come first and then the notes, each by a name that is known`() = runBlocking {
        val list = graph.lists.findOrCreate("קניות").first
        val titled = graph.notes.create("קוד לשער", "4512")
        val untitled = graph.notes.create("", "\nלבדוק את הביטוח של הרכב לפני סוף החודש ולהתקשר\nעוד שורה")
        val places = graph.dictationPlaces().first()
        assertEquals(DictationPlace(DictationPlace.Kind.LIST, list.id, "קניות"), places.first())
        val names = places.drop(1).associate { it.id to it.name }
        assertEquals("קוד לשער", names[titled.id])
        assertEquals("לבדוק את הביטוח של הרכב לפני סוף החודש ו…", names[untitled.id])
    }

    @Test
    fun `the icon opens its list or note listening, and follows its name`() {
        val list = DictationPlace(DictationPlace.Kind.LIST, 3, "קניות")
        assertTrue(DictationShortcuts.pin(app, list))
        val pinned = shortcuts.pinnedShortcuts.single()
        assertEquals("dictate:note:3" to "קניות", pinned.id to pinned.shortLabel)
        val opens = checkNotNull(pinned.intent)
        assertEquals(ListRoute(3, dictate = true), MainActivity.routeFor(opens))
        assertTrue(opens.getBooleanExtra(WidgetIntents.EXTRA_ASKED, false))
        val note = DictationPlace(DictationPlace.Kind.NOTE, 8, "רעיונות")
        assertEquals(
            NoteRoute(8, dictate = true),
            MainActivity.routeFor(DictationShortcuts.shortcut(app, note).intent),
        )

        val there = mapOf(3L to list.copy(name = "מכולת"), 8L to note)
        DictationShortcuts.follow(app, there.keys, there)
        assertEquals("מכולת", shortcuts.pinnedShortcuts.single().shortLabel)
        // One that has no icon gets none.
        assertEquals(1, shortcuts.pinnedShortcuts.size)
    }

    /** An icon that was put on the phone when the lists were a thing of their own, with the id that the list had. */
    @Test
    fun `an icon of a list from before is one of the note that it is now`() {
        val old = ShortcutInfo.Builder(app, "dictate:list:4").setShortLabel("קניות").setIntent(formerIntent(4)).build()
        shortcuts.requestPinShortcut(old, null)
        val note = FormerLists.noteId(4)
        assertEquals(ListRoute(note, dictate = true), MainActivity.routeFor(formerIntent(4)))
        val place = DictationPlace(DictationPlace.Kind.LIST, note, "מכולת")
        DictationShortcuts.follow(app, setOf(note), mapOf(note to place))
        val now = shortcuts.pinnedShortcuts.single()
        assertEquals("the same icon, with the name of now", "dictate:list:4" to "מכולת", now.id to now.shortLabel)
        assertEquals(ListRoute(note, dictate = true), MainActivity.routeFor(checkNotNull(now.intent)))
    }

    private fun formerIntent(list: Long) = Intent(WidgetIntents.ACTION_OPEN_LIST)
        .setPackage(app.packageName)
        .putExtra(WidgetIntents.EXTRA_LIST_ID, list)
        .putExtra(WidgetIntents.EXTRA_DICTATE, true)

    @Test
    fun `the icons follow what is deleted and renamed elsewhere, as by voice`() {
        val list = runBlocking { graph.lists.findOrCreate("קניות").first }
        val note = runBlocking { graph.notes.create("רעיונות", "") }
        val ofNote = DictationPlace(DictationPlace.Kind.NOTE, note.id, "רעיונות")
        DictationShortcuts.pin(app, DictationPlace(DictationPlace.Kind.LIST, list.id, "קניות"))
        DictationShortcuts.pin(app, ofNote)
        // The simulated phone says of none that it is disabled, but does not pin it again. It is asked itself, and not by
        // the app, which first gives the icon its name: there, one with a new name is not among the pinned until it is
        // pinned again, and what is deleted at that moment is missed. So the one that is renamed comes last, too.
        val asked = DictationShortcuts.shortcut(app, ofNote).toShortcutInfo()
        fun isGone() = runCatching { shortcuts.requestPinShortcut(asked, null) }.isFailure
        fun names() = shortcuts.pinnedShortcuts.map { it.shortLabel }
        val following = graph.appScope.launch { graph.followDictationPlaces() }
        fun until(what: () -> Boolean) = compose.waitUntil(10_000) { what() }
        // Put away, and back, is not gone, also not for a moment: the simulated phone does not take that back.
        repeat(6) {
            runBlocking { graph.notes.archive(listOf(note.id)) }
            Thread.sleep(50)
            runBlocking { graph.notes.unarchive(listOf(note.id)) }
            Thread.sleep(50)
        }
        assertFalse(isGone())
        runBlocking { graph.notes.throwOut(listOf(note.id)) }
        until(::isGone)
        runBlocking { graph.lists.renameList(list.id, "מכולת") }
        until { "מכולת" in names() }
        following.cancel()
    }

    private fun open(route: Any) = compose.setThemed {
        OzerNavHost(
            graph,
            graph.newAssistantController(app, scope, withSpeech = false),
            ScreenLinks().apply { open(route) },
        )
    }

    @Test
    fun `a note opens and listens at once`() {
        val id = runBlocking { graph.notes.create("קוד לשער", "4512").id }
        open(NoteRoute(id, dictate = true))
        compose.waitUntil(10_000) { compose.onAllNodesWithText("בהקשבה…").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("קוד לשער").assertIsDisplayed()
    }

    @Test
    fun `a list opens and listens at once`() {
        val id = runBlocking {
            graph.lists.findOrCreate("עבודה")
            graph.lists.findOrCreate("קניות").first.id
        }
        open(ListRoute(id, dictate = true))
        // In the row that adds, whose hint says that it listens.
        compose.waitUntil(10_000) { listening() }
    }

    @Test
    fun `an icon of a list that is gone does not listen into another`() {
        runBlocking { graph.lists.findOrCreate("עבודה") }
        open(ListRoute(77, dictate = true))
        compose.waitUntil(10_000) { compose.onAllNodesWithText("עבודה").fetchSemanticsNodes().isNotEmpty() }
        compose.waitForIdle()
        assertFalse(listening())
    }

    private fun listening() = compose.onAllNodesWithContentDescription("בהקשבה…").fetchSemanticsNodes().isNotEmpty()
}

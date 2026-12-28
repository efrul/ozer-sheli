package io.github.efrul.ozersheli.ui.icons

import android.app.Application
import android.content.pm.ShortcutManager
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.PlainApp
import io.github.efrul.ozersheli.data.action.Action
import io.github.efrul.ozersheli.data.action.ActionDoes
import io.github.efrul.ozersheli.data.action.ShowWhen
import io.github.efrul.ozersheli.data.db.OzerDatabase
import io.github.efrul.ozersheli.designsystem.icon.ShortcutIcon
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.designsystem.theme.StylePresets
import io.github.efrul.ozersheli.screenshots.WidgetShots
import io.github.efrul.ozersheli.surfaces.DictationPlace
import io.github.efrul.ozersheli.surfaces.PhoneIcon
import io.github.efrul.ozersheli.widgets.config.WidgetKind
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** "ווידג'טים ואייקונים" in the settings: what is put on the phone's home screen (docs/design/screens.md §12). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "he-rIL-ldrtl-w411dp-h891dp-xhdpi", application = PlainApp::class)
class PhoneIconsTest {
    @get:Rule
    val compose = createComposeRule()

    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val graph = AppGraph(app, WidgetShots.clock, OzerDatabase::inMemory)
    private val shortcuts = app.getSystemService(ShortcutManager::class.java)

    private fun until(done: () -> Boolean) {
        val end = System.currentTimeMillis() + WAIT_MS
        while (!done() && System.currentTimeMillis() < end) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(STEP_MS)
        }
        assertTrue("it did not come", done())
    }

    private fun show(state: PhoneIconsUiState, actions: PhoneIconsActions) = compose.setContent {
        OzerTheme(preset = StylePresets.Expressive, darkTheme = false, dynamicColor = false) {
            PhoneIconsScreen(state, actions)
        }
    }

    @Test
    fun `a touch puts an icon, and one of the user's own asks first which picture it has`() {
        val home = OwnIcon.OfAction(
            Action("my:1", "לנווט הביתה", "home", ActionDoes.Say("תנווט הביתה")),
            ShortcutIcon.HOME,
        )
        val done = mutableListOf<Any>()
        show(
            PhoneIconsUiState(own = listOf(home), loading = false),
            PhoneIconsActions(
                onIcon = { done += it },
                onOwn = { own, icon -> done += own to icon },
                onWidget = { done += it },
            ),
        )
        compose.onNodeWithText("פתק חדש").performClick()
        val list = compose.onAllNodes(hasScrollToNodeAction()).onFirst()
        list.performScrollToNode(hasText("לנווט הביתה"))
        compose.onNodeWithText("לנווט הביתה").performClick()
        compose.onNodeWithText("איזה אייקון?").assertExists()
        val icons = compose.onNode(hasScrollToNodeAction() and hasAnyAncestor(isDialog()))
        icons.performScrollToNode(hasContentDescription("כוכב"))
        compose.onNodeWithContentDescription("כוכב").performClick()
        compose.onNodeWithText("איזה אייקון?").assertDoesNotExist()
        list.performScrollToNode(hasText("החודש כמו בלוח השנה", substring = true))
        compose.onNodeWithText("החודש כמו בלוח השנה", substring = true).performClick()
        assertEquals(listOf(PhoneIcon.NOTE, home to ShortcutIcon.STAR, WidgetKind.MONTH), done)
    }

    @Test
    fun `an icon to dictate asks into which list or note`() {
        val shopping = DictationPlace(DictationPlace.Kind.LIST, 3, "קניות לשבת")
        val note = DictationPlace(DictationPlace.Kind.NOTE, 8, "רעיונות")
        val done = mutableListOf<Any>()
        show(
            PhoneIconsUiState(places = listOf(shopping, note), loading = false),
            PhoneIconsActions(onDictate = { done += it }),
        )
        compose.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasText("הכתבה לרשימה או לפתק"))
        compose.onNodeWithText("הכתבה לרשימה או לפתק").performClick()
        compose.onNodeWithText("קניות לשבת").assertExists()
        compose.onNodeWithText("רעיונות").performClick()
        assertEquals(listOf(note), done)
        compose.onNodeWithText("לאן להכתיב?").assertDoesNotExist()
    }

    @Test
    fun `a home screen that takes nothing from apps says so, and shows nothing to touch`() {
        show(PhoneIconsUiState(canPin = false, canPinWidgets = false, loading = false), PhoneIconsActions())
        compose.onNodeWithText("מסך הבית שבטלפון לא מקבל אייקונים מאפליקציות.").assertExists()
        compose.onNodeWithText("פתק חדש").assertDoesNotExist()
        compose.onNodeWithText("ווידג'טים").assertDoesNotExist()
    }

    @Test
    fun `an action keeps the icon that was chosen for it, with when to suggest it`() {
        shadowOf(shortcuts).setIsRequestPinShortcutSupported(true)
        val id = runBlocking {
            graph.personalActions.save(
                Action("", "לנווט הביתה", "lightbulb", ActionDoes.Say("תנווט הביתה")),
                ShowWhen.Headphones,
            )
        }
        val vm = PhoneIconsViewModel(graph)
        compose.setContent { vm.state.collectAsStateWithLifecycle().value }
        until { vm.state.value.own.isNotEmpty() }
        val own = vm.state.value.own.single()
        assertEquals("by its name", ShortcutIcon.HOME, own.icon)

        vm.pin(own, ShortcutIcon.STAR)
        until { shortcuts.pinnedShortcuts.isNotEmpty() }
        val pinned = shortcuts.pinnedShortcuts.single()
        assertEquals("action:$id", pinned.id)
        assertEquals("לנווט הביתה", pinned.shortLabel)
        until { vm.state.value.own.single().icon == ShortcutIcon.STAR }
        assertEquals("star", runBlocking { graph.personalActions.get(id) }?.icon)
        assertEquals(ShowWhen.Headphones, runBlocking { graph.personalActions.showWhenOf(id) })

        vm.pin(PhoneIcon.ZMANIM)
        assertEquals(setOf("action:$id", "app:zmanim"), shortcuts.pinnedShortcuts.map { it.id }.toSet())
    }

    private companion object {
        const val WAIT_MS = 10_000L
        const val STEP_MS = 20L
    }
}

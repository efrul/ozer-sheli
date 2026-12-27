package io.github.efrul.ozersheli.surfaces

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Intent
import android.os.Looper
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.OzerApp
import io.github.efrul.ozersheli.data.action.ActionCatalog
import io.github.efrul.ozersheli.data.db.OzerDatabase
import io.github.efrul.ozersheli.ui.settings.slowSettings
import io.github.efrul.ozersheli.widgets.config.WidgetConfigActivity
import io.github.efrul.ozersheli.widgets.config.WidgetKind
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers

/** The screen that sets a widget up opens with what can be chosen on it: its rows once came in after it was drawn. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "w411dp-h4000dp", application = OzerApp::class)
class WidgetConfigTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    @get:Rule
    val files = TemporaryFolder()

    private val app: OzerApp = ApplicationProvider.getApplicationContext()
    private val graph = object : AppGraph(app, databaseFactory = OzerDatabase::inMemory) {
        override val settings by lazy { slowSettings(files) }
    }

    @Before
    fun setUp() = ReflectionHelpers.setField(app, "graph", graph)

    @After
    fun close() = graph.appScope.cancel()

    /** Opens the screen for a widget of [kind], and stops as soon as anything is on it. */
    private fun open(kind: WidgetKind): ActivityController<WidgetConfigActivity> {
        val widget = AppWidgetProviderInfo().apply { provider = ComponentName(app, kind.receiver.java) }
        shadowOf(AppWidgetManager.getInstance(app)).addBoundWidget(ID, widget)
        compose.mainClock.autoAdvance = false
        val screen = Robolectric.buildActivity(
            WidgetConfigActivity::class.java,
            Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, ID),
        ).create().start().resume().visible()
        awaitScreen()
        return screen
    }

    private fun awaitScreen() {
        val end = System.nanoTime() + 20_000_000_000
        while (compose.onAllNodesWithText(TITLE).fetchSemanticsNodes(atLeastOneRootRequired = false).isEmpty()) {
            assertTrue("the screen did not open", System.nanoTime() < end)
            Thread.sleep(2)
            shadowOf(Looper.getMainLooper()).runOneTask()
        }
    }

    @Test
    fun `the lists are there when the screen opens`() {
        runBlocking { graph.lists.createList("ציוד לטיול") }
        open(WidgetKind.LIST)
        compose.onNodeWithText("ציוד לטיול").assertExists()
    }

    @Test
    fun `the actions of the quick access are chosen when the screen opens`() {
        val last = ActionCatalog.all.last { it.id !in ActionCatalog.QUICK_DEFAULT }
        runBlocking { graph.settings.setQuickActions(listOf(last.id)) }
        open(WidgetKind.MY_ACTIONS)
        compose.onNodeWithText(last.label).assertIsSelected()
    }

    /** What was chosen and not saved yet stays, over what is stored for the widget. */
    @Test
    fun `turning the phone keeps what was chosen`() {
        runBlocking {
            graph.lists.createList("ציוד לטיול")
            graph.lists.createList("מתנות")
        }
        val screen = open(WidgetKind.LIST)
        compose.mainClock.autoAdvance = true
        listOf("ציוד לטיול", "מתנות").forEach { list ->
            compose.onNodeWithText(list).performClick().assertIsSelected()
            screen.recreate()
            awaitScreen()
            compose.onNodeWithText(list).assertIsSelected()
        }
    }

    private companion object {
        const val ID = 7
        const val TITLE = "התאמת ווידג׳ט"
    }
}

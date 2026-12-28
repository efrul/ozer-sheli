package io.github.efrul.ozersheli.ui.navigation

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.MainActivity
import io.github.efrul.ozersheli.PlainApp
import io.github.efrul.ozersheli.assist.newAssistantController
import io.github.efrul.ozersheli.data.db.OzerDatabase
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.designsystem.theme.StylePresets
import io.github.efrul.ozersheli.screenshots.Shots
import io.github.efrul.ozersheli.screenshots.WidgetShots
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.CountDownLatch

/**
 * A shortcut, a widget or a notification opens its screen at once, not the dashboard and then the screen, and "back"
 * leads to the dashboard (the use review, U4). A pack file opened with the app is reviewed on the packs screen, also when
 * it is open already.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [Shots.SDK], qualifiers = Shots.PHONE, application = PlainApp::class)
class OzerNavHostTest {
    @get:Rule
    val compose = createComposeRule()

    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val clock = PageClock(WidgetShots.clock)
    private val graph = AppGraph(app, clock, OzerDatabase::inMemory)
    private val scope = CoroutineScope(Dispatchers.Main)
    private val assistant = graph.newAssistantController(app, scope, withSpeech = false)
    private val links = ScreenLinks()
    private var pendingImport by mutableStateOf<Uri?>(null)
    private lateinit var back: OnBackPressedDispatcher

    private val dashboard get() = compose.onNodeWithText("מה לעשות?")

    // The top of these screens is their search (docs/design/screens.md §12).
    private val notes get() = compose.onNodeWithContentDescription("חיפוש בפתקים וברשימות")
    private val packs get() = compose.onNodeWithContentDescription("חיפוש בחבילות")

    @After
    fun close() {
        scope.cancel()
        graph.appScope.cancel()
    }

    private fun start(route: Any?) {
        route?.let(links::open)
        compose.setContent {
            back = checkNotNull(LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
            OzerTheme(preset = StylePresets.Expressive, darkTheme = false, dynamicColor = false) {
                OzerNavHost(
                    graph = graph,
                    assistant = assistant,
                    links = links,
                    pendingImport = pendingImport,
                    onImportHandled = { pendingImport = null },
                )
            }
        }
    }

    @Test
    fun theAppStartsOnTheScreenThatWasAskedFor() {
        // The clock stands still, so this is the first frame.
        compose.mainClock.autoAdvance = false
        start(NotesRoute)
        notes.assertIsDisplayed()
        dashboard.assertDoesNotExist()
        compose.mainClock.advanceTimeBy(100)
        dashboard.assertDoesNotExist()
        compose.runOnIdle { assertNull("the link was opened, once", links.start()) }
    }

    @Test
    fun backFromItLeadsToTheDashboard() {
        start(NotesRoute)
        compose.runOnIdle { back.onBackPressed() }
        dashboard.assertIsDisplayed()
        notes.assertDoesNotExist()
    }

    @Test
    fun aLinkToTheDashboardDoesNotOpenItTwice() {
        start(HomeRoute)
        dashboard.assertIsDisplayed()
        compose.runOnIdle { assertFalse("back leaves the app", back.hasEnabledCallbacks()) }
    }

    @Test
    fun aRequestThatWasDeletedFromTheHistoryComesBack() {
        runBlocking { graph.history.record("מתי השקיעה", "TYPED", "done") }
        start(HistoryRoute)
        compose.waitUntil(10_000) { isShown("מתי השקיעה") }
        compose.onNodeWithText("מתי השקיעה").performClick()
        compose.onNodeWithText("למחוק").performClick()
        compose.waitUntil(10_000) { isShown("ביטול") && !isShown("מתי השקיעה") }
        compose.onNodeWithText("ביטול").performClick()
        compose.waitUntil(10_000) { isShown("מתי השקיעה") }
    }

    /** An icon or a widget asks for the shopping list without its id, which only the app knows. */
    @Test
    fun theShoppingListIsFoundOrMadeByItsScreen() {
        start(null)
        compose.runOnIdle { links.open(ListRoute(ListRoute.SHOPPING)) }
        compose.waitUntil(10_000) { isShown("קניות") }
        dashboard.assertDoesNotExist()
        assertEquals(listOf("קניות"), runBlocking { graph.lists.summaries.first() }.map { it.name })
    }

    @Test
    fun aScreenAskedForWhileTheAppIsOpenIsThereAtOnce() {
        start(null)
        dashboard.assertIsDisplayed()
        compose.mainClock.autoAdvance = false
        // Twice, as a shortcut that is tapped again after going back.
        repeat(2) {
            compose.runOnIdle { links.open(NotesRoute) }
            // Until it is composed the activity draws nothing, and then it is drawn over the dashboard.
            assertTrue(links.arriving)
            advanceFrames(2)
            notes.assertIsDisplayed()
            assertFalse(links.arriving)
            // The dashboard leaves some frames later. In the 700ms of a transition it would still be there.
            advanceFrames(16)
            dashboard.assertDoesNotExist()

            compose.runOnIdle { back.onBackPressed() }
            compose.mainClock.advanceTimeBy(2_000)
            dashboard.assertIsDisplayed()
        }
    }

    @Test
    fun aNoteDeletedInItsEditorIsBroughtBackFromTheScreenUnderIt() {
        val id = runBlocking { graph.notes.create("קוד לשער", "4512").id }
        start(NotesRoute)
        compose.waitUntil(5_000) { compose.onAllNodesWithText("קוד לשער").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("קוד לשער").performClick()
        compose.onNodeWithContentDescription("עוד אפשרויות").performClick()
        compose.onNodeWithText("מחיקה").performClick()
        // Back among the notes, where it is not any more, and what happened is said.
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText("העברתי את הפתק לאשפה").fetchSemanticsNodes().isNotEmpty()
        }
        notes.assertIsDisplayed()
        compose.onNodeWithText("קוד לשער").assertDoesNotExist()
        compose.onNodeWithText("ביטול").performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("קוד לשער").fetchSemanticsNodes().isNotEmpty() }
        assertNull(runBlocking { graph.notes.get(id) }?.deletedAt)
    }

    @Test
    fun theDashboardIsKeptUnderAScreenThatIsOpenedFromIt() {
        start(null)
        val first = dashboard.fetchSemanticsNode().id
        openSettings()
        compose.runOnIdle { back.onBackPressed() }
        assertEquals("the same one", first, dashboard.fetchSemanticsNode().id)

        // With a card open it leaves as every screen does: the card has the keyboard, the microphone or a clock.
        compose.runOnIdle { assistant.startTyping() }
        openSettings()
        compose.runOnIdle { back.onBackPressed() }
        val second = dashboard.fetchSemanticsNode().id
        assertNotEquals("a new one", first, second)
        compose.runOnIdle { assistant.reset() }

        // And under a link: a dialog of the dashboard would stay open above the screen.
        compose.runOnIdle { links.open(NotesRoute) }
        notes.assertIsDisplayed()
        compose.runOnIdle { back.onBackPressed() }
        assertNotEquals("a new one", second, dashboard.fetchSemanticsNode().id)
    }

    @Test
    fun aTransitionDoesNotComposeThePageOfADayAgain() {
        start(null)
        val chip = compose.onNodeWithContentDescription("הקשה מציגה את כל הזמנים של היום", substring = true)
        val page = compose.onNodeWithContentDescription("היום הקודם")
        compose.waitUntil(10_000) { chip.isDisplayed() }
        compose.mainClock.autoAdvance = false
        chip.performSemanticsAction(SemanticsActions.OnClick)
        // The place is read first, and then the page is there, long before the transition ends.
        compose.waitUntil(10_000) {
            compose.mainClock.advanceTimeByFrame()
            page.isDisplayed()
        }
        val composed = clock.pageReads
        compose.mainClock.advanceTimeBy(2_000)
        compose.waitForIdle()
        dashboard.assertDoesNotExist()
        compose.runOnIdle { back.onBackPressed() }
        compose.mainClock.advanceTimeBy(2_000)
        page.assertDoesNotExist()
        assertNotEquals("the page reads the clock when it is composed", 0, composed)
        assertEquals("composed again", composed, clock.pageReads)
    }

    private fun openSettings() {
        compose.onNodeWithContentDescription("הגדרות").performSemanticsAction(SemanticsActions.OnClick)
        dashboard.assertDoesNotExist()
    }

    @Test
    fun packsOpenedOneAfterTheOtherAreReviewedOnTheScreenThatIsOpen() {
        start(null)
        openPack("מטבח")
        assertReviewed("מטבח")
        openPack("גינה")
        assertReviewed("גינה")
    }

    @Test
    fun aPackOpenedWhileThePacksCloseIsReviewed() {
        start(PacksRoute)
        packs.assertIsDisplayed()
        // "Back", and out to the files before the packs have faded: the fade waits for the app to be shown again.
        compose.mainClock.autoAdvance = false
        compose.runOnIdle { back.onBackPressed() }
        advanceFrames(4)
        packs.assertIsDisplayed()
        openPack("מטבח")
        compose.mainClock.autoAdvance = true
        assertReviewed("מטבח")
    }

    @Test
    fun aPackOpenedWhileAnotherIsReadTakesItsPlace() {
        start(PacksRoute)
        // The first comes from a cloud folder, and arrives only when the second is already shown.
        val arrival = CountDownLatch(1)
        openPack("מטבח", ready = arrival::await)
        openPack("גינה")
        assertReviewed("גינה")
        arrival.countDown()
        assertNotReviewed("מטבח")
        assertReviewed("גינה")
    }

    @Test
    fun aPackThatIsCancelledWhileItIsReadIsNotReviewed() {
        start(PacksRoute)
        val arrival = CountDownLatch(1)
        openPack("מטבח", ready = arrival::await)
        compose.onNodeWithText("ביטול").performClick()
        arrival.countDown()
        assertNotReviewed("מטבח")
    }

    /** "Open with" from the files app, as [MainActivity] passes it on. The file is ready to read after [ready]. */
    private fun openPack(name: String, ready: () -> Unit = {}) {
        val pack = """
            {"format":"ozer-pack/1","id":"community.pack","version":"1.0.0","engine":">=0.1.0","name":{"he":"$name"},
             "tools":[{"id":"pack.add","name":{"he":"הוספה"},"run":{"builtin":"lists.add"}}]}
        """
        val file = Uri.Builder().scheme("content").authority("files").appendPath(name).build()
        shadowOf(app.contentResolver).registerInputStreamSupplier(file) {
            ready()
            pack.trim().byteInputStream()
        }
        val intent = Intent(Intent.ACTION_VIEW).setDataAndType(file, "application/octet-stream")
        compose.runOnIdle {
            MainActivity.routeFor(intent)?.let(links::open)
            pendingImport = MainActivity.importUriFor(intent)
        }
    }

    /** The review of the pack opens, and is still there when every transition is over. */
    private fun assertReviewed(name: String) {
        compose.waitUntil(10_000) { isShown(name) }
        compose.waitForIdle()
        compose.onNodeWithText(name, substring = true).assertIsDisplayed()
        compose.runOnIdle { assertNull("the file was taken", pendingImport) }
    }

    private fun assertNotReviewed(name: String) {
        assertThrows(ComposeTimeoutException::class.java) { compose.waitUntil(1_000) { isShown(name) } }
    }

    /** The name of the pack in the title of its review, "להוסיף את „מטבח”?". */
    private fun isShown(name: String) =
        compose.onAllNodesWithText(name, substring = true).fetchSemanticsNodes().isNotEmpty()

    private fun advanceFrames(count: Int) = repeat(count) {
        compose.waitForIdle()
        compose.mainClock.advanceTimeByFrame()
    }

    /** Stands still as [clock] does. The zmanim page reads it each time it is composed, which [pageReads] counts. */
    private class PageClock(private val clock: Clock) : Clock() {
        @Volatile
        var pageReads = 0
            private set

        override fun getZone(): ZoneId = clock.zone

        override fun withZone(zone: ZoneId): Clock = clock.withZone(zone)

        override fun instant(): Instant {
            if (Throwable().stackTrace.any { it.methodName == "ZmanimDestination" }) pageReads++
            return clock.instant()
        }
    }
}

package io.github.efrul.ozersheli.assist

import android.app.Application
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.PlainApp
import io.github.efrul.ozersheli.data.action.Action
import io.github.efrul.ozersheli.data.action.ActionCatalog
import io.github.efrul.ozersheli.data.action.ActionDoes
import io.github.efrul.ozersheli.data.db.OzerDatabase
import io.github.efrul.ozersheli.platform.install
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The dashboard suggests only what has something to do on this phone (docs/design/screens.md §1). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = PlainApp::class)
class SuggestionsHereTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val graph = AppGraph(app, databaseFactory = OzerDatabase::inMemory)
    private val here = SuggestionsHere(graph)

    /** A request that was learned from history, with the tool that ran. */
    private fun learned(text: String, toolId: String) = Action("say:$text", text, toolId, ActionDoes.Say(text))

    @Test
    fun `the shopping list is suggested once there is one`() = runTest {
        assertEquals(false, here.known(ActionCatalog.shopping))
        graph.lists.createList("קניות")
        assertEquals(true, here.known(ActionCatalog.shopping))
    }

    @Test
    fun `music needs a player, and the torch a flash`() = runTest {
        graph.appIndex.all(refresh = true)
        assertEquals(false, here.known(ActionCatalog.media))
        app.install("org.player", "נגן", service = "android.media.browse.MediaBrowserService")
        graph.appIndex.all(refresh = true)
        assertEquals(true, here.known(ActionCatalog.media))

        assertEquals(false, here.known(ActionCatalog.torch))
        shadowOf(app.packageManager).setSystemFeature(PackageManager.FEATURE_CAMERA_FLASH, true)
        assertEquals(true, here.known(ActionCatalog.torch))
        assertEquals("what needs nothing is always here", true, here.known(ActionCatalog.battery))
    }

    @Test
    fun `a learned request stays while what it names is here`() = runTest {
        val open = learned("תפתח את וואטסאפ", "apps.open")
        assertNull("it has to be read first", here.known(open))
        assertFalse("not installed", here.fits(open))
        assertEquals("known from now on", false, here.known(open))
        app.install("com.whatsapp", "WhatsApp")
        graph.appIndex.all(refresh = true)
        assertEquals(true, here.known(open))

        val run = learned("תפעיל את האוטומציה לילה טוב", "automations.run")
        assertFalse("no such automation", here.fits(run))
        // Without access to the contacts nothing says that this one is not there.
        assertTrue(here.fits(learned("תתקשר לאמא", "phone.call")))
        assertFalse("its pack is gone", here.fits(learned("מה השעה", "clock.old")))
        for (gone in listOf(
            learned("תבטל את כל התזכורות", "reminders.cancel_all"),
            learned("תמחק את הפתק האחרון", "notes.delete"),
        )) {
            assertEquals("deleting is no habit", false, here.known(gone))
            assertFalse(here.fits(gone))
        }
    }
}

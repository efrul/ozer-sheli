package io.github.efrul.ozersheli.updates

import android.app.Application
import android.content.res.AssetManager
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.data.prefs.KnownChanges
import io.github.efrul.ozersheli.data.prefs.SettingsRepository
import io.github.efrul.ozersheli.ui.about.Change
import io.github.efrul.ozersheli.ui.about.ChangeGroup
import io.github.efrul.ozersheli.ui.about.Release
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** What is told as new after an update ("מה חדש", docs/design/screens.md §12). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class WhatsNewTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val assets: AssetManager = ApplicationProvider.getApplicationContext<Application>().assets
    private val settings by lazy {
        SettingsRepository(PreferenceDataStoreFactory.create { folder.root.resolve("settings.preferences_pb") })
    }

    private fun whatsNew(first: Long, last: Long) = WhatsNew(assets, settings, WhatsNew.Install(first, last))

    @Test
    fun `nothing is new in a new installation`() = runBlocking {
        val installed = whatsNew(first = 100, last = 100)
        assertEquals(emptyList<Change>(), installed.notice.first())
        val news = installed.news()
        assertTrue(news.releases.isNotEmpty())
        assertEquals(emptyList<Change>(), news.fresh)
    }

    @Test
    fun `whoever had the app before it kept this gets all of the version`() = runBlocking {
        val updated = whatsNew(first = 100, last = 200)
        assertEquals(updated.news().releases.first().changes, updated.notice.first())
    }

    @Test
    fun `an update tells what was not in the version before it, once`() = runBlocking {
        val changes = whatsNew(first = 100, last = 200).news().releases.first().changes
        val old = changes.drop(2).map { it.id }.toSet()
        settings.setKnownChanges(KnownChanges(update = 200, before = emptySet(), now = old, read = true))

        val updated = whatsNew(first = 100, last = 300)
        assertEquals(changes.take(2), updated.notice.first())
        assertEquals("again at the next start", changes.take(2), whatsNew(first = 100, last = 300).notice.first())

        updated.dismiss()
        assertEquals(emptyList<Change>(), updated.notice.first())
        assertEquals("the screen goes on marking them", changes.take(2), updated.news().fresh)
    }

    @Test
    fun `an update with nothing to tell has no notice`() = runBlocking {
        val changes = whatsNew(first = 100, last = 200).news().releases.first().changes
        settings.setKnownChanges(
            KnownChanges(
                200,
                before = emptySet(),
                now = changes.map {
                    it.id
                }.toSet(),
                read = true,
            ),
        )
        assertEquals(emptyList<Change>(), whatsNew(first = 100, last = 300).notice.first())
    }

    @Test
    fun `nothing is known until it is asked for`() = runBlocking {
        assertNull(settings.knownChanges.first())
    }

    @Test
    fun `versions between the two are new too`() {
        fun release(version: String, vararg changes: String) =
            Release(version, null, listOf(ChangeGroup("נוסף", changes.map { Change(null, it) })))

        val releases = listOf(release("3", "ה", "ד"), release("2", "ג"), release("1", "ב", "א"))
        fun ids(vararg changes: String) = changes.map { Change(null, it).id }.toSet()

        assertEquals(listOf("ה", "ד", "ג", "ב"), releases.since(ids("א")).map { it.text })
        assertEquals(listOf("ה"), releases.since(ids("ד")).map { it.text })
        assertEquals("nothing known", listOf("ה", "ד"), releases.since(emptySet()).map { it.text })
    }
}

package io.github.efrul.ozersheli.wiki

import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.OzerApp
import io.github.efrul.ozersheli.zim.Lookup
import io.github.efrul.ozersheli.zim.ZimWriter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException
import java.time.LocalDate

/** The file of Wikipedia that is picked in the settings (ADR-0023): read from where it is, and never taken when broken. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = OzerApp::class)
class OfflineWikiTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val graph = ApplicationProvider.getApplicationContext<OzerApp>().graph
    private val wiki = OfflineWiki(graph.context, graph.settings)

    /** The settings are of the process, and the other tests write them too. */
    @Before
    @After
    fun clean() = runBlocking { wiki.forget() }

    private fun file(name: String = "wiki.zim"): File = ZimWriter()
        .article("פוטוסינתזה", "<p>פוטוסינתזה היא תהליך שבו צמח מייצר סוכר.</p>")
        .metadata("Title", "ויקיפדיה")
        .metadata("Date", "2026-07-31")
        .writeTo(folder.newFile(name))

    private fun choose(file: File) = runBlocking { wiki.choose(Uri.fromFile(file)) }

    private fun kept() = runBlocking { graph.settings.wikiFile.first() }

    @Test
    fun `without a file there is nothing to read`() = runBlocking {
        assertEquals(WikiFile.None, wiki.file())
        assertNull(wiki.read { it.title })
    }

    @Test
    fun `a file is read from where it is, until it is forgotten`() = runBlocking {
        val file = file()
        val ready = WikiFile.Ready("ויקיפדיה", LocalDate.of(2026, 7, 31), file.length())
        assertEquals(ready, choose(file))
        assertEquals(ready, wiki.file())
        val found = wiki.read { it.find("פוטוסינתזה") }
        assertEquals("פוטוסינתזה", (found as Lookup.Found).article.title)

        wiki.forget()
        assertEquals(WikiFile.None, wiki.file())
        assertTrue(file.exists())
    }

    @Test
    fun `a file that does not open is not taken in place of one that does`() {
        val good = file()
        choose(good)
        assertEquals(WikiFile.Damaged, choose(folder.newFile("photo.jpg").apply { writeText("x".repeat(200)) }))
        val cut = file("cut.zim").apply { writeBytes(readBytes().let { it.copyOf(it.size / 2) }) }
        assertEquals(WikiFile.Damaged, choose(cut))
        assertEquals(Uri.fromFile(good).toString(), kept())
    }

    @Test
    fun `a file that was moved is missing, and its address is kept for when it is back`() {
        val file = file()
        choose(file)
        val elsewhere = File(folder.root, "elsewhere.zim")
        assertTrue(file.renameTo(elsewhere))
        assertEquals(WikiFile.Gone, runBlocking { wiki.file() })
        assertThrows(IOException::class.java) { runBlocking { wiki.read { it.title } } }
        assertTrue(elsewhere.renameTo(file))
        assertEquals("ויקיפדיה", runBlocking { wiki.read { it.title } })
    }
}

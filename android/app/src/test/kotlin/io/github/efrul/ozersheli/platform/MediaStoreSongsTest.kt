package io.github.efrul.ozersheli.platform

import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.provider.MediaStore
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/** The music files of the phone, out of Android's library of media. */
@RunWith(RobolectricTestRunner::class)
class MediaStoreSongsTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val songs = MediaStoreSongs(app, CapabilityChecker(app))

    class Library : ContentProvider() {
        override fun onCreate() = true

        override fun query(
            uri: Uri,
            columns: Array<String>?,
            where: String?,
            args: Array<String>?,
            sort: String?,
        ): Cursor {
            asked = where
            return MatrixCursor(columns).apply {
                val card = "/storage/1310-1D44/Music/"
                addRow(arrayOf<Any?>(7L, "בוקר", "הגפן", "הופעה חיה", 3L, 2001, card + "הגפן/בוקר.mp3"))
                addRow(arrayOf<Any?>(8L, "הקלטה", "<unknown>", "<unknown>", 4L, 0, card + "הקלטה.mp3"))
                addRow(arrayOf<Any?>(9L, "בלי קובץ", null, null, 5L, null, null))
            }
        }

        override fun getType(uri: Uri): String? = null

        override fun insert(uri: Uri, values: ContentValues?): Uri? = null

        override fun delete(uri: Uri, where: String?, args: Array<String>?) = 0

        override fun update(uri: Uri, values: ContentValues?, where: String?, args: Array<String>?) = 0
    }

    @Test
    fun `each file with what it says of itself, and where it is`() = runTest {
        Robolectric.setupContentProvider(Library::class.java, MediaStore.AUTHORITY)
        val found = songs.all()
        assertEquals(
            SongFile(7, "בוקר", "הגפן", "הופעה חיה", 3, 2001, "/storage/1310-1D44/Music/הגפן/בוקר.mp3"),
            found.first(),
        )
        assertEquals(
            "what nobody wrote is not a name",
            listOf<String?>(null, null),
            found[1].let {
                listOf(it.artist, it.album)
            },
        )
        assertEquals("a file that is nowhere is left out", 2, found.size)
        assertTrue("no ringtones", "is_ringtone" in asked.orEmpty())
        val folders = SongsLibrary(found).items("folder")
        assertEquals("the card itself is not a folder", listOf("Music", "הגפן"), folders.map { it.title })
        assertEquals(listOf(null, "Music"), folders.map { it.detail })
    }

    @Test
    fun `only with the access that the user gave`() {
        assertFalse(songs.allowed())
        shadowOf(app).grantPermissions(PhoneSongs.ACCESS)
        assertTrue(songs.allowed())
    }

    private companion object {
        var asked: String? = null
    }
}

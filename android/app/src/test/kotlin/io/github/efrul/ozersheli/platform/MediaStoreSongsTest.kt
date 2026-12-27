package io.github.efrul.ozersheli.platform

import android.app.Application
import android.content.ContentProvider
import android.content.ContentResolver
import android.content.ContentValues
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.provider.MediaStore
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The music of the phone out of a database as Android's, which is asked in SQL: that of Android 9, and of today. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28, 36], application = Application::class)
class MediaStoreSongsTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val songs = MediaStoreSongs(app, CapabilityChecker(app))

    class Library : ContentProvider() {
        override fun onCreate(): Boolean {
            db = SQLiteDatabase.create(null)
            db.execSQL(
                "CREATE TABLE media (_id INTEGER, title TEXT, artist TEXT, album TEXT, album_id INTEGER, " +
                    "track INTEGER, _data TEXT, bucket_id INTEGER, is_ringtone INTEGER, is_alarm INTEGER, " +
                    "is_notification INTEGER)",
            )
            // As in MediaProvider (audio_artists, audio_albums).
            db.execSQL("CREATE VIEW artists AS SELECT MIN(artist) AS artist FROM media GROUP BY artist")
            db.execSQL(
                "CREATE VIEW albums AS SELECT album_id AS _id, MIN(album) AS album, MIN(artist) AS artist, " +
                    "COUNT(*) AS numsongs FROM media GROUP BY album_id",
            )
            return true
        }

        /** Before Android 11 it knows nothing of this way, and Android asks it in the older one. */
        override fun query(uri: Uri, columns: Array<String>?, asked: Bundle?, signal: CancellationSignal?): Cursor? {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return super.query(uri, columns, asked, signal)
            fun said(key: String) = asked?.getString(key)
            return rows(
                uri,
                columns,
                said(ContentResolver.QUERY_ARG_SQL_SELECTION),
                asked?.getStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS),
                said(ContentResolver.QUERY_ARG_SQL_SORT_ORDER),
                one = said(ContentResolver.QUERY_ARG_SQL_GROUP_BY),
            )
        }

        override fun query(uri: Uri, columns: Array<String>?, where: String?, args: Array<String>?, sort: String?) =
            rows(uri, columns, where, args, sort)

        private fun rows(
            uri: Uri,
            columns: Array<String>?,
            where: String?,
            args: Array<String>?,
            sort: String?,
            one: String? = null,
        ): Cursor = db.query(uri.lastPathSegment.orEmpty(), columns, where, args, one, null, sort)
            .also { rows += it.count }

        override fun getType(uri: Uri): String? = null

        override fun insert(uri: Uri, values: ContentValues?): Uri? = null

        override fun delete(uri: Uri, where: String?, args: Array<String>?) = 0

        override fun update(uri: Uri, values: ContentValues?, where: String?, args: Array<String>?) = 0
    }

    private fun file(
        id: Int,
        path: String,
        title: String,
        artist: String?,
        album: String,
        albumId: Int,
        track: Int = 0,
    ) = db.execSQL(
        "INSERT INTO media VALUES (?, ?, ?, ?, ?, ?, ?, ?, 0, NULL, 0)",
        arrayOf<Any?>(
            id,
            title,
            artist ?: "<unknown>",
            album,
            albumId,
            track,
            path,
            path.substringBeforeLast('/').hashCode(),
        ),
    )

    @Before
    fun library() {
        Robolectric.setupContentProvider(Library::class.java, MediaStore.AUTHORITY)
        val phone = "/storage/emulated/0/Music"
        file(1, "$phone/שיעורים/נח/שיעור 10.mp3", "שיעור 10", "הרב נועם", "נח", 1, track = 10)
        file(2, "$phone/שיעורים/נח/שיעור 2.mp3", "שיעור 2", "הרב נועם", "נח", 1, track = 2)
        file(3, "$phone/שיעורים/פתיחה.mp3", "פתיחה", "הרב נועם", "שיעורים", 2)
        file(4, "$phone/שיעורים ישנים/ישן.mp3", "ישן", null, "שיעורים ישנים", 3)
        file(5, "$phone/הגפן/ערב.mp3", "ערב", "הגפן", "הופעה חיה", 4, track = 2)
        file(6, "$phone/הגפן/בוקר.mp3", "בוקר", "הגפן", "הופעה חיה", 4, track = 1)
        file(7, "/storage/1310-1D44/גיבוי/ערב.mp3", "ערב", "הגפן", "הופעה חיה", 5)
        file(8, "/storage/1310-1D44/גיבוי/יחד.mp3", "יחד", "הדקל, הגפן", "יחד", 6)
        file(9, "/storage/1310-1D44/גיבוי/גפנים.mp3", "גפנים", " הגפנים", "  יחד", 6)
        db.execSQL("INSERT INTO media VALUES (10, 'צלצול', 'הגפן', 'צלצולים', 7, 0, '$phone/r/r.mp3', 7, 1, 0, 0)")
        rows = 0
    }

    private suspend fun titles(id: String) = songs.items(id).map { it.title }

    @Test
    fun `the shelves, with where each folder is and whose each album is`() = runTest {
        assertEquals(listOf("אמנים", "אלבומים", "תיקיות"), songs.items(null).map { it.title })
        val folders = songs.items("folder")
        assertEquals(
            "the storage itself is not a folder, and neither is one of ringtones",
            listOf(
                "גיבוי" to null,
                "הגפן" to "Music",
                "נח" to "שיעורים",
                "שיעורים" to "Music",
                "שיעורים ישנים" to "Music",
            ),
            folders.filter { it.title != "Music" }.map { it.title to it.detail },
        )
        assertEquals(
            "what nobody wrote is not a name",
            listOf("הגפן", "הגפנים", "הדקל, הגפן", "הרב נועם"),
            titles("artist"),
        )
        val live = songs.items("album").filter { it.title == "הופעה חיה" }
        assertEquals("the whole copy is first", listOf("album/4", "album/5"), live.map { it.id })
        assertEquals("הגפן", live.first().detail)
    }

    @Test
    fun `the songs of each in their order, with their numbers in the library`() = runTest {
        val folder = songs.items("folder").first { it.title == "שיעורים" }
        assertEquals(
            "2 is before 10, with the folder inside",
            listOf("שיעור 2", "שיעור 10", "פתיחה"),
            titles(folder.id),
        )
        assertEquals(listOf("2", "1", "3"), songs.items(folder.id).map { it.id })
        assertEquals("by the tracks", listOf("בוקר", "ערב"), titles("album/4"))
        assertEquals(
            "also with others, and not another of a longer name",
            listOf("ערב", "בוקר", "ערב", "יחד"),
            titles("artist/הגפן"),
        )
    }

    /** Before Android 11 there is no way to ask for one song of each folder. */
    @Test
    @Config(sdk = [36])
    fun `only what is needed is read, however many songs there are`() = runTest {
        repeat(3000) { file(100 + it, "/storage/emulated/0/Music/אוסף/$it.mp3", "שיר $it", "אמן", "אוסף", 8) }
        val folder = songs.items("folder").first { it.title == "נח" }
        assertEquals("a row for each folder", 6, rows)
        rows = 0
        assertEquals(2, songs.items(folder.id).size)
        assertEquals("and the songs of that one", 2, rows)
    }

    @Test
    fun `only with the access that the user gave`() {
        assertFalse(songs.allowed())
        shadowOf(app).grantPermissions(PhoneSongs.ACCESS)
        assertTrue(songs.allowed())
    }

    private companion object {
        lateinit var db: SQLiteDatabase
        var rows = 0
    }
}

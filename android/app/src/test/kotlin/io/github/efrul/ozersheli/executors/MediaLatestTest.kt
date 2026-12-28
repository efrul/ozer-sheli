package io.github.efrul.ozersheli.executors

import android.Manifest
import android.app.Application
import android.app.PendingIntent
import android.content.ContentProvider
import android.content.ContentResolver
import android.content.ContentValues
import android.content.Intent
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.provider.MediaStore
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.assist.Failures
import io.github.efrul.ozersheli.assist.ResultAction
import io.github.efrul.ozersheli.assist.toResultUi
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import io.github.efrul.ozersheli.engine.Response
import io.github.efrul.ozersheli.platform.MediaAccess
import io.github.efrul.ozersheli.platform.Unattended
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.LocalDateTime
import java.time.ZoneId

/** "תראו את התמונה האחרונה", "תשמיעו את ההקלטה האחרונה" (`media.latest`), over a library like Android's. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class MediaLatestTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val zone = ZoneId.of("Asia/Jerusalem")
    private val now = LocalDateTime.of(2026, 12, 28, 15, 0)
    private val latest = MediaLatest(app)

    class Library : ContentProvider() {
        override fun onCreate(): Boolean {
            db = SQLiteDatabase.create(null)
            for (table in listOf("images", "video", "audio")) {
                db.execSQL(
                    "CREATE TABLE $table (_id INTEGER, _display_name TEXT, date_added INTEGER, mime_type TEXT, _data TEXT)",
                )
            }
            return true
        }

        override fun query(uri: Uri, columns: Array<String>?, asked: Bundle?, signal: CancellationSignal?): Cursor =
            query(
                uri,
                columns,
                asked?.getString(ContentResolver.QUERY_ARG_SQL_SELECTION),
                null,
                asked?.getString(ContentResolver.QUERY_ARG_SQL_SORT_ORDER),
            )

        override fun query(uri: Uri, columns: Array<String>?, where: String?, args: Array<String>?, sort: String?) =
            db.query(uri.pathSegments[1], columns, where, args, null, null, sort)

        override fun getType(uri: Uri): String? = null

        override fun insert(uri: Uri, values: ContentValues?): Uri? = null

        override fun delete(uri: Uri, where: String?, args: Array<String>?): Int = 0

        override fun update(uri: Uri, values: ContentValues?, where: String?, args: Array<String>?): Int = 0
    }

    @Before
    fun library() {
        Robolectric.setupContentProvider(Library::class.java, MediaStore.AUTHORITY)
    }

    private fun file(table: String, id: Long, path: String, at: LocalDateTime, type: String) = db.execSQL(
        "INSERT INTO $table VALUES (?, ?, ?, ?, ?)",
        arrayOf<Any>(
            id,
            path.substringAfterLast('/'),
            at.atZone(zone).toEpochSecond(),
            type,
            "/storage/emulated/0/$path",
        ),
    )

    private fun allow(vararg permissions: String) = shadowOf(app).grantPermissions(*permissions)

    private suspend fun ask(kind: String, share: Boolean = false): BuiltinResult =
        latest.invoke(mapOf("kind" to kind, "share" to share), BuiltinContext(now, zone = zone))

    private fun opened(): Intent? = shadowOf(app).nextStartedActivity

    @Test
    fun `Android asks before the last one goes to the trash, and no automation does it`() = runTest {
        allow(Manifest.permission.READ_MEDIA_IMAGES)
        file("images", 2, "DCIM/Camera/2.jpg", now.withHour(14).withMinute(32), "image/jpeg")
        val asked = mutableListOf<Uri>()
        val question = PendingIntent.getActivity(app, 0, Intent("trash"), PendingIntent.FLAG_IMMUTABLE).intentSender
        val latest = MediaLatest(app) { uri -> question.also { asked += uri } }
        val args = mapOf("kind" to "photo", "trash" to true)
        val context = BuiltinContext(now, zone = zone)
        assertEquals(
            "התמונה האחרונה, היום ב-14:32: אנדרואיד שואל אם להעביר לאשפה.",
            latest.invoke(args, context).data["text"],
        )
        assertEquals(listOf("content://media/external/images/media/2"), asked.map { "$it" })

        assertFalse(withContext(Unattended("כל ערב")) { latest.invoke(args, context) }.ok)
        assertEquals(1, asked.size)

        // Android 10 has no such question: the photo opens, and is deleted there.
        val older = MediaLatest(app) { null }.invoke(args, context)
        assertEquals("פתחתי את התמונה האחרונה, היום ב-14:32. למחוק אפשר משם.", older.data["text"])
    }

    @Test
    fun `the photo that the camera took last, and not a later picture of an app or of the screen`() = runTest {
        allow(Manifest.permission.READ_MEDIA_IMAGES)
        file("images", 1, "DCIM/Camera/1.jpg", now.minusDays(3), "image/jpeg")
        file("images", 2, "DCIM/Camera/2.jpg", now.minusDays(1).withHour(14).withMinute(32), "image/jpeg")
        file("images", 3, "DCIM/Screenshots/3.png", now.minusHours(2), "image/png")
        file("images", 4, "Pictures/Chat/4.jpg", now.minusHours(1), "image/jpeg")
        val photo = ask("photo").data
        assertEquals("אתמול ב-14:32", photo["when"])
        assertEquals("פתחתי את התמונה האחרונה, אתמול ב-14:32.", photo["text"])
        val shown = opened()!!
        assertEquals(Intent.ACTION_VIEW, shown.action)
        assertEquals("content://media/external/images/media/2", shown.dataString)
        assertEquals("image/jpeg", shown.type)
        assertTrue(shown.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)

        assertEquals("היום ב-13:00", ask("screenshot").data["when"])
        assertEquals("content://media/external/images/media/3", opened()?.dataString)
    }

    @Test
    fun `without photos of the camera it is the last picture there is`() = runTest {
        allow(Manifest.permission.READ_MEDIA_IMAGES)
        file("images", 4, "Pictures/Chat/4.jpg", now.minusHours(1), "image/jpeg")
        assertTrue(ask("photo").ok)
        assertEquals("content://media/external/images/media/4", opened()?.dataString)
        val none = ask("screenshot")
        assertEquals(MediaLatest.NONE, none.error)
        assertNull("the words of the tool", Failures.text(none.error))
        assertNull(opened())
    }

    @Test
    fun `the last recording is of a recorder, and is shared by the menu of the phone`() = runTest {
        allow(Manifest.permission.READ_MEDIA_AUDIO)
        file("audio", 7, "Recordings/Voice Recorder/שיעור.m4a", now.minusHours(3), "audio/mp4")
        file("audio", 8, "Music/שיר.mp3", now.minusHours(1), "audio/mpeg")
        assertEquals("שיעור.m4a", ask("recording", share = true).data["name"])
        val menu = opened()!!
        assertEquals(Intent.ACTION_CHOOSER, menu.action)
        val send = menu.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)!!
        assertEquals(Intent.ACTION_SEND, send.action)
        assertEquals(
            Uri.parse("content://media/external/audio/media/7"),
            send.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java),
        )
    }

    @Test
    fun `each kind asks for its own access`() = runTest {
        allow(Manifest.permission.READ_MEDIA_IMAGES)
        val video = ask("video")
        assertEquals("latest: permission android.permission.READ_MEDIA_VIDEO", video.error)
        assertEquals(R.string.fail_media_access, Failures.text(video.error))
        assertEquals(
            listOf(ResultAction.GRANT_VIDEOS),
            Response.Failed("", video.error).toResultUi("אחר").actions,
        )
        assertEquals("latest: permission android.permission.READ_MEDIA_AUDIO", ask("recording").error)
    }

    /** Android 14 lets some of the photos be chosen: the newest of them was told as the last one. */
    @Test
    fun `of some of the photos there is no telling which is the last`() = runTest {
        allow(MediaAccess.SOME)
        file("images", 2, "DCIM/Camera/2.jpg", now.minusDays(9), "image/jpeg")
        val photo = ask("photo")
        assertEquals(R.string.fail_media_some, Failures.text(photo.error))
        assertEquals(
            listOf(ResultAction.GRANT_PHOTOS),
            Response.Failed("", photo.error).toResultUi("אחר").actions,
        )
        assertEquals(R.string.fail_media_access, Failures.text(ask("recording").error))
        assertNull(opened())
    }

    private companion object {
        lateinit var db: SQLiteDatabase
    }
}

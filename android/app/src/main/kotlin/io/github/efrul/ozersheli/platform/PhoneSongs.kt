package io.github.efrul.ozersheli.platform

import android.Manifest
import android.content.Context
import android.os.Build
import android.provider.MediaStore.Audio.Media
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A music file on the phone, as Android's own library of media knows it. */
data class SongFile(
    val id: Long,
    val title: String,
    val artist: String?,
    val album: String?,
    /** Albums of one name are several, when they are of other artists or in other folders. */
    val albumId: Long,
    /** Its place in the album; 2003 is the third of the second disc. */
    val track: Int,
    /** "/storage/emulated/0/Music/שיעורים/01.mp3". */
    val path: String,
)

/** The music files on the phone, whatever player plays them: Android's library of media, or a fake in tests. */
interface PhoneSongs {
    /** Whether the assistant may read them. */
    fun allowed(): Boolean

    suspend fun all(): List<SongFile>

    companion object {
        /** What the user is asked for, to let the assistant see the music files. */
        val ACCESS: String = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
    }
}

/** [PhoneSongs] of Android. Ringtones and the sounds of alarms and notifications are not music. */
class MediaStoreSongs(private val context: Context, private val capabilities: CapabilityChecker) : PhoneSongs {
    override fun allowed(): Boolean = capabilities.hasPermission(PhoneSongs.ACCESS)

    override suspend fun all(): List<SongFile> = withContext(Dispatchers.IO) {
        val music = listOf(Media.IS_RINGTONE, Media.IS_ALARM, Media.IS_NOTIFICATION).joinToString(" AND ") {
            "$it IS NOT 1"
        }
        val cursor = try {
            context.contentResolver.query(Media.EXTERNAL_CONTENT_URI, COLUMNS, music, null, null)
        } catch (_: SecurityException) {
            null
        }
        cursor?.use {
            buildList(it.count) {
                while (it.moveToNext()) {
                    val path = it.getString(PATH) ?: continue
                    add(
                        SongFile(
                            id = it.getLong(ID),
                            title = it.getString(TITLE).orEmpty(),
                            artist = it.getString(ARTIST)?.known(),
                            album = it.getString(ALBUM)?.known(),
                            albumId = it.getLong(ALBUM_ID),
                            track = it.getInt(TRACK),
                            path = path,
                        ),
                    )
                }
            }
        }.orEmpty()
    }

    private fun String.known(): String? = takeIf { it.isNotBlank() && it != android.provider.MediaStore.UNKNOWN_STRING }

    private companion object {
        // The path is deprecated for opening files, which nobody does here: it is how the folders are known.
        @Suppress("DEPRECATION")
        val COLUMNS =
            arrayOf(Media._ID, Media.TITLE, Media.ARTIST, Media.ALBUM, Media.ALBUM_ID, Media.TRACK, Media.DATA)
        const val ID = 0
        const val TITLE = 1
        const val ARTIST = 2
        const val ALBUM = 3
        const val ALBUM_ID = 4
        const val TRACK = 5
        const val PATH = 6
    }
}

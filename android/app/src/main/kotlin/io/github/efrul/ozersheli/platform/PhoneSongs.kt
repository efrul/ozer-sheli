package io.github.efrul.ozersheli.platform

import android.Manifest
import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore.Audio.Albums
import android.provider.MediaStore.Audio.Artists
import android.provider.MediaStore.Audio.Media
import android.provider.MediaStore.UNKNOWN_STRING
import io.github.efrul.ozersheli.data.repo.HebrewText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The music files on the phone, whatever player plays them, as a library of artists, albums and folders: Android's
 * library of media, or a fake in tests. It is for a player that shows its own to nobody and takes a list of songs.
 */
interface PhoneSongs {
    /** Whether the assistant may read them. */
    fun allowed(): Boolean

    /**
     * What is on the shelf [parent], or the shelves themselves, as those of players are ([MusicKind.isShelf]). For an
     * item of a shelf, its songs in the order that they play in, each with its number in Android's library as its id.
     */
    suspend fun items(parent: String?): List<LibraryItem>

    companion object {
        /** What the user is asked for, to let the assistant see the music files. */
        val ACCESS: String = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
    }
}

/**
 * [PhoneSongs] of Android. It keeps the music in a database, and a phone may have many thousands of songs in it, so it
 * is asked only for the names on a shelf, and then only for the songs of the one that was chosen.
 */
@Suppress("DEPRECATION") // The path of a file, which is deprecated for opening it. Here it says what the folders are.
class MediaStoreSongs(private val context: Context, private val capabilities: CapabilityChecker) : PhoneSongs {
    override fun allowed(): Boolean = capabilities.hasPermission(PhoneSongs.ACCESS)

    override suspend fun items(parent: String?): List<LibraryItem> = withContext(Dispatchers.IO) {
        val id = parent?.substringAfter('/', "").orEmpty()
        when (parent?.substringBefore('/')) {
            null -> SHELVES.map { LibraryItem(it.id, it.many, opens = true) }
            MusicKind.ARTIST.id -> if (id.isEmpty()) artists() else by(id)
            MusicKind.ALBUM.id -> if (id.isEmpty()) albums() else of(id)
            MusicKind.FOLDER.id -> if (id.isEmpty()) folders() else inside(id)
            else -> emptyList()
        }
    }

    private fun artists(): List<LibraryItem> = ask(Artists.EXTERNAL_CONTENT_URI, listOf(Artists.ARTIST))
        .mapNotNull { (name) -> name?.let { shown(MusicKind.ARTIST, it, it) } }.sortedBy { it.title }

    /** Of copies of one album in several folders, the whole one is first. */
    private fun albums(): List<LibraryItem> = ask(
        Albums.EXTERNAL_CONTENT_URI,
        listOf(Albums._ID, Albums.ALBUM, Albums.ARTIST),
        sort = "${Albums.NUMBER_OF_SONGS} DESC",
    ).mapNotNull { (id, name, artist) -> name?.let { shown(MusicKind.ALBUM, id.orEmpty(), it, artist) } }
        .sortedBy { it.title }

    /** Every folder that has music in it, or in a folder inside it, with the one that it is in. */
    private fun folders(): List<LibraryItem> =
        ask(Media.EXTERNAL_CONTENT_URI, listOf(Media.DATA), MUSIC, one = Media.BUCKET_ID)
            .mapNotNullTo(HashSet()) { (path) -> path?.substringBeforeLast('/')?.plus('/') }
            .flatMapTo(HashSet(), ::around)
            .map { path ->
                val outer = around(path).lastOrNull()?.substringAfterLast('/')
                shown(MusicKind.FOLDER, path, path.substringAfterLast('/'), outer)
            }
            .sortedWith(compareBy({ it.title }, { it.id }))

    /** The songs of the artist [name], also those with others: "הגפן", "הגפן, הדקל". */
    private fun by(name: String): List<LibraryItem> {
        fun words(names: String?) = " ${HebrewText.normalize(names.orEmpty())} "
        return songs("${Media.ARTIST} LIKE ?", listOf("%$name%"), "${Media.ALBUM}, ${Media.TRACK}")
            .filter { words(name) in words(it.detail) }
    }

    /** The songs of the album whose number is [id]. */
    private fun of(id: String): List<LibraryItem> = songs("${Media.ALBUM_ID} = ?", listOf(id), Media.TRACK)

    /** The songs in the folder [path] and in the folders inside it. */
    private fun inside(path: String): List<LibraryItem> {
        // "0" is the sign after "/", so between them is all that begins with "path/".
        val where = "$MUSIC AND ${Media.DATA} > ? AND ${Media.DATA} < ?"
        return ask(Media.EXTERNAL_CONTENT_URI, SONG + Media.DATA, where, listOf("$path/", "${path}0"))
            .map { row -> song(row) to inOrder(row.last().orEmpty()) }.sortedBy { it.second }.map { it.first }
    }

    private fun songs(where: String, args: List<String>, sort: String): List<LibraryItem> =
        ask(Media.EXTERNAL_CONTENT_URI, SONG, "$MUSIC AND $where", args, sort).map(::song)

    private fun song(row: List<String?>) = LibraryItem(row[0].orEmpty(), row[1].orEmpty(), row[2], plays = true)

    /** Names in files often have a space before them, which would put them first in a list. */
    private fun shown(kind: MusicKind, id: String, name: String, detail: String? = null) =
        LibraryItem("${kind.id}/$id", name.trim(), detail?.trim(), plays = true, opens = true)

    /** Rows of Android's library, with null for what nobody wrote; with [one], a single row of each, where it can. */
    private fun ask(
        table: Uri,
        columns: List<String>,
        where: String? = null,
        args: List<String> = emptyList(),
        sort: String? = null,
        one: String? = null,
    ): List<List<String?>> {
        val query = Bundle().apply {
            putString(ContentResolver.QUERY_ARG_SQL_SELECTION, where)
            putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, args.toTypedArray())
            putString(ContentResolver.QUERY_ARG_SQL_SORT_ORDER, sort)
            if (one != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                putString(ContentResolver.QUERY_ARG_SQL_GROUP_BY, one)
            }
        }
        val rows = try {
            context.contentResolver.query(table, columns.toTypedArray(), query, null)
        } catch (_: SecurityException) {
            null
        }
        return rows?.use {
            List(it.count) { row ->
                it.moveToPosition(row)
                List(columns.size) { i ->
                    it.getString(i)?.takeIf { said -> said.isNotBlank() && said != UNKNOWN_STRING }
                }
            }
        }.orEmpty()
    }

    private companion object {
        /** A playlist belongs to the player that made it, and one song is better looked for by the player itself. */
        val SHELVES = listOf(MusicKind.ARTIST, MusicKind.ALBUM, MusicKind.FOLDER)

        val SONG = listOf(Media._ID, Media.TITLE, Media.ARTIST)

        /** All but ringtones and the sounds of alarms and notifications. */
        val MUSIC = listOf(Media.IS_RINGTONE, Media.IS_ALARM, Media.IS_NOTIFICATION).joinToString(" AND ") {
            "$it IS NOT 1"
        }

        val STORAGE = Regex("^/storage/(emulated/\\d+|[^/]+)/|^/")
        val NUMBER = Regex("\\d+")

        /** The folders that [path] is in, the outer ones first, without the storage itself. */
        fun around(path: String): List<String> {
            val storage = STORAGE.find(path)?.range?.last ?: 0
            return path.indices.filter { it > storage && path[it] == '/' }.map(path::take)
        }

        /** Numbers in a name go by what they are, so "שיעור 2" is before "שיעור 10". */
        fun inOrder(path: String): String = path.lowercase().replace(NUMBER) { it.value.padStart(9, '0') }
    }
}

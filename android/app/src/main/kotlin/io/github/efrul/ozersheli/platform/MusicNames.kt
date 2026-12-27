package io.github.efrul.ozersheli.platform

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/**
 * The artists on the phone, for every request that the assistant reads: "תפעילו את <artist>" is then music, and not an
 * app or an automation of that name, and it plays without asking (docs/nlu/stage1-rules.md §2.4). They are those of the
 * music files, once the user lets the assistant see them, and those that a player showed ([saw]), which are kept in
 * [file]: to ask a player for them it has to be started, and nobody asked it to play.
 */
class MusicNames(private val file: File, private val songs: PhoneSongs) {
    private val writes = Mutex()
    private val names = MutableStateFlow<List<String>>(emptyList())

    /** The names as they were last read; a player that shows more changes them at once. */
    val shown: StateFlow<List<String>> = names.asStateFlow()

    /** Reads the names again: the music of the phone changes, and access to it is given. Null while none is known. */
    suspend fun all(): List<String>? {
        renew(read())
        return names.value.ifEmpty { null }
    }

    /** A player showed that these are its [artists]. */
    suspend fun saw(artists: List<String>) {
        if (artists.isEmpty()) return
        val shown = artists.flatMap(::each).distinct().take(MAX)
        writes.withLock {
            if (shown != read()) {
                withContext(Dispatchers.IO) {
                    try {
                        file.writeText(shown.joinToString("\n"))
                    } catch (_: IOException) {
                        // They are known until the app closes, and the next time that the player is asked.
                    }
                }
            }
        }
        renew(shown)
    }

    private suspend fun read(): List<String> = withContext(Dispatchers.IO) {
        try {
            if (file.exists()) file.readLines().filter { it.isNotBlank() } else emptyList()
        } catch (_: IOException) {
            emptyList()
        }
    }

    private suspend fun renew(shown: List<String>) {
        val own = if (songs.allowed()) songs.items(MusicKind.ARTIST.id).flatMap { each(it.title) } else emptyList()
        names.value = (shown + own).distinct().take(MAX)
    }

    /** "הגפן, הדקל" are two artists. A name that is only a number or a letter is of a file that nobody named. */
    private fun each(artist: String): List<String> = (listOf(artist) + artist.split(TOGETHER)).map { it.trim() }
        .filter { name -> name.count { it.isLetter() } > 1 && '\n' !in name }.distinct()

    private companion object {
        const val MAX = 5_000
        val TOGETHER = Regex("[,;/&]")
    }
}

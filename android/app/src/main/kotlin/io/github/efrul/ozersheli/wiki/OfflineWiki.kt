package io.github.efrul.ozersheli.wiki

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.core.net.toUri
import io.github.efrul.ozersheli.data.prefs.SettingsRepository
import io.github.efrul.ozersheli.zim.ChannelSource
import io.github.efrul.ozersheli.zim.Encyclopedia
import io.github.efrul.ozersheli.zim.ZimException
import io.github.efrul.ozersheli.zim.ZimFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.FileNotFoundException
import java.io.IOException
import java.time.LocalDate

/** The file of Wikipedia that was chosen in the settings, as it is now. */
sealed interface WikiFile {
    /** None was chosen. */
    data object None : WikiFile

    /** It opens: what it calls itself, the day it was made, and its size. */
    data class Ready(val title: String?, val date: LocalDate?, val bytes: Long) : WikiFile

    /** It is not where it was: moved, deleted, or on a card that is out. */
    data object Gone : WikiFile

    /** It is there, and is not a ZIM file, or not a whole one. */
    data object Damaged : WikiFile
}

/** Where answers are read from. The tools need only this, so that their tests have an encyclopedia of their own. */
interface WikiSource {
    /**
     * What [block] reads from the file that was chosen, or null when none was. Throws an [IOException] when the file is
     * gone or damaged.
     */
    suspend fun <T> read(block: (Encyclopedia) -> T): T?
}

/**
 * Wikipedia from a file that is already on the phone (ADR-0023). The user picks it with the system's picker, which lets the
 * app read this one file with no access to the storage. Only its address is kept: the file is read where it is, and is
 * neither copied nor changed.
 *
 * It is opened for each request and closed after it. Opening is immediate, and a file that stays open would have Android
 * close the app when its memory card is taken out.
 */
class OfflineWiki(private val context: Context, private val settings: SettingsRepository) : WikiSource {
    override suspend fun <T> read(block: (Encyclopedia) -> T): T? = withContext(Dispatchers.IO) {
        settings.wikiFile.first()?.let { open(it.toUri()).use(block) }
    }

    /** The file that was chosen, as it is now. */
    suspend fun file(): WikiFile = withContext(Dispatchers.IO) {
        settings.wikiFile.first()?.let { look(it.toUri()) } ?: WikiFile.None
    }

    /**
     * Takes the file at [uri], as the picker gave it, in place of the one before it. A file that does not open is not
     * taken, and what is wrong with it is returned.
     */
    suspend fun choose(uri: Uri): WikiFile = withContext(Dispatchers.IO) {
        val before = settings.wikiFile.first()?.toUri()
        val found = look(uri)
        if (found is WikiFile.Ready) {
            // Without this the address stops working when the phone restarts. A provider that does not allow it is rare.
            runCatching { resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            settings.setWikiFile(uri.toString())
            if (before != null && before != uri) release(before)
        }
        found
    }

    /** Stops using the file. The file itself stays where it is. */
    suspend fun forget() = withContext(Dispatchers.IO) {
        settings.wikiFile.first()?.toUri()?.let(::release)
        settings.setWikiFile(null)
    }

    private val resolver get() = context.contentResolver

    private fun release(uri: Uri) {
        runCatching { resolver.releasePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
    }

    private fun look(uri: Uri): WikiFile = try {
        val bytes = descriptor(uri).use { it.statSize }
        open(uri).use { WikiFile.Ready(it.title, it.date?.let(::day), bytes) }
    } catch (_: ZimException) {
        WikiFile.Damaged
    } catch (_: IOException) {
        WikiFile.Gone
    }

    private fun day(date: String): LocalDate? = runCatching { LocalDate.parse(date) }.getOrNull()

    private fun descriptor(uri: Uri): ParcelFileDescriptor = try {
        resolver.openFileDescriptor(uri, "r") ?: throw FileNotFoundException(uri.toString())
    } catch (e: SecurityException) {
        throw FileNotFoundException(uri.toString()).initCause(e)
    } catch (e: IllegalArgumentException) {
        // What a provider says of a document that it no longer has.
        throw FileNotFoundException(uri.toString()).initCause(e)
    }

    private fun open(uri: Uri): Encyclopedia {
        val channel = ParcelFileDescriptor.AutoCloseInputStream(descriptor(uri)).channel
        return try {
            Encyclopedia(ZimFile.open(ChannelSource(channel)))
        } catch (e: IOException) {
            channel.close()
            throw e
        }
    }
}

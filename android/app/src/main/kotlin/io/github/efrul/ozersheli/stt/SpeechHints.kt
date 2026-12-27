package io.github.efrul.ozersheli.stt

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.ContactsContract
import androidx.core.content.ContextCompat
import io.github.efrul.ozersheli.platform.ContactName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The words the speech engine is told to expect (`EXTRA_BIASING_STRINGS`, docs/platform/speech.md §3), and what is
 * taken off what it heard before it is understood.
 */
object SpeechHints {
    /** As many as the engine is given: [SpeechInput.MAX_BIASING]. */
    const val MAX = SpeechInput.MAX_BIASING

    /** Contacts are most of the names said and the most often misheard, but they leave room for apps. */
    const val MAX_CONTACTS = 50

    /**
     * The hints, in this order until there are [max]: what the user made to be said, whole ([own]: commands and
     * actions), list names (few, and all of them asked for by name), saved places, contacts (at most [MAX_CONTACTS]) and
     * app names. Blank and repeated names are left out.
     */
    fun merge(
        own: List<String> = emptyList(),
        lists: List<String> = emptyList(),
        places: List<String> = emptyList(),
        contacts: List<String> = emptyList(),
        apps: List<String> = emptyList(),
        max: Int = MAX,
    ): List<String> = (own + lists + places + contacts.take(MAX_CONTACTS) + apps)
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .distinct()
        .take(max)

    /**
     * [heard] without a "מה?" or "נו" said at its end ("תתקשר לאורי מה?"), which would otherwise be read as part of a
     * name. Words that are only these ("מה?", "נו נו") are what was said, and stay.
     */
    fun withoutTrailingFillers(heard: String): String {
        val all = heard.trim().split(SPACES).filter { it.isNotEmpty() }
        if (all.isEmpty()) return ""
        var words = all
        while (words.last().isFiller() && words.dropLast(1).any { !it.isFiller() }) words = words.dropLast(1)
        return if (words.size == all.size) heard.trim() else words.joinToString(" ")
    }

    private fun String.isFiller() = trimEnd(*MARKS) in FILLERS

    /**
     * The names of the contacts that have a phone number, starred ones first; none without the permission to read
     * contacts, which the hints never ask for.
     */
    suspend fun contactNames(context: Context, limit: Int = MAX_CONTACTS): List<String> {
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) ==
            PackageManager.PERMISSION_GRANTED
        if (!granted) return emptyList()
        return withContext(Dispatchers.IO) {
            try {
                context.contentResolver.query(
                    ContactsContract.Contacts.CONTENT_URI,
                    arrayOf(ContactsContract.Contacts.DISPLAY_NAME_PRIMARY),
                    "${ContactsContract.Contacts.HAS_PHONE_NUMBER} = 1",
                    null,
                    "${ContactsContract.Contacts.STARRED} DESC, ${ContactsContract.Contacts.DISPLAY_NAME_PRIMARY} ASC",
                )?.use { cursor ->
                    buildList {
                        while (size < limit &&
                            cursor.moveToNext()
                        ) {
                            cursor.getString(0)?.let { add(ContactName.said(it)) }
                        }
                    }
                }.orEmpty()
            } catch (_: SecurityException) {
                emptyList()
            }
        }
    }

    private val SPACES = Regex("\\s+")
    private val MARKS = charArrayOf('?', '!', '.', ',', '…')
    private val FILLERS = setOf("מה", "נו")
}

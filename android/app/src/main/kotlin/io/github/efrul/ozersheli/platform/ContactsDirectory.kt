package io.github.efrul.ozersheli.platform

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.ContactsContract
import androidx.core.content.ContextCompat
import io.github.efrul.ozersheli.data.repo.HebrewText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A phone number of a contact. */
data class ContactPhone(val contactId: Long, val name: String, val number: String, val primary: Boolean) {
    /** Digits only, keeping a leading "+" ("0541234567", "+972541234567"). */
    val digits: String
        get() {
            val trimmed = number.trim()
            val digitsOnly = trimmed.filter(Char::isDigit)
            return if (trimmed.startsWith("+")) "+$digitsOnly" else digitsOnly
        }

    /** International form for Israeli numbers ("+972541234567"); other numbers as dialed. */
    val international: String get() = when {
        digits.startsWith("+") -> digits
        digits.startsWith("00") -> "+" + digits.drop(2)
        digits.startsWith("0") -> "+972" + digits.drop(1)
        else -> digits
    }
}

data class ContactMatch(val phone: ContactPhone, val score: Double)

/**
 * Looks up contacts for `contacts.find` (`READ_CONTACTS`): by display name, nickname, first name, and family
 * words ("אמא" also finds "Mom" and "אמא שלי"). The full name said exactly wins over a nickname, and a nickname over
 * the first word of a longer name, so "נועם" calls "נועם" and not "נועם ומיכל" ([rank]).
 */
class ContactsDirectory(private val context: Context) {
    fun canRead(): Boolean = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) ==
        PackageManager.PERMISSION_GRANTED

    suspend fun find(query: String, limit: Int = 5): List<ContactMatch> = withContext(Dispatchers.IO) {
        if (!canRead()) return@withContext emptyList()
        val key = normalize(query)
        if (key.isEmpty()) return@withContext emptyList()
        val nicknames = nicknames()
        val keys = listOf(key) + RELATIONS.firstOrNull { key in it }.orEmpty()
        phones()
            .map { phone ->
                val nicks = nicknames[phone.contactId].orEmpty()
                ContactMatch(phone, keys.maxOf { rank(it, phone.name, nicks) })
            }
            .filter { it.score >= MIN_SCORE }
            .sortedWith(compareByDescending<ContactMatch> { it.score }.thenByDescending { it.phone.primary })
            .distinctBy { it.phone.contactId }
            .take(limit)
    }

    private fun phones(): List<ContactPhone> {
        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME_PRIMARY,
            ContactsContract.CommonDataKinds.Phone.NUMBER,
            ContactsContract.CommonDataKinds.Phone.IS_SUPER_PRIMARY,
        )
        val result = mutableListOf<ContactPhone>()
        context.contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            projection,
            null,
            null,
            null,
        )?.use { c ->
            while (c.moveToNext()) {
                val number = c.getString(2) ?: continue
                result += ContactPhone(
                    contactId = c.getLong(0),
                    name = c.getString(1).orEmpty(),
                    number = number,
                    primary = c.getInt(3) != 0,
                )
            }
        }
        return result
    }

    private fun nicknames(): Map<Long, List<String>> {
        val map = mutableMapOf<Long, MutableList<String>>()
        context.contentResolver.query(
            ContactsContract.Data.CONTENT_URI,
            arrayOf(ContactsContract.Data.CONTACT_ID, ContactsContract.CommonDataKinds.Nickname.NAME),
            "${ContactsContract.Data.MIMETYPE} = ?",
            arrayOf(ContactsContract.CommonDataKinds.Nickname.CONTENT_ITEM_TYPE),
            null,
        )?.use { c ->
            while (c.moveToNext()) {
                val name = c.getString(1) ?: continue
                map.getOrPut(c.getLong(0)) { mutableListOf() } += name
            }
        }
        return map
    }

    companion object {
        /** The lowest score that counts as a match. */
        const val MIN_SCORE = 0.7

        // Exact matches by what was matched (docs/design/review-2026-12-use.md, U7). All of them stay above the best
        // fuzzy score (0.93, a later word of the name), so a typo never beats a name said right.
        private const val FULL_NAME = 1.0
        private const val NICKNAME = 0.98
        private const val FIRST_WORD = 0.96

        /**
         * How well [key] (normalized) names a contact called [name] with [nicknames], 0..1: [FULL_NAME] for the whole
         * display name, then [NICKNAME], then [FIRST_WORD] of a longer name, and below them [Fuzzy.score].
         */
        fun rank(key: String, name: String, nicknames: List<String> = emptyList()): Double {
            val full = normalize(name)
            val nicks = nicknames.map(::normalize).filter { it.isNotEmpty() }
            val first = full.substringBefore(' ')
            return when {
                key.isEmpty() -> 0.0
                full == key -> FULL_NAME
                key in nicks -> NICKNAME
                first == key -> FIRST_WORD
                else -> Fuzzy.score(key, listOf(full) + nicks).coerceAtMost(FIRST_WORD - 0.01)
            }
        }

        /** Family words that name the same person in different ways. */
        val RELATIONS: List<List<String>> = listOf(
            listOf("אמא", "אימא", "אמי", "אמא שלי", "mom", "mother", "mum", "ima", "eema"),
            listOf("אבא", "אבי", "אבא שלי", "dad", "father", "aba", "abba"),
            listOf("סבתא", "סבתא שלי", "grandma", "savta"),
            listOf("סבא", "סבא שלי", "grandpa", "saba"),
        ).map { group -> group.map { normalize(it) } }

        /** The NLU passes the name without its preposition ("תתקשרו לאמא" → "אמא"), so only text is normalized. */
        fun normalize(text: String): String = HebrewText.normalize(text)
    }
}

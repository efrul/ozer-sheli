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
 * words ("אמא" also finds "Mom" and "אמא שלי").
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
                val names = buildList {
                    add(normalize(phone.name))
                    add(normalize(phone.name.substringBefore(' ')))
                    nicknames[phone.contactId]?.forEach { add(normalize(it)) }
                }
                ContactMatch(phone, keys.maxOf { Fuzzy.score(it, names) })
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
        private const val MIN_SCORE = 0.7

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

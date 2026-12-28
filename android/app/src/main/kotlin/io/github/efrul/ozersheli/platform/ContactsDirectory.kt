package io.github.efrul.ozersheli.platform

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.ContactsContract
import androidx.core.content.ContextCompat
import io.github.efrul.ozersheli.data.repo.HebrewText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Which number of a contact was asked for: "בנייד", "בבית", "בעבודה". [word] is its [ContactPhone.kind]. */
enum class PhoneLine(val id: String, val word: String) {
    MOBILE("mobile", "נייד"),
    HOME("home", "בית"),
    WORK("work", "עבודה"),
    ;

    /** A number with no kind of its own that starts as mobile numbers do in Israel is a mobile one. */
    fun of(phone: ContactPhone): Boolean = when (phone.kind) {
        null -> this == MOBILE && phone.international.startsWith("+9725")
        else -> phone.kind == word
    }

    companion object {
        fun of(id: String?): PhoneLine? = entries.firstOrNull { it.id == id }
    }
}

/** A phone number of a contact, with its [kind] as the contact card says it ("נייד", "בית", or the user's label). */
data class ContactPhone(
    val contactId: Long,
    val name: String,
    val number: String,
    val primary: Boolean,
    val kind: String? = null,
) {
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

/** An address of a contact as their card has it, in one line, with its [kind] ("בית", "עבודה", or the user's label). */
data class ContactAddress(val contactId: Long, val name: String, val address: String, val kind: String? = null)

/** A mail address of a contact, with its [kind] ("בית", "עבודה", or the user's label). */
data class ContactMail(val contactId: Long, val name: String, val mail: String, val kind: String? = null)

/** What an app such as WhatsApp keeps in the contacts to call [number] with it: the row to open, by its [id]. */
data class ContactAppCall(val id: Long, val number: String)

/** A contact that [ContactsDirectory.find] found, and how well; [remembered] when it was the user's pick for the name. */
data class ContactMatch(val phone: ContactPhone, val score: Double, val remembered: Boolean = false)

/**
 * Looks up contacts for `contacts.find` (`READ_CONTACTS`): by display name, nickname, first name, and family
 * words ("אמא" also finds "Mom" and "אמא שלי"). The full name said exactly wins over a nickname, and a nickname over
 * the first word of a longer name, so "נועם" calls "נועם" and not "נועם ומיכל" ([rank]).
 *
 * Every look reads all the contacts, as they may have changed. [asNow] reads them once, for many looks in a row.
 */
class ContactsDirectory private constructor(
    private val source: ContactSource,
    private val choices: ContactChoices,
    private val once: Boolean,
) {
    constructor(source: ContactSource, choices: ContactChoices) : this(source, choices, once = false)

    constructor(context: Context) : this(ProviderContacts(context), PrefsContactChoices(context))

    /** A phone, with its contact's names normalized. */
    private class Named(val phone: ContactPhone, val full: String, val nicknames: List<String>)

    private val kept by lazy { read() }

    fun canRead(): Boolean = source.canRead()

    /** The contacts as they are now, read once and not again. */
    fun asNow(): ContactsDirectory = ContactsDirectory(source, choices, once = true)

    private fun read(): List<Named> {
        val nicknames = source.nicknames()
        return source.phones().groupBy { it.contactId to it.name }.flatMap { (contact, phones) ->
            val full = normalize(contact.second)
            val nicks = nicknames[contact.first].orEmpty().map(::normalize).filter { it.isNotEmpty() }
            val said = ContactName.said(contact.second)
            phones.map { Named(it.copy(name = said), full, nicks) }
        }
    }

    /**
     * The contacts that [query] fits, the best first, one number of each. With [line], only that number of theirs, and a
     * contact whose own name says it ("אמא בית") comes before them. None when those that the name fits best do not have it.
     */
    suspend fun find(query: String, limit: Int = 5, line: PhoneLine? = null): List<ContactMatch> {
        if (line == null) return search(query, limit) { true }
        val named = listOf("$query ${line.word}", "$query ב${line.word}").firstNotNullOfOrNull { name ->
            search(name, limit) { true }.filter { it.score >= FULL_NAME }.takeIf { it.isNotEmpty() }
        }
        if (named != null) return named
        // The name alone tells who is meant: someone whose name fits it less is not called instead for having that number.
        val meant = search(query, 1) { true }.firstOrNull() ?: return emptyList()
        return search(query, limit) { line.of(it) }.filter { it.score >= meant.score - CLOSE }
    }

    private suspend fun search(query: String, limit: Int, wanted: (ContactPhone) -> Boolean): List<ContactMatch> =
        withContext(Dispatchers.IO) {
            if (!canRead()) return@withContext emptyList()
            val key = normalize(query)
            if (key.isEmpty()) return@withContext emptyList()
            val keys = alike(key)
            // The contact picked before for this very name, after "לאיזה נועם?" (U7), comes first, but only while the name
            // still fits it: a contact id can name someone else, such as on a new phone that the choice came to in a
            // backup, and then the assistant would call them without asking.
            val picked = choices.picked(key)
            (if (once) kept else read())
                .filter { wanted(it.phone) }
                .map { named ->
                    val score = keys.maxOf { rankOf(it, named.full, named.nicknames) }
                    val remembered = named.phone.contactId == picked && score >= FIRST_WORD
                    ContactMatch(named.phone, if (remembered) FULL_NAME else score, remembered)
                }
                .filter { it.score >= MIN_SCORE }
                .sortedWith(
                    compareByDescending<ContactMatch> { it.remembered }
                        .thenByDescending { it.score }
                        .thenByDescending { it.phone.primary },
                )
                .distinctBy { it.phone.contactId }
                .take(limit)
        }

    /**
     * What the contacts are called, for a name that is a whole request (docs/nlu/stage1-rules.md §2.4): each by its full
     * name, its first word and its nicknames, and the family words that also find it. Null without access to them.
     */
    suspend fun names(): List<String>? = withContext(Dispatchers.IO) {
        if (!canRead()) return@withContext null
        val names = read().flatMapTo(LinkedHashSet()) { listOf(it.full, it.full.substringBefore(' ')) + it.nicknames }
        for (relation in RELATIONS) if (relation.any(names::contains)) names += relation
        names.filter { it.length > 1 }
    }

    /**
     * Every number of those that [query] names (`contacts.numbers`): of the one that is clearly meant, or of the ones it
     * fits as well, and with [all] of everyone with that name in theirs ("כל המספרים של נועם").
     */
    suspend fun numbers(query: String, all: Boolean, limit: Int = 20): List<ContactPhone> {
        val matches = find(query, limit)
        val best = matches.firstOrNull() ?: return emptyList()
        val meant = when {
            all -> matches.filter { it.score >= minOf(IN_NAME, best.score - CLOSE) }

            ambiguous(matches) -> matches.filter { it.score >= best.score - CLOSE }

            // One who is saved twice with one number may have others in either.
            else -> matches.filter {
                it.phone.international == best.phone.international && it.score >= best.score - CLOSE
            }
        }.map { it.phone.contactId }
        return withContext(Dispatchers.IO) { if (once) kept else read() }
            .map { it.phone }
            .filter { it.contactId in meant }
            .sortedWith(compareBy<ContactPhone> { meant.indexOf(it.contactId) }.thenByDescending { it.primary })
            .distinctBy { it.contactId to it.international }
            .take(limit)
    }

    /**
     * The addresses of the contact that [query] names: of the one it fits best, or of each that it fits as well and has
     * one. Someone called just that and with no address is not another one with a longer name. Only a name said right,
     * whole or its first word, unless [near]: a place whose name sounds like a contact's is not their home.
     */
    suspend fun addresses(query: String, near: Boolean = false): List<ContactAddress> =
        having(query, near, source::addresses, ContactAddress::contactId, ContactAddress::name)
            .map { it.copy(name = ContactName.said(it.name)) }
            .distinctBy { it.contactId to it.address }

    /** The mail addresses of the contact that [query] names, as [addresses] finds where they live. */
    suspend fun mails(query: String): List<ContactMail> =
        having(query, near = true, source::mails, ContactMail::contactId, ContactMail::name)
            .map { it.copy(name = ContactName.said(it.name)) }
            .distinctBy { it.contactId to it.mail.lowercase() }

    /** The row that calls [number] in WhatsApp, with [video] or without; null for a number that is not there. */
    suspend fun whatsappCall(number: String, video: Boolean): ContactAppCall? = withContext(Dispatchers.IO) {
        if (!canRead()) return@withContext null
        val said = ContactPhone(0, "", number, primary = false).international.filter(Char::isDigit)
        source.appCalls(if (video) WHATSAPP_VIDEO else WHATSAPP_VOICE).firstOrNull { it.number == said }
    }

    private suspend fun <T> having(
        query: String,
        near: Boolean,
        read: () -> List<T>,
        id: (T) -> Long,
        name: (T) -> String,
    ): List<T> = withContext(Dispatchers.IO) {
        if (!canRead()) return@withContext emptyList()
        val found = read()
        val key = normalize(query)
        if (key.isEmpty() || found.isEmpty()) return@withContext emptyList()
        val keys = alike(key)
        val nicknames = source.nicknames()
        val picked = choices.picked(key)
        fun score(id: Long, name: String): Double {
            val score = keys.maxOf { rank(it, name, nicknames[id].orEmpty()) }
            return if (id == picked && score >= FIRST_WORD) FULL_NAME else score
        }
        val scores = found.associate { id(it) to score(id(it), name(it)) }
        val best = maxOf(scores.values.max(), source.phones().maxOfOrNull { score(it.contactId, it.name) } ?: 0.0)
        val least = maxOf(best - CLOSE, if (near) IN_NAME else FIRST_WORD)
        found.filter { scores.getValue(id(it)) >= least }
    }

    /** Whose number [number] is, however it is written ("050-1234567", "+972501234567"); null for nobody's. */
    suspend fun whose(number: String): ContactPhone? = withContext(Dispatchers.IO) {
        if (!canRead()) return@withContext null
        val said = ContactPhone(0, "", number, primary = false).international
        source.phones().firstOrNull { it.international == said }?.let { it.copy(name = ContactName.said(it.name)) }
    }

    /** Remembers that [query] means the contact [contactId], picked after "לאיזה…?". */
    fun pick(query: String, contactId: Long) = choices.pick(normalize(query), contactId)

    companion object {
        /**
         * Whether the best of [matches] is not clear enough to call without asking "לאיזה…?" (U7): a full name said
         * exactly, or a remembered pick, is; two contacts that the name fits as well, such as two whose first name it is,
         * are not. Neither are two separate contacts by the very full name that was said.
         */
        fun ambiguous(matches: List<ContactMatch>): Boolean {
            val best = matches.firstOrNull() ?: return false
            // One number is one answer, whoever it is written under: the SIM's entry and Google's of the same person.
            val second = matches.firstOrNull { it.phone.international != best.phone.international } ?: return false
            if (best.remembered) return false
            if (best.score >= FULL_NAME) return second.score >= FULL_NAME
            return second.score >= best.score - CLOSE
        }

        /** What WhatsApp calls its rows in the contacts, one for a call and one for a video call. */
        const val WHATSAPP_VOICE = "vnd.android.cursor.item/vnd.com.whatsapp.voip.call"
        const val WHATSAPP_VIDEO = "vnd.android.cursor.item/vnd.com.whatsapp.video.call"

        /** Scores this close are the same answer to the name. */
        private const val CLOSE = 0.015

        /** A name with the word that was said in it, first or later, and not one that only sounds near. */
        private const val IN_NAME = 0.93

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
        fun rank(key: String, name: String, nicknames: List<String> = emptyList()): Double =
            rankOf(key, normalize(name), nicknames.map(::normalize).filter { it.isNotEmpty() })

        /** [rank] of names that are normalized already. */
        private fun rankOf(key: String, full: String, nicks: List<String>): Double {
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

        /** The words for a parent that are a first name too: "אבא" is not "אבי לוי", nor "אמא" "אמיר כהן". */
        private val NAMES_TOO = setOf("אמי", "אבי")

        /**
         * [key] (normalized) and the other words for the same relative, to look for in the names of the contacts. Who
         * says "אבי" may mean their father, and nobody who says "אבא" means Avi.
         */
        fun alike(key: String): List<String> =
            listOf(key) + RELATIONS.firstOrNull { key in it }.orEmpty().filterNot { it in NAMES_TOO }

        /** The NLU passes the name without its preposition ("תתקשרו לאמא" → "אמא"), so only text is normalized. */
        fun normalize(text: String): String = HebrewText.normalize(text)
    }
}

/** The contact the user picked for a name after "לאיזה…?" (U7), kept across requests. */
interface ContactChoices {
    fun picked(key: String): Long?

    fun pick(key: String, contactId: Long)
}

/** [ContactChoices] in the app's private preferences. Only the normalized name and a contact id are kept. */
class PrefsContactChoices(context: Context) : ContactChoices {
    private val prefs = context.getSharedPreferences("contact_choices", Context.MODE_PRIVATE)

    override fun picked(key: String): Long? = prefs.getLong(key, -1L).takeIf { it >= 0 }

    override fun pick(key: String, contactId: Long) {
        prefs.edit().putLong(key, contactId).apply()
    }
}

/** Where [ContactsDirectory] reads contacts from: the phone's contacts, or a fake in tests. */
interface ContactSource {
    fun canRead(): Boolean

    /** Every phone number of every contact. */
    fun phones(): List<ContactPhone>

    /** The nicknames of each contact, by contact id. */
    fun nicknames(): Map<Long, List<String>>

    /** Every address of every contact, a contact's home first. */
    fun addresses(): List<ContactAddress> = emptyList()

    /** Every mail address of every contact, a contact's main one first. */
    fun mails(): List<ContactMail> = emptyList()

    /** The rows of [mimeType] that an app put in the contacts, each with its number in digits ("972501234567"). */
    fun appCalls(mimeType: String): List<ContactAppCall> = emptyList()
}

/** The phone's contacts (`ContactsContract`, `READ_CONTACTS`). */
class ProviderContacts(private val context: Context) : ContactSource {
    override fun canRead(): Boolean = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) ==
        PackageManager.PERMISSION_GRANTED

    override fun phones(): List<ContactPhone> {
        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME_PRIMARY,
            ContactsContract.CommonDataKinds.Phone.NUMBER,
            ContactsContract.CommonDataKinds.Phone.IS_SUPER_PRIMARY,
            ContactsContract.CommonDataKinds.Phone.TYPE,
            ContactsContract.CommonDataKinds.Phone.LABEL,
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
                    kind = kindOf(c.getInt(4), c.getString(5)),
                )
            }
        }
        return result
    }

    override fun nicknames(): Map<Long, List<String>> {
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

    override fun addresses(): List<ContactAddress> {
        val result = mutableListOf<ContactAddress>()
        var homes = 0
        context.contentResolver.query(
            ContactsContract.CommonDataKinds.StructuredPostal.CONTENT_URI,
            arrayOf(
                ContactsContract.CommonDataKinds.StructuredPostal.CONTACT_ID,
                ContactsContract.CommonDataKinds.StructuredPostal.DISPLAY_NAME_PRIMARY,
                ContactsContract.CommonDataKinds.StructuredPostal.FORMATTED_ADDRESS,
                ContactsContract.CommonDataKinds.StructuredPostal.TYPE,
                ContactsContract.CommonDataKinds.StructuredPostal.LABEL,
            ),
            null,
            null,
            null,
        )?.use { c ->
            while (c.moveToNext()) {
                val lines = c.getString(2)?.lines().orEmpty().map { it.trim().trimEnd(',') }.filter { it.isNotEmpty() }
                if (lines.isEmpty()) continue
                val type = c.getInt(3)
                val kind = when (type) {
                    ContactsContract.CommonDataKinds.StructuredPostal.TYPE_HOME -> PhoneLine.HOME.word
                    ContactsContract.CommonDataKinds.StructuredPostal.TYPE_WORK -> PhoneLine.WORK.word
                    ContactsContract.CommonDataKinds.StructuredPostal.TYPE_CUSTOM -> c.getString(4)?.trim()
                    else -> null
                }?.ifEmpty { null }
                val address = ContactAddress(c.getLong(0), c.getString(1).orEmpty(), lines.joinToString(", "), kind)
                val home = type == ContactsContract.CommonDataKinds.StructuredPostal.TYPE_HOME
                if (home) result.add(homes++, address) else result += address
            }
        }
        return result
    }

    override fun mails(): List<ContactMail> {
        val result = mutableListOf<ContactMail>()
        context.contentResolver.query(
            ContactsContract.CommonDataKinds.Email.CONTENT_URI,
            arrayOf(
                ContactsContract.CommonDataKinds.Email.CONTACT_ID,
                ContactsContract.CommonDataKinds.Email.DISPLAY_NAME_PRIMARY,
                ContactsContract.CommonDataKinds.Email.ADDRESS,
                ContactsContract.CommonDataKinds.Email.TYPE,
                ContactsContract.CommonDataKinds.Email.LABEL,
            ),
            null,
            null,
            "${ContactsContract.CommonDataKinds.Email.IS_SUPER_PRIMARY} DESC",
        )?.use { c ->
            while (c.moveToNext()) {
                val mail = c.getString(2)?.trim().orEmpty()
                if ('@' !in mail) continue
                val kind = when (c.getInt(3)) {
                    ContactsContract.CommonDataKinds.Email.TYPE_HOME -> PhoneLine.HOME.word
                    ContactsContract.CommonDataKinds.Email.TYPE_WORK -> PhoneLine.WORK.word
                    ContactsContract.CommonDataKinds.Email.TYPE_CUSTOM -> c.getString(4)?.trim()
                    else -> null
                }?.ifEmpty { null }
                result += ContactMail(c.getLong(0), c.getString(1).orEmpty(), mail, kind)
            }
        }
        return result
    }

    override fun appCalls(mimeType: String): List<ContactAppCall> {
        val result = mutableListOf<ContactAppCall>()
        context.contentResolver.query(
            ContactsContract.Data.CONTENT_URI,
            arrayOf(ContactsContract.Data._ID, ContactsContract.Data.DATA1),
            "${ContactsContract.Data.MIMETYPE} = ?",
            arrayOf(mimeType),
            null,
        )?.use { c ->
            // "972501234567@s.whatsapp.net"
            while (c.moveToNext()) {
                val number = c.getString(1)?.substringBefore('@')?.filter(Char::isDigit).orEmpty()
                if (number.isNotEmpty()) result += ContactAppCall(c.getLong(0), number)
            }
        }
        return result
    }

    private fun kindOf(type: Int, label: String?): String? = when (type) {
        ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE -> "נייד"

        ContactsContract.CommonDataKinds.Phone.TYPE_HOME -> "בית"

        ContactsContract.CommonDataKinds.Phone.TYPE_WORK,
        ContactsContract.CommonDataKinds.Phone.TYPE_WORK_MOBILE,
        -> "עבודה"

        ContactsContract.CommonDataKinds.Phone.TYPE_CUSTOM -> label?.trim()?.takeIf { it.isNotEmpty() }

        else -> null
    }
}

package io.github.efrul.ozersheli.executors

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract
import android.telecom.TelecomManager
import androidx.core.content.ContextCompat
import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import io.github.efrul.ozersheli.nlu.slots.HebrewNumbers
import io.github.efrul.ozersheli.platform.AppActions
import io.github.efrul.ozersheli.platform.AppEntry
import io.github.efrul.ozersheli.platform.AppIndex
import io.github.efrul.ozersheli.platform.ContactMatch
import io.github.efrul.ozersheli.platform.ContactPhone
import io.github.efrul.ozersheli.platform.ContactsDirectory
import io.github.efrul.ozersheli.platform.DeclaredActions
import io.github.efrul.ozersheli.platform.MissingAccess
import io.github.efrul.ozersheli.platform.PhoneLine
import io.github.efrul.ozersheli.platform.Screens
import io.github.efrul.ozersheli.platform.Unattended
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withContext
import java.time.LocalDateTime

/** `apps.open`: `app` (an app object with `package`, a package name, or a spoken name) → `package`, `label`. */
class AppsOpen(
    private val context: Context,
    private val apps: AppIndex,
    private val screens: Screens = Screens(context),
) : Builtin {
    override val id = "apps.open"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val query = Args.field(args, "app", "package")?.toString() ?: Args.string(args, "app")
            ?: return BuiltinResult.fail("missing app")
        val app = apps.resolve(query) ?: return BuiltinResult.fail("app not found")
        val data = mapOf("package" to app.packageName, "label" to app.label)
        if (context.dryRun) return BuiltinResult(data = data)
        return try {
            screens.open(apps.launchIntent(app), app.label, data)
        } catch (e: Exception) {
            BuiltinResult.fail("cannot open ${app.packageName}: ${e.message}")
        }
    }
}

/** `apps.find`: `query`, optional `limit` (default 5) → `count`, `apps` (package, label), and the best as `package`, `label`. */
class AppsFind(private val apps: AppIndex) : Builtin {
    override val id = "apps.find"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val query = Args.string(args, "query") ?: Args.string(args, "app") ?: return BuiltinResult.fail("missing query")
        val matches = apps.find(query, Args.int(args, "limit")?.coerceIn(1, 20) ?: 5)
        return BuiltinResult(
            data = mapOf(
                "count" to matches.size,
                "apps" to matches.map { mapOf("package" to it.app.packageName, "label" to it.app.label) },
                "best" to matches.firstOrNull()?.app?.label,
                "package" to matches.firstOrNull()?.app?.packageName,
                "label" to matches.firstOrNull()?.app?.label,
                "found" to matches.isNotEmpty(),
            ),
        )
    }
}

/**
 * `apps.actions` (0.3, experimental): `app` → `app` (its label), `capabilities` (its App Actions, as said: "לשלוח
 * הודעה"), `shortcuts` (its static shortcuts) and `text`, from the app's `shortcuts.xml` ([actions]). Fails when no
 * installed app has that name ([resolve], the app index).
 */
class AppsActions(
    private val resolve: suspend (String) -> AppEntry?,
    private val actions: (AppEntry) -> DeclaredActions?,
) : Builtin {
    override val id = "apps.actions"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val query = Args.string(args, "app") ?: return BuiltinResult.fail("missing app")
        val entry = resolve(query) ?: return BuiltinResult.fail("app not found")
        val found = withContext(Dispatchers.IO) { actions(entry) } ?: DeclaredActions(emptyList(), emptyList())
        val capabilities = found.capabilities.map(AppActions::spoken).distinct()
        val parts = buildList {
            if (capabilities.isNotEmpty()) add("פעולות של ${entry.label}: ${hebrewJoin(capabilities)}.")
            if (found.shortcuts.isNotEmpty()) add("קיצורי דרך של ${entry.label}: ${hebrewJoin(found.shortcuts)}.")
        }
        val text = parts.joinToString(" ").ifEmpty { "${entry.label} לא מצהירה על פעולות או על קיצורי דרך." }
        return BuiltinResult(
            data = mapOf(
                "app" to entry.label,
                "package" to entry.packageName,
                "capabilities" to capabilities,
                "shortcuts" to found.shortcuts,
                "text" to text,
            ),
        )
    }
}

/**
 * `phone.dial`: `number`, optional `direct`, `speaker` and `digits` → `number`, `direct`, `action` ("התקשרתי" or "פתחתי חיוג", for `say`).
 * Calls right away (`ACTION_CALL`) when `direct` is true, or, without `direct`, when "חיוג ישיר" is on in settings
 * ([directCalls]); else opens the dialer with the number (`ACTION_DIAL`, no permission). A call right away without
 * `CALL_PHONE` fails with `permission android.permission.CALL_PHONE`, so the card asks for it. `direct: false` always
 * opens the dialer (emergency numbers). With `speaker` the call starts on the speaker, where the phone's calls app
 * follows Android's request for it. `digits` ("3", "שלוש") are pressed a few seconds after the call is answered: the
 * number goes with a pause and the digits after it, as the dialer writes them.
 */
class PhoneDial(
    private val context: Context,
    private val screens: Screens = Screens(context),
    private val directCalls: suspend () -> Boolean = { false },
) : Builtin {
    override val id = "phone.dial"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val raw = Args.field(args, "number", "phone")?.toString() ?: Args.string(args, "number")
            ?: return BuiltinResult.fail("missing number")
        // A contact's number may go on after a pause of the dialer, with an extension: "03-5551234,,12".
        val keys = raw.filter { it.isDigit() || it in "+*#,;" }
        val number = keys.substringBefore(',').substringBefore(';')
        if (number.isEmpty()) return BuiltinResult.fail("bad number")
        val direct = CallMode.direct(args, directCalls)
        if (direct && !CallMode.allowed(this.context)) {
            return BuiltinResult.fail(MissingAccess.reason(Manifest.permission.CALL_PHONE))
        }
        val action = CallMode.action(direct)
        // "פתחתי חיוג לנועם לוי.": the answer when the tool calls a contact by name (since 0.5).
        val pressed = Args.string(args, "digits")?.takeIf { it.isNotBlank() }?.let {
            digits(it) ?: return BuiltinResult.fail(BAD_DIGITS)
        }
        val speaker = Args.bool(args, "speaker") == true
        val whom = Args.string(args, "name") ?: CallLines.number(number)
        val text = "$action ${hebrewPrefix("ל", whom)}${if (speaker) " ברמקול" else ""}." +
            pressed?.let { " אחרי שיענו יוקש $it." }.orEmpty()
        val result = mapOf("number" to number, "direct" to direct, "action" to action, "text" to text)
        if (context.dryRun) return BuiltinResult(data = result)
        val target = if (pressed == null) keys else "$keys$PAUSE$pressed"
        val intent = Intent(if (direct) Intent.ACTION_CALL else Intent.ACTION_DIAL, Uri.fromParts("tel", target, null))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (speaker) intent.putExtra(TelecomManager.EXTRA_START_CALL_WITH_SPEAKERPHONE, true)
        if (intent.resolveActivity(this.context.packageManager) == null) return BuiltinResult.fail("no dialer")
        return try {
            screens.open(intent, "חיוג ${hebrewPrefix("ל", whom)}", result)
        } catch (e: SecurityException) {
            BuiltinResult.fail(MissingAccess.reason(Manifest.permission.CALL_PHONE))
        }
    }

    /**
     * The keys to press in [said], written as digits or said: as a number ("עשרים ושתיים") or key after key ("אחת שתיים
     * שלוש", "שלוש ואז ארבע", "5 סולמית", "עשרים ושתיים סולמית"). Null when a word of it is no key.
     */
    private fun digits(said: String): String? {
        val words = said.split(' ', ',', '.', '-').filter { it.isNotBlank() }
        val keys = StringBuilder()
        var at = 0
        while (at < words.size) {
            val word = words[at]
            val key = when {
                word == "ואז" -> ""
                word.all { it.isDigit() || it == '*' || it == '#' } -> word
                word.removePrefix("ו") == "כוכבית" -> "*"
                word.removePrefix("ו") == "סולמית" -> "#"
                else -> null
            }
            if (key != null) {
                keys.append(key)
                at++
                continue
            }
            // The longest number from here: "עשרים ושתיים סולמית" is 22#, and "אחת שתיים" 12.
            val end = (words.size downTo at + 1).firstOrNull { whole(words.subList(at, it)) != null } ?: return null
            keys.append(whole(words.subList(at, end)))
            at = end
        }
        return keys.toString().ifEmpty { null }
    }

    private fun whole(words: List<String>): String? =
        HebrewNumbers.parse(words.joinToString(" "))?.takeIf { it >= 0 && it % 1 == 0.0 }?.toLong()?.toString()

    companion object {
        /** Why a call was not made: what to press was not digits ([io.github.efrul.ozersheli.assist.Failures]). */
        const val BAD_DIGITS = "bad digits"

        /** Two pauses of the dialer, about two seconds each, that start when the call is answered. */
        private const val PAUSE = ",,"
    }
}

/** How a call goes out: right away ("חיוג ישיר") or through the dialer. Shared by `phone.dial` and `transit.dial`. */
internal object CallMode {
    /** An explicit `direct` arg wins; without one, the "חיוג ישיר" setting. */
    suspend fun direct(args: Map<String, Any?>, setting: suspend () -> Boolean): Boolean =
        Args.bool(args, "direct") ?: setting()

    fun allowed(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED

    /** What the assistant did, for `say`: "התקשרתי לאמא", "פתחתי חיוג לאמא". */
    fun action(direct: Boolean): String = if (direct) "התקשרתי" else "פתחתי חיוג"
}

/**
 * `contacts.find`: `query` (a name, nickname or family word such as "אמא"), optional `limit` → `found`, `name`,
 * `phone`, `phoneDigits`, `intl`, `count`, `matches`. With `require: true` (since 0.3) no match is a failure, so a
 * tool that only answers with the contact ("מה המספר של…") says its `he.fail`. Needs `READ_CONTACTS`.
 *
 * Since 0.5 (U7, docs/design/screens.md §18): `ambiguous` when several contacts fit the name as well
 * ([ContactsDirectory.ambiguous]), with `text` ("לאיזה נועם? נועם לוי, נועם כהן או נועם ומיכל?") and `items`, a row
 * for each (`name`, `kind`, `phone`, `dial`, the number as a row's own request says it, `detail` "נייד · 050-123-4567",
 * `request` "להתקשר לנועם לוי"). When the next
 * search, within [PICK_WINDOW_MINUTES], is one of them by its full name, it is remembered as that name's contact.
 * And `line` (`mobile`, `home` or `work`): that number of theirs ("תתקשרו לאמא בבית"). When the contact has none, `text`
 * says so and `items` are the numbers that there are, as when it is not clear who.
 * And `card`, the contact in one line ("יעל כהן: נייד 052-111-2222."), when it is clear who.
 *
 * It finds who to call with the phone locked too. So while the phone is [closed], the numbers that there are instead
 * are not said, only their kinds, as `contacts.number` waits for the phone to be unlocked.
 *
 * An automation ([Unattended]) has nobody to ask: where it would ask, it fails with [WHICH].
 */
class ContactsFind(private val contacts: ContactsDirectory, private val closed: suspend () -> Boolean = { false }) :
    Builtin {
    override val id = "contacts.find"
    override val permissions: Set<String> = setOf(Manifest.permission.READ_CONTACTS)

    /** The last "לאיזה…?": the name, the contacts it offered, and when. */
    private var asked: Triple<String, Set<Long>, LocalDateTime>? = null

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val query =
            Args.string(args, "query") ?: Args.string(args, "contact") ?: return BuiltinResult.fail("missing query")
        if (!contacts.canRead()) return BuiltinResult.fail("permission READ_CONTACTS")
        val line = PhoneLine.of(Args.string(args, "line"))
        val matches = contacts.find(query, Args.int(args, "limit")?.coerceIn(1, 20) ?: 5, line)
        // Nobody to ask in an automation: its run fails and says so, and does not go by in silence.
        val alone = currentCoroutineContext()[Unattended] != null
        if (matches.isEmpty() && line != null) {
            val others = contacts.numbers(query, all = false)
            if (others.isNotEmpty() && alone) return BuiltinResult.fail(WHICH)
            if (others.isNotEmpty()) return withoutLine(line, others, hidden = closed())
        }
        val best = matches.firstOrNull()?.phone
        if (best == null && Args.bool(args, "require") == true) return BuiltinResult.fail("no contact matches $query")
        val ambiguous = ContactsDirectory.ambiguous(matches)
        if (ambiguous && alone) return BuiltinResult.fail(WHICH)
        val shown = if (ambiguous) {
            matches.filter { it.score >= matches[0].score - AMBIGUOUS_RANGE }
                .distinctBy { it.phone.name to it.phone.international }
        } else {
            emptyList()
        }
        remember(query, best, ambiguous, shown, context.now)
        val sameNames = shown.groupingBy { it.phone.name }.eachCount()
        return BuiltinResult(
            data = mapOf(
                "found" to (best != null),
                "name" to best?.name,
                "phone" to best?.number,
                "phoneDigits" to best?.digits,
                "uri" to best?.let { ContentUris.withAppendedId(ContactsContract.Contacts.CONTENT_URI, it.contactId) }
                    ?.toString(),
                // An extension after a pause of the dialer ("03-5551234,,12") is no part of the number.
                "intl" to best?.let { it.copy(number = CallLines.main(it.number)).international },
                "count" to matches.size,
                "matches" to matches.map { mapOf("name" to it.phone.name, "phone" to it.phone.number) },
                "ambiguous" to ambiguous,
                "text" to if (ambiguous) question(query, shown) else null,
                // "מי זה אלון?" (U55): the contact in one line, when it is clear who.
                "card" to best?.takeIf { !ambiguous }?.let(::card),
                "items" to shown.map { match ->
                    val phone = match.phone
                    val number = CallLines.number(phone.number)
                    val dial = CallLines.dialed(phone.number)
                    // Two contacts by the same full name are told apart by their numbers.
                    val target = when {
                        (sameNames[phone.name] ?: 0) > 1 -> dial
                        line != null -> "${phone.name} ב${line.word}"
                        else -> phone.name
                    }
                    mapOf(
                        "name" to phone.name,
                        "kind" to phone.kind,
                        "phone" to number,
                        "dial" to dial,
                        "detail" to listOfNotNull(phone.kind, number).joinToString(" · "),
                        "request" to "להתקשר ${hebrewPrefix("ל", target)}",
                    )
                },
            ),
        )
    }

    /**
     * "לא מצאתי לנועם לוי מספר בבית. יש נייד 050-123-4567.", with a row for each of [others], the numbers there are.
     * With [hidden] only which there are, "יש נייד.", and no rows: a number is not said over the lock screen.
     */
    private fun withoutLine(line: PhoneLine, others: List<ContactPhone>, hidden: Boolean): BuiltinResult {
        val people = others.map { it.name }.distinct()
        val whom = people.singleOrNull()?.let { " ${hebrewPrefix("ל", it)}" }.orEmpty()
        val there = others.take(3).joinToString(", ") { phone ->
            val number = CallLines.number(phone.number).takeIf { !hidden }
            listOfNotNull(phone.name.takeIf { people.size > 1 }, phone.kind, number).joinToString(" ")
                .ifEmpty { "מספר אחר" }
        }
        return BuiltinResult(
            data = mapOf(
                "found" to true,
                "name" to others[0].name,
                "count" to others.size,
                "ambiguous" to true,
                "text" to "לא מצאתי$whom מספר ב${line.word}. יש $there.",
                "items" to if (hidden) {
                    emptyList()
                } else {
                    others.map { phone ->
                        val number = CallLines.number(phone.number)
                        val dial = CallLines.dialed(phone.number)
                        mapOf(
                            "name" to phone.name,
                            "kind" to phone.kind,
                            "phone" to number,
                            "dial" to dial,
                            "detail" to listOfNotNull(phone.kind, number).joinToString(" · "),
                            "request" to "להתקשר ${hebrewPrefix("ל", dial)}",
                        )
                    }
                },
            ),
        )
    }

    /** Asked now, or picked by its full name right after being asked: then [query]'s contact is remembered. */
    private fun remember(
        query: String,
        best: ContactPhone?,
        ambiguous: Boolean,
        shown: List<ContactMatch>,
        now: LocalDateTime,
    ) {
        if (ambiguous) {
            asked = Triple(query, shown.map { it.phone.contactId }.toSet(), now)
            return
        }
        val (name, offered, at) = asked ?: return
        if (best == null || now.isAfter(at.plusMinutes(PICK_WINDOW_MINUTES))) return
        val byFullName = ContactsDirectory.normalize(best.name) == ContactsDirectory.normalize(query)
        if (best.contactId in offered && byFullName) {
            contacts.pick(name, best.contactId)
            asked = null
        }
    }

    /** "יעל כהן: נייד 052-111-2222." */
    private fun card(phone: ContactPhone): String {
        val number = listOfNotNull(phone.kind, CallLines.number(phone.number)).joinToString(" ")
        return "${phone.name}: $number."
    }

    /**
     * "לאיזה נועם? נועם לוי או נועם כהן?". A name offered twice is told apart by where: "נועם לוי בנייד או נועם לוי
     * בבית", and when every one has the same name: "לאיזה נועם לוי? יש שני מספרים, בנייד ובבית."
     */
    private fun question(query: String, shown: List<ContactMatch>): String {
        val names = shown.map { it.phone.name }
        if (names.distinct().size == 1) {
            val wheres = shown.map { where(it.phone, shown) }
            return "לאיזה ${names[0]}? יש ${numbers(wheres.size)}, ${hebrewJoin(wheres)}."
        }
        val labels = shown.map { match ->
            val name = match.phone.name
            if (names.count { it == name } > 1) "$name ${where(match.phone, shown)}" else name
        }
        return "לאיזה ${query.trim()}? " + labels.dropLast(1).joinToString(", ") + " או " + labels.last() + "?"
    }

    /** "בנייד", or "במספר 052-111-2222" when its kind does not tell it from another number of the same name. */
    private fun where(phone: ContactPhone, shown: List<ContactMatch>): String {
        val kind = phone.kind?.takeIf { kind ->
            shown.count { it.phone.name == phone.name && it.phone.kind == kind } == 1
        }
        return hebrewPrefix("ב", kind ?: "מספר ${CallLines.number(phone.number)}")
    }

    private fun numbers(count: Int): String = when (count) {
        2 -> "שני מספרים"
        3 -> "שלושה מספרים"
        4 -> "ארבעה מספרים"
        5 -> "חמישה מספרים"
        else -> "$count מספרים"
    }

    companion object {
        /** Why an automation did not call or write: the name fits several contacts, or has no such number. */
        const val WHICH = "contacts.find: which one"

        private const val PICK_WINDOW_MINUTES = 10L

        /** Contacts this close to the best are offered with it. */
        private const val AMBIGUOUS_RANGE = 0.05
    }
}

/**
 * `contacts.address { query }` → `count`, `name`, `address` (when there is one), `items` and `text`: where the contact
 * that `query` names lives ("הכתובת של דני לוי: הרצל 10, חולון."), as their card says. With several addresses, `items`
 * has a row for each (`name`, `detail`, `request`, the way there). No address is a failure.
 */
class ContactsAddress(private val contacts: ContactsDirectory) : Builtin {
    override val id = "contacts.address"
    override val permissions: Set<String> = setOf(Manifest.permission.READ_CONTACTS)

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val query = Args.string(args, "query") ?: return BuiltinResult.fail("missing query")
        if (!contacts.canRead()) return BuiltinResult.fail("permission READ_CONTACTS")
        val found = contacts.addresses(query, near = true)
        val first = found.firstOrNull() ?: return BuiltinResult.fail("no address for $query")
        val only = first.takeIf { found.size == 1 }
        return BuiltinResult(
            data = mapOf(
                "count" to found.size,
                "name" to first.name,
                "address" to only?.address,
                "items" to if (only != null) {
                    emptyList()
                } else {
                    found.map {
                        mapOf(
                            "name" to it.address,
                            "detail" to listOfNotNull(it.name, it.kind).joinToString(" · "),
                            "request" to "לנווט ${hebrewPrefix("ל", it.address)}",
                        )
                    }
                },
                "text" to found.groupBy { it.contactId }.values.joinToString("\n") { of ->
                    val name = of.first().name
                    if (of.size == 1) {
                        "הכתובת של $name: ${of.first().address}."
                    } else {
                        "הכתובות של $name: " +
                            of.joinToString("; ") { listOfNotNull(it.kind, it.address).joinToString(" ") } +
                            "."
                    }
                },
            ),
        )
    }
}

/**
 * `contacts.mail { query, optional? }` → `count`, `name`, `mail`, `ambiguous`, `items` and `text`: the mail address of
 * the contact that `query` names ("המייל של דני לוי: dani@example.com."), and of one who has several, their main one is
 * `mail`. When several people fit the name as well it is `ambiguous`, there is no `mail`, and `items` has a row for each
 * (`name`, `detail`, `request`, a mail to them), with a `question`, "לאיזה רונית? רונית גל או רונית שמש?". With
 * `optional: true` no address is no failure: `count` is 0, and `note` says that there is none.
 */
class ContactsMail(private val contacts: ContactsDirectory) : Builtin {
    override val id = "contacts.mail"
    override val permissions: Set<String> = setOf(Manifest.permission.READ_CONTACTS)

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val query = Args.string(args, "query") ?: return BuiltinResult.fail("missing query")
        if (!contacts.canRead()) return BuiltinResult.fail("permission READ_CONTACTS")
        val people = contacts.mails(query).groupBy { it.contactId }.values
        if (people.isEmpty() && Args.bool(args, "optional") != true) return BuiltinResult.fail("no mail for $query")
        val meant = people.singleOrNull()?.first()
        return BuiltinResult(
            data = mapOf(
                "count" to people.sumOf { it.size },
                "name" to people.firstOrNull()?.first()?.name,
                "mail" to meant?.mail,
                "ambiguous" to (people.size > 1),
                "question" to people.takeIf { it.size > 1 }?.map { it.first().name }?.let { names ->
                    "לאיזה ${query.trim()}? ${names.dropLast(1).joinToString(", ")} או ${names.last()}?"
                },
                "note" to if (people.isEmpty()) "אין כתובת מייל של ${query.trim()} באנשי הקשר." else null,
                "items" to if (people.size < 2) {
                    emptyList()
                } else {
                    people.map { of ->
                        val name = of.first().name
                        mapOf(
                            "name" to name,
                            "detail" to of.joinToString(" · ") { it.mail },
                            "request" to "לכתוב מייל ${hebrewPrefix("ל", name)}",
                        )
                    }
                },
                "text" to people.joinToString("\n") { of ->
                    val mails = of.joinToString("; ") { mail ->
                        listOfNotNull(mail.kind.takeIf { of.size > 1 }, mail.mail).joinToString(" ")
                    }
                    "המייל של ${of.first().name}: $mails."
                }.ifEmpty { null },
            ),
        )
    }
}

/**
 * `contacts.whatsapp { number, video? }` → `uri` and `type`, the row that WhatsApp keeps in the contacts to call the
 * number, for an intent that opens it. A number that is not in WhatsApp, or not in the contacts, is a failure.
 */
class ContactsWhatsApp(private val contacts: ContactsDirectory) : Builtin {
    override val id = "contacts.whatsapp"
    override val permissions: Set<String> = setOf(Manifest.permission.READ_CONTACTS)

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val number = Args.string(args, "number") ?: return BuiltinResult.fail("missing number")
        if (!contacts.canRead()) return BuiltinResult.fail("permission READ_CONTACTS")
        val video = Args.bool(args, "video") == true
        val call = contacts.whatsappCall(number, video) ?: return BuiltinResult.fail("the number is not in WhatsApp")
        return BuiltinResult(
            data = mapOf(
                "uri" to ContentUris.withAppendedId(ContactsContract.Data.CONTENT_URI, call.id).toString(),
                "type" to if (video) ContactsDirectory.WHATSAPP_VIDEO else ContactsDirectory.WHATSAPP_VOICE,
            ),
        )
    }
}

/**
 * `contacts.who { number }` → `found`, `name`, `number` (in groups) and `text`: whose number it is in the contacts
 * ("050-123-4567 הוא המספר של דני לוי (נייד)."), or that it is not there.
 */
class ContactsWho(private val contacts: ContactsDirectory) : Builtin {
    override val id = "contacts.who"
    override val permissions: Set<String> = setOf(Manifest.permission.READ_CONTACTS)

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val number = Args.string(args, "number") ?: return BuiltinResult.fail("missing number")
        if (!contacts.canRead()) return BuiltinResult.fail("permission READ_CONTACTS")
        val whose = contacts.whose(number)
        val shown = CallLines.number(number)
        return BuiltinResult(
            data = mapOf(
                "found" to (whose != null),
                "name" to whose?.name,
                "number" to shown,
                "text" to if (whose == null) {
                    "$shown לא שמור באנשי הקשר."
                } else {
                    "$shown הוא המספר של ${whose.name}${whose.kind?.let { " ($it)" }.orEmpty()}."
                },
            ),
        )
    }
}

/**
 * `contacts.numbers { query, all? }` → `count`, `name`, `items` and `text`: every number of the contact that `query` names
 * ("המספר של אמא: 050-123-4567.", or "המספרים של נועם לוי: נייד …, בית …."), and of each when several fit it as well.
 * With `all`, of everyone with that name in theirs. `items` (`name`, `detail`, `request`), a row for each number, only
 * when there are several. No match is a failure, so the tool says its `he.fail`.
 */
class ContactsNumbers(private val contacts: ContactsDirectory) : Builtin {
    override val id = "contacts.numbers"
    override val permissions: Set<String> = setOf(Manifest.permission.READ_CONTACTS)

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val query = Args.string(args, "query") ?: return BuiltinResult.fail("missing query")
        if (!contacts.canRead()) return BuiltinResult.fail("permission READ_CONTACTS")
        val phones = contacts.numbers(query, all = Args.bool(args, "all") == true)
        val first = phones.firstOrNull() ?: return BuiltinResult.fail("no contact matches $query")
        val people = phones.groupBy { it.contactId }.values
        val text = when {
            phones.size == 1 -> "המספר של ${first.name}: ${CallLines.number(first.number)}."

            people.size == 1 -> "המספרים של ${first.name}: ${phones.joinToString(", ", transform = ::said)}."

            else -> people.joinToString("\n") { of ->
                "${of.first().name}: ${of.joinToString(", ", transform = ::said)}."
            }
        }
        // A name that is on several rows does not tell which of them to call.
        val byName = phones.groupingBy { it.name }.eachCount()
        val rows = if (phones.size == 1) emptyList() else phones
        return BuiltinResult(
            data = mapOf(
                "count" to phones.size,
                "name" to first.name,
                "items" to rows.map { phone ->
                    val number = CallLines.number(phone.number)
                    val whom = if (byName.getValue(phone.name) > 1) CallLines.dialed(phone.number) else phone.name
                    mapOf(
                        "name" to phone.name,
                        "detail" to listOfNotNull(phone.kind, number).joinToString(" · "),
                        "request" to "להתקשר ${hebrewPrefix("ל", whom)}",
                    )
                },
                "text" to text,
            ),
        )
    }

    private fun said(phone: ContactPhone): String =
        listOfNotNull(phone.kind, CallLines.number(phone.number)).joinToString(" ")
}

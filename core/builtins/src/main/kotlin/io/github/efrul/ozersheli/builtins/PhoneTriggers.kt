package io.github.efrul.ozersheli.builtins

import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult

/*
 * Triggers of the phone in use and of people (docs/platform/automation.md §3): the phone is unlocked, an app comes to
 * the front, a notification or a message comes, a call, and the phone starting up. They answer what to watch as the
 * device triggers do (`DeviceTriggers.kt`), and [PhoneEvents] tells whether an event is the one a trigger waits for.
 */

/** What the triggers of this file watch, the `state` of each, and when an event is theirs. */
object PhoneEvents {
    /** The screen: `state` is [UNLOCKED], [ON] or [OFF]. */
    const val SCREEN = "screen"

    /** An app: `app` (its package) and `state`, [OPENED] or [CLOSED]. */
    const val APP = "app"

    /** A notification of another app came: `app`, `label`, `from`, `chat`, `message`, and `kind` ([MESSAGE]). */
    const val NOTIFICATION = "notification"

    /**
     * A phone call: `state` ([RINGING] and the rest), `number`, and `from`, the contact's name; `unsure` when it could
     * not be told whether it is a contact's.
     */
    const val CALL = "call"

    /** The phone finished starting up. */
    const val BOOT = "boot"

    /** An NFC tag was tapped with the phone: `tag`, its name. */
    const val NFC = "nfc"

    /** A mode of the phone changed: `state` is what it is now, one of the keys of [MODES]. */
    const val MODE = "mode"

    /** Music, a video or a podcast: `state` is [STARTED] or [STOPPED]. */
    const val MUSIC = "music"

    /** The apps on the phone: `state` is [INSTALLED] or [REMOVED], `app` (its package) and `label`, when it is known. */
    const val INSTALLS = "installs"

    /** The modes that `trigger.mode` waits for, and how the card says each. */
    val MODES: Map<String, String> = linkedMapOf(
        "airplane_on" to "כשמצב טיסה נדלק",
        "airplane_off" to "כשמצב טיסה נכבה",
        "saver_on" to "כשחיסכון בסוללה נדלק",
        "saver_off" to "כשחיסכון בסוללה נכבה",
        "silent" to "כשהטלפון עובר למצב שקט",
        "vibrate" to "כשהטלפון עובר לרטט",
        "normal" to "כשהטלפון חוזר לצלצל",
    )

    /** The mode that ends each of [MODES] that has an end. */
    internal val MODE_ENDS: Map<String, String> = mapOf(
        "airplane_on" to "airplane_off",
        "saver_on" to "saver_off",
    )

    const val UNLOCKED = "unlocked"
    const val ON = "on"
    const val OFF = "off"
    const val OPENED = "opened"
    const val CLOSED = "closed"
    const val STARTED = "started"
    const val STOPPED = "stopped"
    const val INSTALLED = "installed"
    const val REMOVED = "removed"

    /** A notification with words that somebody wrote, and not a notice of an app. */
    const val MESSAGE = "message"

    /** The phone rings. */
    const val RINGING = "ringing"

    /** A call that rang was answered. */
    const val ANSWERED = "answered"

    /** A call ended after it was spoken in. */
    const val ENDED = "ended"

    /** The phone stopped ringing, and nobody answered. */
    const val MISSED = "missed"

    /** A call was made from this phone. */
    const val OUTGOING = "outgoing"

    /** `who` of `trigger.call` for a number that is not among the contacts. */
    const val STRANGER = "unknown"

    /** Notification access, a special access and no runtime permission, by the name the app asks for it with. */
    const val NOTIFICATION_ACCESS = "android.permission.BIND_NOTIFICATION_LISTENER_SERVICE"

    /** Usage access, a special access: which app is in front. */
    const val USAGE_ACCESS = "android.permission.PACKAGE_USAGE_STATS"
    const val PHONE_STATE = "android.permission.READ_PHONE_STATE"
    const val CALL_LOG = "android.permission.READ_CALL_LOG"
    const val CONTACTS = "android.permission.READ_CONTACTS"

    /** The watches of this object. */
    val WATCHES: Set<String> = setOf(SCREEN, APP, NOTIFICATION, CALL, BOOT, NFC, MODE, MUSIC, INSTALLS)

    /**
     * Whether [event] is the one that a trigger armed with [armed] waits for, both of the same `watch`, one of
     * [WATCHES].
     */
    internal fun matches(armed: Map<String, Any?>, event: Map<String, Any?>): Boolean = when (text(armed, "watch")) {
        BOOT -> true

        MODE, MUSIC, INSTALLS -> text(event, "state") == text(armed, "state")

        NFC -> text(armed, "tag")?.let { isTag(it, text(event, "tag")) } ?: true

        SCREEN -> text(event, "state") == (text(armed, "state") ?: UNLOCKED)

        APP -> text(event, "app") != null && text(event, "app") == text(armed, "app") &&
            text(event, "state") == (text(armed, "state") ?: OPENED)

        CALL -> text(event, "state") == (text(armed, "state") ?: RINGING) && isCaller(armed, event)

        NOTIFICATION -> isNotification(armed, event)

        else -> false
    }

    /** Whether the tag that is called [name] is the one that an automation calls [said]: "המטבח" is "מטבח" too. */
    fun isTag(said: String, name: String?): Boolean = name != null && tag(said) == tag(name)

    private fun tag(name: String) = People.fold(name).let { if (it.length > 2) it.removePrefix("ה") else it }

    private fun isCaller(armed: Map<String, Any?>, event: Map<String, Any?>): Boolean {
        val name = text(event, "from")
        // Somebody who could not be looked up may be a contact.
        if (text(armed, "who") == STRANGER) return name == null && text(event, "unsure") != "true"
        val number = text(armed, "number")
        val from = text(armed, "from")
        if (number == null && from == null) return true
        return (number != null && sameNumber(number, text(event, "number"))) ||
            (from != null && name != null && People.isCalled(name, from))
    }

    private fun isNotification(armed: Map<String, Any?>, event: Map<String, Any?>): Boolean {
        if (text(armed, "kind") == MESSAGE && text(event, "kind") != MESSAGE) return false
        val app = text(armed, "app")
        if (app != null && app != text(event, "app")) return false
        val from = text(armed, "from")
        if (from != null &&
            listOfNotNull(text(event, "from"), text(event, "chat")).none { People.isCalled(it, from) }
        ) {
            return false
        }
        val words = text(armed, "words") ?: return true
        val said = listOfNotNull(text(event, "from"), text(event, "message")).joinToString(" ")
        return People.has(said, words)
    }

    /** Two ways to write one number: "+972-50-123-4567" and "0501234567" end alike. */
    private fun sameNumber(a: String, b: String?): Boolean {
        val one = a.filter(Char::isDigit)
        val other = b.orEmpty().filter(Char::isDigit)
        if (one.isEmpty() || other.isEmpty()) return false
        if (minOf(one.length, other.length) < NUMBER_END) return one == other
        return one.takeLast(NUMBER_END) == other.takeLast(NUMBER_END)
    }

    private const val NUMBER_END = 8

    private fun text(values: Map<String, Any?>, key: String): String? =
        values[key]?.toString()?.trim()?.ifEmpty { null }
}

/** An app of the phone: its package, and the name its icon has. */
data class PhoneApp(val packageName: String, val label: String)

/** The apps of the phone, by the name a request says or by package. */
fun interface PhoneApps {
    suspend fun find(name: String): PhoneApp?

    companion object {
        /** Every name is an app: for `ozer`, where a trigger only says itself. */
        val ANY: PhoneApps = PhoneApps { PhoneApp(it, it) }
    }
}

/** Names of people, as a request says them and as a phone shows them. */
internal object People {
    /** One person by several names: "אמא" is also "אימא" and "Mom", and not "אמי", which is a first name too. */
    private val SAME = listOf(
        setOf("אמא", "אימא", "mom", "mum", "mother", "ima"),
        setOf("אבא", "dad", "father", "aba", "abba"),
        setOf("סבתא", "savta", "grandma"),
        setOf("סבא", "saba", "grandpa"),
    )

    /** Letters and digits in lower case with single spaces: a heart after a name, or a dash in it, says nothing. */
    fun fold(text: String): String = buildString {
        for (c in text.lowercase()) {
            when {
                c.isLetterOrDigit() -> append(c)

                // "ד״ר", "ג'ורג'": the mark is inside a word. Vowel points too.
                c in "'\"׳״" || Character.getType(c) == Character.NON_SPACING_MARK.toInt() -> Unit

                else -> append(' ')
            }
        }
    }.trim().replace(Regex(" +"), " ")

    /** Whether [text] has [words] in it, however they are written; a sign alone ("❤️") is looked for as it is. */
    fun has(text: String, words: String): Boolean =
        fold(words).let { if (it.isEmpty()) words in text else it in fold(text) }

    /** Whether somebody shown as [shown] ("אמא ❤️", "דני כהן") is the one who was called [said] ("אמא", "דני"). */
    fun isCalled(shown: String, said: String): Boolean {
        val name = " ${fold(shown)} "
        val asked = fold(said).removeSuffix(" שלי")
        if (asked.isEmpty()) return false
        // "אבא של יונתן" is neither one's own father nor Yonatan: only all of these words are that person.
        if (SAME.any { same -> same.any { " $it של " in name } }) return " של " in asked && " $asked " in name
        val names = SAME.firstOrNull { asked in it } ?: setOf(asked)
        return names.any { " $it " in name }
    }
}

/**
 * `trigger.screen { state }`: when the phone is unlocked (`unlocked`, the default), or its screen turns on (`on`) or
 * off (`off`). Answers `watch: screen`, `state` and `text` ("כשפותחים את הטלפון").
 */
class TriggerScreen : Builtin {
    override val id: String = "trigger.screen"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult = guarded {
        val state = PhoneArgs.oneOf(args, "state", PhoneEvents.UNLOCKED, TEXT.keys)
        val end = DeviceArgs.TriggerEnd(PhoneEvents.OFF, TEXT.getValue(PhoneEvents.OFF))
            .takeIf { state != PhoneEvents.OFF }
        DeviceArgs.answer(PhoneEvents.SCREEN, TEXT.getValue(state), mapOf("state" to state), end = end)
    }

    private companion object {
        val TEXT = linkedMapOf(
            PhoneEvents.UNLOCKED to "כשפותחים את הטלפון",
            PhoneEvents.ON to "כשהמסך נדלק",
            PhoneEvents.OFF to "כשהמסך נכבה",
        )
    }
}

/**
 * `trigger.app { app, state }`: when `app` (its name or its package) comes to the front (`opened`, the default), or goes
 * from it (`closed`). Fails with `app not found` when [apps] has none by that name. Answers `watch: app`, `app`, `label`, `state`, `text`
 * ("כשפותחים את וייז") and `permissions`: usage access, which tells which app is in front.
 */
class TriggerApp(private val apps: PhoneApps) : Builtin {
    override val id: String = "trigger.app"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult = guarded {
        val app = apps.find(Args.requireText(args, "app")) ?: throw ArgumentException("app not found")
        val name = app.label
        val state = PhoneArgs.oneOf(args, "state", PhoneEvents.OPENED, setOf(PhoneEvents.OPENED, PhoneEvents.CLOSED))
        val closed = "כשיוצאים ${PhoneArgs.prefixed('מ', name)}"
        val opened = state == PhoneEvents.OPENED
        DeviceArgs.answer(
            PhoneEvents.APP,
            if (opened) "כשפותחים את $name" else closed,
            mapOf("app" to app.packageName, "label" to name, "state" to state),
            listOf(PhoneEvents.USAGE_ACCESS),
            DeviceArgs.TriggerEnd(PhoneEvents.CLOSED, closed).takeIf { opened },
        )
    }
}

/**
 * `trigger.notification { kind, from, app, words }`: when another app shows a new notification. `kind: message`
 * keeps to messages that somebody wrote; `from` to a person or a group, by the name the notification shows; `app` (a
 * name or a package, `app not found` without one in [apps]) to one app, and `words` to a notification that says them. Answers
 * `watch: notification`, these, `text` ("כשמגיעה הודעה מאמא"), `permissions` (notification access) and `cooldown`: a
 * second message a moment after the first one is another event.
 *
 * The steps read `{trigger.from}`, `{trigger.message}` and `{trigger.label}` (the app's name) of the event.
 */
class TriggerNotification(private val apps: PhoneApps) : Builtin {
    override val id: String = "trigger.notification"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult = guarded {
        val kind = Args.text(args, "kind")?.lowercase()
        if (kind != null && kind != PhoneEvents.MESSAGE) {
            throw ArgumentException("'kind' is ${PhoneEvents.MESSAGE}, not '$kind'")
        }
        val from = Args.text(args, "from")
        val app = Args.text(args, "app")?.let { apps.find(it) ?: throw ArgumentException("app not found") }
        val words = Args.text(args, "words")
        val text = buildString {
            append(if (kind != null || from != null) "כשמגיעה הודעה" else "כשמגיעה התראה")
            if (from != null) append(" ${PhoneArgs.prefixed('מ', from)}")
            if (app != null) append(" ${PhoneArgs.prefixed(if (from == null) 'מ' else 'ב', app.label)}")
            if (words != null) append(" עם המילים \"$words\"")
        }
        val values = mapOf(
            "kind" to kind,
            "from" to from,
            "app" to app?.packageName,
            "words" to words,
            "cooldown" to COOLDOWN,
        )
        DeviceArgs.answer(PhoneEvents.NOTIFICATION, text, values, listOf(PhoneEvents.NOTIFICATION_ACCESS))
    }

    private companion object {
        /** Apps show one message again within a moment, when its picture arrives or its chat gets a name. */
        const val COOLDOWN = "PT2S"
    }
}

/**
 * `trigger.call { state, from, number, who }`: when the phone rings (`ringing`, the default), or a call is answered
 * (`answered`), ends (`ended`), was not answered (`missed`) or is made (`outgoing`). `from` and `number` keep to one
 * person, by name or by number, and `who: unknown` to numbers that are not among the contacts. Answers `watch: call`,
 * these, `text` ("כשיש שיחה נכנסת מאמא", which has no gender) and `permissions`: the state of the
 * phone, and with a person the call log, which tells the number, and the contacts, which tell its name.
 */
class TriggerCall : Builtin {
    override val id: String = "trigger.call"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult = guarded {
        val state = PhoneArgs.oneOf(args, "state", PhoneEvents.RINGING, TEXT.keys)
        val who = Args.text(args, "who")?.lowercase()
        if (who != null && who != PhoneEvents.STRANGER) {
            throw ArgumentException("'who' is ${PhoneEvents.STRANGER}, not '$who'")
        }
        val from = Args.text(args, "from")
        val number = Args.text(args, "number")
        fun said(state: String): String {
            val (words, link) = TEXT.getValue(state)
            val person = if (who != null) "מספר לא מוכר" else from ?: number ?: return words
            return "$words " + if (link.length == 1) PhoneArgs.prefixed(link.single(), person) else "$link $person"
        }
        val named = who != null || from != null || number != null
        val permissions = listOf(PhoneEvents.PHONE_STATE) +
            if (named) listOf(PhoneEvents.CALL_LOG, PhoneEvents.CONTACTS) else emptyList()
        DeviceArgs.answer(
            PhoneEvents.CALL,
            said(state),
            mapOf("state" to state, "from" to from, "number" to number, "who" to who),
            permissions,
            DeviceArgs.TriggerEnd(PhoneEvents.ENDED, said(PhoneEvents.ENDED))
                .takeIf { state == PhoneEvents.ANSWERED || state == PhoneEvents.OUTGOING },
        )
    }

    private companion object {
        /** How each state is said, and what links it to a person: "שיחה נכנסת מ…", "שיחה עם…". */
        val TEXT = linkedMapOf(
            PhoneEvents.RINGING to ("כשיש שיחה נכנסת" to "מ"),
            PhoneEvents.ANSWERED to ("כשעונים לשיחה" to "מ"),
            PhoneEvents.ENDED to ("כשמסתיימת שיחה" to "עם"),
            PhoneEvents.MISSED to ("כשיש שיחה שלא נענתה" to "מ"),
            PhoneEvents.OUTGOING to ("כשמתקשרים" to "ל"),
        )
    }
}

/** `trigger.boot`: when the phone has started up, after a restart or when it was off. Answers `watch: boot`, `text`. */
class TriggerBoot : Builtin {
    override val id: String = "trigger.boot"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult =
        DeviceArgs.answer(PhoneEvents.BOOT, "כשהטלפון נדלק אחרי שהיה כבוי")
}

/**
 * `trigger.nfc { tag }`: an NFC tag, a sticker of a shekel or two, is tapped with the phone; [present] says whether the
 * phone has NFC. `tag` is what the user calls it ("המטבח"), and the app learns which tag that is the first time an
 * unknown one is tapped; without it, any tag. Answers what to watch: `watch: nfc`.
 */
class TriggerNfc(private val present: () -> Boolean = { true }) : Builtin {
    override val id: String = "trigger.nfc"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        if (!present()) return BuiltinResult.fail("no NFC")
        val tag = Args.text(args, "tag")
        val text = "כשמצמידים את הטלפון לתג" + tag?.let { " \"$it\"" }.orEmpty()
        return DeviceArgs.answer(PhoneEvents.NFC, text, mapOf("tag" to tag))
    }
}

/**
 * `trigger.mode { state }`: the phone goes into a mode or out of it ([PhoneEvents.MODES]: `airplane_on`, `saver_off`,
 * `silent`…). Answers what to watch: `watch: mode`, `state`, `text` ("כשמצב טיסה נדלק"), and the `end` of one
 * that goes on until another.
 */
class TriggerMode : Builtin {
    override val id: String = "trigger.mode"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult = guarded {
        val state = Args.requireText(args, "state").lowercase()
        val text = PhoneEvents.MODES[state]
            ?: throw ArgumentException("'state' is ${PhoneEvents.MODES.keys.joinToString(", ")}, not '$state'")
        val end = PhoneEvents.MODE_ENDS[state]?.let { DeviceArgs.TriggerEnd(it, PhoneEvents.MODES.getValue(it)) }
        DeviceArgs.answer(PhoneEvents.MODE, text, mapOf("state" to state), end = end)
    }
}

/**
 * `trigger.music { state }`: music, a video or a podcast begins on the phone (`started`, the default) or stops
 * (`stopped`), in any app. Answers what to watch: `watch: music`, `state`, `text` ("כשמתחילה להתנגן מוזיקה") and, for the
 * beginning, `end`: when it stops.
 */
class TriggerMusic : Builtin {
    override val id: String = "trigger.music"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult = guarded {
        val states = listOf(PhoneEvents.STARTED, PhoneEvents.STOPPED)
        val state = PhoneArgs.oneOf(args, "state", PhoneEvents.STARTED, states)
        val started = state == PhoneEvents.STARTED
        val stops = "כשהמוזיקה נעצרת"
        DeviceArgs.answer(
            PhoneEvents.MUSIC,
            if (started) "כשמתחילה להתנגן מוזיקה" else stops,
            mapOf("state" to state),
            end = DeviceArgs.TriggerEnd(PhoneEvents.STOPPED, stops).takeIf { started },
        )
    }
}

/**
 * `trigger.installs { state }`: an app is installed (`installed`, the default) or removed (`removed`); an update is
 * neither. Answers what to watch: `watch: installs`, `state`, `text` ("כשמותקנת אפליקציה").
 */
class TriggerInstalls : Builtin {
    override val id: String = "trigger.installs"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult = guarded {
        val states = listOf(PhoneEvents.INSTALLED, PhoneEvents.REMOVED)
        val state = PhoneArgs.oneOf(args, "state", PhoneEvents.INSTALLED, states)
        val text = if (state == PhoneEvents.INSTALLED) "כשמותקנת אפליקציה" else "כשמוסרת אפליקציה"
        DeviceArgs.answer(PhoneEvents.INSTALLS, text, mapOf("state" to state))
    }
}

internal object PhoneArgs {
    fun oneOf(args: Map<String, Any?>, name: String, default: String, allowed: Collection<String>): String {
        val value = Args.text(args, name)?.lowercase() ?: return default
        if (value !in allowed) throw ArgumentException("'$name' is ${allowed.joinToString(", ")}, not '$value'")
        return value
    }

    /** "מאמא", "מ-JBL": [letters] go on a Hebrew name, and before any other one with a hyphen. */
    fun prefixed(letters: String, name: String): String =
        if (name.firstOrNull()?.let { it in 'א'..'ת' } == true) "$letters$name" else "$letters-$name"

    fun prefixed(letter: Char, name: String): String = prefixed(letter.toString(), name)
}

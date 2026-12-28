package io.github.efrul.ozersheli.assist

import android.Manifest
import android.annotation.SuppressLint
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.designsystem.component.ChipItem
import io.github.efrul.ozersheli.designsystem.component.ResultTone
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.engine.FollowUp
import io.github.efrul.ozersheli.engine.PrivacyGate
import io.github.efrul.ozersheli.engine.Response
import io.github.efrul.ozersheli.engine.ResultCard
import io.github.efrul.ozersheli.engine.ResultRow
import io.github.efrul.ozersheli.engine.Suggestion
import io.github.efrul.ozersheli.platform.AndroidNotifications
import io.github.efrul.ozersheli.platform.MediaAccess
import io.github.efrul.ozersheli.platform.MissingAccess
import io.github.efrul.ozersheli.platform.PhoneSongs
import io.github.efrul.ozersheli.stt.SpeechError

/**
 * Buttons on a result card. The host handles the ones that leave the card (open, settings) and the ones that ask for a
 * permission: the microphone, and the [permission] a failed request needed, after which the request runs again.
 */
enum class ResultAction(
    @StringRes val label: Int,
    @DrawableRes val icon: Int,
    val primary: Boolean = false,
    /** Undo and cancel are drawn outlined, as a way back; the others tonal or filled (the design review, D7). */
    val back: Boolean = false,
    /** The runtime permission the button asks for, when a request failed without it ([MissingAccess]). */
    val permission: String? = null,
) {
    UNDO(R.string.action_undo, OzerIcons.Undo, back = true),
    EDIT(R.string.action_edit, OzerIcons.Edit),

    /** The automation that waits to be saved, in the editor (docs/design/screens.md §7, "מהקול"). */
    EDIT_AUTOMATION(R.string.action_edit, OzerIcons.Edit),
    OPEN(R.string.action_open, OzerIcons.OpenInNew),
    CANCEL(R.string.action_cancel, OzerIcons.Close, back = true),
    CONFIRM(R.string.action_confirm, OzerIcons.Check, primary = true),

    /** [CONFIRM] in the words of what it will do, for what cannot be taken back ([confirming]). */
    SEND(R.string.action_send, OzerIcons.Send, primary = true),
    DELETE(R.string.action_delete, OzerIcons.Delete, primary = true),
    RETRY(R.string.action_retry, OzerIcons.Restart),
    TYPE_INSTEAD(R.string.action_type_instead, OzerIcons.Keyboard),
    LISTEN_AGAIN(R.string.action_listen_again, OzerIcons.Mic, primary = true),
    SPEECH_SETTINGS(R.string.action_speech_settings, OzerIcons.Settings),

    /** An automation of a place that was not saved ([Failures.isUnknownPlace]): the settings of the places. */
    PLACES(R.string.action_places, OzerIcons.Place, primary = true),
    GRANT_MIC(R.string.action_grant_mic, OzerIcons.Mic, primary = true),
    GRANT_CONTACTS(
        R.string.action_grant_contacts,
        OzerIcons.Person,
        primary = true,
        permission = Manifest.permission.READ_CONTACTS,
    ),
    GRANT_CALENDAR(
        R.string.action_grant_calendar,
        OzerIcons.Event,
        primary = true,
        permission = Manifest.permission.READ_CALENDAR,
    ),
    GRANT_CALL_LOG(
        R.string.action_grant_call_log,
        OzerIcons.Call,
        primary = true,
        permission = Manifest.permission.READ_CALL_LOG,
    ),
    GRANT_LOCATION(
        R.string.action_grant_location,
        OzerIcons.Navigation,
        primary = true,
        permission = Manifest.permission.ACCESS_FINE_LOCATION,
    ),
    GRANT_PHONE(
        R.string.action_grant_phone,
        OzerIcons.Call,
        primary = true,
        permission = Manifest.permission.CALL_PHONE,
    ),

    /** "לסיים את השיחה". In the same group of permissions as [GRANT_PHONE]: with it Android asks nothing more. */
    GRANT_END_CALL(
        R.string.action_grant_end_call,
        OzerIcons.Call,
        primary = true,
        permission = Manifest.permission.ANSWER_PHONE_CALLS,
    ),

    /** Automations that wait for a call ("כשאמא מתקשרת"). */
    GRANT_PHONE_STATE(
        R.string.action_grant_phone_state,
        OzerIcons.Call,
        primary = true,
        permission = Manifest.permission.READ_PHONE_STATE,
    ),

    /**
     * Automations and conditions that see Bluetooth devices ("כשאני נכנס לאוטו"), from Android 12. Before it the
     * permission is only a name, and nothing asks for it ([io.github.efrul.ozersheli.platform.CapabilityChecker]).
     */
    @SuppressLint("InlinedApi")
    GRANT_BLUETOOTH(
        R.string.action_grant_bluetooth,
        OzerIcons.Bluetooth,
        primary = true,
        permission = Manifest.permission.BLUETOOTH_CONNECT,
    ),

    /**
     * The sound files of the phone, for a player that shows nobody what it has ([PhoneSongs]) and for its recordings.
     * Until Android 12 it is all the files, the photos too.
     */
    GRANT_MUSIC(R.string.action_grant_files, OzerIcons.Music, primary = true, permission = PhoneSongs.ACCESS),

    /** The photos and the videos of the phone, for the newest one ([MediaAccess]). */
    GRANT_PHOTOS(R.string.action_grant_photos, OzerIcons.Camera, primary = true, permission = MediaAccess.PHOTOS),
    GRANT_VIDEOS(R.string.action_grant_videos, OzerIcons.Camera, primary = true, permission = MediaAccess.VIDEOS),

    /**
     * The name of a Wi-Fi network in the background, after precise location. From Android 11 the request opens the
     * app's location page in the settings ("לאפשר כל הזמן") instead of a dialog. Before Android 10 location is enough,
     * and nothing asks for it.
     */
    @SuppressLint("InlinedApi")
    GRANT_BACKGROUND_LOCATION(
        R.string.action_grant_background_location,
        OzerIcons.Navigation,
        primary = true,
        permission = Manifest.permission.ACCESS_BACKGROUND_LOCATION,
    ),

    /** Notification access is a special access: the button opens its system screen, and nothing is asked here. */
    NOTIFICATION_ACCESS(
        R.string.action_grant_notifications,
        OzerIcons.Settings,
        primary = true,
        permission = AndroidNotifications.ACCESS,
    ),

    /** Which app is in front ("כשאני פותח את וייז"): a special access too. */
    USAGE_ACCESS(
        R.string.action_grant_usage,
        OzerIcons.Settings,
        primary = true,
        permission = Manifest.permission.PACKAGE_USAGE_STATS,
    ),

    /** The request waits for the phone to be unlocked ([PrivacyGate.LOCKED]), and runs once it is. */
    UNLOCK(R.string.action_unlock, OzerIcons.LockOpen, primary = true),

    /** Back to the card a row was tapped on, in the same sheet (docs/design/screens.md §18). */
    BACK(R.string.nav_back, OzerIcons.Back, back = true),
    HELP(R.string.action_help, OzerIcons.Help),
    ;

    companion object {
        private val SENDS = setOf("sms.compose", "sms.send", "map.send", "notifications.reply")
        private val DELETES = setOf("notes.delete", "automations.delete", "minyan.remove", "lists.delete")

        /** The button that lets the tool [toolId] go on, saying what will happen when that is known. */
        fun confirming(toolId: String?): ResultAction = when (toolId) {
            in SENDS -> SEND
            in DELETES -> DELETE
            else -> CONFIRM
        }

        /** The button that asks for [permission], when the app asks for it at all. */
        fun granting(permission: String?): ResultAction? =
            permission?.let { p -> entries.firstOrNull { it.permission == p } }

        /**
         * What to ask the system for, for [permission]: precise location comes with approximate, as Android 12 and later
         * require (the user may still choose approximate).
         */
        fun request(permission: String): Array<String> = if (permission == Manifest.permission.ACCESS_FINE_LOCATION) {
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        } else {
            arrayOf(permission)
        }
    }
}

/**
 * A message before it goes out: who gets it is small, over what it says, which is what has to be read first
 * (docs/design/screens.md §3).
 */
data class Outgoing(val to: String, val text: String) {
    companion object {
        /** From what was said for the params of a tool that sends ([ResultCard.data]); null for any other tool. */
        fun of(card: ResultCard?): Outgoing? {
            if (ResultAction.confirming(card?.toolId) != ResultAction.SEND) return null
            val said = card?.data.orEmpty()
            val to = (said["contact"] ?: said["from"] ?: said["number"]) as? String ?: return null
            val text = said["text"] as? String ?: return null
            return Outgoing(to, text)
        }
    }
}

/** An answer as the sheet draws it ([AnswerSheet]; ADR-0010: cards, not chat bubbles). */
@Immutable
data class ResultUi(
    val tone: ResultTone,
    val title: String? = null,
    @StringRes val titleRes: Int? = null,
    val body: String? = null,
    /** The rest of an answer of several parts, one part a line ([AnswerParts]): the title is its first part. */
    val lines: List<String> = emptyList(),
    /** Something was done, and not only answered: the sheet says so with a check. */
    val done: Boolean = false,
    /** A message that waits to be sent, in place of the title. */
    val outgoing: Outgoing? = null,
    /** "Did you mean" choices. */
    val options: List<Suggestion> = emptyList(),
    /** The answer's items, one a row, in place of [lines] (docs/design/screens.md §18). */
    val rows: List<ResultRow> = emptyList(),
    /** The ways of a trip by bus or train, in place of the words and the rows. */
    val trips: TripAnswer? = null,
    /** The departures at a stop, in place of the words and the rows. */
    val stop: StopAnswer? = null,
    /** What there is on a day or on several, in place of the words and the rows. */
    val agenda: AgendaAnswer? = null,
    /** What the answer asks at its end, under its words and its rows: "לחייג לאחת מהן?" (pack-format.md §5.11). */
    val question: String? = null,
    /** Ready answers for a question ("07:00", "08:00", "אחר…"). */
    val chips: List<ChipItem> = emptyList(),
    val actions: List<ResultAction> = emptyList(),
    /** Confirmation token for [ResultAction.CONFIRM]. */
    val token: String? = null,
    val toolId: String? = null,
    /** Where what was done lives in the app: what "פתח" opens. */
    val place: AnswerPlace? = null,
    /** Simple actions close the overlay by themselves after a few seconds (docs/design/screens.md §3). */
    val autoClose: Boolean = false,
    /** The engine asked a question; the next request answers it. */
    val awaitingAnswer: Boolean = false,
    /** The request can be opened in the keyboard, to be fixed and sent again (the design review, D22). */
    val editable: Boolean = false,
    /** Something was done before the rest failed: all of it is not simply done again. */
    val partly: Boolean = false,
) {
    /**
     * The assistant asked something that can be answered by voice: a question, a confirmation ("כן"), or a choice
     * ("השני"). Such a card stays on screen while the answer is listened to (the use review, U10).
     */
    val asks: Boolean get() = awaitingAnswer || token != null || options.isNotEmpty()
}

/**
 * How long it takes to read a card, and so how long one that closes by itself stays open (docs/design/screens.md §3). A
 * short answer ("השעה 23:18") stays [AUTO_CLOSE_MIN_MS], and a long one ("סוף זמן קריאת שמע לפי המג״א: 08:24, ולפי
 * הגר״א: 09:03") gets a tenth of a second for each character. Follow-up chips count as text to read. An answer that takes
 * more than [AUTO_CLOSE_MAX_MS] does not close by itself ([closingWhenRead]).
 */
fun ResultUi.readingMillis(): Long {
    // Follow-up chips are read too, before one is chosen.
    val chars =
        (title?.length ?: 0) + (body?.length ?: 0) + lines.sumOf { it.length } + chips.sumOf { it.label.length } +
            (question?.length ?: 0) +
            rows.sumOf { it.title.length + (it.detail?.length ?: 0) + (it.value?.length ?: 0) }
    return (READING_BASE_MS + chars * READING_PER_CHAR_MS).coerceAtLeast(AUTO_CLOSE_MIN_MS)
}

/**
 * This card, closing by itself once it can have been read. A long answer is read at its own pace, and scrolled, and a
 * list or a trip is something to choose from, so they stay until they are closed (the use review, U5). So does one that
 * asks something at its end.
 */
private fun ResultUi.closingWhenRead(): ResultUi {
    val stays = rows.isNotEmpty() || trips != null || stop != null || agenda != null || question != null
    return copy(autoClose = !stays && readingMillis() <= AUTO_CLOSE_MAX_MS)
}

const val AUTO_CLOSE_MIN_MS = 4_000L
const val AUTO_CLOSE_MAX_MS = 15_000L
private const val READING_BASE_MS = 2_500L
private const val READING_PER_CHAR_MS = 100L

/**
 * An answer split for the card (docs/design/screens.md §3): at line breaks and at the end of each sentence. "בוקר טוב!
 * היום ח׳ בטבת, פרשת ויגש. אין תזכורות להיום." is three parts, so the card shows a short title and a line for each
 * other part, and not one block of text. An answer of one sentence is one part.
 */
object AnswerParts {
    /** How an action begins to say that there was nothing to do. */
    val NOTHING_DONE = listOf("אין ", "לא ", "עוד אין ", "עוד לא ", "כבר יש ")

    /** The dot of an initial ("א. ב. יהושע") ends no sentence. */
    private val SENTENCE_END = Regex("""(?<=[.!?])(?<!(?:^|[\s.(])\p{L}\.)\s+""")

    fun of(text: String): List<String> {
        val parts = text.split('\n').flatMap { it.split(SENTENCE_END) }.map { it.trim() }.filter { it.isNotEmpty() }
        return parts.ifEmpty { listOf(text.trim()) }
    }
}

/**
 * Chip keys: "say:<text>" sends the text, "type:<text>" opens the keyboard with it, "other" opens the keyboard, and
 * "create:<what>" (the "+" menu) opens the screen of the app where that is made, and "open:<what>" (an agenda,
 * [AgendaKeys]) the thing itself. Both are the host's to do ([openIntent]).
 */
object ChipKeys {
    const val SAY = "say:"

    /** A tapped row's request: its answer comes in the same sheet, with [ResultAction.BACK] to the card it was on. */
    const val ROW = "row:"
    const val TYPE = "type:"
    const val OTHER = "other"
    const val CREATE_AUTOMATION = "create:automation"
    const val CREATE_COMMAND = "create:command"
    const val CREATE_LIST = "create:list"
    const val CREATE_EVENT = "create:event"
    const val CREATE_REMINDER = "create:reminder"
    const val CREATE_NOTE = "create:note"

    /** Something that an answer shows, where it lives ([AgendaKeys]). */
    const val OPEN = "open:"

    /** A suggested action that is not words (a switch, a screen, steps), by its id. */
    const val ACTION = "action:"

    fun say(text: String) = SAY + text

    fun row(text: String) = ROW + text

    fun type(prefill: String) = TYPE + prefill

    fun action(id: String) = ACTION + id
}

private const val CONFIRM_QUESTION = "לבצע?"

/** Maps an engine response to a card. [otherLabel] is the "אחר…" chip for questions. */
fun Response.toResultUi(otherLabel: String): ResultUi = when (this) {
    is Response.Done -> {
        val card = card
        // The cards of an agenda are what is said of it. Only the rest of the words are written over them ("בוקר טוב!").
        val agenda = card?.data?.let(AgendaAnswer::of)
        val told = ask?.let { say.removeSuffix(it).trimEnd() } ?: say
        val words = if (agenda == null || agenda.isEmpty) told else told.replace(agenda.told, "").trim()
        val parts = AnswerParts.of(words)
        // An action that asks which one was meant ("לאיזה נועם?") did nothing yet, and "אין טיימר פעיל" did nothing.
        val done = card?.done == true && rows.isEmpty() && !parts.first().endsWith("?") &&
            AnswerParts.NOTHING_DONE.none { parts.first().startsWith(it) }
        val times = if (!done && rows.isEmpty() && agenda == null) {
            parts.singleOrNull()?.let(TimesInText::of)
        } else {
            null
        }
        ResultUi(
            tone = ResultTone.SUCCESS,
            title = if (times == null) parts.first() else times.title ?: card?.title,
            // The rows show the rest of the answer, which is said aloud as text (pack-format.md §5.10), so neither the
            // other sentences nor the details of the card are written over them.
            lines = if (rows.isEmpty()) parts.drop(1) else emptyList(),
            done = done,
            rows = times?.rows ?: rows,
            trips = card?.data?.let(TripAnswer::of),
            stop = card?.data?.let(StopAnswer::of),
            agenda = agenda,
            question = ask,
            body = card?.body?.takeUnless { rows.isNotEmpty() || say.contains(it) },
            // What was done can be undone, and opened where it lives, or else edited (the design review, D7).
            actions = buildList {
                val open = card?.actions?.contains("open") == true
                if (undoable) add(ResultAction.UNDO)
                if (open) {
                    add(ResultAction.OPEN)
                } else if (undoable) {
                    add(ResultAction.EDIT)
                }
            },
            // What people usually ask next, under the card (the design review, D20; pack-format.md §5.9).
            chips = followUps.map { it.toChip() },
            editable = card?.toolId != null,
            toolId = card?.toolId,
            place = AnswerPlace.of(card?.toolId, card?.data.orEmpty()),
            // "לאיזה נועם?" is answered by a tap on a row, or by its name.
            awaitingAnswer = asksWhich,
        ).closingWhenRead()
    }

    // "לבצע?" is said aloud; on the sheet the buttons ask it.
    is Response.NeedsConfirmation -> ResultUi(
        tone = ResultTone.QUESTION,
        title = summary.removeSuffix(CONFIRM_QUESTION).trimEnd(),
        body = card?.body?.takeUnless { summary.contains(it) },
        outgoing = Outgoing.of(card),
        actions = listOfNotNull(
            ResultAction.CANCEL,
            ResultAction.EDIT_AUTOMATION.takeIf { saves },
            ResultAction.confirming(card?.toolId),
        ),
        token = token,
        editable = true,
        toolId = card?.toolId,
    )

    is Response.NeedsInput -> ResultUi(
        tone = ResultTone.QUESTION,
        title = question,
        chips = buildList {
            suggestions.forEach { add(ChipItem(label = it, key = ChipKeys.say(it))) }
            add(ChipItem(otherLabel, key = ChipKeys.OTHER))
        },
        awaitingAnswer = true,
    )

    is Response.DidYouMean -> ResultUi(
        tone = ResultTone.QUESTION,
        titleRes = R.string.result_did_you_mean,
        options = options,
        actions = listOf(ResultAction.TYPE_INSTEAD),
        editable = true,
    )

    is Response.NotUnderstood -> AnswerParts.of(say).let { parts ->
        ResultUi(
            tone = ResultTone.INFO,
            title = parts.first(),
            lines = parts.drop(1),
            actions = listOf(ResultAction.HELP),
            editable = true,
        )
    }

    is Response.Failed -> AnswerParts.of(say).let { parts ->
        // Nothing went wrong when the phone is locked: the request waits for it to be unlocked.
        val locked = reason == PrivacyGate.LOCKED
        ResultUi(
            tone = if (locked) ResultTone.INFO else ResultTone.PROBLEM,
            title = parts.first(),
            lines = parts.drop(1),
            // A request that failed for want of a permission offers it, and runs again once it is granted; retrying
            // alone would fail the same way. What was done before it failed is taken back first, and when it cannot be, as
            // a message that went, the request is opened to leave that out.
            actions = listOfNotNull(
                ResultAction.UNDO.takeIf { undoable },
                when {
                    locked -> ResultAction.UNLOCK

                    Failures.isInTheWords(reason) -> ResultAction.EDIT

                    Failures.isUnknownPlace(reason) -> ResultAction.PLACES

                    else -> ResultAction.granting(MissingAccess.permission(reason))
                        ?: ResultAction.RETRY.takeIf { done == null || undoable } ?: ResultAction.EDIT
                },
            ),
            partly = done != null || undoable,
            editable = true,
        )
    }
}

/** The tool's own icon ("zmanim.get": a candle) when it has one, else its category's ("calendar_month"). */
@DrawableRes
internal fun iconOf(toolId: String?, icon: String?): Int {
    val byTool = OzerIcons.byName(toolId)
    return if (byTool != OzerIcons.Sparkle) byTool else OzerIcons.byName(icon)
}

/**
 * A follow-up as a chip with the icon of the tool it runs: a tap sends its request, or for a prefill opens it in the
 * keyboard with a space after it, ready for the rest ("להוסיף לרשימת קניות ").
 */
internal fun FollowUp.toChip(): ChipItem = ChipItem(
    label = label,
    icon = iconOf(toolId, icon),
    key = if (prefill) ChipKeys.type("$text ") else ChipKeys.say(text),
)

/** A card for a speech error (docs/platform/speech.md §4). */
fun SpeechError.toResultUi(): ResultUi = ResultUi(
    tone = if (this == SpeechError.NO_MATCH) ResultTone.INFO else ResultTone.PROBLEM,
    titleRes = message,
    actions = buildList {
        if (this@toResultUi == SpeechError.PERMISSION) add(ResultAction.GRANT_MIC)
        if (offerSettings) add(ResultAction.SPEECH_SETTINGS)
        if (offerTyping) add(ResultAction.TYPE_INSTEAD)
        if (this@toResultUi != SpeechError.PERMISSION && this@toResultUi != SpeechError.NO_ENGINE) {
            add(ResultAction.LISTEN_AGAIN)
        }
    },
)

/** The outcome word stored in history. */
fun Response.outcome(): String = when (this) {
    is Response.Done -> "done"
    is Response.NeedsConfirmation -> "confirm"
    is Response.NeedsInput -> "needs_input"
    is Response.DidYouMean -> "did_you_mean"
    is Response.NotUnderstood -> "not_understood"
    is Response.Failed -> "failed"
}

fun Response.sayText(): String? = when (this) {
    is Response.Done -> say
    is Response.NeedsConfirmation -> summary
    is Response.NeedsInput -> question
    is Response.DidYouMean -> options.joinToString(" / ") { it.label }
    is Response.NotUnderstood -> say
    is Response.Failed -> say
}

fun Response.toolId(): String? = when (this) {
    is Response.Done -> card?.toolId
    is Response.NeedsConfirmation -> card?.toolId
    is Response.DidYouMean -> options.firstOrNull()?.toolId
    else -> null
}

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
import io.github.efrul.ozersheli.platform.MissingAccess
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
    OPEN(R.string.action_open, OzerIcons.OpenInNew),
    CANCEL(R.string.action_cancel, OzerIcons.Close, back = true),
    CONFIRM(R.string.action_confirm, OzerIcons.Check, primary = true),
    RETRY(R.string.action_retry, OzerIcons.Restart),
    TYPE_INSTEAD(R.string.action_type_instead, OzerIcons.Keyboard),
    LISTEN_AGAIN(R.string.action_listen_again, OzerIcons.Mic, primary = true),
    SPEECH_SETTINGS(R.string.action_speech_settings, OzerIcons.Settings),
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

    /** The request waits for the phone to be unlocked ([PrivacyGate.LOCKED]), and runs once it is. */
    UNLOCK(R.string.action_unlock, OzerIcons.LockOpen, primary = true),

    /** Back to the card a row was tapped on, in the same sheet (docs/design/screens.md §18). */
    BACK(R.string.nav_back, OzerIcons.Back, back = true),
    HELP(R.string.action_help, OzerIcons.Help),
    ;

    companion object {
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

/** A result card as the overlay and the dashboard draw it (ADR-0010: cards, not chat bubbles). */
@Immutable
data class ResultUi(
    val tone: ResultTone,
    @DrawableRes val icon: Int,
    val title: String? = null,
    @StringRes val titleRes: Int? = null,
    val body: String? = null,
    /** The rest of an answer of several parts, one part a line ([AnswerParts]): the title is its first part. */
    val lines: List<String> = emptyList(),
    /** "How it was understood": the card title from the engine ("תזכורת · מחר 08:00"). */
    val interpretation: String? = null,
    /** "Did you mean" choices. */
    val options: List<Suggestion> = emptyList(),
    /** The answer's items, one a row, in place of [lines] (docs/design/screens.md §18). */
    val rows: List<ResultRow> = emptyList(),
    /** How [rows] are drawn: a list, a stop's times and lines, or a trip on a time line. */
    val rowsLayout: RowsLayout = RowsLayout.LIST,
    /** Ready answers for a question ("07:00", "08:00", "אחר…"). */
    val chips: List<ChipItem> = emptyList(),
    val actions: List<ResultAction> = emptyList(),
    /** Confirmation token for [ResultAction.CONFIRM]. */
    val token: String? = null,
    val toolId: String? = null,
    /** Simple actions close the overlay by themselves after a few seconds (docs/design/screens.md §3). */
    val autoClose: Boolean = false,
    /** The engine asked a question; the next request answers it. */
    val awaitingAnswer: Boolean = false,
    /** A tap on the interpretation chip edits the request (the design review, D22). */
    val editable: Boolean = false,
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
            rows.sumOf { it.title.length + (it.detail?.length ?: 0) + (it.value?.length ?: 0) }
    return (READING_BASE_MS + chars * READING_PER_CHAR_MS).coerceAtLeast(AUTO_CLOSE_MIN_MS)
}

/**
 * This card, closing by itself once it can have been read. A long answer is read at its own pace, and scrolled, so it
 * stays until it is closed (the use review, U5).
 */
private fun ResultUi.closingWhenRead(): ResultUi = copy(autoClose = readingMillis() <= AUTO_CLOSE_MAX_MS)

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
    private val SENTENCE_END = Regex("(?<=[.!?])\\s+")

    fun of(text: String): List<String> {
        val parts = text.split('\n').flatMap { it.split(SENTENCE_END) }.map { it.trim() }.filter { it.isNotEmpty() }
        return parts.ifEmpty { listOf(text.trim()) }
    }
}

/**
 * How an answer's rows are drawn (docs/design/screens.md §18). The rows are the same data in each; the transit answers
 * of app.moovidos have the forms of their sketches, by the tool that answered. A field of the pack format could say it
 * instead, once an engine that knows it is out: an app of 0.5.0-alpha.2 refuses a pack with a key it does not know.
 */
enum class RowsLayout {
    LIST,

    /** A stop (transit-stop): "זמנים", a row a departure, and "קווים", a row a line and direction. */
    STOP,

    /** A trip (transit-trip): its steps on a time line, the time at the start of each. */
    TRIP,
    ;

    companion object {
        fun of(toolId: String?): RowsLayout = when {
            toolId == null -> LIST
            toolId.startsWith("moovidos.stop") -> STOP
            toolId.startsWith("moovidos.route") -> TRIP
            else -> LIST
        }
    }
}

/** The rows of a stop, by line and direction (docs/design/screens.md §18, the sketch transit-stop). */
object RowGroups {
    /**
     * A row for each line and direction (its badge and title), where [rows] has one for each departure: the first, and
     * after its detail the value of the next one, as [then] says it ("ואז 09:58").
     */
    fun lines(rows: List<ResultRow>, then: (String) -> String): List<ResultRow> =
        rows.groupBy { it.badge to it.title }.values.map { same ->
            val first = same.first()
            val next = same.getOrNull(1)?.value?.let(then)
            first.copy(detail = listOfNotNull(first.detail, next).joinToString(" · ").ifEmpty { null })
        }
}

/**
 * Chip keys: "say:<text>" sends the text, "type:<text>" opens the keyboard with it, "other" opens the keyboard, and
 * "new_list" (the "+" menu) opens the app's new-list dialog, which the host does.
 */
object ChipKeys {
    const val SAY = "say:"

    /** A tapped row's request: its answer comes in the same sheet, with [ResultAction.BACK] to the card it was on. */
    const val ROW = "row:"
    const val TYPE = "type:"
    const val OTHER = "other"
    const val NEW_LIST = "new_list"

    /** A suggested action that is not words (a switch, a screen, steps), by its id. */
    const val ACTION = "action:"

    fun say(text: String) = SAY + text

    fun row(text: String) = ROW + text

    fun type(prefill: String) = TYPE + prefill

    fun action(id: String) = ACTION + id
}

/**
 * The interpretation chip: the card's title, then the first line of its body, as in "תזכורת · מחר 08:00 · לקנות חלב"
 * (the design review, D22). A line that the card says anyway ([said], its answer or question) is left out: the body of
 * an answer without details is the answer itself, which was then in the card twice (the use review, U14).
 */
internal fun ResultCard?.interpretation(said: String = ""): String? {
    val title = this?.title ?: return null
    val detail = body?.lineSequence()?.firstOrNull()?.trim()
        ?.takeIf { it.isNotEmpty() && it != title && it !in said }
    return if (detail == null) title else "$title · $detail"
}

/** Maps an engine response to a card. [otherLabel] is the "אחר…" chip for questions. */
fun Response.toResultUi(otherLabel: String): ResultUi = when (this) {
    is Response.Done -> {
        val card = card
        val parts = AnswerParts.of(say)
        ResultUi(
            tone = ResultTone.SUCCESS,
            icon = card.iconRes(),
            title = parts.first(),
            // The rows show the rest of the answer, which is said aloud as text (pack-format.md §5.10).
            lines = if (rows.isEmpty()) parts.drop(1) else emptyList(),
            rows = rows,
            rowsLayout = RowsLayout.of(card?.toolId),
            body = card?.body?.takeUnless { say.contains(it) },
            interpretation = card.interpretation(said = say),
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
        ).closingWhenRead()
    }

    is Response.NeedsConfirmation -> ResultUi(
        tone = ResultTone.QUESTION,
        icon = card.iconRes(),
        title = summary,
        body = card?.body?.takeUnless { summary.contains(it) },
        interpretation = card.interpretation(said = summary),
        actions = listOf(ResultAction.CANCEL, ResultAction.CONFIRM),
        token = token,
        toolId = card?.toolId,
    )

    is Response.NeedsInput -> ResultUi(
        tone = ResultTone.QUESTION,
        icon = OzerIcons.Help,
        title = question,
        chips = buildList {
            suggestions.forEach { add(ChipItem(label = it, key = ChipKeys.say(it))) }
            add(ChipItem(otherLabel, key = ChipKeys.OTHER))
        },
        awaitingAnswer = true,
    )

    is Response.DidYouMean -> ResultUi(
        tone = ResultTone.QUESTION,
        icon = OzerIcons.Help,
        titleRes = R.string.result_did_you_mean,
        options = options,
        actions = listOf(ResultAction.TYPE_INSTEAD),
    )

    is Response.NotUnderstood -> AnswerParts.of(say).let { parts ->
        ResultUi(
            tone = ResultTone.INFO,
            icon = OzerIcons.Lightbulb,
            title = parts.first(),
            lines = parts.drop(1),
            actions = listOf(ResultAction.HELP),
        )
    }

    is Response.Failed -> AnswerParts.of(say).let { parts ->
        // Nothing went wrong when the phone is locked: the request waits for it to be unlocked.
        val locked = reason == PrivacyGate.LOCKED
        ResultUi(
            tone = if (locked) ResultTone.INFO else ResultTone.PROBLEM,
            icon = if (locked) OzerIcons.Lock else OzerIcons.Report,
            title = parts.first(),
            lines = parts.drop(1),
            // A request that failed for want of a permission offers it, and runs again once it is granted; retrying
            // alone would fail the same way.
            actions = listOf(
                when {
                    locked -> ResultAction.UNLOCK
                    else -> ResultAction.granting(MissingAccess.permission(reason)) ?: ResultAction.RETRY
                },
            ),
        )
    }
}

/** The tool's own icon ("zmanim.get": a candle) when it has one, else its category's ("calendar_month"). */
@DrawableRes
internal fun ResultCard?.iconRes(): Int = iconOf(this?.toolId, this?.icon)

@DrawableRes
private fun iconOf(toolId: String?, icon: String?): Int {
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
    icon = OzerIcons.MicOff,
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

package io.github.efrul.ozersheli.ui.automations

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.assist.words
import io.github.efrul.ozersheli.data.prefs.SavedPlace
import io.github.efrul.ozersheli.designsystem.component.FilterPill
import io.github.efrul.ozersheli.designsystem.component.TitleField
import io.github.efrul.ozersheli.designsystem.component.rowDetailStyle
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.engine.HebrewText
import io.github.efrul.ozersheli.engine.PlanCall
import io.github.efrul.ozersheli.engine.Template
import io.github.efrul.ozersheli.platform.HebrewDates
import io.github.efrul.ozersheli.ui.common.OffsetDialog
import io.github.efrul.ozersheli.ui.common.TimeDialog
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.LocalDateTime
import java.time.LocalTime

/**
 * A step with words of the user's in it. They are written into the step as they are, and never read as a request: a
 * reminder "בעוד עשרים דקות לצאת" that was read as one came twenty minutes late, and without its first words. What else
 * it needs is chosen next to them. [tools] are those that it makes.
 */
enum class Written(@param:StringRes val asks: Int, val field: String, vararg val tools: String) {
    REMINDER(R.string.pick_reminder_text, "text", "reminders.create"),
    MESSAGE(R.string.pick_message_text, "text", "sms.compose", "whatsapp.send"),
    CALL(R.string.pick_call_to, "contact", "phone.call"),
    NOTE(R.string.pick_note_text, "text", "notes.create"),
    MUSIC(R.string.pick_music_text, "query", "music.play"),
    SPEAK(R.string.pick_speak_text, "text", "speech.say"),
    NOTIFY(R.string.pick_notify_text, "text", "notify.show"),
    COPY(R.string.pick_copy_text, "text", "clipboard.copy"),
    NAVIGATE(R.string.pick_navigate_to, "destination", "navigate.to", "navigate.home"),
    ;

    /** What is written in the form, from the top. */
    val fields: List<String> get() = if (this == MESSAGE) listOf(CONTACT, this.field) else listOf(this.field)

    /** Whether [call] is one that the form shows whole: not one with a value that is filled in only when it runs. */
    fun holds(call: PlanCall): Boolean = call.call in tools &&
        call.args[field].let { it == null || it.written() != null } &&
        call.args[CONTACT].let { it == null || it.written() != null }

    internal companion object {
        const val CONTACT = "contact"
        const val APP = "app"
        const val WHATSAPP = "whatsapp.send"

        /** Goes to the saved place [PLACE], and not to a destination in words. */
        const val TO_PLACE = "navigate.home"
        const val PLACE = "place"
    }
}

/** When a reminder comes, as its step keeps it: with the run itself, or in words that are read then (plan-ir.md §3.1). */
internal object ReminderTimes {
    /** As the engine writes a reminder without a time. */
    val NOW: JsonElement = JsonPrimitive("{now}")

    /** [minutes] after the run. */
    fun later(minutes: Int): JsonElement = said("בעוד " + HebrewText.duration(minutes * 60L))

    /**
     * The first time that the clock shows [time] after the run. With its part of the day, since "בשעה 10:00" said at
     * night is ten at night.
     */
    fun at(time: LocalTime): JsonElement = said(
        "$AT_HOUR${HebrewDates.time(time)}" + when (time.hour) {
            in 1..3 -> " בלילה"
            in 4..11 -> " בבוקר"
            12 -> " בצהריים"
            else -> ""
        },
    )

    private fun said(words: String) = JsonObject(mapOf(SAID to JsonPrimitive(words)))

    /** How many minutes after the run [time] is; null when it is anything else. */
    fun minutes(time: JsonElement): Int? = (1..MOST_MINUTES).firstOrNull { later(it) == time }

    /** Which hour of the clock [time] is; null when it is anything else. */
    fun clock(time: JsonElement): LocalTime? = words(time)?.removePrefix(AT_HOUR)?.substringBefore(' ')
        ?.let { runCatching { LocalTime.parse(it) }.getOrNull() }?.takeIf { at(it) == time }

    /** What [time] keeps in words. */
    fun words(time: JsonElement): String? = (time as? JsonObject)?.text(SAID)

    /** A time of its own that a reminder was made for by voice ("ב-5 בינואר ב-09:00"). */
    fun date(time: JsonElement): String? = (time as? JsonPrimitive)?.content
        ?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() }
        ?.let { "ב-${HebrewText.date(it.toLocalDate())} ב-${HebrewDates.time(it.toLocalTime())}" }

    private const val SAID = "said"
    private const val AT_HOUR = "בשעה "
    private const val MOST_MINUTES = 24 * 60
}

/**
 * The form of [what]: its words, and what is chosen next to them. [onMade] gets null while something is missing. With
 * [asks] a value can be left for the assistant to ask about each time ("לשאול בכל פעם"): the step is made without it.
 */
@Composable
internal fun WrittenForm(
    what: Written,
    given: PlanCall?,
    asks: Boolean = false,
    places: List<SavedPlace> = emptyList(),
    onMade: (PlanCall?) -> Unit,
) {
    if (what == Written.NAVIGATE) {
        NavigateForm(given, asks, places, onMade)
        return
    }
    val args = given?.args.orEmpty()
    // The values that are left to be asked about.
    var open by rememberSaveable {
        mutableStateOf(
            if (given == null) emptySet() else what.fields.filterTo(mutableSetOf()) { it !in args }.toSet(),
        )
    }
    var text by rememberSaveable { mutableStateOf(args[what.field]?.written().orEmpty()) }
    var contact by rememberSaveable { mutableStateOf(args[Written.CONTACT]?.written().orEmpty()) }
    // A message that was said without its app goes by the one in "ברירות מחדל", and has none chosen here.
    var whatsapp by rememberSaveable {
        mutableStateOf(
            when {
                given == null -> false
                given.call == Written.WHATSAPP || args.text(Written.APP) == "whatsapp" -> true
                Written.APP in args -> false
                else -> null
            },
        )
    }
    var time by rememberSaveable(stateSaver = timeSaver) { mutableStateOf(args["when"] ?: ReminderTimes.NOW) }
    val call = PlanCall(
        call = if (what == Written.MESSAGE && whatsapp == true) Written.WHATSAPP else what.tools.first(),
        // What the form does not ask about (a kind of music) goes on as it was said.
        args = args - Written.APP + buildMap {
            if (what.field !in open) put(what.field, literal(text))
            if (what == Written.REMINDER) put("when", time)
            if (what == Written.MESSAGE) {
                if (Written.CONTACT !in open) put(Written.CONTACT, literal(contact))
                if (whatsapp == false) put(Written.APP, JsonPrimitive("sms"))
            }
        } - open,
    )
    val whole = what.fields.all { it in open || (if (it == what.field) text else contact).isNotBlank() }
    LaunchedEffect(call, whole) { onMade(call.takeIf { whole }) }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (what == Written.MESSAGE) {
            Choices(listOf(false, true), whatsapp, {
                stringResource(if (it) R.string.pick_message_whatsapp else R.string.pick_message_sms)
            }) { whatsapp = it }
            if (Written.CONTACT !in open) {
                TitleField(contact, stringResource(R.string.pick_message_to), { contact = it }, focus = true)
            }
        }
        if (what.field !in open) {
            TitleField(
                value = text,
                label = stringResource(what.asks),
                onChange = { text = it },
                focus = what != Written.MESSAGE,
                singleLine = false,
            )
        }
        if (asks) {
            LeftToAsk(what, open) { field -> open = if (field in open) open - field else open + field }
        }
        if (what == Written.REMINDER) ReminderTime(time) { time = it }
        FormNote(
            when {
                what.field in open -> R.string.pick_ask_note
                what == Written.MUSIC -> R.string.pick_music_note
                what == Written.CALL -> R.string.pick_call_note
                else -> R.string.pick_written_note
            },
        )
    }
}

/** Which values the assistant asks about each time: one of them, or who a message is to and what it says. */
@Composable
private fun LeftToAsk(what: Written, open: Set<String>, onAsk: (String) -> Unit) {
    val several = what.fields.size > 1
    if (several) FieldLabel(stringResource(R.string.pick_ask))
    PillRow {
        what.fields.forEach { field ->
            val label = when {
                !several -> R.string.pick_ask
                field == Written.CONTACT -> R.string.pick_ask_to
                else -> R.string.pick_ask_text
            }
            FilterPill(stringResource(label), field in open, { onAsk(field) })
        }
    }
}

/** When a reminder comes, as it is in the step. */
private val timeSaver = Saver<JsonElement, String>({ it.toString() }, Json::parseToJsonElement)

/** Where to: a saved place, words for the map app to look for, or whatever is answered each time. */
@Composable
private fun NavigateForm(given: PlanCall?, asks: Boolean, places: List<SavedPlace>, onMade: (PlanCall?) -> Unit) {
    val args = given?.args.orEmpty()
    var place by rememberSaveable { mutableStateOf(args.text(Written.PLACE)) }
    var open by rememberSaveable { mutableStateOf(given != null && place == null && Written.NAVIGATE.field !in args) }
    var text by rememberSaveable { mutableStateOf(args[Written.NAVIGATE.field]?.written().orEmpty()) }
    val saved = place
    // The app that it was said with goes on.
    val kept = args - Written.NAVIGATE.field - Written.PLACE
    val call = when {
        open -> PlanCall(Written.NAVIGATE.tools.first(), kept)

        saved != null -> PlanCall(Written.TO_PLACE, kept + (Written.PLACE to JsonPrimitive(saved)))

        text.isBlank() -> null

        else -> PlanCall(
            Written.NAVIGATE.tools.first(),
            kept + (Written.NAVIGATE.field to JsonObject(mapOf("query" to literal(text)))),
        )
    }
    LaunchedEffect(call) { onMade(call) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        PillRow {
            places.forEach { one ->
                FilterPill(one.words.to, !open && place == one.id, {
                    open = false
                    place = one.id
                })
            }
            FilterPill(stringResource(R.string.pick_navigate_other), !open && place == null, {
                open = false
                place = null
            })
            if (asks) {
                FilterPill(stringResource(R.string.pick_ask), open, {
                    open = true
                    place = null
                })
            }
        }
        if (!open && place == null) {
            TitleField(text, stringResource(R.string.pick_navigate_to), { text = it }, focus = true)
            FormNote(R.string.pick_navigate_note)
        }
        if (open) FormNote(R.string.pick_ask_note)
    }
}

/** For how long [what] is, from a second to a day, in seconds as its tool takes it. */
@Composable
internal fun LengthForm(what: Opens.Length, given: Map<String, JsonElement>, onMade: (PlanCall?) -> Unit) {
    // A wait until an hour ("עד שש") stays so until a time is picked here.
    val untilTime = "until" in given
    var seconds by remember {
        mutableIntStateOf(given.seconds("duration").takeIf { it > 0 } ?: if (untilTime) 0 else what.ready.first())
    }
    var asking by remember { mutableStateOf(false) }
    LaunchedEffect(seconds) {
        onMade(PlanCall(what.tool, if (seconds > 0) mapOf("duration" to JsonPrimitive(seconds)) else given))
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Choices(what.ready, seconds, { HebrewText.duration(it.toLong()) }, more = {
            val other = seconds > 0 && seconds !in what.ready
            val label = if (other) HebrewText.duration(seconds.toLong()) else stringResource(R.string.offset_other)
            FilterPill(label, other, { asking = true })
        }) { seconds = it }
        what.note?.let { FormNote(it) }
    }
    if (asking) {
        OffsetDialog(
            before = -(seconds / 60),
            onBefore = {
                asking = false
                if (it != 0) seconds = -it * 60
            },
            onDismiss = { asking = false },
            onlyAfter = true,
        )
    }
}

internal const val WAIT = "steps.wait"

/** At what level, in percent: in tens, and one that was said ("45 אחוז") as it was. */
@Composable
internal fun LevelForm(tool: String, given: Map<String, JsonElement>, onMade: (PlanCall?) -> Unit) {
    var level by remember { mutableStateOf(given.percent("level")) }
    val levels = remember { (LEVELS + listOfNotNull(level)).distinct().sorted() }
    LaunchedEffect(level) { onMade(level?.let { PlanCall(tool, mapOf("level" to JsonPrimitive(it))) }) }
    Choices(levels, level, { stringResource(R.string.pick_percent, it) }) { level = it }
}

private val LEVELS = (10..100 step 10).toList()

/** A line under a form that says what is not seen in it. */
@Composable
internal fun FormNote(@StringRes text: Int) = Text(
    text = stringResource(text),
    style = rowDetailStyle,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
    modifier = Modifier.padding(horizontal = OzerTheme.spacing.screen + 6.dp),
)

/** When the reminder comes: with the run, a while after it, or at an hour of the clock. */
@Composable
private fun ReminderTime(time: JsonElement, onTime: (JsonElement) -> Unit) {
    var waiting by remember { mutableStateOf(false) }
    var clock by remember { mutableStateOf(false) }
    val ready = remember { listOf(ReminderTimes.NOW) + READY.map(ReminderTimes::later) }
    val minutes = remember(time) { if (time in ready) null else ReminderTimes.minutes(time) }
    val hour = remember(time) { ReminderTimes.clock(time) }
    FieldLabel(stringResource(R.string.pick_reminder_when))
    Choices(ready, time, { reminderTime(it) }, more = {
        // One that was said ("מחר בבוקר") is a choice of its own for as long as it is chosen.
        if (time !in ready && minutes == null && hour == null) FilterPill(reminderTime(time), true, {})
        FilterPill(
            if (minutes != null) reminderTime(time) else stringResource(R.string.offset_other),
            minutes != null,
            { waiting = true },
        )
        FilterPill(
            if (hour != null) reminderTime(time) else stringResource(R.string.pick_reminder_clock),
            hour != null,
            { clock = true },
        )
    }, onChoose = onTime)
    if (waiting) {
        OffsetDialog(
            before = -(minutes ?: ReminderTimes.minutes(time) ?: 0),
            onBefore = {
                waiting = false
                onTime(ReminderTimes.later(-it))
            },
            onDismiss = { waiting = false },
            onlyAfter = true,
        )
    }
    if (clock) {
        TimeDialog(
            time = hour ?: LocalTime.of(20, 0),
            onTime = {
                clock = false
                onTime(ReminderTimes.at(it))
            },
            onDismiss = { clock = false },
        )
    }
}

@Composable
private fun reminderTime(time: JsonElement): String = when (time) {
    ReminderTimes.NOW -> stringResource(R.string.pick_reminder_now)
    else -> ReminderTimes.words(time) ?: ReminderTimes.date(time) ?: stringResource(R.string.pick_reminder_set)
}

/** [text] as a value that says just that, braces and all. */
internal fun literal(text: String): JsonElement = JsonPrimitive(Template.literal(text.trim()))

/** What was written in this value, or said of a contact; null when some of it is filled in only when the step runs. */
internal fun JsonElement?.written(): String? = when (this) {
    is JsonObject -> text("query")
    is JsonPrimitive -> content
    else -> null
}?.let(Template::plain)

/** The ready times after the run, in minutes. */
private val READY = listOf(10, 30, 60)

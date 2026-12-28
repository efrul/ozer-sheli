package io.github.efrul.ozersheli.ui.automations

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.builtins.Prayer
import io.github.efrul.ozersheli.designsystem.component.FilterPill
import io.github.efrul.ozersheli.designsystem.component.TitleField
import io.github.efrul.ozersheli.engine.PlanCall
import io.github.efrul.ozersheli.engine.Template
import io.github.efrul.ozersheli.platform.AppEntry
import io.github.efrul.ozersheli.platform.HebrewDates
import io.github.efrul.ozersheli.ui.common.OffsetDialog
import io.github.efrul.ozersheli.ui.common.offsetText
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.LocalTime

/**
 * What a form of its own asks about: something that happens on the phone, between people or in the calendar, and the
 * hours that the sun sets (docs/design/screens.md §7). The first of [tools] is the one that has to be there for its tile.
 */
enum class Happening(vararg val tools: String) {
    APP(APP_OPEN, APP_CLOSE),
    MESSAGE("trigger.message"),
    ALERT("trigger.alert"),
    CALL(CALL_IN, CALL_STRANGER, CALL_OVER),
    CALENDAR(EVENT_START, EVENT_END, CALENDAR_CHANGE),
    TAG("trigger.nfc"),
    SUN("condition.zmanim"),
    MINYAN("trigger.minyan"),
    EVENT_NOW("condition.event"),
    ALERT_NOW("condition.alert"),
    APP_NOW("condition.app"),
    EVERY(EVERY_HOURS, EVERY_DAYS),
    ;

    /** Whether the form shows [call] whole; one that says more, by voice, is chosen anew and not cut. */
    fun holds(call: PlanCall): Boolean = call.call in tools && when (this) {
        MESSAGE -> "app" !in call.args
        EVERY -> "round" !in call.args && "days" !in call.args && call.args.text("every") in EVERY_CHOICES
        SUN -> (SUN_SIDES + "light").count { it in call.args } == 1
        else -> true
    }
}

/**
 * The form of [what], with the values of [given] in it. [onMade] gets null while something is missing. One that can lack
 * something keeps its own fields when the phone is turned, as there is no call yet to start from.
 */
@Composable
internal fun ColumnScope.HappeningForm(
    what: Happening,
    given: PlanCall?,
    picks: AppPicks,
    preview: Preview,
    onMade: (PlanCall?) -> Unit,
) {
    var made by remember { mutableStateOf<PlanCall?>(null) }
    val args = given?.args.orEmpty()
    val onCall = { call: PlanCall? -> made = call }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        when (what) {
            Happening.APP -> AppForm(given?.call, args, picks, onCall)
            Happening.MESSAGE -> MessageForm(args, onCall)
            Happening.ALERT -> AlertForm(args, picks, onCall)
            Happening.CALL -> CallForm(given?.call, args, onCall)
            Happening.CALENDAR -> CalendarForm(given?.call, args, onCall)
            Happening.TAG -> TagForm(args, onCall)
            Happening.SUN -> SunForm(args, onCall)
            Happening.MINYAN -> MinyanForm(given, picks, onCall)
            Happening.EVENT_NOW -> EventNowForm(args, onCall)
            Happening.ALERT_NOW -> AlertNowForm(args, picks, onCall)
            Happening.APP_NOW -> AppNowForm(args, picks, onCall)
            Happening.EVERY -> EveryForm(args, onCall)
        }
    }
    val call = made
    if (call == null) LaunchedEffect(Unit) { onMade(null) } else Said(call, preview, once = false, onMade)
}

@Composable
private fun AppForm(tool: String?, args: Map<String, JsonElement>, picks: AppPicks, onCall: (PlanCall?) -> Unit) {
    var chosen by rememberSaveable { mutableStateOf(tool ?: APP_OPEN) }
    var app by rememberSaveable { mutableStateOf(args["app"]?.written().orEmpty()) }
    Choices(listOf(APP_OPEN, APP_CLOSE), chosen, {
        stringResource(if (it == APP_OPEN) R.string.pick_app_opens else R.string.pick_app_closes)
    }) { chosen = it }
    AppField(app, R.string.pick_app_which, picks, focus = true) { app = it }
    Made(app.isNotBlank(), chosen, args - "app" + named("app", app), onCall)
}

/** The name of an app, with the installed ones that it may be under it. */
@Composable
private fun AppField(app: String, label: Int, picks: AppPicks, focus: Boolean, onApp: (String) -> Unit) {
    val apps by produceState(emptyList<AppEntry>(), picks) { value = picks.apps() }
    TitleField(app, stringResource(label), onApp, focus = focus)
    val near = remember(apps, app) {
        if (app.isBlank()) emptyList() else apps.filter { it.isCalled(app) }.map { it.label }.distinct().take(NEAR)
    }
    if (near.isNotEmpty() && near != listOf(app)) Choices(near, app, { it }) { onApp(it) }
}

@Composable
private fun MessageForm(args: Map<String, JsonElement>, onCall: (PlanCall?) -> Unit) {
    var from by rememberSaveable { mutableStateOf(args["from"]?.written().orEmpty()) }
    var anyone by rememberSaveable { mutableStateOf("from" !in args) }
    Choices(listOf(true, false), anyone, {
        stringResource(if (it) R.string.pick_from_anyone else R.string.pick_from_one)
    }) { anyone = it }
    if (!anyone) {
        TitleField(from, stringResource(R.string.pick_from_who), { from = it }, focus = true)
        FormNote(R.string.pick_from_note)
    }
    val who = if (anyone) emptyMap() else named("from", from)
    Made(anyone || from.isNotBlank(), Happening.MESSAGE.tools.first(), args - "from" + who, onCall)
}

/** Of an app, with words in it, or both: one of every alert of the phone would never stop. */
@Composable
private fun AlertForm(args: Map<String, JsonElement>, picks: AppPicks, onCall: (PlanCall?) -> Unit) {
    var app by rememberSaveable { mutableStateOf(args["app"]?.written().orEmpty()) }
    var words by rememberSaveable { mutableStateOf(args["words"]?.written().orEmpty()) }
    AppField(app, R.string.pick_alert_app, picks, focus = true) { app = it }
    TitleField(words, stringResource(R.string.pick_alert_words), { words = it })
    FormNote(R.string.pick_alert_note)
    val values = args - "app" - "words" + named("app", app) + worded("words", words)
    Made(app.isNotBlank() || words.isNotBlank(), Happening.ALERT.tools.first(), values, onCall)
}

private enum class Call(val label: Int, val tool: String, val state: String? = null) {
    ANY(R.string.pick_call_any, CALL_IN),
    ONE(R.string.pick_from_one, CALL_IN),
    STRANGER(R.string.pick_call_stranger, CALL_STRANGER),
    ENDED(R.string.pick_call_ended, CALL_OVER, "ended"),
    MISSED(R.string.pick_call_missed, CALL_OVER, "missed"),
}

@Composable
private fun CallForm(tool: String?, args: Map<String, JsonElement>, onCall: (PlanCall?) -> Unit) {
    var from by rememberSaveable { mutableStateOf(args["from"]?.written().orEmpty()) }
    var chosen by rememberSaveable {
        mutableStateOf(
            if (tool == CALL_IN && "from" in args) {
                Call.ONE
            } else {
                Call.entries.firstOrNull { it.tool == tool && it.state == args.text("state") } ?: Call.ANY
            },
        )
    }
    Choices(Call.entries, chosen, { stringResource(it.label) }) { chosen = it }
    when {
        chosen == Call.ONE -> TitleField(from, stringResource(R.string.pick_call_who), { from = it }, focus = true)

        // A call that ended or was missed may be of one person too.
        chosen.tool == CALL_OVER -> TitleField(from, stringResource(R.string.pick_call_with), { from = it })
    }
    val values = when {
        chosen == Call.ONE -> named("from", from)
        else -> chosen.state?.let { mapOf("state" to JsonPrimitive(it)) + named("from", from) }.orEmpty()
    }
    Made(chosen != Call.ONE || from.isNotBlank(), chosen.tool, values, onCall)
}

/** An event that starts or ends, some time before it too, or a change in the calendar. */
@Composable
private fun CalendarForm(tool: String?, args: Map<String, JsonElement>, onCall: (PlanCall?) -> Unit) {
    var chosen by remember { mutableStateOf(tool ?: EVENT_START) }
    var before by remember { mutableIntStateOf(args.seconds("before")) }
    var words by remember { mutableStateOf(args["words"]?.written().orEmpty()) }
    var change by remember { mutableStateOf(args.text("state")) }
    Choices(Happening.CALENDAR.tools.asList(), chosen, {
        stringResource(
            when (it) {
                EVENT_START -> R.string.pick_event_starts
                EVENT_END -> R.string.pick_event_ends
                else -> R.string.pick_calendar_changes
            },
        )
    }) { chosen = it }
    if (chosen == CALENDAR_CHANGE) {
        Choices(CHANGES.keys.toList(), change, { stringResource(CHANGES.getValue(it)) }) { change = it }
        val state = change?.let { mapOf("state" to JsonPrimitive(it)) }.orEmpty()
        Made(true, chosen, state, onCall)
        return
    }
    Ahead(before) { before = it }
    TitleField(words, stringResource(R.string.pick_event_words), { words = it })
    val ahead = if (before > 0) mapOf("before" to JsonPrimitive(before)) else emptyMap()
    Made(true, chosen, ahead + worded("words", words), onCall)
}

/** How long before something, in seconds: with it, a ready time or another. */
@Composable
private fun Ahead(before: Int, onBefore: (Int) -> Unit) {
    var asking by remember { mutableStateOf(false) }
    FieldLabel(stringResource(R.string.pick_event_when))
    Choices(EVENT_BEFORE, before, { offsetText(it) }, more = {
        val other = before !in EVENT_BEFORE
        FilterPill(
            if (other) offsetText(before) else stringResource(R.string.offset_other),
            other,
            { asking = true },
        )
    }, onChoose = onBefore)
    if (asking) {
        OffsetDialog(
            before = before / MINUTE,
            onBefore = {
                asking = false
                onBefore(it * MINUTE)
            },
            onDismiss = { asking = false },
            // The triggers have no "after", and it would be read as the time itself.
            onlyBefore = true,
        )
    }
}

/** Before a prayer in the user's synagogues, or as it starts: each one of them, or one prayer, place or some days. */
@Composable
private fun MinyanForm(given: PlanCall?, picks: AppPicks, onCall: (PlanCall?) -> Unit) {
    val args = given?.args.orEmpty()
    val saved by produceState(emptyList<String>(), picks) { value = picks.shuls() }
    var prayer by remember { mutableStateOf(args.text("prayer")) }
    var shul by remember { mutableStateOf(args.text("shul")) }
    // One that was said as "בזמן מניין" has no values at all, and is not a new one. "לפני כל מניין" is a `lead`.
    val said = args.seconds("before") + args.seconds("lead")
    var before by remember { mutableIntStateOf(if (given == null) MINYAN_BEFORE else said) }
    var days by remember { mutableStateOf(args.days("days").ifEmpty { WEEK }) }
    Choices(listOf<Prayer?>(null) + Prayer.entries, prayer?.let(Prayer::of), {
        it?.label ?: stringResource(R.string.pick_minyan_any)
    }) { prayer = it?.id }
    // One synagogue is all there is to choose; the one that was said stays, also under a name that was changed since.
    val shuls = (saved + listOfNotNull(shul)).distinct()
    if (shuls.size > 1) {
        FieldLabel(stringResource(R.string.pick_minyan_where))
        Choices(listOf<String?>(null) + shuls, shul, {
            it ?: stringResource(R.string.pick_minyan_anywhere)
        }) { shul = it }
    }
    Ahead(before) { before = it }
    FieldLabel(stringResource(R.string.pick_days_title))
    // A prayer on no day at all would never come: the last one stays.
    WeekdayCircles(days, onDays = { if (it.isNotEmpty()) days = it })
    val values = buildMap<String, JsonElement> {
        prayer?.let { put("prayer", JsonPrimitive(it)) }
        shul?.let { put("shul", literal(it)) }
        if (before > 0) put("before", JsonPrimitive(before))
        // Without days it is every day.
        if (days != WEEK) put("days", days.json())
    }
    Made(
        true,
        Happening.MINYAN.tools.first(),
        args - setOf("prayer", "shul", "before", "lead", "days") + values,
        onCall,
    )
}

@Composable
private fun TagForm(args: Map<String, JsonElement>, onCall: (PlanCall?) -> Unit) {
    var name by remember { mutableStateOf(args["tag"]?.written().orEmpty()) }
    TitleField(name, stringResource(R.string.pick_tag_name), { name = it }, focus = true)
    FormNote(R.string.pick_tag_note)
    Made(true, Happening.TAG.tools.first(), worded("tag", name), onCall)
}

/** After or before one of the day's times, or by whether it is dark outside. */
@Composable
private fun SunForm(args: Map<String, JsonElement>, onCall: (PlanCall?) -> Unit) {
    val light = args.text("light")
    var chosen by remember { mutableStateOf(light ?: SUN_SIDES.firstOrNull { it in args } ?: DARK) }
    var event by remember {
        mutableStateOf(
            ZmanEvent.entries.firstOrNull { it.id == (args.text("after") ?: args.text("before")) } ?: ZmanEvent.SUNSET,
        )
    }
    Choices(SUN_CHOICES.keys.toList(), chosen, { stringResource(SUN_CHOICES.getValue(it)) }) { chosen = it }
    val byTime = chosen in SUN_SIDES
    if (byTime) Choices(ZmanEvent.entries, event, { stringResource(it.label) }) { event = it }
    val value = if (byTime) {
        // By whose opinion it was said goes on with a time that has two.
        args.filterKeys { it == "opinion" && event.twoOpinions } + (chosen to JsonPrimitive(event.id))
    } else {
        mapOf("light" to JsonPrimitive(chosen))
    }
    Made(true, Happening.SUN.tools.first(), value, onCall)
}

/** During any event of the calendar, or one with these words in its name. */
@Composable
private fun EventNowForm(args: Map<String, JsonElement>, onCall: (PlanCall?) -> Unit) {
    var words by remember { mutableStateOf(args["words"]?.written().orEmpty()) }
    TitleField(words, stringResource(R.string.pick_event_words), { words = it })
    Made(true, Happening.EVENT_NOW.tools.first(), worded("words", words), onCall)
}

/** While a notification waits: any, or of an app, of a person or with words. */
@Composable
private fun AlertNowForm(args: Map<String, JsonElement>, picks: AppPicks, onCall: (PlanCall?) -> Unit) {
    var app by remember { mutableStateOf(args["app"]?.written().orEmpty()) }
    var from by remember { mutableStateOf(args["from"]?.written().orEmpty()) }
    var words by remember { mutableStateOf(args["words"]?.written().orEmpty()) }
    AppField(app, R.string.pick_alert_app, picks, focus = false) { app = it }
    TitleField(from, stringResource(R.string.pick_alert_from), { from = it })
    TitleField(words, stringResource(R.string.pick_alert_words), { words = it })
    FormNote(R.string.pick_alert_now_note)
    val values = named("app", app) + named("from", from) + worded("words", words)
    Made(true, Happening.ALERT_NOW.tools.first(), values, onCall)
}

@Composable
private fun AppNowForm(args: Map<String, JsonElement>, picks: AppPicks, onCall: (PlanCall?) -> Unit) {
    var app by rememberSaveable { mutableStateOf(args["app"]?.written().orEmpty()) }
    AppField(app, R.string.pick_app_which, picks, focus = true) { app = it }
    Made(app.isNotBlank(), Happening.APP_NOW.tools.first(), named("app", app), onCall)
}

/** Every so many minutes or hours, between two hours of the day; or every few days, weeks or months, at an hour. */
@Composable
private fun EveryForm(args: Map<String, JsonElement>, onCall: (PlanCall?) -> Unit) {
    var every by remember { mutableStateOf(args.text("every") ?: "1h") }
    var from by remember { mutableStateOf(args.time("from") ?: LocalTime.of(8, 0)) }
    var to by remember { mutableStateOf(args.time("to") ?: LocalTime.of(22, 0)) }
    var time by remember { mutableStateOf(args.time("time") ?: LocalTime.of(8, 0)) }
    Choices(EVERY_CHOICES.keys.toList(), every, { stringResource(EVERY_CHOICES.getValue(it)) }) { every = it }
    fun hour(value: LocalTime) = JsonPrimitive(HebrewDates.time(value))
    val often = every.last() == 'm' || every.last() == 'h'
    val values = if (often) {
        FromTo(from, to, onFrom = { from = it }, onTo = { to = it })
        mapOf("from" to hour(from), "to" to hour(to))
    } else {
        Row(Modifier.fillMaxWidth(), Arrangement.Center) { TimeBox(time, onTime = { time = it }) }
        // The day that it is counted from stays with it.
        args.filterKeys { it == "start" } + ("time" to hour(time))
    }
    Made(true, if (often) EVERY_HOURS else EVERY_DAYS, values + ("every" to JsonPrimitive(every)), onCall)
}

/** Hands on the call of a form each time that it changes, and null while the form is not [whole]. */
@Composable
private fun Made(whole: Boolean, tool: String, args: Map<String, JsonElement>, onCall: (PlanCall?) -> Unit) {
    val call = PlanCall(tool, args).takeIf { whole }
    LaunchedEffect(call) { onCall(call) }
}

/** Someone or an app that is looked for by its name, as the engine writes one; nothing for a blank name. */
private fun named(param: String, name: String): Map<String, JsonElement> =
    if (name.isBlank()) emptyMap() else mapOf(param to JsonObject(mapOf("query" to literal(name))))

private fun worded(param: String, words: String): Map<String, JsonElement> =
    if (words.isBlank()) emptyMap() else mapOf(param to literal(words))

private const val APP_OPEN = "trigger.app.open"
private const val APP_CLOSE = "trigger.app.close"
private const val CALL_IN = "trigger.call.incoming"
private const val CALL_STRANGER = "trigger.call.stranger"
private const val CALL_OVER = "trigger.call.over"
private const val EVENT_START = "trigger.event.start"
private const val EVENT_END = "trigger.event.end"
private const val CALENDAR_CHANGE = "trigger.calendar.change"

private const val EVERY_HOURS = "trigger.every"
private const val EVERY_DAYS = "trigger.every.days"

/** The intervals to choose from, as the packs name them; others are said ("כל שלושה שבועות"). */
private val EVERY_CHOICES = linkedMapOf(
    "15m" to R.string.pick_every_15m,
    "30m" to R.string.pick_every_30m,
    "1h" to R.string.pick_every_1h,
    "2h" to R.string.pick_every_2h,
    "3h" to R.string.pick_every_3h,
    "4h" to R.string.pick_every_4h,
    "2d" to R.string.pick_every_2d,
    "3d" to R.string.pick_every_3d,
    "2w" to R.string.pick_every_2w,
    "2mo" to R.string.pick_every_2mo,
    "3mo" to R.string.pick_every_3mo,
    "6mo" to R.string.pick_every_6mo,
)

private const val MINUTE = 60
private const val DARK = "dark"

/** How many installed apps are offered under a name that is being written. */
private const val NEAR = 4

/** The ready times before an event, in seconds as the trigger takes them. */
private val EVENT_BEFORE = listOf(0, 10, 30, 60).map { it * MINUTE }
private const val MINYAN_BEFORE = 10 * MINUTE

private val CHANGES: Map<String?, Int> = linkedMapOf(
    null to R.string.pick_change_any,
    "added" to R.string.pick_change_added,
    "changed" to R.string.pick_change_changed,
    "removed" to R.string.pick_change_removed,
)

private val SUN_SIDES = listOf("after", "before")

private val SUN_CHOICES = linkedMapOf(
    DARK to R.string.pick_sun_dark,
    "light" to R.string.pick_sun_light,
    "after" to R.string.pick_sun_after,
    "before" to R.string.pick_sun_before,
)

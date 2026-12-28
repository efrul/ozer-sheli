@file:OptIn(ExperimentalLayoutApi::class)

package io.github.efrul.ozersheli.ui.automations

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.assist.words
import io.github.efrul.ozersheli.builtins.ConditionTimeBetween
import io.github.efrul.ozersheli.builtins.Places
import io.github.efrul.ozersheli.data.action.Action
import io.github.efrul.ozersheli.data.action.ActionDoes
import io.github.efrul.ozersheli.data.prefs.SavedPlace
import io.github.efrul.ozersheli.designsystem.component.FilterPill
import io.github.efrul.ozersheli.designsystem.component.GroupRow
import io.github.efrul.ozersheli.designsystem.component.GroupTitle
import io.github.efrul.ozersheli.designsystem.component.PickTile
import io.github.efrul.ozersheli.designsystem.component.RowGroup
import io.github.efrul.ozersheli.designsystem.component.RowTone
import io.github.efrul.ozersheli.designsystem.component.TileGrid
import io.github.efrul.ozersheli.designsystem.component.rowDetailStyle
import io.github.efrul.ozersheli.designsystem.component.rowTitleStyle
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.engine.AutomationParam
import io.github.efrul.ozersheli.engine.AutomationTool
import io.github.efrul.ozersheli.engine.CallPreview
import io.github.efrul.ozersheli.engine.PlanCall
import io.github.efrul.ozersheli.engine.PlanStep
import io.github.efrul.ozersheli.platform.AppEntry
import io.github.efrul.ozersheli.platform.HebrewDates
import io.github.efrul.ozersheli.skills.ParamValues
import io.github.efrul.ozersheli.ui.calendar.DatePanel
import io.github.efrul.ozersheli.ui.common.HoursDialog
import io.github.efrul.ozersheli.ui.common.LoadingPage
import io.github.efrul.ozersheli.ui.common.LeaveDialog
import io.github.efrul.ozersheli.ui.common.Panel
import io.github.efrul.ozersheli.ui.common.PanelButtons
import io.github.efrul.ozersheli.ui.common.TimeDialog
import io.github.efrul.ozersheli.ui.places.PlaceActions
import io.github.efrul.ozersheli.ui.places.PlacePanel
import io.github.efrul.ozersheli.ui.places.icon
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import java.time.LocalDate
import java.time.LocalTime

/** What a trigger or a condition says of itself with its values, asked while they are being chosen. */
typealias Preview = suspend (PlanCall) -> CallPreview?

/** The places a trigger can wait for, and what adds another. */
@Immutable
class PlacePicks(
    val places: List<SavedPlace> = emptyList(),
    val actions: PlaceActions = PlaceActions(),
    /** Saves a new place, and answers with it as it was saved; null where one cannot be added on the way. */
    val add: (suspend (SavedPlace) -> SavedPlace)? = null,
)

/**
 * "מתי?": the triggers as tiles, then their values. [current] is the one being changed, whose form opens at once. Right
 * after the app started the [tools] are still null, and it waits for them.
 */
@Composable
fun WhenPanel(
    tools: List<AutomationTool>?,
    current: PlanCall?,
    preview: Preview,
    onPick: (PlanCall) -> Unit,
    onDismiss: () -> Unit,
    places: PlacePicks = PlacePicks(),
    picks: AppPicks = AppPicks(),
    today: LocalDate = LocalDate.now(),
) {
    PartPanel(
        title = stringResource(R.string.pick_when),
        tiles = remember(tools) { tools?.let(AutomationTiles::triggers) },
        current = current,
        preview = preview,
        onPick = onPick,
        onDismiss = onDismiss,
        places = places,
        picks = picks,
        today = today,
    )
}

/**
 * "רק אם": the conditions as tiles, then their values. It waits for the [tools] as [WhenPanel] does. [title] says what
 * the condition is for where that is not an automation.
 */
@Composable
fun IfPanel(
    tools: List<AutomationTool>?,
    current: PlanCall?,
    preview: Preview,
    onPick: (PlanCall) -> Unit,
    onDismiss: () -> Unit,
    title: String = stringResource(R.string.pick_if),
    places: PlacePicks = PlacePicks(),
    picks: AppPicks = AppPicks(),
) {
    PartPanel(
        title = title,
        tiles = remember(tools) { tools?.let(AutomationTiles::conditions) },
        current = current,
        preview = preview,
        onPick = onPick,
        onDismiss = onDismiss,
        places = places,
        picks = picks,
    )
}

/**
 * "מה לעשות?": a request in words, which [onWords] adds when it is understood as one step, and tiles for what is done
 * most, and for what the phone's apps and settings open ([picks]). With [start] it opens on words that were not
 * understood, to be put another way, and with [current] on the step that is being changed, when it was written by hand.
 * [trigger] is what starts the automation: a message can be read aloud. [mine] are the personal actions whose steps it
 * can do. [ready] is what the app itself does, for the page of a personal action, which alone can open a screen or
 * listen.
 */
@Composable
fun DoPanel(
    onPick: (PlanStep) -> Unit,
    onWords: suspend (String) -> Boolean,
    onDismiss: () -> Unit,
    start: String = "",
    current: PlanCall? = null,
    picks: AppPicks = AppPicks(),
    startUnclear: Boolean = start.isNotEmpty(),
    ready: List<Action> = emptyList(),
    onReady: (Action) -> Unit = {},
    asks: Boolean = false,
    trigger: PlanCall? = null,
    mine: List<Action> = emptyList(),
    onMine: (Action) -> Unit = {},
) {
    var words by rememberSaveable(stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(start, TextRange(start.length)))
    }
    var unclear by rememberSaveable { mutableStateOf(startUnclear) }
    val scope = rememberCoroutineScope()
    PartPanel(
        title = stringResource(R.string.pick_do),
        tiles = remember(ready.isEmpty(), trigger, mine) {
            if (ready.isEmpty()) AutomationTiles.actions(trigger, mine) else AutomationTiles.actionsWithReady
        },
        current = current,
        preview = { null },
        onPick = { onPick(AutomationTiles.step(it)) },
        onDismiss = onDismiss,
        picks = picks,
        ready = { ReadyActions(ready, onReady) },
        asks = asks,
        onMine = onMine,
    ) {
        WordsField(
            value = words,
            onValue = {
                words = it
                unclear = false
            },
            onDone = {
                if (words.text.isNotBlank()) {
                    scope.launch { if (onWords(words.text.trim())) onDismiss() else unclear = true }
                }
            },
            modifier = Modifier
                .padding(horizontal = OzerTheme.spacing.screen)
                .padding(bottom = if (unclear) 4.dp else 12.dp),
        )
        if (unclear) {
            Text(
                text = stringResource(R.string.pick_words_unclear),
                style = rowDetailStyle,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier
                    .padding(horizontal = OzerTheme.spacing.screen + 6.dp)
                    .padding(bottom = 12.dp)
                    .semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
    }
}

/** Keeps the tile that is open when the phone is turned, by its place among [tiles]. */
private fun tileSaver(tiles: List<TileGroup>?): Saver<MutableState<PartTile?>, Int> {
    val all = tiles.orEmpty().flatMap { it.tiles }
    return Saver(save = { all.indexOf(it.value) }, restore = { mutableStateOf(all.getOrNull(it)) })
}

/** Keeps what a form was made of when the phone is turned: the tool, and its values as JSON. */
private val callSaver = Saver<PlanCall?, ArrayList<String>>(
    save = { call -> call?.let { arrayListOf(it.call, JsonObject(it.args).toString()) } },
    restore = { (tool, args) -> PlanCall(tool, Json.parseToJsonElement(args).jsonObject) },
)

/**
 * A [Panel] with [tiles] in their groups, and after a tap on one of them what it opens. [above] comes over the tiles.
 * While the [tiles] are null it says that they are on their way. A place that is added on the way ([places]) is the one
 * that is picked. [picks] is what the tiles of apps, of the phone's settings and of intents have to choose from.
 */
@Composable
private fun PartPanel(
    title: String,
    tiles: List<TileGroup>?,
    current: PlanCall?,
    preview: Preview,
    onPick: (PlanCall) -> Unit,
    onDismiss: () -> Unit,
    places: PlacePicks = PlacePicks(),
    picks: AppPicks = AppPicks(),
    today: LocalDate = LocalDate.now(),
    asks: Boolean = false,
    onMine: (Action) -> Unit = {},
    ready: @Composable ColumnScope.() -> Unit = {},
    above: @Composable ColumnScope.() -> Unit = {},
) {
    // Only with the tiles is it known what [current] opens, and they may come after the panel.
    var tile by rememberSaveable(tiles == null, saver = tileSaver(tiles)) {
        mutableStateOf(current?.let { call -> tiles?.flatMap { it.tiles }?.firstOrNull { it.opens.asksFor(call) } })
    }
    val open = tile
    // Of the day's times, the one whose form is open. Until one is chosen they are all listed.
    var zman by rememberSaveable(tiles == null) { mutableStateOf(ZmanEvent.of(current)) }
    val listed = open?.opens == Opens.Zman && zman == null
    // Of the apps, the one whose page is open, and where their list was left.
    var app by remember { mutableStateOf<AppEntry?>(null) }
    val apps = rememberAppListState()
    val back = {
        when {
            app != null -> app = null
            open?.opens == Opens.Zman && zman != null -> zman = null
            else -> tile = null
        }
    }
    // What the form of a step was last made of; "אישור" picks it.
    var made by rememberSaveable(open, zman, stateSaver = callSaver) { mutableStateOf<PlanCall?>(null) }
    // And what it opened with, which is not worth asking about.
    var opened by rememberSaveable(open, zman, stateSaver = callSaver) { mutableStateOf<PlanCall?>(null) }
    var touched by rememberSaveable(open, zman) { mutableStateOf(false) }
    val make = { call: PlanCall? ->
        made = call
        if (!touched) opened = call
        touched = true
    }
    // What the form starts from: once the phone was turned, what it was left with there.
    val start = remember(open, zman) { made?.takeIf { open?.opens?.asksFor(it) == true } } ?: current
    val form = open != null && open.opens.hasForm && !listed
    // Why the intent that was tried did not go.
    var failed by remember(open) { mutableStateOf<String?>(null) }
    // The trigger that a new place is being added for.
    var adding by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    var leaving by rememberSaveable { mutableStateOf(false) }
    if (leaving) {
        LeaveDialog(
            title = stringResource(R.string.automation_leave_title),
            onSave = { made?.let(onPick) },
            onDiscard = onDismiss,
            onDismiss = { leaving = false },
        )
    }
    Panel(
        onDismiss = onDismiss,
        asks = { leaving = true }.takeIf { form && made != null && made != opened },
        title = when (open?.opens) {
            null -> title
            Opens.Clock -> stringResource(R.string.pick_clock_title)
            Opens.Zman -> stringResource(zman?.label ?: R.string.pick_zman_title)
            Opens.Hours -> stringResource(R.string.pick_hours_title)
            Opens.Days -> stringResource(R.string.pick_days_title)
            Opens.Apps -> app?.label ?: stringResource(R.string.pick_app_title)
            Opens.Settings -> stringResource(R.string.pick_setting_title)
            else -> open.label.said()
        },
        full = true,
        onBack = if (open == null) null else back,
        scrolls = open?.opens == Opens.Apps || open?.opens == Opens.Settings,
        footer = if (!form) {
            null
        } else {
            {
                PanelButtons(
                    confirm = stringResource(R.string.action_ok),
                    dismiss = if (open.opens == Opens.ByHand) stringResource(R.string.pick_try) else null,
                    onConfirm = { made?.let(onPick) },
                    onDismiss = {
                        made?.let { call ->
                            failed = null
                            scope.launch { failed = picks.onTry(call) }
                        }
                    },
                    enabled = made != null,
                    canDismiss = made != null,
                )
            }
        },
    ) {
        val given = start?.takeIf { open?.opens?.asksFor(it) == true }?.args.orEmpty()
        when (val opens = open?.opens) {
            null, is Opens.Part, is Opens.Mine -> {
                above()
                if (tiles == null) LoadingPage(Modifier.height(LOADING_HEIGHT))
                tiles.orEmpty().forEach { group ->
                    group.title?.let { GroupTitle(stringResource(it)) }
                    TileGrid(
                        tiles = group.tiles.map { each ->
                            PickTile(each.icon, each.label.said()) {
                                when (val then = each.opens) {
                                    is Opens.Part -> onPick(then.call)
                                    is Opens.Mine -> onMine(then.action)
                                    else -> tile = each
                                }
                            }
                        },
                        modifier = Modifier.padding(horizontal = OzerTheme.spacing.screen),
                    )
                }
            }

            is Opens.Options -> RowGroup {
                opens.options.forEach { option ->
                    GroupRow(title = option.label.said(), icon = option.icon, onClick = { onPick(option.call) })
                }
            }

            is Opens.Place -> PlaceList(
                places = places.places,
                said = {
                    when (opens.tool) {
                        AutomationTiles.ARRIVE -> it.to
                        AutomationTiles.AT_PLACE -> it.name
                        else -> it.from
                    }
                },
                onPlace = { onPick(AutomationTiles.place(opens.tool, it.id)) },
                onNew = places.add?.let { { adding = opens.tool } },
            )

            Opens.Clock -> ClockForm(given, today, preview) { make(it) }

            Opens.Zman -> when (val event = zman) {
                null -> ZmanList(preview, onPick = { zman = it })
                else -> key(event) { ZmanForm(event, given, preview) { make(it) } }
            }

            Opens.Hours -> HoursForm(given, preview) { make(it) }

            Opens.Days -> DaysForm(given, preview) { make(it) }

            Opens.MonthDays -> MonthDaysForm(given, preview) { make(it) }

            is Opens.Happens ->
                HappeningForm(opens.what, start?.takeIf(opens.what::holds), picks, preview) { make(it) }

            is Opens.Values -> ValuesForm(opens.tool, given, preview) { make(it) }

            is Opens.Text -> {
                val saved by produceState(emptyList<SavedPlace>(), picks) { value = picks.places() }
                WrittenForm(opens.what, start?.takeIf(opens.what::holds), asks, saved) { make(it) }
            }

            is Opens.Length -> LengthForm(opens, given) { make(it) }

            is Opens.Level -> LevelForm(opens.tool, given) { make(it) }

            Opens.Apps -> when (val chosen = app) {
                null -> AppList(apps, picks, onApp = { app = it })
                else -> AppPage(chosen, picks, onPick)
            }

            Opens.Settings -> SettingList(picks, onPick)

            Opens.Ready -> ready()

            Opens.ByHand -> IntentForm(start?.takeIf(AppSteps::isByHand), picks, failed) {
                make(it)
                failed = null
            }
        }
    }
    adding?.let { tool ->
        PlacePanel(
            place = null,
            places = places.places,
            actions = PlaceActions(
                locate = places.actions.locate,
                onSave = { new ->
                    adding = null
                    scope.launch { onPick(AutomationTiles.place(tool, (places.add?.invoke(new) ?: new).id)) }
                },
                onMap = places.actions.onMap,
            ),
            onDismiss = { adding = null },
        )
    }
}

/** The saved places, as arriving at each or leaving it is said, and a new one. */
@Composable
private fun PlaceList(
    places: List<SavedPlace>,
    said: (Places.Words) -> String,
    onPlace: (SavedPlace) -> Unit,
    onNew: (() -> Unit)?,
) {
    RowGroup {
        for (place in places) {
            GroupRow(
                title = said(place.words),
                detail = if (place.position == null) stringResource(R.string.place_unknown) else null,
                icon = place.icon,
                onClick = { onPlace(place) },
            )
        }
        if (onNew != null) {
            GroupRow(
                title = stringResource(R.string.place_new),
                icon = OzerIcons.Add,
                tone = RowTone.ACTION,
                onClick = onNew,
            )
        }
    }
}

/** The app's own [actions], by what a tap on each does. */
@Composable
private fun ReadyActions(actions: List<Action>, onPick: (Action) -> Unit) {
    val groups = listOf(
        R.string.pick_ready_switches to actions.filter { it.does is ActionDoes.Toggle },
        R.string.pick_ready_screens to actions.filter { it.does is ActionDoes.OpenScreen },
        R.string.pick_ready_requests to actions.filter { it.does is ActionDoes.Say },
        R.string.pick_ready_starts to actions.filter { it.does is ActionDoes.Listen || it.does is ActionDoes.Type },
    )
    Column {
        for ((title, group) in groups) {
            if (group.isEmpty()) continue
            GroupTitle(stringResource(title))
            RowGroup {
                for (action in group) {
                    GroupRow(
                        title = action.label,
                        detail = when (val does = action.does) {
                            is ActionDoes.Say -> "„${does.text}”"
                            is ActionDoes.Type -> "„${does.prefill.trim()}…”"
                            else -> null
                        },
                        icon = OzerIcons.byName(action.icon),
                        onClick = { onPick(action) },
                    )
                }
            }
        }
    }
}

/** Whether what this opens is a form, which "אישור" picks as it is filled, and not a list, where a touch picks. */
private val Opens.hasForm: Boolean
    get() = when (this) {
        is Opens.Options, is Opens.Mine, is Opens.Place, Opens.Apps, Opens.Settings, Opens.Ready -> false
        else -> true
    }

/** Whether this asks for the values of [call], and so changes it in place of starting anew. */
private fun Opens.asksFor(call: PlanCall): Boolean = when (this) {
    Opens.Clock -> call.call == "trigger.time.at"

    Opens.Zman -> ZmanEvent.of(call) != null

    Opens.Hours -> call.call == "condition.time.between" && "period" !in call.args

    Opens.Days -> call.call == "condition.weekday" && "day" !in call.args

    is Opens.Values -> call.call == tool.id

    is Opens.Text -> what.holds(call)

    is Opens.Happens -> what.holds(call)

    Opens.ByHand -> AppSteps.isByHand(call)

    // One with a name, or for a level that is said ("עוד קצת"), is more than the form shows.
    is Opens.Length -> call.call == tool && call.args.keys == setOf("duration") && call.args.seconds("duration") > 0

    is Opens.Level -> call.call == tool && call.args.keys == setOf("level") && call.args.percent("level") != null

    Opens.MonthDays -> call.call == "condition.monthday"

    else -> false
}

/** A time, and the days of the week it comes on, or the one date; without either it is once, the next time it comes. */
@Composable
private fun ColumnScope.ClockForm(
    given: Map<String, JsonElement>,
    today: LocalDate,
    preview: Preview,
    onMade: (PlanCall) -> Unit,
) {
    var time by remember { mutableStateOf(given.time("time") ?: LocalTime.of(7, 0)) }
    var days by remember { mutableStateOf(if (given.isEmpty()) WEEK else given.days("days")) }
    var date by remember { mutableStateOf(given.text("date")?.takeIf { days.isEmpty() }) }
    var dating by remember { mutableStateOf(false) }
    var until by remember { mutableStateOf(given.time("until")) }
    var asking by remember { mutableStateOf(false) }
    val call = PlanCall(
        "trigger.time.at",
        buildMap {
            put("time", JsonPrimitive(HebrewDates.time(time)))
            until?.takeIf { it != time }?.let { put("until", JsonPrimitive(HebrewDates.time(it))) }
            if (days.isNotEmpty()) put("days", days.json()) else date?.let { put("date", JsonPrimitive(it)) }
        },
    )
    Row(Modifier.fillMaxWidth(), Arrangement.Center) { TimeBox(time, onTime = { time = it }, big = true) }
    WeekdayCircles(days, onDays = {
        days = it
        if (it.isNotEmpty()) date = null
    })
    Spacer(Modifier.height(12.dp))
    val on = date?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
    PillRow {
        FilterPill(
            on?.let { "${HebrewDates.weekday(it)}, ${HebrewDates.dayMonth(it)}" }
                ?: stringResource(R.string.pick_on_date),
            date != null,
            { dating = true },
        )
    }
    PillRow {
        FilterPill(stringResource(R.string.until_none), until == null, { until = null })
        val label = until?.let { stringResource(R.string.until_time, HebrewDates.time(it)) }
        FilterPill(label ?: stringResource(R.string.until_hour), until != null, { asking = true })
    }
    Said(call, preview, once = days.isEmpty(), onMade)
    if (dating) {
        DatePanel(
            start = on?.takeIf { it >= today } ?: today,
            today = today,
            onDate = {
                dating = false
                date = it.toString()
                days = emptySet()
            },
            onDismiss = { dating = false },
            earliest = today,
        )
    }
    if (asking) {
        TimeDialog(
            time = until ?: time.plusHours(NIGHT_HOURS),
            onTime = {
                asking = false
                until = it
            },
            onDismiss = { asking = false },
        )
    }
}

@Composable
private fun ColumnScope.HoursForm(given: Map<String, JsonElement>, preview: Preview, onMade: (PlanCall) -> Unit) {
    // "אחרי שמונה בערב" has one hour, and the day says the other.
    val hours = ConditionTimeBetween.ends(given.time("from"), given.time("to"))
    var from by remember { mutableStateOf(hours?.first ?: LocalTime.of(17, 0)) }
    var to by remember { mutableStateOf(hours?.second ?: LocalTime.of(22, 0)) }
    val call = PlanCall(
        "condition.time.between",
        mapOf("from" to JsonPrimitive(HebrewDates.time(from)), "to" to JsonPrimitive(HebrewDates.time(to))),
    )
    FromTo(from, to, onFrom = { from = it }, onTo = { to = it })
    Said(call, preview, once = false, onMade)
}

/** Two hours, the start and the end, which a tap changes. */
@Composable
internal fun FromTo(from: LocalTime, to: LocalTime, onFrom: (LocalTime) -> Unit, onTo: (LocalTime) -> Unit) {
    // The hour being changed: true from the start on, false only the end.
    var asking by remember { mutableStateOf<Boolean?>(null) }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = OzerTheme.spacing.screen),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        listOf(true to R.string.pick_hours_from, false to R.string.pick_hours_to).forEach { (start, label) ->
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    stringResource(label),
                    style = rowTitleStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 6.dp),
                )
                TimeTile(if (start) from else to, onClick = { asking = start }, Modifier.fillMaxWidth())
            }
        }
    }
    asking?.let { start ->
        HoursDialog(
            start = start,
            from = from,
            to = to,
            onFrom = onFrom,
            onTo = {
                asking = null
                onTo(it)
            },
            onDismiss = { asking = null },
        )
    }
}

@Composable
private fun ColumnScope.DaysForm(given: Map<String, JsonElement>, preview: Preview, onMade: (PlanCall) -> Unit) {
    var days by remember { mutableStateOf(given.days("days").ifEmpty { WORKDAYS }) }
    // A condition on no day at all would never hold: the last one stays.
    WeekdayCircles(days, onDays = { if (it.isNotEmpty()) days = it })
    Said(PlanCall("condition.weekday", mapOf("days" to days.json())), preview, once = false, onMade)
}

/** A part of the month, a day of it, or the days from one until another, which may go over its end (25 to 5). */
@Composable
private fun ColumnScope.MonthDaysForm(given: Map<String, JsonElement>, preview: Preview, onMade: (PlanCall) -> Unit) {
    var period by remember {
        mutableStateOf(given.text("period") ?: MONTH_PERIODS.keys.first().takeIf { "day" !in given })
    }
    var from by remember { mutableIntStateOf(given.day("day") ?: 1) }
    var to by remember { mutableIntStateOf(given.day("to") ?: from) }
    Choices(MONTH_PERIODS.keys.toList(), period, { stringResource(MONTH_PERIODS.getValue(it)) }) { period = it }
    MonthDays(from.takeIf { period == null }, to) { day ->
        if (period != null || from != to) {
            from = day
            period = null
        }
        // A second day ends the days that the first one began.
        to = day
    }
    FormNote(R.string.pick_month_note)
    val args = when {
        period != null -> mapOf("period" to JsonPrimitive(period))
        from == to -> mapOf("day" to JsonPrimitive(from))
        else -> mapOf("day" to JsonPrimitive(from), "to" to JsonPrimitive(to))
    }
    Said(PlanCall("condition.monthday", args), preview, once = false, onMade)
}

/** The days of a month in weeks of seven, those [from] one until [to] another chosen; none while [from] is null. */
@Composable
private fun MonthDays(from: Int?, to: Int, onDay: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier = Modifier.padding(horizontal = OzerTheme.spacing.screen).padding(bottom = 10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        (1..LONGEST_MONTH).chunked(WEEK.count()).forEach { week ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                week.forEach { day ->
                    val on = from != null && if (from <= to) day in from..to else day >= from || day <= to
                    Surface(
                        onClick = { onDay(day) },
                        shape = CircleShape,
                        color = if (on) colors.primary else colors.surfaceContainer,
                        contentColor = if (on) colors.onPrimary else colors.onSurface,
                        modifier = Modifier.size(42.dp).semantics { selected = on },
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text("$day", style = rowTitleStyle.copy(fontSize = 14.sp), maxLines = 1)
                        }
                    }
                }
                // The last week is short, and its days stay under those above them.
                repeat(WEEK.count() - week.size) { Spacer(Modifier.size(42.dp)) }
            }
        }
    }
}

private fun Map<String, JsonElement>.day(name: String): Int? =
    text(name)?.toDoubleOrNull()?.toInt()?.takeIf { it in 1..LONGEST_MONTH }

private const val LONGEST_MONTH = 31

private val MONTH_PERIODS = linkedMapOf(
    "start" to R.string.pick_month_start,
    "middle" to R.string.pick_month_middle,
    "end" to R.string.pick_month_end,
    "last" to R.string.pick_month_last,
)

/** The values of a tool of an added pack, by the type of each. */
@Composable
private fun ColumnScope.ValuesForm(
    tool: AutomationTool,
    given: Map<String, JsonElement>,
    preview: Preview,
    onMade: (PlanCall) -> Unit,
) {
    var args by remember { mutableStateOf(given) }
    val inset = Modifier.padding(horizontal = OzerTheme.spacing.screen)
    tool.params.forEach { param ->
        val value = args.text(param.name)
        val onValue = { new: JsonElement? -> args = if (new == null) args - param.name else args + (param.name to new) }
        val label = param.ask ?: tool.name
        when (param.type) {
            "enum" -> {
                if (param.ask != null) FieldLabel(param.ask!!)
                Choices(param.choices.map { it.id }, value, { id -> param.label(id) }) {
                    // What does not have to be said is taken back by another tap: any prayer, and not only "מנחה".
                    onValue(JsonPrimitive(it).takeUnless { _ -> it == value && !param.required })
                }
            }

            "time" -> {
                FieldLabel(label)
                TimeBox(args.time(param.name) ?: LocalTime.of(7, 0), {
                    onValue(JsonPrimitive(HebrewDates.time(it)))
                }, inset)
            }

            // "רבע שעה לפני מנחה". Of any other length of time there is no way to tell what it is.
            "duration" -> if (param.name == "before") {
                OffsetChoices(args.seconds(param.name)) { onValue(it.takeIf { s -> s > 0 }?.let(::JsonPrimitive)) }
            }

            "weekdays" -> WeekdayCircles(args.days(param.name), onDays = {
                onValue(it.takeIf { d -> d.isNotEmpty() }?.json())
            })

            "percent", "number", "integer" -> if (param.required || param.ask != null) {
                OutlinedTextField(
                    value = value.orEmpty(),
                    onValueChange = { onValue(it.filter(Char::isDigit).toIntOrNull()?.let(::JsonPrimitive)) },
                    label = { Text(label) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = inset.fillMaxWidth(),
                )
            }

            "text" -> if (param.required || param.ask != null) {
                OutlinedTextField(
                    value = value.orEmpty(),
                    onValueChange = { text -> onValue(text.ifBlank { null }?.let(::JsonPrimitive)) },
                    label = { Text(label) },
                    modifier = inset.fillMaxWidth(),
                )
            }
        }
    }
    val ready = tool.params.filter { it.required }.all { it.name in args }
    if (ready) Said(PlanCall(tool.id, args), preview, once = false, onMade)
}

private fun AutomationParam.label(id: String): String = choices.firstOrNull { it.id == id }?.label ?: id

@Composable
internal fun FieldLabel(text: String) {
    Text(
        text,
        style = rowTitleStyle,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = OzerTheme.spacing.screen + 6.dp, vertical = 6.dp),
    )
}

/**
 * How [call] says itself ("כל יום ב-07:00"), when it comes next, or why it does not; and it is what "אישור" picks as
 * long as it does.
 */
@Composable
internal fun ColumnScope.Said(call: PlanCall, preview: Preview, once: Boolean, onMade: (PlanCall) -> Unit) {
    var answer by remember { mutableStateOf<CallPreview?>(null) }
    LaunchedEffect(call) {
        onMade(call)
        answer = preview(call)
    }
    val text = answer?.data?.get("text") as? String
    val next = answer?.data?.get("nextText") as? String
    val problem = answer?.takeIf { !it.ok }?.say
    Column(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .padding(horizontal = OzerTheme.spacing.screen + 6.dp)
            .padding(top = 12.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
    ) {
        if (text != null) {
            Text(
                if (once) stringResource(R.string.automation_once, text) else text,
                style = rowTitleStyle.copy(fontWeight = FontWeight.Medium),
            )
        }
        val more = problem ?: next?.let { stringResource(R.string.pick_next, it) }
        if (more != null) {
            Text(
                more,
                style = rowDetailStyle,
                color = MaterialTheme.colorScheme.run { if (problem != null) error else onSurfaceVariant },
            )
        }
    }
}

/** A time in large digits, which a tap changes. */
@Composable
internal fun TimeBox(
    time: LocalTime,
    onTime: (LocalTime) -> Unit,
    modifier: Modifier = Modifier,
    big: Boolean = false,
) {
    var picking by remember { mutableStateOf(false) }
    TimeTile(time, onClick = { picking = true }, modifier, big)
    if (picking) {
        TimeDialog(
            time = time,
            onTime = {
                picking = false
                onTime(it)
            },
            onDismiss = { picking = false },
        )
    }
}

@Composable
private fun TimeTile(time: LocalTime, onClick: () -> Unit, modifier: Modifier = Modifier, big: Boolean = false) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = modifier.semantics { role = Role.Button },
    ) {
        Box(Modifier.heightIn(min = if (big) 76.dp else 60.dp), Alignment.Center) {
            Text(
                HebrewDates.time(time),
                style = MaterialTheme.typography.headlineMedium.copy(
                    fontSize = if (big) 38.sp else 24.sp,
                    lineHeight = if (big) 44.sp else 30.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
                modifier = Modifier.padding(horizontal = if (big) 28.dp else 12.dp),
            )
        }
    }
}

/** The seven days of the week, each a circle that a tap turns on and off. */
@Composable
internal fun WeekdayCircles(days: Set<Int>, onDays: (Set<Int>) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = OzerTheme.spacing.screen)
            .padding(top = 14.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        WEEK.forEach { day ->
            val on = day in days
            // 1 January 2023 was a Sunday, the first day of the week here.
            val name = HebrewDates.weekday(LocalDate.of(2023, 1, day))
            Surface(
                onClick = { onDays(if (on) days - day else days + day) },
                shape = CircleShape,
                color = if (on) colors.primary else colors.surfaceContainer,
                contentColor = if (on) colors.onPrimary else colors.onSurface,
                modifier = Modifier
                    .size(42.dp)
                    .semantics {
                        contentDescription = name
                        role = Role.Checkbox
                        toggleableState = ToggleableState(on)
                    },
            ) {
                Box(Modifier.clearAndSetSemantics {}, Alignment.Center) {
                    Text(LETTERS[day - 1], style = rowTitleStyle.copy(fontSize = 14.sp), maxLines = 1)
                }
            }
        }
    }
}

/** Pills to choose one of, on as many lines as they need, with [more] after them. */
@Composable
internal fun <T> Choices(
    options: List<T>,
    chosen: T?,
    label: @Composable (T) -> String,
    more: @Composable () -> Unit = {},
    onChoose: (T) -> Unit,
) {
    PillRow {
        options.forEach { option -> FilterPill(label(option), option == chosen, { onChoose(option) }) }
        more()
    }
}

/** Pills of a form, on as many lines as they need. */
@Composable
internal fun PillRow(pills: @Composable () -> Unit) {
    FlowRow(
        modifier = Modifier
            .padding(horizontal = OzerTheme.spacing.screen)
            .padding(bottom = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) { pills() }
}

/** A pill to write a request in, with a check at its end that adds it. */
@Composable
private fun WordsField(
    value: TextFieldValue,
    onValue: (TextFieldValue) -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val placeholder = stringResource(R.string.pick_words)
    BasicTextField(
        value = value,
        onValueChange = onValue,
        singleLine = true,
        textStyle = rowTitleStyle.copy(color = colors.onSurface),
        cursorBrush = SolidColor(colors.primary),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
        modifier = modifier.semantics { contentDescription = placeholder },
        decorationBox = { field ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .background(colors.surfaceContainerHigh, CircleShape)
                    .padding(start = 20.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.weight(1f)) {
                    if (value.text.isEmpty()) {
                        Text(
                            placeholder,
                            style = rowTitleStyle,
                            color = colors.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.clearAndSetSemantics {},
                        )
                    }
                    field()
                }
                IconButton(onClick = onDone, enabled = value.text.isNotBlank()) {
                    Icon(painterResource(OzerIcons.Check), contentDescription = stringResource(R.string.pick_words_add))
                }
            }
        },
    )
}

/** The room the tiles are waited for in: about half of what they take. */
private val LOADING_HEIGHT = 180.dp

/** The days as the triggers count them: 1 is Sunday. */
internal val WEEK = (1..7).toSet()

/** How long after it starts an hour is offered as the end, before one is chosen: "מ-23:00 עד 07:00". */
private const val NIGHT_HOURS = 8L
private val WORKDAYS = (1..5).toSet()
private val LETTERS = listOf("א׳", "ב׳", "ג׳", "ד׳", "ה׳", "ו׳", "ש׳")

internal fun Set<Int>.json() = JsonArray(sorted().map { JsonPrimitive(it) })

internal fun Map<String, JsonElement>.days(name: String): Set<Int> =
    (get(name) as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.intOrNull }?.toSet().orEmpty()

internal fun Map<String, JsonElement>.seconds(name: String): Int =
    get(name)?.let(ParamValues::parseDurationSeconds)?.toInt() ?: 0

internal fun Map<String, JsonElement>.time(name: String): LocalTime? =
    text(name)?.let { runCatching { LocalTime.parse(it) }.getOrNull() }

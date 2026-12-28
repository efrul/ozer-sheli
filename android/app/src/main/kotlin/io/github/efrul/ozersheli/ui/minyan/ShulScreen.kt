@file:OptIn(ExperimentalMaterial3Api::class)

package io.github.efrul.ozersheli.ui.minyan

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.builtins.MinyanTimes
import io.github.efrul.ozersheli.builtins.Prayer
import io.github.efrul.ozersheli.data.model.Minyan
import io.github.efrul.ozersheli.data.model.Shul
import io.github.efrul.ozersheli.data.prefs.SavedPosition
import io.github.efrul.ozersheli.designsystem.component.FilterPill
import io.github.efrul.ozersheli.designsystem.component.GroupFieldRow
import io.github.efrul.ozersheli.designsystem.component.GroupRow
import io.github.efrul.ozersheli.designsystem.component.GroupTitle
import io.github.efrul.ozersheli.designsystem.component.RowGroup
import io.github.efrul.ozersheli.designsystem.component.RowTone
import io.github.efrul.ozersheli.designsystem.component.rowDetailStyle
import io.github.efrul.ozersheli.designsystem.component.rowTitleStyle
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.minyan.daysOf
import io.github.efrul.ozersheli.minyan.rule
import io.github.efrul.ozersheli.ui.automations.WeekdayCircles
import io.github.efrul.ozersheli.ui.common.ActionIcon
import io.github.efrul.ozersheli.ui.common.AlertPanel
import io.github.efrul.ozersheli.ui.common.LeaveDialog
import io.github.efrul.ozersheli.ui.common.OffsetDialog
import io.github.efrul.ozersheli.ui.common.Panel
import io.github.efrul.ozersheli.ui.common.PanelButtons
import io.github.efrul.ozersheli.ui.common.SideChoice
import io.github.efrul.ozersheli.ui.common.TOP_BAR_HEIGHT
import io.github.efrul.ozersheli.ui.common.TimeDialog
import io.github.efrul.ozersheli.ui.common.alertText
import io.github.efrul.ozersheli.ui.common.offsetText
import io.github.efrul.ozersheli.ui.common.typingArea
import io.github.efrul.ozersheli.ui.places.Located
import io.github.efrul.ozersheli.ui.places.PositionRow
import io.github.efrul.ozersheli.ui.zmanim.hm
import java.io.Serializable
import java.time.LocalTime

/** A synagogue as it is being written, and its prayers. */
data class ShulDraft(val shul: Shul, val minyanim: List<Minyan> = emptyList()) : Serializable {
    val isNew: Boolean get() = shul.id == 0L

    companion object {
        fun new() = ShulDraft(Shul(name = "", createdAt = 0, updatedAt = 0))
    }
}

/**
 * A new synagogue, or one to change (docs/design/screens.md §19), as an event of the calendar is written: its name, its
 * address, its neighborhood, where it is and a note, and its prayers, each a row that opens [MinyanForm]. Closing it after a change ([changed]) asks first.
 */
@Composable
fun ShulScreen(
    draft: ShulDraft,
    onChange: (ShulDraft) -> Unit,
    onSave: () -> Unit,
    onDelete: (() -> Unit)?,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    changed: Boolean = false,
    locate: suspend () -> Located = { Located.Unknown(R.string.place_not_found) },
) {
    // The prayer being changed, by its place in the list; one after the last for a new one.
    var editing by rememberSaveable { mutableStateOf<Int?>(null) }
    var leaving by rememberSaveable { mutableStateOf(false) }
    val shul = draft.shul
    val close = { if (changed) leaving = true else onClose() }
    BackHandler(onBack = close)
    if (leaving) {
        LeaveDialog(
            title = stringResource(R.string.shul_leave_title),
            onSave = {
                leaving = false
                onSave()
            },
            onDiscard = onClose,
            onDismiss = { leaving = false },
            canSave = shul.name.isNotBlank(),
        )
    }
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        stringResource(if (draft.isNew) R.string.shul_new else R.string.shul_edit),
                        style = MaterialTheme.typography.titleLarge.copy(fontSize = 21.sp),
                        maxLines = 1,
                    )
                },
                expandedHeight = TOP_BAR_HEIGHT,
                navigationIcon = { ActionIcon(OzerIcons.Close, stringResource(R.string.event_close), close) },
                actions = {
                    if (onDelete != null) {
                        ActionIcon(OzerIcons.Delete, stringResource(R.string.shul_delete), onDelete)
                    }
                    Button(
                        onClick = onSave,
                        enabled = shul.name.isNotBlank(),
                        modifier = Modifier.padding(end = OzerTheme.spacing.item),
                    ) { Text(stringResource(R.string.event_save)) }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .consumeWindowInsets(padding)
                .imePadding()
                .typingArea(),
            contentPadding = PaddingValues(top = 4.dp, bottom = 28.dp),
        ) {
            item(key = "shul") {
                RowGroup {
                    GroupFieldRow(
                        value = shul.name,
                        label = stringResource(R.string.shul_name),
                        onChange = { onChange(draft.copy(shul = shul.copy(name = it))) },
                        plainIcon = OzerIcons.Synagogue,
                        singleLine = true,
                    )
                    GroupFieldRow(
                        value = shul.address.orEmpty(),
                        label = stringResource(R.string.shul_address),
                        onChange = { onChange(draft.copy(shul = shul.copy(address = it))) },
                        plainIcon = OzerIcons.Place,
                        singleLine = true,
                    )
                    GroupFieldRow(
                        value = shul.area.orEmpty(),
                        label = stringResource(R.string.shul_area),
                        onChange = { onChange(draft.copy(shul = shul.copy(area = it))) },
                        plainIcon = OzerIcons.Map,
                        singleLine = true,
                    )
                    PositionRow(
                        position = shul.latitude?.let { lat -> shul.longitude?.let { SavedPosition(lat, it) } },
                        locate = locate,
                        onPosition = {
                            onChange(draft.copy(shul = shul.copy(latitude = it?.latitude, longitude = it?.longitude)))
                        },
                        why = stringResource(R.string.shul_here_body),
                    )
                    GroupFieldRow(
                        value = shul.note.orEmpty(),
                        label = stringResource(R.string.shul_note),
                        onChange = { onChange(draft.copy(shul = shul.copy(note = it))) },
                        plainIcon = OzerIcons.Text,
                    )
                }
            }
            item(key = "prayers") {
                GroupTitle(stringResource(R.string.shul_prayers))
                RowGroup {
                    draft.inOrder().forEach { (at, minyan) -> MinyanRow(minyan, shul) { editing = at } }
                    GroupRow(
                        title = stringResource(R.string.shul_add_prayer),
                        plainIcon = OzerIcons.Add,
                        tone = RowTone.ACTION,
                        onClick = { editing = draft.minyanim.size },
                    )
                }
                Text(
                    stringResource(R.string.shul_days_note),
                    style = rowDetailStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .padding(horizontal = OzerTheme.spacing.screen + 6.dp)
                        .padding(top = 8.dp),
                )
            }
        }
    }
    editing?.let { at ->
        val old = draft.minyanim.getOrNull(at)
        MinyanForm(
            start = old ?: newMinyan(draft.minyanim),
            isNew = old == null,
            onDone = { minyan ->
                editing = null
                val all = draft.minyanim.toMutableList()
                if (old == null) all += minyan else all[at] = minyan
                onChange(draft.copy(minyanim = all))
            },
            onRemove = {
                editing = null
                onChange(draft.copy(minyanim = draft.minyanim.filterIndexed { i, _ -> i != at }))
            },
            onDismiss = { editing = null },
        )
    }
}

/** The prayers with where each is in the list, by their order in the day. */
private fun ShulDraft.inOrder(): List<Pair<Int, Minyan>> {
    val rules = minyanim.mapIndexedNotNull { at, minyan -> minyan.copy(id = at.toLong()).rule(shul) }
    return rules.inOrder().map { it.id.toInt() to minyanim[it.id.toInt()] }
}

/** The first prayer that is not there yet, at an hour that is usual for it, on the weekdays. */
private fun newMinyan(beside: List<Minyan>): Minyan {
    val prayer = Prayer.entries.firstOrNull { p -> beside.none { it.prayer == p.id } } ?: Prayer.SHACHARIT
    return Minyan(shulId = 0, prayer = prayer.id, days = daysOf((1..5).toSet()), minute = usualMinute(prayer))
}

private fun usualMinute(prayer: Prayer): Int = when (prayer) {
    Prayer.SHACHARIT -> 6 * 60 + 30
    Prayer.MINCHA -> 13 * 60 + 15
    Prayer.ARVIT -> 20 * 60
}

@Composable
private fun MinyanRow(minyan: Minyan, shul: Shul, onClick: () -> Unit) {
    val rule = minyan.rule(shul) ?: return
    val reminder = rule.remindBefore?.let { stringResource(R.string.minyanim_reminder_set, alertText(it)) }
    GroupRow(
        title = rule.prayer.label,
        detail = listOfNotNull(rule.daysText, rule.timeText.takeIf { rule.time == null }, reminder, rule.note)
            .joinToString(" · "),
        trailing = {
            rule.time?.let { Text(hm(it), style = rowTitleStyle.copy(fontWeight = FontWeight.SemiBold), maxLines = 1) }
        },
        onClick = onClick,
    )
}

/** One prayer: which, on which days, at an hour or by a zman, and the reminder before it. */
@Composable
private fun MinyanForm(
    start: Minyan,
    isNew: Boolean,
    onDone: (Minyan) -> Unit,
    onRemove: () -> Unit,
    onDismiss: () -> Unit,
) {
    var minyan by rememberSaveable { mutableStateOf(start) }
    var picking by rememberSaveable { mutableStateOf<Picking?>(null) }
    val prayer = Prayer.of(minyan.prayer) ?: Prayer.SHACHARIT
    val byZman = minyan.minute == null
    val inset = Modifier
        .fillMaxWidth()
        .padding(horizontal = OzerTheme.spacing.screen)
    val done = {
        val said = minyan.copy(note = minyan.note?.trim()?.ifEmpty { null })
        onDone(if (byZman) said else said.copy(zman = null, offset = 0))
    }
    var leaving by rememberSaveable { mutableStateOf(false) }
    if (leaving) {
        LeaveDialog(
            title = stringResource(R.string.minyan_leave_title),
            onSave = done,
            onDiscard = onDismiss,
            onDismiss = { leaving = false },
        )
    }
    Panel(
        onDismiss = onDismiss,
        full = true,
        asks = { leaving = true }.takeIf { minyan != start },
        title = stringResource(if (isNew) R.string.minyan_new else R.string.minyan_edit),
        footer = {
            PanelButtons(
                confirm = stringResource(R.string.action_ok),
                dismiss = stringResource(if (isNew) R.string.action_cancel else R.string.minyan_remove),
                onConfirm = done,
                onDismiss = if (isNew) onDismiss else onRemove,
            )
        },
    ) {
        SideChoice(
            options = Prayer.entries,
            chosen = prayer,
            onChoose = {
                // An hour that nobody chose goes with the prayer.
                val usual = minyan.minute == usualMinute(prayer)
                minyan = minyan.copy(
                    prayer = it.id,
                    minute = if (usual) usualMinute(it) else minyan.minute,
                    zman = if (minyan.zman in zmanim(it)) minyan.zman else usualZman(it),
                )
            },
            modifier = inset,
        ) { it.label }
        val days = minyan.weekdays.ifEmpty { MinyanTimes.EVERY_DAY }
        // A prayer on no day at all would never come: the last one stays.
        WeekdayCircles(days, onDays = { if (it.isNotEmpty()) minyan = minyan.copy(days = daysOf(it)) })
        SideChoice(
            options = listOf(false, true),
            chosen = byZman,
            onChoose = {
                minyan = if (it) {
                    minyan.copy(minute = null, zman = minyan.zman ?: usualZman(prayer))
                } else {
                    minyan.copy(minute = minyan.minute ?: usualMinute(prayer))
                }
            },
            modifier = inset.padding(top = 14.dp, bottom = 8.dp),
        ) { stringResource(if (it) R.string.minyan_by_zman else R.string.minyan_fixed) }
        if (byZman) {
            Pills {
                (zmanim(prayer) + listOfNotNull(minyan.zman)).distinct().forEach { id ->
                    FilterPill(
                        MinyanTimes.zmanName(id).orEmpty(),
                        id == minyan.zman,
                        {
                            // "צאת השבת" on the weekdays would never come: the day goes with it.
                            val ofZman = MinyanTimes.daysOfZman(id)?.let(::daysOf)
                            minyan = minyan.copy(zman = id, days = ofZman ?: minyan.days)
                        },
                    )
                }
            }
            Pills(Modifier.padding(top = 14.dp)) {
                OFFSETS.forEach { offset ->
                    FilterPill(
                        offsetText(-offset * SECONDS),
                        offset == minyan.offset,
                        { minyan = minyan.copy(offset = offset) },
                    )
                }
                val other = minyan.offset !in OFFSETS
                FilterPill(
                    if (other) offsetText(-minyan.offset * SECONDS) else stringResource(R.string.offset_other),
                    other,
                    { picking = Picking.OFFSET },
                )
            }
        }
        RowGroup(Modifier.padding(top = if (byZman) 14.dp else 0.dp)) {
            if (!byZman) {
                GroupRow(
                    title = stringResource(R.string.minyan_time),
                    plainIcon = OzerIcons.Schedule,
                    trailing = {
                        Text(
                            hm(timeOf(minyan)),
                            style = rowTitleStyle.copy(fontWeight = FontWeight.SemiBold),
                            maxLines = 1,
                        )
                    },
                    onClick = { picking = Picking.TIME },
                )
            }
            GroupRow(
                title = stringResource(R.string.minyan_reminder),
                plainIcon = OzerIcons.Notifications,
                value = alertText(minyan.remindBefore),
                onClick = { picking = Picking.REMINDER },
            )
            GroupFieldRow(
                value = minyan.note.orEmpty(),
                label = stringResource(R.string.minyan_note),
                onChange = { minyan = minyan.copy(note = it) },
                plainIcon = OzerIcons.Text,
                singleLine = true,
            )
        }
    }
    when (picking) {
        Picking.TIME -> TimeDialog(
            time = timeOf(minyan),
            onTime = {
                picking = null
                minyan = minyan.copy(minute = it.hour * 60 + it.minute)
            },
            onDismiss = { picking = null },
        )

        Picking.OFFSET -> OffsetDialog(
            before = -minyan.offset,
            onBefore = {
                picking = null
                minyan = minyan.copy(offset = -it)
            },
            onDismiss = { picking = null },
        )

        Picking.REMINDER -> AlertPanel(
            title = stringResource(R.string.minyanim_remind),
            chosen = minyan.remindBefore,
            onPick = {
                picking = null
                minyan = minyan.copy(remindBefore = it?.coerceAtLeast(0))
            },
            onDismiss = { picking = null },
        )

        null -> Unit
    }
}

private enum class Picking { TIME, OFFSET, REMINDER }

private fun timeOf(minyan: Minyan): LocalTime = (minyan.minute ?: 0).let { LocalTime.of(it / 60, it % 60) }

/** The zmanim that [prayer] is set by. A voice request may give any of [MinyanTimes.ZMANIM]. */
private fun zmanim(prayer: Prayer): List<String> = when (prayer) {
    Prayer.SHACHARIT -> listOf("alot", "misheyakir", "sunrise")
    Prayer.MINCHA -> listOf("mincha_gedola", "mincha_ketana", "plag", "candle_lighting", "sunset")
    Prayer.ARVIT -> listOf("plag", "sunset", "tzeit", "tzeit_rt", "havdalah")
}

private fun usualZman(prayer: Prayer): String = when (prayer) {
    Prayer.SHACHARIT -> "sunrise"
    Prayer.MINCHA -> "sunset"
    Prayer.ARVIT -> "tzeit"
}

@Composable
private fun Pills(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    FlowRow(
        modifier = modifier.padding(horizontal = OzerTheme.spacing.screen),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) { content() }
}

/** The ready distances from a zman, in minutes: at it, before it, and a while after it. */
private val OFFSETS = listOf(0, -10, -15, -20, -30, 10, 20)

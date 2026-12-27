package io.github.efrul.ozersheli.ui.minyan

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.builtins.ComingMinyan
import io.github.efrul.ozersheli.builtins.MinyanRule
import io.github.efrul.ozersheli.builtins.Prayer
import io.github.efrul.ozersheli.builtins.ShulNames
import io.github.efrul.ozersheli.data.model.Shul
import io.github.efrul.ozersheli.data.model.ShulWithMinyanim
import io.github.efrul.ozersheli.designsystem.component.FilterPill
import io.github.efrul.ozersheli.designsystem.component.GroupRow
import io.github.efrul.ozersheli.designsystem.component.GroupTitle
import io.github.efrul.ozersheli.designsystem.component.RowGroup
import io.github.efrul.ozersheli.designsystem.component.RowTone
import io.github.efrul.ozersheli.designsystem.component.rowDetailStyle
import io.github.efrul.ozersheli.designsystem.component.rowTitleStyle
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.engine.HebrewText
import io.github.efrul.ozersheli.minyan.destination
import io.github.efrul.ozersheli.minyan.rule
import io.github.efrul.ozersheli.ui.common.ActionIcon
import io.github.efrul.ozersheli.ui.common.AlertPanel
import io.github.efrul.ozersheli.ui.common.EmptyState
import io.github.efrul.ozersheli.ui.common.OzerSnackbarHost
import io.github.efrul.ozersheli.ui.common.OzerTopBar
import io.github.efrul.ozersheli.ui.common.Panel
import io.github.efrul.ozersheli.ui.common.offsetText
import io.github.efrul.ozersheli.ui.zmanim.hm
import io.github.efrul.ozersheli.ui.zmanim.until
import java.time.Duration
import java.time.ZonedDateTime

/**
 * What the minyanim screen shows at [now]: the user's synagogues, and the prayers that come next, of all ([coming]) and of
 * each prayer, as [comingOf] gives them, the soonest first.
 */
data class MinyanimUi(
    val now: ZonedDateTime,
    val shuls: List<ShulWithMinyanim>,
    val comingOf: Map<Prayer?, List<ComingMinyan>>,
) {
    /** The prayers there are, for the choice between them. */
    val prayers: List<Prayer> get() = Prayer.entries.filter { comingOf[it].orEmpty().isNotEmpty() }
}

/** What the minyanim screen does; each is one tap. */
interface MinyanimActions {
    /** Opens a synagogue to change it; a new one without [id]. */
    fun edit(id: Long?)

    /** Sets how long before each coming of [rule] the phone reminds of it, in minutes; null for never. */
    fun remind(rule: MinyanRule, minutesBefore: Int?)

    fun navigate(destination: String)
}

/**
 * The minyanim (docs/design/screens.md §19), in the way of the zmanim screen that leads to it: the next prayer on a card,
 * with where and in how long; then the ones after it by their days, of all the prayers or of one of them; and the user's
 * synagogues, which a tap changes. A tap on a prayer sets a reminder before it, or navigates there.
 */
@Composable
fun MinyanimScreen(
    ui: MinyanimUi,
    actions: MinyanimActions,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    snackbar: SnackbarHostState = remember { SnackbarHostState() },
) {
    var chosen by rememberSaveable { mutableStateOf<Prayer?>(null) }
    // The prayer that was tapped, by its rule: the reminder set on it shows at once.
    var opened by remember { mutableStateOf<ComingMinyan?>(null) }
    val prayer = chosen?.takeIf { it in ui.prayers }
    val coming = ui.comingOf[prayer].orEmpty()
    val title = stringResource(R.string.minyanim_title)
    Scaffold(
        modifier = modifier.semantics { paneTitle = title },
        snackbarHost = { OzerSnackbarHost(snackbar) },
        topBar = {
            OzerTopBar(title, onBack) {
                ActionIcon(OzerIcons.Add, stringResource(R.string.minyanim_add_shul), { actions.edit(null) })
            }
        },
    ) { padding ->
        if (ui.shuls.isEmpty()) {
            EmptyState(
                icon = OzerIcons.Synagogue,
                title = stringResource(R.string.minyanim_empty_title),
                body = stringResource(R.string.minyanim_empty_body),
                modifier = Modifier.padding(padding),
                actionLabel = stringResource(R.string.minyanim_add_shul),
                onAction = { actions.edit(null) },
            )
            return@Scaffold
        }
        LazyColumn(
            Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(bottom = 28.dp),
        ) {
            coming.firstOrNull()?.let { next ->
                item(key = "next") { NextCard(next, prayer, ui.now) { opened = next } }
            }
            if (ui.prayers.size > 1) {
                item(key = "prayers") { Prayers(ui.prayers, prayer) { chosen = it } }
            }
            coming.drop(1).groupBy { it.date }.forEach { (date, prayers) ->
                item(key = "day-$date") {
                    GroupTitle(HebrewText.relativeDay(date, ui.now.toLocalDate()))
                    RowGroup { prayers.forEach { ComingRow(it) { opened = it } } }
                }
            }
            item(key = "shuls") {
                GroupTitle(stringResource(R.string.minyanim_shuls))
                RowGroup {
                    ui.shuls.forEach { ShulRow(it) { actions.edit(it.shul.id) } }
                    GroupRow(
                        title = stringResource(R.string.minyanim_add_shul),
                        plainIcon = OzerIcons.Add,
                        tone = RowTone.ACTION,
                        onClick = { actions.edit(null) },
                    )
                }
            }
        }
    }
    opened?.let { minyan ->
        MinyanPanel(
            minyan = minyan,
            // As it is now: a reminder may have been set on it since the tap.
            rule = coming.firstOrNull { it.rule.id == minyan.rule.id }?.rule ?: minyan.rule,
            shul = ui.shuls.firstOrNull { it.shul.id == minyan.rule.shulId }?.shul,
            now = ui.now,
            actions = actions,
            onDismiss = { opened = null },
        )
    }
}

/** The next minyan, or the next of one [prayer], as large as the next zman is on its screen. */
@Composable
private fun NextCard(next: ComingMinyan, prayer: Prayer?, now: ZonedDateTime, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        shape = OzerTheme.shapes.cardLarge,
        color = colors.primaryContainer,
        contentColor = colors.onPrimaryContainer,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = OzerTheme.spacing.screen)
            .padding(top = 6.dp)
            .semantics { heading() },
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    prayer?.let { stringResource(R.string.minyanim_next_of, it.label) }
                        ?: stringResource(R.string.minyanim_next),
                    style = rowDetailStyle,
                )
                Text(
                    "${next.rule.prayer.label} ${ShulNames.at(next.rule.shul)}",
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontSize = 18.sp,
                        lineHeight = 23.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                )
                Text(listOfNotNull(whenText(next, now), next.rule.note).joinToString(" · "), style = rowDetailStyle)
            }
            Text(
                hm(next.time),
                style = MaterialTheme.typography.headlineLarge.copy(fontSize = 30.sp, fontWeight = FontWeight.SemiBold),
                maxLines = 1,
            )
        }
    }
}

/** "בעוד 25 דקות", and from the next day on also its day: "מחר", "ביום שישי". */
@Composable
private fun whenText(next: ComingMinyan, now: ZonedDateTime): String {
    val left = Duration.between(now, next.at)
    val day = HebrewText.relativeDay(next.date, now.toLocalDate())
    return when {
        next.date == now.toLocalDate() -> until(left)
        left < Duration.ofDays(1) -> "$day · ${until(left)}"
        else -> day
    }
}

/** Of which prayer the coming ones are; a chosen one turns off. */
@Composable
private fun Prayers(prayers: List<Prayer>, chosen: Prayer?, onChoose: (Prayer?) -> Unit) {
    Row(
        modifier = Modifier
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = OzerTheme.spacing.screen)
            .padding(top = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FilterPill(stringResource(R.string.minyanim_all), chosen == null, { onChoose(null) })
        prayers.forEach { prayer ->
            FilterPill(prayer.label, prayer == chosen, { onChoose(prayer.takeIf { it != chosen }) })
        }
    }
}

@Composable
private fun ComingRow(minyan: ComingMinyan, onClick: () -> Unit) {
    GroupRow(
        title = minyan.rule.prayer.label,
        detail = listOfNotNull(minyan.rule.shul, minyan.rule.note).joinToString(" · "),
        trailingIcon = OzerIcons.Notifications.takeIf { minyan.rule.remindBefore != null },
        trailing = {
            Text(
                hm(minyan.time),
                style = rowTitleStyle.copy(fontWeight = FontWeight.SemiBold),
                textAlign = TextAlign.End,
                maxLines = 1,
                modifier = Modifier.widthIn(min = 52.dp),
            )
        },
        onClick = onClick,
    )
}

/** A synagogue with its prayers in a line: "שחרית ב-06:30, מנחה 20 דקות לפני השקיעה". */
@Composable
private fun ShulRow(of: ShulWithMinyanim, onClick: () -> Unit) {
    val prayers = of.minyanim.mapNotNull { it.rule(of.shul) }.inOrder()
        .joinToString(", ") { "${it.prayer.label} ${it.timeText}" }
    GroupRow(
        title = of.shul.name,
        detail = prayers.ifEmpty { stringResource(R.string.minyanim_no_prayers) },
        icon = OzerIcons.Synagogue,
        onClick = onClick,
    )
}

/** By the order of the prayers in the day, and those at an hour by it. */
internal fun List<MinyanRule>.inOrder(): List<MinyanRule> =
    sortedWith(compareBy({ it.prayer }, { it.days.minOrNull() ?: 0 }, { it.time }))

/** What can be done about a coming prayer: a reminder before it each time, the way there, and changing it. */
@Composable
private fun MinyanPanel(
    minyan: ComingMinyan,
    rule: MinyanRule,
    shul: Shul?,
    now: ZonedDateTime,
    actions: MinyanimActions,
    onDismiss: () -> Unit,
) {
    var reminding by remember { mutableStateOf(false) }
    if (reminding) {
        AlertPanel(
            title = stringResource(R.string.minyanim_remind),
            chosen = rule.remindBefore,
            onPick = {
                actions.remind(rule, it?.coerceAtLeast(0))
                onDismiss()
            },
            onDismiss = { reminding = false },
        )
        return
    }
    Panel(
        onDismiss = onDismiss,
        full = true,
        title = "${rule.prayer.label} ${ShulNames.at(rule.shul)}",
        detail = HebrewText.dateTime(minyan.at.toLocalDateTime(), now.toLocalDateTime()) +
            " · ${rule.daysText}, ${rule.timeText}",
    ) {
        RowGroup {
            GroupRow(
                title = stringResource(R.string.minyanim_remind),
                detail = rule.remindBefore?.let { offsetText(it * SECONDS) },
                plainIcon = if (rule.remindBefore == null) OzerIcons.ReminderAdd else OzerIcons.Notifications,
                onClick = { reminding = true },
            )
            shul?.destination?.let { destination ->
                GroupRow(
                    title = stringResource(R.string.minyanim_navigate),
                    detail = shul.address?.ifBlank { null },
                    plainIcon = OzerIcons.Navigation,
                    onClick = {
                        onDismiss()
                        actions.navigate(destination)
                    },
                )
            }
            GroupRow(
                title = stringResource(R.string.minyanim_edit),
                plainIcon = OzerIcons.Edit,
                onClick = {
                    onDismiss()
                    actions.edit(rule.shulId)
                },
            )
        }
    }
}

/** In a minute. */
internal const val SECONDS = 60

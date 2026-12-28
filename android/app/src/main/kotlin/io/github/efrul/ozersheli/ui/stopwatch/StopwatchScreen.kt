@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package io.github.efrul.ozersheli.ui.stopwatch

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.WavyProgressIndicatorDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.designsystem.component.WavyProgress
import io.github.efrul.ozersheli.designsystem.component.isLargeFont
import io.github.efrul.ozersheli.designsystem.component.shrinkWhenLarge
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.stopwatch.AppTimer
import io.github.efrul.ozersheli.stopwatch.Stopwatch
import io.github.efrul.ozersheli.stopwatch.StopwatchState
import io.github.efrul.ozersheli.stopwatch.Timers
import io.github.efrul.ozersheli.ui.common.OzerTopBar
import kotlinx.coroutines.launch

/** The two tabs of the screen. */
enum class StopwatchTab { STOPWATCH, TIMERS }

/** What the stopwatch screen does; each is one tap. */
interface StopwatchActions {
    fun start()

    fun pause()

    fun lap()

    fun reset()

    fun startTimer(millis: Long, label: String?)

    fun pauseTimer(id: String)

    fun resumeTimer(id: String)

    fun addMinute(id: String)

    fun cancelTimer(id: String)
}

/** Buttons that share a row: less side padding than M3's 24dp, so three fit with a large font. */
private val CompactPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)

/** The minutes offered as one tap on the timers tab. */
internal val QUICK_MINUTES = listOf(1, 3, 5, 10, 15, 30)

/**
 * Stopwatch and timers (docs/design/screens.md §16, sketch `stopwatch`): two tabs, opened on [tab], and a swipe to the
 * side goes between them. The stopwatch has a ring of one minute, the time, the current lap, [הקפה] [השהיה] [איפוס] and
 * its laps; the timers run several at once, each with a name, what is left, and its own buttons. [now] is the time to
 * show, which the caller moves on while anything runs.
 */
@Composable
fun StopwatchScreen(
    stopwatch: StopwatchState,
    timers: List<AppTimer>,
    now: Long,
    tab: StopwatchTab,
    actions: StopwatchActions,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val pages = rememberPagerState(tab.ordinal) { StopwatchTab.entries.size }
    val scope = rememberCoroutineScope()
    val show = { to: StopwatchTab -> scope.launch { pages.animateScrollToPage(to.ordinal) } }
    Scaffold(
        modifier = modifier,
        topBar = { OzerTopBar(title = stringResource(R.string.stopwatch_screen_title), onBack = onBack) },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            PrimaryTabRow(selectedTabIndex = pages.targetPage) {
                Tab(
                    selected = pages.targetPage == StopwatchTab.STOPWATCH.ordinal,
                    onClick = { show(StopwatchTab.STOPWATCH) },
                    text = { Text(stringResource(R.string.stopwatch_tab)) },
                )
                Tab(
                    selected = pages.targetPage == StopwatchTab.TIMERS.ordinal,
                    onClick = { show(StopwatchTab.TIMERS) },
                    text = {
                        if (timers.isEmpty()) {
                            Text(stringResource(R.string.timers_tab))
                        } else {
                            BadgedBox(badge = { Badge { Text(timers.size.toString()) } }) {
                                Text(
                                    stringResource(R.string.timers_tab),
                                    modifier = Modifier.padding(end = 12.dp),
                                )
                            }
                        }
                    },
                )
            }
            HorizontalPager(pages, Modifier.weight(1f), verticalAlignment = Alignment.Top) { page ->
                when (StopwatchTab.entries[page]) {
                    StopwatchTab.STOPWATCH -> StopwatchTabContent(stopwatch, now, actions)
                    StopwatchTab.TIMERS -> TimersTabContent(timers, now, actions)
                }
            }
        }
    }
}

@Composable
private fun StopwatchTabContent(state: StopwatchState, now: Long, actions: StopwatchActions) {
    val elapsed = state.elapsed(now)
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(OzerTheme.spacing.screen),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(OzerTheme.spacing.item),
    ) {
        item(key = "ring") {
            BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                val ring = minOf(maxWidth * (if (isLargeFont) 0.8f else 0.62f), 240.dp)
                Box(Modifier.size(ring), contentAlignment = Alignment.Center) {
                    CircularWavyProgressIndicator(
                        progress = { (elapsed % Timers.MINUTE).toFloat() / Timers.MINUTE },
                        modifier = Modifier.size(ring),
                        // The ring moves with the time; the wave itself stays still, so the screen can settle.
                        waveSpeed = 0.dp,
                        wavelength = WavyProgressIndicatorDefaults.CircularWavelength,
                    )
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.widthIn(max = if (isLargeFont) ring * 0.8f else ring),
                    ) {
                        Text(
                            Stopwatch.clockText(elapsed),
                            style = MaterialTheme.typography.displayMedium,
                            autoSize = shrinkWhenLarge(MaterialTheme.typography.displayMedium),
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                        )
                        if (state.laps.isNotEmpty()) {
                            Text(
                                stringResource(
                                    R.string.stopwatch_current_lap,
                                    state.laps.size + 1,
                                    Stopwatch.clockText(state.currentLap(now)),
                                ),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                autoSize = shrinkWhenLarge(MaterialTheme.typography.titleMedium),
                            )
                        } else if (state.active && !state.running) {
                            Text(
                                stringResource(R.string.stopwatch_paused_label),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
        item(key = "buttons") {
            // In the sketch's order, at the reading side first: הקפה, the main one, איפוס. One row on every phone.
            Row(
                horizontalArrangement = Arrangement.spacedBy(OzerTheme.spacing.item),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                FilledTonalButton(
                    onClick = actions::lap,
                    enabled = state.running,
                    contentPadding = CompactPadding,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 56.dp),
                ) { ButtonLabel(stringResource(R.string.stopwatch_lap)) }
                Button(
                    onClick = if (state.running) actions::pause else actions::start,
                    contentPadding = CompactPadding,
                    modifier = Modifier
                        .weight(1.5f)
                        .heightIn(min = 64.dp),
                ) {
                    Icon(
                        painterResource(if (state.running) OzerIcons.Pause else OzerIcons.Play),
                        contentDescription = null,
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        stringResource(
                            when {
                                state.running -> R.string.stopwatch_pause
                                state.active -> R.string.stopwatch_resume
                                else -> R.string.stopwatch_start
                            },
                        ),
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        autoSize = shrinkWhenLarge(MaterialTheme.typography.titleMedium),
                    )
                }
                FilledTonalButton(
                    onClick = actions::reset,
                    enabled = state.active,
                    contentPadding = CompactPadding,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 56.dp),
                ) { ButtonLabel(stringResource(R.string.stopwatch_reset)) }
            }
        }
        val lengths = state.lapLengths
        itemsIndexed(lengths.reversed(), key = { i, _ -> "lap-${lengths.size - i}" }) { i, length ->
            val number = lengths.size - i
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    Modifier
                        .heightIn(min = OzerTheme.spacing.listItemMinHeight)
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        stringResource(R.string.stopwatch_lap_row, number),
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        Stopwatch.clockText(length),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
    }
}

@Composable
private fun TimersTabContent(timers: List<AppTimer>, now: Long, actions: StopwatchActions) {
    var creating by rememberSaveable { mutableStateOf(false) }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(OzerTheme.spacing.screen),
        verticalArrangement = Arrangement.spacedBy(OzerTheme.spacing.item),
    ) {
        // Starting one is the main action, so it comes first and is never scrolled away.
        item(key = "add") {
            Column(verticalArrangement = Arrangement.spacedBy(OzerTheme.spacing.item)) {
                Text(
                    stringResource(R.string.timer_quick_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(OzerTheme.spacing.item),
                    verticalArrangement = Arrangement.spacedBy(OzerTheme.spacing.item),
                ) {
                    QUICK_MINUTES.forEach { minutes ->
                        FilledTonalButton(
                            onClick = { actions.startTimer(minutes * Timers.MINUTE, null) },
                            contentPadding = CompactPadding,
                        ) {
                            Text(pluralStringResource(R.plurals.timer_minutes_short, minutes, minutes), maxLines = 1)
                        }
                    }
                    OutlinedButton(onClick = { creating = true }, contentPadding = CompactPadding) {
                        Icon(painterResource(OzerIcons.Add), contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.timer_other), maxLines = 1)
                    }
                }
            }
        }
        if (timers.isEmpty()) {
            item(key = "empty") {
                Text(
                    stringResource(R.string.timers_empty_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = OzerTheme.spacing.section),
                )
            }
        }
        items(timers, key = { it.id }) { timer -> TimerCard(timer, now, actions) }
    }
    if (creating) {
        NewTimerDialog(
            onStart = { millis, label ->
                creating = false
                actions.startTimer(millis, label)
            },
            onDismiss = { creating = false },
        )
    }
}

/** A word on one of the buttons that share a line: it is never cut. */
@Composable
private fun ButtonLabel(text: String) = Text(
    text,
    maxLines = 1,
    autoSize = shrinkWhenLarge(MaterialTheme.typography.labelLarge),
)

@Composable
private fun TimerCard(timer: AppTimer, now: Long, actions: StopwatchActions) {
    val name = timer.label ?: stringResource(R.string.timer_title)
    Surface(
        shape = MaterialTheme.shapes.large,
        color = if (timer.ringing) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainer
        },
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        name,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        when {
                            timer.ringing -> stringResource(R.string.timer_ringing)
                            timer.running -> stringResource(R.string.timer_of, timer.length)
                            else -> stringResource(R.string.timer_paused_label)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    Stopwatch.clockText(timer.left(now)),
                    style = MaterialTheme.typography.displaySmall,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                )
            }
            if (!timer.ringing) {
                WavyProgress(
                    progress = { timer.progress(now) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(12.dp),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
                if (timer.ringing) {
                    Button(
                        onClick = { actions.cancelTimer(timer.id) },
                        contentPadding = CompactPadding,
                        modifier = Modifier.weight(1f),
                    ) { ButtonLabel(stringResource(R.string.timer_stop)) }
                    FilledTonalButton(
                        onClick = { actions.addMinute(timer.id) },
                        contentPadding = CompactPadding,
                        modifier = Modifier.weight(1f),
                    ) { ButtonLabel(stringResource(R.string.timer_add_minute)) }
                } else {
                    FilledTonalButton(
                        onClick = { actions.addMinute(timer.id) },
                        contentPadding = CompactPadding,
                        modifier = Modifier.weight(1.2f),
                    ) { ButtonLabel(stringResource(R.string.timer_add_minute)) }
                    FilledTonalButton(
                        onClick = {
                            if (timer.running) actions.pauseTimer(timer.id) else actions.resumeTimer(timer.id)
                        },
                        contentPadding = CompactPadding,
                        modifier = Modifier.weight(1f),
                    ) {
                        ButtonLabel(
                            stringResource(if (timer.running) R.string.stopwatch_pause else R.string.stopwatch_resume),
                        )
                    }
                    TextButton(
                        onClick = { actions.cancelTimer(timer.id) },
                        contentPadding = CompactPadding,
                        modifier = Modifier.weight(0.9f),
                    ) { ButtonLabel(stringResource(R.string.timer_cancel)) }
                }
            }
        }
    }
}

@Composable
private fun NewTimerDialog(onStart: (Long, String?) -> Unit, onDismiss: () -> Unit) {
    var minutes by rememberSaveable { mutableStateOf("") }
    var seconds by rememberSaveable { mutableStateOf("") }
    var label by rememberSaveable { mutableStateOf("") }
    val millis = ((minutes.toLongOrNull() ?: 0L) * 60 + (seconds.toLongOrNull() ?: 0L)) * 1000
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.timer_new_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = minutes,
                        onValueChange = { minutes = it.filter(Char::isDigit).take(3) },
                        label = { Text(stringResource(R.string.timer_minutes)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = seconds,
                        onValueChange = { seconds = it.filter(Char::isDigit).take(2) },
                        label = { Text(stringResource(R.string.timer_seconds)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                }
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it.take(40) },
                    label = { Text(stringResource(R.string.timer_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onStart(millis, label) }, enabled = millis > 0) {
                Text(stringResource(R.string.stopwatch_start))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.timer_cancel)) } },
    )
}

package io.github.efrul.ozersheli.assist

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.designsystem.component.ChipItem
import io.github.efrul.ozersheli.designsystem.component.CommandBar
import io.github.efrul.ozersheli.designsystem.component.CommandBarState
import io.github.efrul.ozersheli.designsystem.component.CreateMenu
import io.github.efrul.ozersheli.designsystem.component.DragHandle
import io.github.efrul.ozersheli.designsystem.component.DragToDismiss
import io.github.efrul.ozersheli.designsystem.component.ListeningGlow
import io.github.efrul.ozersheli.designsystem.component.ResultCard
import io.github.efrul.ozersheli.designsystem.component.ResultTone
import io.github.efrul.ozersheli.designsystem.component.SuggestionChipsRow
import io.github.efrul.ozersheli.designsystem.component.segmentShape
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.engine.ResultRow
import io.github.efrul.ozersheli.engine.Suggestion
import io.github.efrul.ozersheli.ui.addressedString
import io.github.efrul.ozersheli.designsystem.R as DsR

/** Everything the user can do in the assistant panel. */
sealed interface AssistantEvent {
    data class TextChange(val text: String) : AssistantEvent

    data object Submit : AssistantEvent

    data object FieldClick : AssistantEvent

    data object Plus : AssistantEvent

    data object Mic : AssistantEvent

    data class Chip(val chip: ChipItem) : AssistantEvent

    data class Option(val option: Suggestion) : AssistantEvent

    data class Action(val action: ResultAction) : AssistantEvent

    /** The answer was scrolled: it is being read, so it does not close by itself. */
    data object Reading : AssistantEvent

    data object Dismiss : AssistantEvent

    /** A drag up on the assistant window, or a tap on its handle: the app opens (docs/design/screens.md §3). */
    data object OpenApp : AssistantEvent
}

fun AssistantPhase.toBarState(): CommandBarState = when (this) {
    AssistantPhase.IDLE, AssistantPhase.RESULT -> CommandBarState.IDLE
    AssistantPhase.TYPING -> CommandBarState.TYPING
    AssistantPhase.LISTENING -> CommandBarState.LISTENING
    AssistantPhase.THINKING -> CommandBarState.THINKING
}

/**
 * The request panel: result card, chips and the command bar, stacked from the bottom (docs/design/screens.md §2–3).
 * Used by the assistant window, the assistant activity and the dashboard dock. While "+" is open ([AssistantUiState]
 * `createOpen`), [createItems] stand above the bar as a menu instead of the chips. With [onExpand], a drag up on the
 * result sheet opens the app (the assistant window).
 *
 * All of it takes [PANEL_MAX_HEIGHT] of the window at most. The bar and what stands right above it come first, and the
 * card gets the rest, where a long answer scrolls (the use review, U5 and U14).
 */
@Composable
fun AssistantPanel(
    state: AssistantUiState,
    level: () -> Float,
    suggestions: List<ChipItem>,
    onEvent: (AssistantEvent) -> Unit,
    modifier: Modifier = Modifier,
    createItems: List<ChipItem> = emptyList(),
    onExpand: (() -> Unit)? = null,
) {
    val result = state.result
    val showResult = state.showsResult
    val most = with(LocalDensity.current) { (LocalWindowInfo.current.containerSize.height * PANEL_MAX_HEIGHT).toDp() }
    Column(modifier = modifier.heightIn(max = most), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        AnimatedVisibility(
            visible = showResult,
            modifier = Modifier.weight(1f, fill = false),
            enter = fadeIn() + expandVertically(expandFrom = Alignment.Bottom),
            exit = fadeOut() + shrinkVertically(shrinkTowards = Alignment.Bottom),
        ) {
            if (result != null) {
                AssistantResultCard(
                    result = result,
                    onEvent = onEvent,
                    heard = state.heard,
                    heardByVoice = state.heardByVoice,
                    onDismiss = { onEvent(AssistantEvent.Dismiss) },
                    onExpand = onExpand,
                )
            }
        }
        CreateMenu(
            visible = state.createOpen && createItems.isNotEmpty(),
            items = createItems,
            title = stringResource(R.string.create_menu),
            onClick = { onEvent(AssistantEvent.Chip(it)) },
        )
        // A result's chips (answers to a question, follow-ups) are in its sheet; without one, the suggestions.
        val idle = !showResult && state.phase == AssistantPhase.IDLE && !state.createOpen
        val chips = if (idle) suggestions else emptyList()
        if (chips.isNotEmpty()) {
            SuggestionChipsRow(
                items = chips,
                onClick = { onEvent(AssistantEvent.Chip(it)) },
                contentPadding = PaddingValues(0.dp),
            )
        }
        CommandBar(
            state = state.phase.toBarState(),
            text = state.text,
            // After something was done the bar asks for the next request (the design review, D25); a question waits for
            // its answer.
            placeholder = stringResource(
                if (showResult && result?.tone == ResultTone.SUCCESS) {
                    R.string.assistant_more
                } else {
                    DsR.string.ds_command_placeholder
                },
            ),
            onTextChange = { onEvent(AssistantEvent.TextChange(it)) },
            onSubmit = { onEvent(AssistantEvent.Submit) },
            onFieldClick = { onEvent(AssistantEvent.FieldClick) },
            onPlusClick = { onEvent(AssistantEvent.Plus) },
            onMicClick = { onEvent(AssistantEvent.Mic) },
            level = level,
            plusOpen = state.createOpen,
        )
    }
}

/** The most of the window's height that an answer and the bar take together: what is behind them stays in sight. */
private const val PANEL_MAX_HEIGHT = 0.9f

/**
 * A [ResultUi] drawn with the design-system result card: the [heard] request on top, options as a segmented list, and
 * actions as buttons with icons that share the card's width (the design review, D7, D21, D22).
 */
@Composable
fun AssistantResultCard(
    result: ResultUi,
    onEvent: (AssistantEvent) -> Unit,
    modifier: Modifier = Modifier,
    heard: String? = null,
    heardByVoice: Boolean = false,
    onDismiss: (() -> Unit)? = null,
    onExpand: (() -> Unit)? = null,
) {
    val title = result.title ?: result.titleRes?.let { addressedString(it) }.orEmpty()
    val edit = { onEvent(AssistantEvent.Action(ResultAction.EDIT)) }
    ResultCard(
        title = title,
        modifier = modifier,
        body = result.body,
        lines = result.lines,
        icon = result.icon,
        tone = result.tone,
        interpretation = result.interpretation,
        request = heard?.let { stringResource(R.string.result_heard, it) },
        requestIcon = if (heardByVoice) OzerIcons.Mic else OzerIcons.Keyboard,
        onInterpretation = if (result.editable && heard != null) edit else null,
        interpretationLabel = result.interpretation?.let { stringResource(R.string.result_edit_interpretation, it) },
        actions = if (result.actions.isEmpty()) {
            null
        } else {
            {
                // Two buttons share the width; more wrap at their own size.
                val share = if (result.actions.size <= 2) Modifier.weight(1f) else Modifier
                result.actions.forEach { action ->
                    val onClick = { onEvent(AssistantEvent.Action(action)) }
                    val label: @Composable RowScope.() -> Unit = {
                        Icon(painterResource(action.icon), contentDescription = null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(action.label), maxLines = 1)
                    }
                    when {
                        action.primary -> Button(onClick = onClick, modifier = share, content = label)
                        action.back -> OutlinedButton(onClick = onClick, modifier = share, content = label)
                        else -> FilledTonalButton(onClick = onClick, modifier = share, content = label)
                    }
                }
            }
        },
        content = when {
            result.options.isNotEmpty() -> {
                { OptionList(result.options, onPick = { onEvent(AssistantEvent.Option(it)) }) }
            }

            result.rows.isNotEmpty() -> {
                { AnswerRows(result.rows, result.rowsLayout, onTap = { onEvent(AssistantEvent.Chip(it)) }) }
            }

            else -> null
        },
        onDismiss = onDismiss,
        onExpand = onExpand,
        onScroll = { onEvent(AssistantEvent.Reading) },
        footer = if (result.chips.isEmpty()) {
            null
        } else {
            {
                SuggestionChipsRow(
                    items = result.chips,
                    onClick = { onEvent(AssistantEvent.Chip(it)) },
                    contentPadding = PaddingValues(0.dp),
                )
            }
        },
    )
}

/** The rows of an answer in their [layout]: a list, a stop's "זמנים" and "קווים", or a trip on a time line. */
@Composable
private fun AnswerRows(rows: List<ResultRow>, layout: RowsLayout, onTap: (ChipItem) -> Unit) {
    when (layout) {
        RowsLayout.LIST -> RowList(rows, onTap)
        RowsLayout.STOP -> StopRows(rows, onTap)
        RowsLayout.TRIP -> TripLine(rows)
    }
}

/**
 * A stop (the sketch transit-stop): "זמנים", a row for each departure, and "קווים", a row for each line and direction
 * with its next departure after the first. With one departure for each, there is nothing to tell apart: just the rows.
 */
@Composable
private fun StopRows(rows: List<ResultRow>, onTap: (ChipItem) -> Unit) {
    val then = stringResource(R.string.rows_then)
    val lines = remember(rows, then) { RowGroups.lines(rows) { then.format(it) } }
    if (lines.size == rows.size) {
        RowList(rows, onTap)
        return
    }
    var tab by rememberSaveable(rows) { mutableIntStateOf(0) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            listOf(R.string.rows_times, R.string.rows_lines).forEachIndexed { index, label ->
                SegmentedButton(
                    selected = tab == index,
                    onClick = { tab = index },
                    shape = SegmentedButtonDefaults.itemShape(index, 2),
                    label = { Text(stringResource(label), maxLines = 1) },
                )
            }
        }
        RowList(if (tab == 0) rows else lines, onTap)
    }
}

/**
 * A trip on a time line (the sketch transit-trip): the time of each step at its start, a dot, and what to do. A ride,
 * which has a line, is joined to the next step by a full line; a walk by a dotted one.
 */
@Composable
private fun TripLine(rows: List<ResultRow>) {
    val color = MaterialTheme.colorScheme.primary
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.primaryContainer) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            rows.forEachIndexed { index, row ->
                Row(Modifier.height(IntrinsicSize.Min), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = row.value.orEmpty(),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.width(52.dp),
                    )
                    val ride = row.badge != null
                    val last = index == rows.lastIndex
                    Canvas(
                        Modifier
                            .width(20.dp)
                            .fillMaxHeight(),
                    ) {
                        val x = size.width / 2
                        val y = size.height / 2
                        val radius = 5.dp.toPx()
                        if (!last) {
                            drawLine(
                                color = color,
                                start = Offset(x, y + radius),
                                end = Offset(x, size.height + radius),
                                strokeWidth = (if (ride) 4.dp else 2.dp).toPx(),
                                pathEffect = if (ride) null else PathEffect.dashPathEffect(floatArrayOf(6f, 6f)),
                            )
                        }
                        drawCircle(color = color, radius = radius, center = Offset(x, y), style = Stroke(2.dp.toPx()))
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = row.title,
                        style = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Content),
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier
                            .weight(1f)
                            .padding(vertical = 8.dp),
                    )
                }
            }
        }
    }
}

/**
 * The rows of an answer (docs/design/screens.md §18): a badge (a line number on a tile) or an icon, a title, a detail
 * under it, and a value at the end. A row with a request sends it when tapped, and its answer comes in the same sheet,
 * with "חזרה" to this one.
 */
@Composable
private fun RowList(rows: List<ResultRow>, onTap: (ChipItem) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        rows.forEachIndexed { index, row ->
            val request = row.request
            val shape = segmentShape(index, rows.size)
            val color = MaterialTheme.colorScheme.surfaceBright
            val content: @Composable () -> Unit = { AnswerRowContent(row) }
            val modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
            if (request == null) {
                Surface(shape = shape, color = color, modifier = modifier, content = content)
            } else {
                Surface(
                    onClick = { onTap(ChipItem(label = row.title, key = ChipKeys.row(request))) },
                    shape = shape,
                    color = color,
                    modifier = modifier,
                    content = content,
                )
            }
        }
    }
}

@Composable
private fun AnswerRowContent(row: ResultRow) {
    val content = TextDirection.Content
    Row(
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val badge = row.badge
        if (badge != null) {
            Box(
                modifier = Modifier
                    .heightIn(min = 36.dp)
                    .widthIn(min = 44.dp)
                    .background(MaterialTheme.colorScheme.primary, MaterialTheme.shapes.small)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = badge,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onPrimary,
                    maxLines = 1,
                )
            }
        } else {
            Icon(
                painter = painterResource(OzerIcons.byName(row.icon)),
                contentDescription = null,
                modifier = Modifier.size(24.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(text = row.title, style = MaterialTheme.typography.bodyLarge.copy(textDirection = content))
            row.detail?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodyMedium.copy(textDirection = content),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        row.value?.let {
            Spacer(Modifier.width(12.dp))
            Text(
                text = it,
                style = MaterialTheme.typography.titleMedium.copy(textDirection = content),
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

@Composable
private fun OptionList(options: List<Suggestion>, onPick: (Suggestion) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        options.forEachIndexed { index, option ->
            Surface(
                onClick = { onPick(option) },
                shape = segmentShape(index, options.size),
                // Brighter than the card's container in both light and dark themes.
                color = MaterialTheme.colorScheme.surfaceBright,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = option.label,
                        style = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Content),
                        modifier = Modifier.weight(1f),
                    )
                    Icon(
                        painter = painterResource(OzerIcons.Forward),
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/**
 * The full-window assistant (docs/design/screens.md §3): the panel at the bottom (max width 640dp), the listening
 * glow, and an optional scrim that closes the window when tapped, or first the "+" menu when it is open.
 * [onPanelBounds] reports the panel's bounds, so the assistant window can let touches outside it through to the app
 * below. A handle stands above the panel whenever no result sheet (which has its own) is shown: a drag down closes the
 * window, and a drag up, or a tap on the handle, opens the app ([AssistantEvent.OpenApp]).
 */
@Composable
fun AssistantOverlay(
    state: AssistantUiState,
    level: () -> Float,
    suggestions: List<ChipItem>,
    onEvent: (AssistantEvent) -> Unit,
    modifier: Modifier = Modifier,
    scrim: Boolean = true,
    onPanelBounds: (Rect) -> Unit = {},
    createItems: List<ChipItem> = emptyList(),
) {
    val dismiss = remember(onEvent) { { onEvent(AssistantEvent.Dismiss) } }
    val openApp = remember(onEvent) { { onEvent(AssistantEvent.OpenApp) } }
    Box(modifier = modifier.fillMaxSize()) {
        if (scrim) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.32f))
                    .clickable(interactionSource = null, indication = null) {
                        if (state.createOpen) onEvent(AssistantEvent.Plus) else dismiss()
                    },
            )
        }
        AnimatedVisibility(
            visible = state.phase == AssistantPhase.LISTENING,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            ListeningGlow(Modifier.fillMaxSize())
        }
        // A handle above the panel, whatever it shows, except a result: that is a sheet with its own handle (the design
        // review, D25). Down closes the window, up opens the app.
        val sheet = state.showsResult
        DragToDismiss(
            onDismiss = dismiss.takeIf { !sheet },
            onExpand = openApp.takeIf { !sheet },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(16.dp)
                .widthIn(max = 640.dp)
                .fillMaxWidth()
                .onGloballyPositioned { onPanelBounds(it.boundsInWindow()) },
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AnimatedVisibility(visible = !sheet, enter = fadeIn(), exit = fadeOut()) {
                    DragHandle(onDismiss = dismiss, onExpand = openApp)
                }
                AssistantPanel(
                    state = state,
                    level = level,
                    suggestions = suggestions,
                    onEvent = onEvent,
                    createItems = createItems,
                    onExpand = openApp,
                )
            }
        }
    }
}

package io.github.efrul.ozersheli.assist

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.designsystem.component.ChipItem
import io.github.efrul.ozersheli.designsystem.component.CommandBar
import io.github.efrul.ozersheli.designsystem.component.CommandBarState
import io.github.efrul.ozersheli.designsystem.component.ListeningGlow
import io.github.efrul.ozersheli.designsystem.component.ResultCard
import io.github.efrul.ozersheli.designsystem.component.SuggestionChipsRow
import io.github.efrul.ozersheli.designsystem.component.segmentShape
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.engine.Suggestion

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

    data object Dismiss : AssistantEvent
}

fun AssistantPhase.toBarState(): CommandBarState = when (this) {
    AssistantPhase.IDLE, AssistantPhase.RESULT -> CommandBarState.IDLE
    AssistantPhase.TYPING -> CommandBarState.TYPING
    AssistantPhase.LISTENING -> CommandBarState.LISTENING
    AssistantPhase.THINKING -> CommandBarState.THINKING
}

/**
 * The request panel: result card, chips and the command bar, stacked from the bottom (docs/design/screens.md §2–3).
 * Used by the assistant window, the assistant activity and the dashboard dock.
 */
@Composable
fun AssistantPanel(
    state: AssistantUiState,
    level: () -> Float,
    suggestions: List<ChipItem>,
    onEvent: (AssistantEvent) -> Unit,
    modifier: Modifier = Modifier,
    plusOpen: Boolean = false,
) {
    val result = state.result
    val showResult = result != null && (state.phase == AssistantPhase.RESULT || result.awaitingAnswer)
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        AnimatedVisibility(
            visible = showResult,
            enter = fadeIn() + expandVertically(expandFrom = Alignment.Bottom),
            exit = fadeOut() + shrinkVertically(shrinkTowards = Alignment.Bottom),
        ) {
            if (result != null) {
                AssistantResultCard(
                    result = result,
                    onEvent = onEvent,
                    heard = state.heard,
                    heardByVoice = state.heardByVoice,
                )
            }
        }
        val chips = when {
            showResult && result.chips.isNotEmpty() -> result.chips
            state.phase == AssistantPhase.IDLE -> suggestions
            else -> emptyList()
        }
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
            onTextChange = { onEvent(AssistantEvent.TextChange(it)) },
            onSubmit = { onEvent(AssistantEvent.Submit) },
            onFieldClick = { onEvent(AssistantEvent.FieldClick) },
            onPlusClick = { onEvent(AssistantEvent.Plus) },
            onMicClick = { onEvent(AssistantEvent.Mic) },
            level = level,
            plusOpen = plusOpen,
        )
    }
}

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
) {
    val title = result.title ?: result.titleRes?.let { stringResource(it) }.orEmpty()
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
        content = if (result.options.isEmpty()) {
            null
        } else {
            { OptionList(result.options, onPick = { onEvent(AssistantEvent.Option(it)) }) }
        },
    )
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
 * glow, and an optional scrim that closes the window when tapped. [onPanelBounds] reports the panel's bounds, so the
 * assistant window can let touches outside it through to the app below.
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
    plusOpen: Boolean = false,
) {
    Box(modifier = modifier.fillMaxSize()) {
        if (scrim) {
            val dismiss = remember(onEvent) { { onEvent(AssistantEvent.Dismiss) } }
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.32f))
                    .clickable(interactionSource = null, indication = null, onClick = dismiss),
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
        AssistantPanel(
            state = state,
            level = level,
            suggestions = suggestions,
            onEvent = onEvent,
            plusOpen = plusOpen,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(16.dp)
                .widthIn(max = 640.dp)
                .fillMaxWidth()
                .onGloballyPositioned { onPanelBounds(it.boundsInWindow()) },
        )
    }
}

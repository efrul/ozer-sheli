package io.github.efrul.ozersheli.assist

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.designsystem.component.ChipItem
import io.github.efrul.ozersheli.designsystem.component.CommandBar
import io.github.efrul.ozersheli.designsystem.component.CommandBarState
import io.github.efrul.ozersheli.designsystem.component.CreateMenu
import io.github.efrul.ozersheli.designsystem.component.DragHandle
import io.github.efrul.ozersheli.designsystem.component.DragToDismiss
import io.github.efrul.ozersheli.designsystem.component.ListeningGlow
import io.github.efrul.ozersheli.designsystem.component.ResultTone
import io.github.efrul.ozersheli.designsystem.component.SuggestionChipsRow
import io.github.efrul.ozersheli.engine.Suggestion
import kotlinx.coroutines.flow.filterNotNull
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
 * The command bar with what stands right above it: chips, or the "+" menu (docs/design/screens.md §2–3). Used by the
 * assistant window, the assistant activity and the dashboard dock; an answer comes in the sheet behind it
 * ([AnswerSheet]). While "+" is open ([AssistantUiState] `createOpen`), [createItems] stand above the bar as a menu
 * instead of the chips.
 */
@Composable
fun AssistantPanel(
    state: AssistantUiState,
    level: () -> Float,
    suggestions: List<ChipItem>,
    onEvent: (AssistantEvent) -> Unit,
    modifier: Modifier = Modifier,
    createItems: List<ChipItem> = emptyList(),
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        CreateMenu(
            visible = state.createOpen && createItems.isNotEmpty(),
            items = createItems,
            title = stringResource(R.string.create_menu),
            onClick = { onEvent(AssistantEvent.Chip(it)) },
        )
        // A result's chips (answers to a question, follow-ups) are in its sheet; without one, the suggestions.
        val idle = !state.showsResult && state.phase == AssistantPhase.IDLE && !state.createOpen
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
                if (state.showsResult && state.result?.tone == ResultTone.SUCCESS) {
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

/**
 * The full-window assistant (docs/design/screens.md §3): the command bar at the bottom (max width 640dp), the sheet with
 * the answer behind it, the listening glow, and an optional scrim that closes the window when tapped, or first the "+"
 * menu when it is open. [onPanelBounds] reports what the assistant takes of the window, so the assistant window can let
 * touches outside it through to the app below. A handle stands above the bar whenever no answer (which has its own) is
 * shown. With either, a drag down closes the window, and a drag up, or a tap on the handle, opens the app
 * ([AssistantEvent.OpenApp]), which goes on with the same answer. Over a screen of the app itself ([inApp]) there is
 * nothing to open, and an answer goes up to the whole window as on the dashboard.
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
    inApp: Boolean = false,
) {
    val dismiss = remember(onEvent) { { onEvent(AssistantEvent.Dismiss) } }
    val openApp = remember(onEvent, inApp) { { onEvent(AssistantEvent.OpenApp) }.takeIf { !inApp } }
    var panelBounds by remember { mutableStateOf<Rect?>(null) }
    var sheetBounds by remember { mutableStateOf<Rect?>(null) }
    var barHeight by remember { mutableIntStateOf(0) }
    val report by rememberUpdatedState(onPanelBounds)
    // Read here and not as keys of the effect: they change with every frame in which the sheet rises, and as keys they
    // would compose the whole window again with each.
    LaunchedEffect(Unit) {
        snapshotFlow {
            // The sheet stands on the bottom of the window, behind the bar.
            panelBounds?.let { panel -> sheetBounds?.takeIf { it.height > 0f } ?: panel }
        }.filterNotNull().collect { report(it) }
    }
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
            visible = state.phase == AssistantPhase.LISTENING && !state.showsResult,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            ListeningGlow(Modifier.fillMaxSize())
        }
        AnswerSheet(
            state = state,
            onEvent = onEvent,
            barHeight = { barHeight },
            // The window is dark already, or shows the app below it as it is.
            dim = false,
            onOpenApp = openApp,
            onBounds = { sheetBounds = it },
        )
        // A handle above the bar, whatever it shows, except an answer: its sheet has its own handle (the design review,
        // D25). Down closes the window, up opens the app.
        val sheet = state.showsResult || state.waits
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .onSizeChanged { barHeight = it.height },
        ) {
            DragToDismiss(
                onDismiss = dismiss.takeIf { !sheet },
                onExpand = openApp.takeIf { !sheet },
                modifier = Modifier
                    .windowInsetsPadding(
                        WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom),
                    )
                    .padding(start = 16.dp, end = 16.dp, top = if (sheet) 8.dp else 16.dp, bottom = 14.dp)
                    .widthIn(max = 640.dp)
                    .fillMaxWidth()
                    .onGloballyPositioned { panelBounds = it.boundsInWindow() },
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!sheet) DragHandle(onDismiss = dismiss, onExpand = openApp, floating = true)
                    AssistantPanel(
                        state = state,
                        level = level,
                        suggestions = suggestions,
                        onEvent = onEvent,
                        createItems = createItems,
                    )
                }
            }
        }
    }
}

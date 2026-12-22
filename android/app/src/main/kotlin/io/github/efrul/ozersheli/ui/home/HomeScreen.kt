@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package io.github.efrul.ozersheli.ui.home

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.contentColorFor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.assist.AnswerSheet
import io.github.efrul.ozersheli.assist.AssistantEvent
import io.github.efrul.ozersheli.assist.AssistantPanel
import io.github.efrul.ozersheli.assist.AssistantUiState
import io.github.efrul.ozersheli.data.action.Action
import io.github.efrul.ozersheli.data.action.ActionCatalog
import io.github.efrul.ozersheli.data.action.ActionDoes
import io.github.efrul.ozersheli.data.action.Switch
import io.github.efrul.ozersheli.data.action.SwitchState
import io.github.efrul.ozersheli.data.model.ListSummary
import io.github.efrul.ozersheli.data.model.Note
import io.github.efrul.ozersheli.data.prefs.HomeSection
import io.github.efrul.ozersheli.data.prefs.HomeStat
import io.github.efrul.ozersheli.data.suggest.RankedSuggestion
import io.github.efrul.ozersheli.designsystem.component.ChipItem
import io.github.efrul.ozersheli.designsystem.component.CreateMenu
import io.github.efrul.ozersheli.designsystem.component.CreateMenuScrim
import io.github.efrul.ozersheli.designsystem.component.IconContainer
import io.github.efrul.ozersheli.designsystem.component.SectionCard
import io.github.efrul.ozersheli.designsystem.component.TooltipAction
import io.github.efrul.ozersheli.designsystem.component.WavyProgress
import io.github.efrul.ozersheli.designsystem.component.WhySuggestedTooltip
import io.github.efrul.ozersheli.designsystem.component.createMenuEffects
import io.github.efrul.ozersheli.designsystem.component.segmentShape
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.ui.addressedString
import io.github.efrul.ozersheli.ui.automations.AutomationCard
import io.github.efrul.ozersheli.ui.common.ActionIcon
import io.github.efrul.ozersheli.ui.common.NoticeCard
import io.github.efrul.ozersheli.ui.notes.NoteCard

/** Dashboard callbacks. */
@Immutable
data class HomeActions(
    /** A tile of "נתונים" opens its source (U20). */
    val onStat: (HomeStat) -> Unit = {},
    /** "עריכה" of "נתונים" chose these tiles. */
    val onSetStats: (List<HomeStat>) -> Unit = {},
    val onSettings: () -> Unit = {},
    /** The bulb: "מה אפשר לבקש". */
    val onSkills: () -> Unit = {},
    /** The date in the header opens the calendar. */
    val onCalendar: () -> Unit = {},
    val onCustomize: () -> Unit = {},
    val onHistory: () -> Unit = {},
    val onSetDefaultAssistant: () -> Unit = {},
    val onWelcome: () -> Unit = {},
    val onWelcomeLater: () -> Unit = {},
    val onSuggestion: (RankedSuggestion) -> Unit = {},
    /** "לא להציע" on a tile of "מתאים לעכשיו". */
    val onHideSuggestion: (RankedSuggestion) -> Unit = {},
    /** "להחזיר" in "הצעות מוסתרות": the suggestion with this id is suggested again. */
    val onUnhideSuggestion: (String) -> Unit = {},
    /** A tile of "גישה מהירה" does its action. */
    val onQuick: (Action) -> Unit = {},
    /** "פעולה חדשה" in "עריכה" of "גישה מהירה" (U17). */
    val onNewAction: () -> Unit = {},
    /** The pencil of one of the user's own actions. */
    val onEditAction: (String) -> Unit = {},
    /** "עריכה" of "גישה מהירה" chose these action ids, in order. */
    val onSetQuick: (List<String>) -> Unit = {},
    val onOpenReminders: () -> Unit = {},
    val onCompleteReminder: (Long) -> Unit = {},
    val onNewReminder: () -> Unit = {},
    val onOpenLists: () -> Unit = {},
    val onOpenList: (Long) -> Unit = {},
    /** "+" on a list card: the list, ready to add to (the design review, D18). */
    val onAddToList: (Long) -> Unit = {},
    val onNewList: () -> Unit = {},
    val onOpenNotes: () -> Unit = {},
    val onOpenNote: (Long) -> Unit = {},
    val onNewNote: () -> Unit = {},
    /** Header chips (docs/design/screens.md §1): each opens what it shows. */
    val onBatteryChip: () -> Unit = {},
    val onAlarms: () -> Unit = {},
    /** A calendar event of "הבא בתור": opens it in the calendar app. */
    val onOpenEvent: (CalendarEventRef) -> Unit = {},
    /** Asks the assistant, as if typed: the zmanim chip asks for its time ("מתי השקיעה"). */
    val onAsk: (String) -> Unit = {},
    /** "אוטומציות": "הכל" opens the screen, a card its automation, and its switch turns it on or off. */
    val onOpenAutomations: () -> Unit = {},
    val onOpenAutomation: (String) -> Unit = {},
    val onToggleAutomation: (String, Boolean) -> Unit = { _, _ -> },
)

/**
 * The dashboard (docs/design/screens.md §1): a glanceable header, suggested actions, "הבא בתור", lists, notes and
 * local stats, with the floating command bar docked at the bottom. A starting point for doing, not a chat log.
 */
@Composable
fun HomeScreen(
    state: HomeUiState,
    assistant: AssistantUiState,
    level: () -> Float,
    actions: HomeActions,
    onAssistantEvent: (AssistantEvent) -> Unit,
    modifier: Modifier = Modifier,
    createItems: List<ChipItem> = emptyList(),
) {
    // A Surface rather than a background, so icons and text without their own color get onSurface in dark themes too.
    Surface(modifier = modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        HomeContent(state, assistant, level, createItems, actions, onAssistantEvent)
    }
}

@Composable
private fun HomeContent(
    state: HomeUiState,
    assistant: AssistantUiState,
    level: () -> Float,
    createItems: List<ChipItem>,
    actions: HomeActions,
    onAssistantEvent: (AssistantEvent) -> Unit,
) {
    // Read only where the list and the sheet are laid out: the dock goes up with the keyboard, and with a read here the
    // whole dashboard would be composed again on every frame.
    var dockHeight by remember { mutableIntStateOf(0) }
    val spacing = OzerTheme.spacing
    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = rememberListPadding { dockHeight },
            verticalArrangement = Arrangement.spacedBy(spacing.section),
        ) {
            item("header") { Header(state, actions) }
            if (state.showWelcome) {
                item("welcome") {
                    NoticeCard(
                        icon = OzerIcons.Sparkle,
                        title = stringResource(R.string.welcome_title),
                        body = stringResource(R.string.welcome_body),
                        actionLabel = stringResource(R.string.welcome_action),
                        onAction = actions.onWelcome,
                        dismissLabel = stringResource(R.string.welcome_later),
                        onDismiss = actions.onWelcomeLater,
                        modifier = Modifier.padding(horizontal = spacing.screen),
                    )
                }
            } else if (!state.loading && !state.device.isDefaultAssistant) {
                item("default-assistant") {
                    NoticeCard(
                        icon = OzerIcons.Sparkle,
                        title = stringResource(R.string.home_default_title),
                        body = stringResource(R.string.home_default_body),
                        actionLabel = stringResource(R.string.home_default_action),
                        onAction = actions.onSetDefaultAssistant,
                        modifier = Modifier.padding(horizontal = spacing.screen),
                    )
                }
            }
            // The sections in the order set in "מראה", without the hidden ones (docs/design/screens.md §10). None before
            // the state is read: "אין תזכורות קרובות" would flash on every opening, over what there is.
            state.sections.filterNot { state.loading }.forEach { section ->
                when (section) {
                    // Always there, even with nothing to suggest, so that "גישה מהירה" stays in its place.
                    HomeSection.SUGGESTED -> item("suggested") { SuggestedSection(state, actions) }

                    HomeSection.QUICK -> if (state.quick.isNotEmpty()) {
                        item("quick") { QuickSection(state, actions) }
                    }

                    HomeSection.UPCOMING -> item("upcoming") {
                        SectionCard(
                            title = stringResource(R.string.home_upcoming),
                            onAction = actions.onOpenReminders,
                        ) {
                            UpcomingList(state.upcoming, actions)
                        }
                    }

                    HomeSection.LISTS -> item("lists") {
                        SectionCard(title = stringResource(R.string.home_lists), onAction = actions.onOpenLists) {
                            ListsRow(state.lists, state.listItems, actions)
                        }
                    }

                    HomeSection.NOTES -> item("notes") {
                        SectionCard(title = stringResource(R.string.home_notes), onAction = actions.onOpenNotes) {
                            NotesGrid(state.notes, actions)
                        }
                    }

                    HomeSection.STATS -> item("stats") { StatsSection(state, actions) }

                    // Only once there is an automation: the "+" menu and settings lead to the first one.
                    HomeSection.AUTOMATIONS -> if (state.automations.isNotEmpty()) {
                        item("automations") {
                            SectionCard(
                                title = stringResource(R.string.home_automations),
                                onAction = actions.onOpenAutomations,
                                badge = automationsBadge(state),
                            ) {
                                AutomationsRow(state.automations, actions)
                            }
                        }
                    }
                }
            }
        }
        // What scrolls away goes under the status bar, and not through its clock.
        Spacer(
            Modifier
                .fillMaxWidth()
                .windowInsetsTopHeight(WindowInsets.statusBars)
                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)),
        )
        // "+" opens the create menu and dims the dashboard, as in the sketch; a tap on the dim closes it. The dim, the
        // items and the fade behind the bar move on one transition, so nothing changes at once when it closes.
        val menu = updateTransition(assistant.createOpen, label = "create menu")
        CreateMenuScrim(
            transition = menu,
            onClose = { onAssistantEvent(AssistantEvent.Plus) },
            modifier = Modifier.matchParentSize(),
        )
        // An answer rises behind the bar, which stays where it is.
        AnswerSheet(state = assistant, onEvent = onAssistantEvent, barHeight = { dockHeight })
        // Opaque enough behind the bar that the list below does not show through it; under the "+" menu, the dim covers
        // it all.
        val surface = MaterialTheme.colorScheme.surface
        val behindBar = remember(surface) {
            Brush.verticalGradient(0f to Color.Transparent, 0.16f to surface.copy(alpha = 0.92f), 0.4f to surface)
        }
        val behindBarAlpha by menu.animateFloat({ createMenuEffects() }, label = "behind the bar") { open ->
            if (open) 0f else 1f
        }
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .onSizeChanged { dockHeight = it.height }
                .drawBehind { drawRect(behindBar, alpha = behindBarAlpha) }
                .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime)),
            contentAlignment = Alignment.BottomCenter,
        ) {
            Column(
                Modifier
                    .padding(start = 16.dp, end = 16.dp, top = 28.dp, bottom = 12.dp)
                    .widthIn(max = 640.dp)
                    .fillMaxWidth(),
            ) {
                // Over the dock and not in it: the dock keeps its height, and with it the room the list leaves below.
                CreateMenu(
                    transition = menu,
                    items = createItems,
                    title = stringResource(R.string.create_menu),
                    onClick = { onAssistantEvent(AssistantEvent.Chip(it)) },
                    modifier = Modifier.above(12.dp),
                )
                AssistantPanel(
                    state = assistant,
                    level = level,
                    suggestions = emptyList(),
                    onEvent = onAssistantEvent,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

/**
 * What the list keeps clear: the status bar above it, and below it the dock, which is [dock] pixels tall. Both are read
 * when the list is measured.
 */
@Composable
private fun rememberListPadding(dock: () -> Int): PaddingValues {
    val density = LocalDensity.current
    val statusBars = WindowInsets.statusBars.asPaddingValues()
    return remember(density, statusBars, dock) {
        object : PaddingValues {
            override fun calculateLeftPadding(layoutDirection: LayoutDirection) = 0.dp

            override fun calculateTopPadding() = statusBars.calculateTopPadding() + 8.dp

            override fun calculateRightPadding(layoutDirection: LayoutDirection) = 0.dp

            override fun calculateBottomPadding() = with(density) { dock().toDp() } + 16.dp
        }
    }
}

/** Places the content [gap] above where it stands, and takes no height there. */
private fun Modifier.above(gap: Dp): Modifier = layout { measurable, constraints ->
    val content = measurable.measure(constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity))
    layout(content.width, 0) { content.placeRelative(0, -content.height - gap.roundToPx()) }
}

/**
 * "מתאים לעכשיו", with (i) explaining why they are suggested, and, once something was hidden ("לא להציע"), "מוסתרות"
 * to bring it back.
 */
@Composable
private fun SuggestedSection(state: HomeUiState, actions: HomeActions) {
    var why by remember { mutableStateOf(false) }
    var hidden by remember { mutableStateOf(false) }
    val hiddenCount = state.hiddenSuggestions.size
    SectionCard(
        title = stringResource(R.string.home_suggested),
        onInfo = { why = true },
        infoLabel = stringResource(R.string.home_suggested_why),
        actionLabel = if (hiddenCount > 0) stringResource(R.string.home_hidden_action, hiddenCount) else null,
        onAction = if (hiddenCount > 0) ({ hidden = true }) else null,
        actionIcon = OzerIcons.Edit,
    ) {
        SuggestedRow(state.suggested, state.switches, actions)
    }
    if (why) {
        AlertDialog(
            onDismissRequest = { why = false },
            title = { Text(stringResource(R.string.home_suggested_why)) },
            text = { Text(addressedString(R.string.home_suggested_why_body)) },
            confirmButton = {
                TextButton(onClick = { why = false }) { Text(stringResource(R.string.action_close)) }
            },
        )
    }
    if (hidden && hiddenCount > 0) {
        HiddenSuggestions(state.hiddenSuggestions, actions.onUnhideSuggestion, onDismiss = { hidden = false })
    }
}

/** "הצעות מוסתרות": what "לא להציע" took out of "מתאים לעכשיו", each with "להחזיר". */
@Composable
private fun HiddenSuggestions(hidden: List<Action>, onUnhide: (String) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.home_hidden_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    stringResource(R.string.home_hidden_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                hidden.forEach { action ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp),
                    ) {
                        Text(action.label, Modifier.weight(1f))
                        TextButton(onClick = { onUnhide(action.id) }) {
                            Text(stringResource(R.string.home_hidden_unhide))
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_close)) }
        },
    )
}

@Composable
private fun Header(state: HomeUiState, actions: HomeActions) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = OzerTheme.spacing.screen),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                // Nothing, rather than another hour's greeting, until the state is read.
                text = if (state.loading) "" else stringResource(state.greeting),
                style = MaterialTheme.typography.headlineLargeEmphasized,
                color = colors.onSurface,
                modifier = Modifier
                    .weight(1f)
                    .semantics { heading() },
            )
            ActionIcon(OzerIcons.Lightbulb, stringResource(R.string.skills_title), actions.onSkills)
            ActionIcon(OzerIcons.History, stringResource(R.string.home_history), actions.onHistory)
            ActionIcon(OzerIcons.Settings, stringResource(R.string.home_settings), actions.onSettings)
        }
        Column(
            modifier = Modifier
                .clip(MaterialTheme.shapes.small)
                .clickable(
                    enabled = state.dateLine.isNotEmpty(),
                    onClickLabel = stringResource(R.string.home_open_calendar),
                    role = Role.Button,
                    onClick = actions.onCalendar,
                ),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (state.dateLine.isNotEmpty()) {
                Text(state.dateLine, style = MaterialTheme.typography.titleMedium, color = colors.onSurface)
            }
            if (state.hebrewDate.isNotEmpty()) {
                Text(state.hebrewDate, style = MaterialTheme.typography.bodyLarge, color = colors.onSurfaceVariant)
            }
        }
        val battery = state.device.battery
        val alarm = state.device.nextAlarm
        val zman = state.zmanChip
        if (battery != null || alarm != null || zman != null) {
            FlowRow(
                modifier = Modifier.padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (battery != null) {
                    StatusChip(
                        icon = OzerIcons.Battery,
                        text = "${battery.percent}%",
                        description = stringResource(R.string.home_battery_chip, battery.percent),
                        onClick = actions.onBatteryChip,
                    )
                }
                if (alarm != null) {
                    StatusChip(
                        icon = OzerIcons.Alarm,
                        text = alarm,
                        description = stringResource(R.string.home_alarm_chip, alarm),
                        onClick = actions.onAlarms,
                    )
                }
                if (zman != null) {
                    StatusChip(
                        icon = if (zman.candles) OzerIcons.Candle else OzerIcons.Schedule,
                        text = zman.text,
                        description = if (zman.candles) {
                            stringResource(R.string.home_candles_chip, zman.text)
                        } else {
                            stringResource(R.string.home_zman_chip, zman.text)
                        },
                        onClick = { actions.onAsk(zman.ask) },
                    )
                }
            }
        }
    }
}

/** A header chip: what it shows, and a tap opens it (the battery screen, the alarms, the zman's card). */
@Composable
private fun StatusChip(@DrawableRes icon: Int, text: String, description: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = OzerTheme.shapes.chip,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier
            .heightIn(min = 32.dp)
            .semantics(mergeDescendants = true) {},
    ) {
        Row(
            modifier = Modifier.padding(start = 10.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                painter = painterResource(icon),
                contentDescription = description,
                modifier = Modifier.size(16.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
            Text(text, style = MaterialTheme.typography.labelLarge)
        }
    }
}

/**
 * "מתאים לעכשיו" (U19, docs/design/screens.md §17): what fits now, ranked on the device, with the main reason under
 * each name. One row, always in the same place and of the same height, so "גישה מהירה" under it never moves. A tap
 * does the action; a long press explains it ("למה זה מוצע?") and offers "לא להציע".
 */
@Composable
private fun SuggestedRow(suggested: List<RankedSuggestion>, switches: Map<Switch, SwitchState>, actions: HomeActions) {
    val colors = MaterialTheme.colorScheme
    val hide = stringResource(R.string.suggest_hide)
    if (suggested.isEmpty()) {
        Text(
            stringResource(R.string.home_now_none),
            style = MaterialTheme.typography.bodyMedium,
            color = colors.onSurfaceVariant,
            modifier = Modifier
                .padding(horizontal = OzerTheme.spacing.screen)
                .heightIn(min = NOW_ROW_HEIGHT),
        )
        return
    }
    LazyRow(
        contentPadding = PaddingValues(horizontal = OzerTheme.spacing.screen),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        itemsIndexed(suggested, key = { _, s -> s.id }) { index, suggestion ->
            val state = (suggestion.action.does as? ActionDoes.Toggle)?.switch?.let(switches::get)
            WhySuggestedTooltip(
                explanation = suggestion.explanation,
                action = TooltipAction(hide) { actions.onHideSuggestion(suggestion) },
            ) {
                ActionPill(
                    action = suggestion.action,
                    line = state?.let { switchLine(it) } ?: suggestion.hint.takeIf { it.isNotEmpty() },
                    on = state?.on == true,
                    index = index,
                    container = colors.secondaryContainer,
                    modifier = Modifier.width(NOW_PILL_WIDTH),
                    onClick = { actions.onSuggestion(suggestion) },
                )
            }
        }
    }
}

/**
 * "גישה מהירה" (U19): the actions the user chose, in the order chosen, two to a row; "עריכה" chooses them. A switch
 * says its state in words on every screen size, and is filled in the primary color while it is on (ADR-0019).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuickSection(state: HomeUiState, actions: HomeActions) {
    var editing by rememberSaveable { mutableStateOf(false) }
    SectionCard(
        title = stringResource(R.string.home_quick),
        actionLabel = stringResource(R.string.home_quick_edit),
        onAction = { editing = true },
        actionIcon = OzerIcons.Edit,
    ) {
        FlowRow(
            modifier = Modifier.padding(horizontal = OzerTheme.spacing.screen),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            maxItemsInEachRow = 2,
        ) {
            state.quick.forEachIndexed { index, action ->
                val switch = (action.does as? ActionDoes.Toggle)?.switch?.let(state.switches::get)
                ActionPill(
                    action = action,
                    line = switch?.let { switchLine(it) },
                    on = switch?.on == true,
                    index = index,
                    container = MaterialTheme.colorScheme.surfaceContainerHigh,
                    // Half the width: with large text a name or a state may take a second line, and the other tile
                    // of the row grows with it.
                    lines = 2,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxRowHeight(),
                    onClick = { actions.onQuick(action) },
                )
            }
            // An odd count keeps the last tile half wide, as in the grid above it.
            if (state.quick.size % 2 == 1) Spacer(Modifier.weight(1f))
        }
    }
    if (editing) {
        QuickPicker(
            chosen = state.quick,
            personal = state.personal,
            onSave = {
                editing = false
                actions.onSetQuick(it)
            },
            onDismiss = { editing = false },
            onNew = {
                editing = false
                actions.onNewAction()
            },
            onEdit = {
                editing = false
                actions.onEditAction(it)
            },
        )
    }
}

/**
 * An action as a tile: its icon in a circle, its name, and a line under it when there is one (a switch's state, or why
 * it is suggested). [on] fills it in the primary color. Every tile is at least [PILL_MIN_HEIGHT] high, with or without
 * a line, so a row of them keeps its height.
 */
@Composable
private fun ActionPill(
    action: Action,
    line: String?,
    on: Boolean,
    index: Int,
    container: Color,
    modifier: Modifier = Modifier,
    lines: Int = 1,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        shape = OzerTheme.shapes.tile,
        color = if (on) colors.primary else colors.surfaceContainerLow,
        modifier = modifier
            .heightIn(min = PILL_MIN_HEIGHT)
            .semantics { line?.let { stateDescription = it } },
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxHeight()
                .padding(horizontal = 12.dp, vertical = 10.dp),
        ) {
            IconContainer(
                icon = OzerIcons.byName(action.icon),
                index = index,
                size = 40.dp,
                iconSize = 22.dp,
                shape = CircleShape,
                containerColor = if (on) colors.onPrimary else container,
                contentColor = if (on) colors.primary else contentColorFor(container),
            )
            Column {
                Text(
                    text = action.label,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = lines,
                    overflow = TextOverflow.Ellipsis,
                )
                if (line != null) {
                    Text(
                        text = line,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (on) colors.onPrimary else colors.onSurfaceVariant,
                        maxLines = lines,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/**
 * "עריכה" of "גישה מהירה": the chosen actions first, in order, each with an arrow that moves it up one place; then
 * the user's own actions, each with a pencil that opens its editor, and the rest of the app's. Up to
 * [ActionCatalog.QUICK_MAX]. "פעולה חדשה" opens the editor of a new one (U17).
 */
@Composable
private fun QuickPicker(
    chosen: List<Action>,
    personal: List<Action>,
    onSave: (List<String>) -> Unit,
    onDismiss: () -> Unit,
    onNew: () -> Unit,
    onEdit: (String) -> Unit,
) {
    var picked by remember { mutableStateOf(chosen) }
    val mine = personal.map { it.id }.toSet()
    val rest = (chosen + personal + ActionCatalog.all).distinctBy { it.id }.filter { it !in picked }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.home_quick_pick_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    stringResource(R.string.home_quick_pick_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                (picked + rest).forEach { action ->
                    val index = picked.indexOf(action)
                    val checked = index >= 0
                    val enabled = checked || picked.size < ActionCatalog.QUICK_MAX
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .toggleable(
                                    value = checked,
                                    enabled = enabled,
                                    role = Role.Checkbox,
                                    onValueChange = { on -> picked = if (on) picked + action else picked - action },
                                ),
                        ) {
                            Checkbox(checked = checked, onCheckedChange = null, enabled = enabled)
                            Text(action.label, Modifier.padding(start = 8.dp))
                        }
                        if (action.id in mine) {
                            IconButton(onClick = { onEdit(action.id) }) {
                                Icon(
                                    painter = painterResource(OzerIcons.Edit),
                                    contentDescription = stringResource(R.string.home_quick_edit_action, action.label),
                                )
                            }
                        }
                        if (index > 0) {
                            IconButton(
                                onClick = {
                                    picked = picked.toMutableList().apply { add(index - 1, removeAt(index)) }
                                },
                            ) {
                                Icon(
                                    painter = painterResource(OzerIcons.ArrowUp),
                                    contentDescription = stringResource(R.string.home_quick_move_up, action.label),
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(picked.map { it.id }) }) { Text(stringResource(R.string.action_save)) }
        },
        dismissButton = {
            Row {
                TextButton(onClick = onNew) { Text(stringResource(R.string.home_quick_new_action)) }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
            }
        },
    )
}

/** A switch's state in words: "דולק", "כבוי", "פותח הגדרות" when the app can't switch it, or nothing when unknown. */
@Composable
private fun switchLine(state: SwitchState): String? = when {
    state.opensSettings -> stringResource(R.string.action_opens_settings)
    state.on == true -> stringResource(R.string.action_state_on)
    state.on == false -> stringResource(R.string.action_state_off)
    else -> null
}

@Composable
private fun UpcomingList(items: List<UpcomingItem>, actions: HomeActions) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier = Modifier.padding(horizontal = OzerTheme.spacing.screen),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        if (items.isEmpty()) {
            Surface(
                shape = segmentShape(0, 1),
                color = colors.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(painterResource(OzerIcons.Today), contentDescription = null, tint = colors.onSurfaceVariant)
                    Spacer(Modifier.width(12.dp))
                    Text(
                        stringResource(R.string.home_upcoming_empty),
                        style = MaterialTheme.typography.bodyLarge,
                        color = colors.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = actions.onNewReminder) { Text(stringResource(R.string.home_new_reminder)) }
                }
            }
        }
        items.forEachIndexed { index, item ->
            UpcomingRow(item, index, items.size, actions)
        }
    }
}

/**
 * A row of "הבא בתור" (docs/design/screens.md §1): the time in large type with its day under it, the text with what it
 * is ("תזכורת", "שעון מעורר", "יומן · בעוד 19 דק׳"), and "done" for a reminder. The first row, the soonest, stands out.
 */
@Composable
private fun UpcomingRow(item: UpcomingItem, index: Int, count: Int, actions: HomeActions) {
    val colors = MaterialTheme.colorScheme
    val first = index == 0
    val alarm = item.kind == UpcomingKind.ALARM
    val event = item.event?.takeIf { item.kind == UpcomingKind.EVENT }
    val title = when {
        alarm -> stringResource(R.string.home_source_alarm)
        event != null && item.text.isBlank() -> stringResource(R.string.home_event_untitled)
        else -> item.text
    }
    val source = when (item.kind) {
        UpcomingKind.REMINDER -> stringResource(R.string.home_source_reminder)

        UpcomingKind.REPEATING -> stringResource(R.string.home_source_repeating)

        UpcomingKind.ALARM -> stringResource(R.string.home_open_alarms)

        UpcomingKind.EVENT -> when (val minutes = item.minutesAway) {
            null -> stringResource(R.string.home_source_calendar)
            1L -> stringResource(R.string.home_source_calendar_minute)
            else -> stringResource(R.string.home_source_calendar_soon, minutes)
        }
    }
    Surface(
        onClick = when {
            alarm -> actions.onAlarms
            event != null -> ({ actions.onOpenEvent(event) })
            else -> actions.onOpenReminders
        },
        shape = segmentShape(index, count),
        color = if (first) colors.secondaryContainer else colors.surfaceContainerLow,
        contentColor = if (first) colors.onSecondaryContainer else colors.onSurface,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp),
    ) {
        Row(
            modifier = Modifier.padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.widthIn(min = 64.dp)) {
                Text(
                    text = item.time,
                    style = MaterialTheme.typography.titleLargeEmphasized,
                    color = when {
                        item.overdue -> colors.error
                        first -> colors.onSecondaryContainer
                        else -> colors.primary
                    },
                    maxLines = 1,
                )
                Text(
                    text = item.day,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (first) colors.onSecondaryContainer else colors.onSurfaceVariant,
                    maxLines = 1,
                )
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 12.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!alarm) {
                    Text(
                        text = source,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (first) colors.onSecondaryContainer else colors.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
            if (alarm || event != null) {
                Icon(
                    painter = painterResource(if (alarm) OzerIcons.Alarm else OzerIcons.Event),
                    contentDescription = if (alarm) source else null,
                    tint = if (first) colors.onSecondaryContainer else colors.onSurfaceVariant,
                    modifier = Modifier
                        .padding(12.dp)
                        .size(24.dp),
                )
            } else {
                IconButton(onClick = { actions.onCompleteReminder(item.id) }) {
                    Icon(
                        painter = painterResource(OzerIcons.CheckCircle),
                        contentDescription = stringResource(R.string.reminder_mark_done, item.text),
                        tint = if (first) colors.onSecondaryContainer else colors.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun ListsRow(lists: List<ListSummary>, items: Map<Long, List<String>>, actions: HomeActions) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = OzerTheme.spacing.screen),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(lists, key = { it.id }) { list ->
            ListSummaryCard(
                list,
                onClick = { actions.onOpenList(list.id) },
                modifier = Modifier.width(184.dp),
                openItems = items[list.id].orEmpty(),
                onAdd = { actions.onAddToList(list.id) },
            )
        }
        item("new-list") {
            Surface(
                onClick = actions.onNewList,
                shape = OzerTheme.shapes.card,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.width(if (lists.isEmpty()) 184.dp else 120.dp),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    IconContainer(icon = OzerIcons.Add, size = 36.dp, iconSize = 18.dp)
                    Text(stringResource(R.string.home_new_list), style = MaterialTheme.typography.titleSmall)
                }
            }
        }
    }
}

/** "3 פעילות" beside the title, or "מושהות" while all of them are paused; nothing when none is on. */
@Composable
private fun automationsBadge(state: HomeUiState): String? {
    val active = state.automations.count { it.enabled }
    return when {
        state.automationsPaused -> stringResource(R.string.home_automations_paused)
        active > 0 -> pluralStringResource(R.plurals.home_automations_active, active, active)
        else -> null
    }
}

@Composable
private fun AutomationsRow(cards: List<AutomationCard>, actions: HomeActions) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = OzerTheme.spacing.screen),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        itemsIndexed(cards, key = { _, card -> card.id }) { index, card -> AutomationTile(card, index, actions) }
    }
}

/**
 * An automation on the dashboard (the sketch's `.auto-card`): its icon, its name and one line, and its switch. One that
 * is off sits lower, with an outline, and its line says "כבויה", as on the automations screen.
 */
@Composable
private fun AutomationTile(card: AutomationCard, index: Int, actions: HomeActions) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = { actions.onOpenAutomation(card.id) },
        shape = OzerTheme.shapes.card,
        color = if (card.enabled) colors.surfaceContainer else colors.surfaceContainerLow,
        border = if (card.enabled) null else BorderStroke(1.dp, colors.outlineVariant),
        modifier = Modifier.width(280.dp),
    ) {
        Row(
            modifier = Modifier.padding(start = 14.dp, end = 12.dp, top = 14.dp, bottom = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconContainer(
                icon = card.icon,
                index = index,
                containerColor = if (card.enabled) colors.primaryContainer else colors.surfaceContainerHighest,
                contentColor = if (card.enabled) colors.onPrimaryContainer else colors.onSurfaceVariant,
            )
            Column(
                Modifier
                    .weight(1f)
                    .padding(horizontal = 12.dp),
            ) {
                Text(
                    card.title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    card.brief,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Switch(
                checked = card.enabled,
                onCheckedChange = { actions.onToggleAutomation(card.id, it) },
                modifier = Modifier.semantics { contentDescription = card.title },
            )
        }
    }
}

/** A list card with its progress (dashboard and lists overview). */
@Composable
fun ListSummaryCard(
    list: ListSummary,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    openItems: List<String> = emptyList(),
    onAdd: (() -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    Surface(onClick = onClick, shape = OzerTheme.shapes.card, color = colors.surfaceContainerLow, modifier = modifier) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconContainer(
                    icon = listIcon(list.icon),
                    size = 36.dp,
                    iconSize = 18.dp,
                    index = 2,
                    containerColor = colors.tertiaryContainer,
                    contentColor = colors.onTertiaryContainer,
                )
                Spacer(Modifier.weight(1f))
                // Quick add (the design review, D18): opens the list with the keyboard on its add pill.
                if (onAdd != null) {
                    FilledTonalIconButton(onClick = onAdd, modifier = Modifier.size(36.dp)) {
                        Icon(
                            painter = painterResource(OzerIcons.Add),
                            contentDescription = stringResource(R.string.list_card_add, list.name),
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
            Text(
                list.name,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 4.dp),
            )
            Text(
                text = stringResource(R.string.list_progress_description, list.doneCount, list.total),
                style = MaterialTheme.typography.labelMedium,
                color = colors.onSurfaceVariant,
            )
            WavyProgress(progress = { list.progress }, modifier = Modifier.fillMaxWidth())
            // Two lines, so "ועוד 6" fits in a narrow card too.
            itemsLine(openItems, list.total - list.doneCount)?.let { line ->
                Text(
                    text = line,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** "חלב, לחם, עגבניות ועוד 6": the first open items, and how many more; null when nothing is open. */
@Composable
private fun itemsLine(openItems: List<String>, openCount: Int): String? {
    if (openItems.isEmpty()) return null
    val shown = openItems.take(CARD_ITEMS)
    val more = openCount - shown.size
    val names = shown.joinToString(", ")
    return if (more > 0) stringResource(R.string.list_card_items_more, names, more) else names
}

private const val CARD_ITEMS = 3

@DrawableRes
fun listIcon(name: String?): Int = when (name) {
    "cart", "shopping" -> OzerIcons.Cart
    "work" -> OzerIcons.Work
    "home" -> OzerIcons.Home
    else -> OzerIcons.Checklist
}

@Composable
private fun NotesGrid(notes: List<Note>, actions: HomeActions) {
    if (notes.isEmpty()) {
        Surface(
            shape = OzerTheme.shapes.card,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = OzerTheme.spacing.screen),
        ) {
            Row(
                Modifier.padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(R.string.home_notes_empty),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = actions.onNewNote) { Text(stringResource(R.string.home_new_note)) }
            }
        }
        return
    }
    Row(
        modifier = Modifier.padding(horizontal = OzerTheme.spacing.screen),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        for (column in 0..1) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                notes.filterIndexed { index, _ -> index % 2 == column }.forEach { note ->
                    NoteCard(note, onClick = { actions.onOpenNote(note.id) }, maxLines = 6)
                }
            }
        }
    }
}

/**
 * "נתונים" (U20): four tiles, two by two (in one row of four the labels did not fit), each opening its source; "עריכה" chooses which four, in order
 * (docs/design/screens.md §1).
 */
@Composable
private fun StatsSection(state: HomeUiState, actions: HomeActions) {
    var editing by rememberSaveable { mutableStateOf(false) }
    SectionCard(
        title = stringResource(R.string.home_stats),
        actionLabel = stringResource(R.string.home_stats_edit),
        onAction = { editing = true },
        actionIcon = OzerIcons.Edit,
    ) {
        FlowRow(
            modifier = Modifier.padding(horizontal = OzerTheme.spacing.screen),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            maxItemsInEachRow = 2,
        ) {
            state.stats.forEach { stat ->
                val (icon, value, label) = statContent(stat, state)
                StatTile(icon, value, label, Modifier.weight(1f), onClick = { actions.onStat(stat) })
            }
        }
    }
    if (editing) {
        StatsPicker(
            chosen = state.stats,
            onSave = {
                editing = false
                actions.onSetStats(it)
            },
            onDismiss = { editing = false },
        )
    }
}

/** What a tile of "נתונים" shows: its icon, its value ("–" when unknown) and what the value is. */
@Composable
private fun statContent(stat: HomeStat, state: HomeUiState): Triple<Int, String, String> = when (stat) {
    HomeStat.BATTERY -> Triple(
        OzerIcons.Battery,
        state.device.battery?.let { "${it.percent}%" } ?: NO_VALUE,
        stringResource(R.string.stat_battery),
    )

    HomeStat.STORAGE -> Triple(
        OzerIcons.Storage,
        state.device.storageUsedPercent?.let { "$it%" } ?: NO_VALUE,
        stringResource(R.string.stat_storage),
    )

    HomeStat.SCREEN_TIME -> Triple(
        OzerIcons.Smartphone,
        state.device.screenMinutesToday?.let { screenTime(it) } ?: NO_VALUE,
        stringResource(R.string.stat_screen_time),
    )

    HomeStat.REMINDERS_TODAY ->
        Triple(OzerIcons.Alarm, state.remindersToday.toString(), stringResource(R.string.stat_reminders_today))

    HomeStat.LIST_ITEMS ->
        Triple(OzerIcons.Checklist, state.openListItems.toString(), stringResource(R.string.stat_list_items))

    HomeStat.NOTES -> Triple(OzerIcons.Note, state.notesCount.toString(), stringResource(R.string.stat_notes))

    HomeStat.MISSED_CALLS -> Triple(
        OzerIcons.Call,
        state.device.missedCallsToday?.toString() ?: NO_VALUE,
        stringResource(R.string.stat_missed_calls),
    )

    HomeStat.DAF_YOMI -> Triple(OzerIcons.Today, state.dafYomi ?: NO_VALUE, stringResource(R.string.stat_daf_yomi))
}

/** Screen time: "52 דק׳" under an hour, "2:14 שע׳" from an hour. */
@Composable
private fun screenTime(minutes: Int): String = if (minutes < 60) {
    stringResource(R.string.stat_minutes, minutes)
} else {
    stringResource(R.string.stat_hours, minutes / 60, "%02d".format(minutes % 60))
}

/** The names of the tiles in the picker, as on the tiles. */
@Composable
private fun statName(stat: HomeStat): String = stringResource(
    when (stat) {
        HomeStat.BATTERY -> R.string.stat_battery
        HomeStat.STORAGE -> R.string.stat_storage
        HomeStat.SCREEN_TIME -> R.string.stat_screen_time
        HomeStat.REMINDERS_TODAY -> R.string.stat_reminders_today
        HomeStat.LIST_ITEMS -> R.string.stat_list_items
        HomeStat.NOTES -> R.string.stat_notes
        HomeStat.MISSED_CALLS -> R.string.stat_missed_calls
        HomeStat.DAF_YOMI -> R.string.stat_daf_yomi
    },
)

/** "עריכה" of "נתונים": up to [HomeStat.COUNT] tiles, in the order they were checked. */
@Composable
private fun StatsPicker(chosen: List<HomeStat>, onSave: (List<HomeStat>) -> Unit, onDismiss: () -> Unit) {
    var picked by remember { mutableStateOf(chosen) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.home_stats_pick_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    stringResource(R.string.home_stats_pick_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                HomeStat.entries.forEach { stat ->
                    val checked = stat in picked
                    val enabled = checked || picked.size < HomeStat.COUNT
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .toggleable(
                                value = checked,
                                enabled = enabled,
                                role = Role.Checkbox,
                                onValueChange = { on -> picked = if (on) picked + stat else picked - stat },
                            ),
                    ) {
                        Checkbox(checked = checked, onCheckedChange = null, enabled = enabled)
                        Text(statName(stat), Modifier.padding(start = 8.dp))
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(picked) }, enabled = picked.size == HomeStat.COUNT) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@Composable
private fun StatTile(
    @DrawableRes icon: Int,
    value: String,
    label: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = OzerTheme.shapes.tile,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = modifier.semantics(mergeDescendants = true) {},
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Icon(
                painter = painterResource(icon),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
            // A number is large; a word, such as the daf, is smaller, and may take a second line.
            val short = value.length <= SHORT_VALUE
            Text(
                value,
                style = if (short) {
                    MaterialTheme.typography.titleLargeEmphasized
                } else {
                    MaterialTheme.typography.titleMediumEmphasized
                },
                maxLines = if (short) 1 else 2,
            )
            Text(
                label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** The least height of an action's tile, with one line under its name or none. */
private val PILL_MIN_HEIGHT = 64.dp

/** "מתאים לעכשיו" with nothing to suggest keeps the height of a row of tiles. */
private val NOW_ROW_HEIGHT = PILL_MIN_HEIGHT

/** A tile of "מתאים לעכשיו": wide enough for a name and its reason. */
private val NOW_PILL_WIDTH = 196.dp

/** What a tile of "נתונים" shows when its value can't be read. */
private const val NO_VALUE = "–"

/** Values up to this long are shown large, on one line. */
private const val SHORT_VALUE = 5

/** Below this screen height the suggested tiles show no reason line (a small phone, the design review D16). */
private const val HINT_MIN_HEIGHT_DP = 700

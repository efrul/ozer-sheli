package io.github.efrul.ozersheli.ui.navigation

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.createGraph
import androidx.navigation.toRoute
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.actions.routeOf
import io.github.efrul.ozersheli.actions.runAction
import io.github.efrul.ozersheli.actions.shoppingListId
import io.github.efrul.ozersheli.assist.AccessPrompt
import io.github.efrul.ozersheli.assist.AssistantController
import io.github.efrul.ozersheli.assist.AssistantPhase
import io.github.efrul.ozersheli.assist.ResultAction
import io.github.efrul.ozersheli.assist.createMenuItems
import io.github.efrul.ozersheli.assist.speechInput
import io.github.efrul.ozersheli.builtins.PlaceZmanim
import io.github.efrul.ozersheli.builtins.ZmanimPlaces
import io.github.efrul.ozersheli.calls.PhoneCallReceiver
import io.github.efrul.ozersheli.data.action.Action
import io.github.efrul.ozersheli.data.model.AlertStyle
import io.github.efrul.ozersheli.data.prefs.DarkMode
import io.github.efrul.ozersheli.data.prefs.HomeStat
import io.github.efrul.ozersheli.designsystem.theme.ColorSource
import io.github.efrul.ozersheli.designsystem.theme.ContrastLevel
import io.github.efrul.ozersheli.designsystem.theme.MotionStyle
import io.github.efrul.ozersheli.designsystem.theme.StylePresets
import io.github.efrul.ozersheli.engine.InputSource
import io.github.efrul.ozersheli.platform.Access
import io.github.efrul.ozersheli.platform.AndroidNotifications
import io.github.efrul.ozersheli.platform.ScreenTime
import io.github.efrul.ozersheli.platform.SystemSettings
import io.github.efrul.ozersheli.ui.about.COMPONENTS
import io.github.efrul.ozersheli.ui.about.ChangelogScreen
import io.github.efrul.ozersheli.ui.about.ChangelogViewModel
import io.github.efrul.ozersheli.ui.about.LicenseScreen
import io.github.efrul.ozersheli.ui.about.LicensesScreen
import io.github.efrul.ozersheli.ui.actions.ActionEditActions
import io.github.efrul.ozersheli.ui.actions.ActionEditScreen
import io.github.efrul.ozersheli.ui.actions.ActionEditViewModel
import io.github.efrul.ozersheli.ui.automations.AutomationPageDestination
import io.github.efrul.ozersheli.ui.automations.AutomationsDestination
import io.github.efrul.ozersheli.ui.automations.appPicks
import io.github.efrul.ozersheli.ui.backup.rememberBackupActions
import io.github.efrul.ozersheli.ui.calendar.CalendarDestination
import io.github.efrul.ozersheli.ui.calendar.EventDestination
import io.github.efrul.ozersheli.ui.calendar.LocalDateAsking
import io.github.efrul.ozersheli.ui.calendar.rememberDateAsking
import io.github.efrul.ozersheli.ui.common.LocalAlertStyle
import io.github.efrul.ozersheli.ui.common.LocalMessages
import io.github.efrul.ozersheli.ui.common.LocalSpeechInput
import io.github.efrul.ozersheli.ui.common.LocalZmanim
import io.github.efrul.ozersheli.ui.common.Messages
import io.github.efrul.ozersheli.ui.common.OzerSnackbarHost
import io.github.efrul.ozersheli.ui.common.rememberAccessRequest
import io.github.efrul.ozersheli.ui.customize.CustomizeActions
import io.github.efrul.ozersheli.ui.customize.CustomizeScreen
import io.github.efrul.ozersheli.ui.customize.CustomizeUiState
import io.github.efrul.ozersheli.ui.customize.CustomizeViewModel
import io.github.efrul.ozersheli.ui.history.HistoryActions
import io.github.efrul.ozersheli.ui.history.HistoryScreen
import io.github.efrul.ozersheli.ui.history.HistoryViewModel
import io.github.efrul.ozersheli.ui.home.HomeActions
import io.github.efrul.ozersheli.ui.home.HomeScreen
import io.github.efrul.ozersheli.ui.home.HomeSetupDestination
import io.github.efrul.ozersheli.ui.home.HomeViewModel
import io.github.efrul.ozersheli.ui.home.SuggestionsDestination
import io.github.efrul.ozersheli.ui.icons.PhoneIconsDestination
import io.github.efrul.ozersheli.ui.lists.ListDestination
import io.github.efrul.ozersheli.ui.minyan.MinyanimDestination
import io.github.efrul.ozersheli.ui.minyan.ShulDestination
import io.github.efrul.ozersheli.ui.notes.NoteEditorDestination
import io.github.efrul.ozersheli.ui.notes.NotesDestination
import io.github.efrul.ozersheli.ui.notes.NotesFilter
import io.github.efrul.ozersheli.ui.onboarding.OnboardingActions
import io.github.efrul.ozersheli.ui.onboarding.OnboardingGrants
import io.github.efrul.ozersheli.ui.onboarding.OnboardingScreen
import io.github.efrul.ozersheli.ui.onboarding.OnboardingStep
import io.github.efrul.ozersheli.ui.packs.PackImportSheet
import io.github.efrul.ozersheli.ui.places.PlaceActions
import io.github.efrul.ozersheli.ui.places.rememberLocating
import io.github.efrul.ozersheli.ui.places.showOnMap
import io.github.efrul.ozersheli.ui.reminders.ReminderDraft
import io.github.efrul.ozersheli.ui.reminders.ReminderEditorDialog
import io.github.efrul.ozersheli.ui.reminders.RemindersScreen
import io.github.efrul.ozersheli.ui.reminders.RemindersViewModel
import io.github.efrul.ozersheli.ui.reminders.rememberUndoableReminders
import io.github.efrul.ozersheli.ui.settings.SettingsActions
import io.github.efrul.ozersheli.ui.settings.SettingsScreen
import io.github.efrul.ozersheli.ui.settings.SettingsTopic
import io.github.efrul.ozersheli.ui.settings.SettingsTopicRoute
import io.github.efrul.ozersheli.ui.settings.SettingsViewModel
import io.github.efrul.ozersheli.ui.settings.openSettings
import io.github.efrul.ozersheli.ui.settings.rememberWikiPicker
import io.github.efrul.ozersheli.ui.skills.SkillsRoute
import io.github.efrul.ozersheli.ui.skills.skillsScreens
import io.github.efrul.ozersheli.ui.stopwatch.StopwatchDestination
import io.github.efrul.ozersheli.ui.toPreset
import io.github.efrul.ozersheli.ui.understanding.CheckCases
import io.github.efrul.ozersheli.ui.understanding.UnderstandingScreen
import io.github.efrul.ozersheli.ui.understanding.UnderstandingViewModel
import io.github.efrul.ozersheli.ui.updates.UpdatesActions
import io.github.efrul.ozersheli.ui.updates.UpdatesScreen
import io.github.efrul.ozersheli.ui.updates.UpdatesViewModel
import io.github.efrul.ozersheli.ui.zmanim.ZmanimDestination
import io.github.efrul.ozersheli.updates.AndroidInstalledApp
import io.github.efrul.ozersheli.updates.UpdateSources
import io.github.efrul.ozersheli.widgets.WidgetIntents
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * The app's screens. One that [links] asks for is opened on top of the dashboard. Whether the app starts on it or is
 * already open, it is there at once, with no transition from the dashboard, and "back" leads to the dashboard.
 * [pendingImport], a file opened with the app or shared to it, is reviewed on the packs screen.
 */
@Composable
fun OzerNavHost(
    graph: AppGraph,
    assistant: AssistantController,
    links: ScreenLinks,
    pendingImport: Uri? = null,
    onImportHandled: () -> Unit = {},
) {
    val nav = rememberNavController()
    val trying = remember(assistant) { AssistantTry(assistant) }
    // The graph is built once, so its screens read here what may change later.
    val currentImport by rememberUpdatedState(pendingImport)
    val currentOnImportHandled by rememberUpdatedState(onImportHandled)
    // The entry of the last screen asked for while the app was open: it takes the place of the one shown at once.
    var fromOutside by remember { mutableStateOf<String?>(null) }
    fun atOnce() = nav.currentBackStackEntry?.id == fromOutside
    val fade = remember { DashboardFade() }
    val screens: NavGraphBuilder.() -> Unit = {
        composable<HomeRoute> {
            DashboardPlace(fade) { visible ->
                tween(
                    if (visible) {
                        FADE_IN
                    } else if (atOnce()) {
                        0
                    } else {
                        FADE_OUT
                    },
                )
            }
        }
        composable<NotesRoute> { NotesAndLists(graph, nav) }
        composable<NoteRoute> { entry ->
            val route = entry.toRoute<NoteRoute>()
            NoteEditorDestination(
                graph,
                route.id,
                onBack = { nav.navigateUp() },
                onOpen = { nav.navigate(NoteRoute(it)) },
                dictate = route.dictate,
            )
        }
        composable<RemindersRoute> { entry -> RemindersDestination(graph, entry.toRoute(), nav) }
        composable<ListsRoute> { entry ->
            NotesAndLists(graph, nav, home = NotesFilter.Lists, create = entry.toRoute<ListsRoute>().create)
        }
        composable<ListRoute> { entry ->
            val route = entry.toRoute<ListRoute>()
            val context = LocalContext.current
            val id by produceState(route.id.takeIf { it != ListRoute.SHOPPING }) {
                if (value == null) value = graph.shoppingListId(context)
            }
            ListDestination(
                graph,
                id ?: return@composable,
                onBack = { nav.navigateUp() },
                onGone = { nav.navigate(ListsRoute()) { popUpTo<ListRoute> { inclusive = true } } },
                focusAdd = route.focusAdd,
                dictate = route.dictate,
            )
        }
        composable<CustomizeRoute> { CustomizeDestination(graph, nav) }
        composable<HomeSetupRoute> { HomeSetupDestination(graph, nav) }
        composable<SuggestionsRoute> { SuggestionsDestination(graph, nav) }
        composable<PhoneIconsRoute> { PhoneIconsDestination(graph, nav) }
        composable<OnboardingRoute> { OnboardingDestination(graph, nav) }
        composable<SettingsRoute> { SettingsDestination(graph, nav) }
        composable<SettingsTopicRoute> { entry ->
            val topic = SettingsTopic.entries.firstOrNull { it.name == entry.toRoute<SettingsTopicRoute>().topic }
            SettingsDestination(graph, nav, initialTopic = topic)
        }
        composable<UpdatesRoute> { entry -> UpdatesDestination(graph, entry.toRoute<UpdatesRoute>().install, nav) }
        composable<ChangelogRoute> { ChangelogDestination(graph, nav) }
        composable<UnderstandingRoute> { UnderstandingDestination(graph, nav) }
        composable<LicensesRoute> {
            LicensesScreen(onOpen = { nav.navigate(LicenseRoute(it.name)) }, onBack = { nav.navigateUp() })
        }
        composable<LicenseRoute> { entry -> LicenseDestination(entry.toRoute<LicenseRoute>().name, nav) }
        composable<HistoryRoute> { HistoryDestination(graph, trying, nav) }
        composable<AutomationsRoute> { AutomationsDestination(graph, nav) }
        composable<AutomationEditRoute> { entry ->
            AutomationPageDestination(graph, trying, nav, new = entry.toRoute<AutomationEditRoute>())
        }
        composable<AutomationRoute> { entry ->
            AutomationPageDestination(graph, trying, nav, id = entry.toRoute<AutomationRoute>().id)
        }
        composable<ActionEditRoute> { entry ->
            ActionEditDestination(graph, trying, entry.toRoute<ActionEditRoute>().id, nav)
        }
        composable<StopwatchRoute> { entry ->
            StopwatchDestination(graph, entry.toRoute<StopwatchRoute>().tab, onBack = { nav.navigateUp() })
        }
        composable<ZmanimRoute> { entry ->
            ZmanimDestination(
                graph,
                onBack = { nav.navigateUp() },
                onPlace = { nav.openSettings(SettingsTopic.CALENDAR) },
                onMinyanim = { nav.navigate(MinyanimRoute) },
                start = rememberDay(entry.toRoute<ZmanimRoute>().date),
            )
        }
        composable<MinyanimRoute> { entry ->
            val deleted by entry.savedStateHandle.getStateFlow(DELETED_SHUL, 0L).collectAsStateWithLifecycle()
            MinyanimDestination(
                graph,
                onBack = { nav.navigateUp() },
                onEdit = { nav.navigate(ShulRoute(it ?: 0L)) },
                deleted = deleted,
                onDeleted = { entry.savedStateHandle[DELETED_SHUL] = 0L },
            )
        }
        composable<ShulRoute> { entry ->
            val id = entry.toRoute<ShulRoute>().id
            ShulDestination(
                graph,
                id,
                onClose = { nav.navigateUp() },
                onDelete = {
                    nav.previousBackStackEntry?.savedStateHandle?.set(DELETED_SHUL, id)
                    nav.navigateUp()
                },
            )
        }
        composable<CalendarRoute> { entry ->
            val added by entry.savedStateHandle.getStateFlow(ADDED_ON, "").collectAsStateWithLifecycle()
            CalendarDestination(
                graph,
                onBack = { nav.navigateUp() },
                onAdd = { nav.navigate(EventRoute(date = it.toString())) },
                onEdit = { nav.navigate(EventRoute(id = it)) },
                onReminder = { nav.navigate(RemindersRoute(id = it)) },
                onZmanim = { nav.navigate(ZmanimRoute(date = it.toString())) },
                onSettings = { nav.openSettings(SettingsTopic.CALENDAR) },
                start = rememberDay(entry.toRoute<CalendarRoute>().date),
                added = rememberDay(added),
                onAddedShown = { entry.savedStateHandle[ADDED_ON] = "" },
            )
        }
        composable<EventRoute> { entry ->
            val route = entry.toRoute<EventRoute>()
            EventDestination(
                graph,
                route.id,
                rememberDay(route.date),
                onClose = { nav.navigateUp() },
                onSaved = { day ->
                    nav.previousBackStackEntry?.savedStateHandle?.set(ADDED_ON, day.toString())
                    nav.navigateUp()
                },
            )
        }
        skillsScreens(
            graph,
            trying,
            nav,
            pendingImport = { currentImport },
            onImportHandled = { currentOnImportHandled() },
        )
    }
    // When a shortcut, a widget or a notification starts the app, its screen goes over the dashboard before anything is
    // drawn. NavHost sets the controller up in the same way, but only then could the screen be opened, from a dashboard
    // that is already shown.
    val viewModels = checkNotNull(LocalViewModelStoreOwner.current) { "OzerNavHost needs an activity" }.viewModelStore
    val destinations = remember(nav) {
        nav.setViewModelStore(viewModels)
        nav.graph = nav.createGraph(startDestination = HomeRoute, builder = screens)
        links.start()?.let(nav::openOverDashboard)
        nav.graph
    }
    DisposableEffect(links, nav, trying) {
        // A screen that a request tried from another one opened: "back" leads to where it was tried.
        fun over(route: Any) = trying.on && route != HomeRoute
        links.attach(leaves = { entry, route -> nav.currentBackStackEntry?.id == entry && !over(route) }) { route ->
            if (over(route)) {
                nav.navigate(route) { launchSingleTop = true }
                trying.leave()
            } else {
                nav.openOverDashboard(route)
                trying.close()
            }
            fromOutside = nav.currentBackStackEntry?.id
        }
        onDispose { links.detach() }
    }
    // After the call that left the editor, which may still have something to say to the screen under it.
    LaunchedEffect(links, nav) { nav.currentBackStackEntryFlow.collect { links.moved(it.id) } }
    val look by graph.appearance.collectAsStateWithLifecycle()
    val alertStyle by graph.settings.alertStyle.collectAsStateWithLifecycle(AlertStyle.SOUND)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val messages = remember(scope) { Messages(scope) }
    CompositionLocalProvider(
        LocalMessages provides messages,
        LocalScreenLinks provides links,
        LocalDateAsking provides rememberDateAsking(graph),
        LocalAlertStyle provides alertStyle,
        LocalSpeechInput provides remember { { long -> graph.speechInput(context, long) } },
        LocalZmanim provides remember { { PlaceZmanim(graph.zmanimPlace(), graph.clock.zone) } },
    ) {
        Box(propagateMinConstraints = true) {
            KeptDashboard(
                nav = nav,
                fade = fade,
                look = look,
                // Not with a card open, which has a field, a microphone or a clock of its own. And not under a link: a
                // dialog of the dashboard is a window, and would stay above the screen that the link opened.
                stays = {
                    val card = assistant.state.value
                    card.phase == AssistantPhase.IDLE && !card.createOpen && !atOnce()
                },
            ) { HomeDestination(graph, assistant, nav) }
            NavHost(
                navController = nav,
                graph = destinations,
                enterTransition = { if (targetState.id == fromOutside) EnterTransition.None else screenFadeIn },
                exitTransition = { if (targetState.id == fromOutside) ExitTransition.None else screenFadeOut },
                popEnterTransition = { screenFadeIn },
                popExitTransition = { screenFadeOut },
            )
            Arrival(nav, links) { atOnce() }
        }
        // Over what floats at the end of a screen: "+", or the assistant's bar on the dashboard.
        Box(
            Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .padding(bottom = MESSAGES_ABOVE),
            contentAlignment = Alignment.BottomCenter,
        ) { OzerSnackbarHost(messages.host) }
        AssistantHere(graph, assistant, nav, trying)
    }
}

/** The notes and the lists, which open on [home]. */
@Composable
private fun NotesAndLists(
    graph: AppGraph,
    nav: NavController,
    home: NotesFilter = NotesFilter.All,
    create: Boolean = false,
) = NotesDestination(
    graph,
    onOpen = { nav.navigate(NoteRoute(it.id)) },
    onNew = { nav.navigate(NoteRoute()) },
    onOpenList = { id, add -> nav.navigate(ListRoute(id, focusAdd = add)) },
    onBack = { nav.navigateUp() },
    home = home,
    create = create,
)

/** Tells [links] when NavHost, beside it, has composed the screen that was asked for from outside ([atOnce]). */
@Composable
private fun Arrival(nav: NavController, links: ScreenLinks, atOnce: () -> Boolean) {
    val shown by nav.visibleEntries.collectAsState()
    val there = shown.lastOrNull() == nav.currentBackStackEntry && atOnce()
    SideEffect { if (there) links.arrived() }
}

private val MESSAGES_ABOVE = 88.dp

/**
 * Opens [route] with only the dashboard under it, where "back" leads. A packs screen that is already open stays: it takes
 * the file to import, and it would be lost if a new one opened in its place.
 */
private fun NavController.openOverDashboard(route: Any) {
    if (route == PacksRoute && currentDestination?.hasRoute<PacksRoute>() == true) return
    navigate(route) {
        popUpTo<HomeRoute>()
        launchSingleTop = true
    }
}

/** Where the event editor leaves, for the calendar under it, the day of the event it saved. */
private const val ADDED_ON = "added_on"

/** Where a synagogue's screen leaves, for the minyanim under it, which one to delete, so that it can be put back there. */
private const val DELETED_SHUL = "deleted_shul"

/**
 * The day that a route carries as text, or null when it carries none; the same object for as long as the text is the
 * same. NavHost composes a screen's entry again when its transition ends and when "back" begins, and with a new object
 * all of the screen would be composed with it.
 */
@Composable
private fun rememberDay(text: String): LocalDate? =
    remember(text) { text.takeIf { it.isNotEmpty() }?.let(LocalDate::parse) }

/** One screen fades into another, quickly: NavHost's own 700 ms kept the last screen in the way of the next. */
private const val FADE_IN = 220
private const val FADE_OUT = 140
private val screenFadeIn = fadeIn(tween(FADE_IN))
private val screenFadeOut = fadeOut(tween(FADE_OUT))

/** An action of the user's own, new or saved; it is tried in the assistant over it. */
@Composable
private fun ActionEditDestination(graph: AppGraph, trying: AssistantTry, id: String?, nav: NavController) {
    val vm = viewModel(key = "action-${id ?: "new"}") { ActionEditViewModel(graph, id) }
    val state by vm.state.collectAsStateWithLifecycle()
    val tools by vm.tools.collectAsStateWithLifecycle()
    val grant = rememberAccessRequest(onAnswer = vm::refresh)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    fun run(action: Action?) {
        if (action == null) return
        scope.launch { trying.run(graph, action) { screen -> nav.navigate(graph.routeOf(context, screen)) } }
    }
    LifecycleResumeEffect(vm) {
        vm.refresh()
        onPauseOrDispose { }
    }
    LaunchedEffect(state.done) { if (state.done) nav.popBackStack() }
    ActionEditScreen(
        draft = state,
        tools = tools,
        messages = vm.messages,
        actions = ActionEditActions(
            onName = vm::setName,
            onIcon = vm::setIcon,
            onAdd = vm::canAdd,
            onChoose = vm::choose,
            onStep = { index, step -> vm.setStep(index, step) },
            onWords = vm::setWords,
            onRemove = vm::remove,
            onPutBack = vm::putBack,
            onRemovedGone = vm::forgetRemoved,
            onMove = vm::move,
            onTryStep = { run(vm.stepToTry(it)) },
            onSwitchMode = vm::setSwitchMode,
            onAskFirst = vm::setAskFirst,
            onInQuick = vm::setInQuick,
            onInTile = vm::setInTile,
            onInShortcut = vm::setInShortcut,
            onShowWhen = vm::setShowWhen,
            onGrant = grant,
            preview = vm::preview,
            onTry = { run(vm.state.value.action()) },
            onSave = vm::save,
            onByItself = { nav.navigate(AutomationEditRoute(action = id)) },
            onDelete = vm::delete,
            onClose = { nav.popBackStack() },
            picks = remember(graph) { graph.appPicks() },
        ),
    )
}

/** History: a request runs again, or is fixed, in the assistant over it. */
@Composable
private fun HistoryDestination(graph: AppGraph, trying: AssistantTry, nav: NavController) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val messages = LocalMessages.current
    val vm = viewModel { HistoryViewModel(graph) }
    val state by vm.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    HistoryScreen(
        state = state,
        actions = HistoryActions(
            onRunAgain = { row -> trying.start { runAgain(row.text, row.toolId) } },
            onFix = { row -> trying.start { startTyping(row.text) } },
            onDelete = { row ->
                vm.delete(row.id) { undo ->
                    messages?.show(
                        resources.getString(R.string.history_deleted_said),
                        resources.getString(R.string.action_undo),
                        undo,
                    )
                }
            },
            onExport = { scope.launch { context.startActivity(vm.export()) } },
            onClear = vm::clear,
            onBack = { nav.navigateUp() },
        ),
    )
}

@Composable
private fun HomeDestination(graph: AppGraph, assistant: AssistantController, nav: NavController) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val vm = viewModel { HomeViewModel(graph) }
    val state by vm.state.collectAsStateWithLifecycle()
    val host = rememberAssistantHost(graph, assistant, nav)
    // The suggested actions are the tiles above (docs/design/screens.md §1), so the dock shows no chips of its own;
    // "+" opens the menu of things to create.
    val create = remember { createMenuItems(context) }
    val reminders = rememberUndoableReminders(graph)
    LifecycleResumeEffect(Unit) {
        vm.refreshDevice()
        onPauseOrDispose { }
    }

    HomeScreen(
        state = state,
        assistant = host.state,
        level = host.level,
        createItems = create,
        actions = HomeActions(
            onSettings = { nav.navigate(SettingsRoute) },
            onSkills = { nav.navigate(SkillsRoute) },
            onCalendar = { nav.navigate(CalendarRoute()) },
            onHistory = { nav.navigate(HistoryRoute) },
            onSetDefaultAssistant = { SystemSettings.openDefaultAssistant(context) },
            onWelcome = { nav.navigate(OnboardingRoute) },
            onWelcomeLater = vm::dismissWelcome,
            onWhatsNew = { nav.navigate(ChangelogRoute) },
            onHideWhatsNew = vm::hideWhatsNew,
            onSuggestion = { suggestion ->
                // The same code as the window's chips and the widgets (ADR-0019); a screen opens over the dashboard.
                scope.launch {
                    graph.runAction(assistant, suggestion.action, InputSource.TYPED) { screen ->
                        nav.navigate(graph.routeOf(context, screen))
                    }
                }
            },
            onHideSuggestion = vm::hide,
            onEditSuggestions = { nav.navigate(SuggestionsRoute) },
            onQuick = { action ->
                scope.launch {
                    graph.runAction(assistant, action, InputSource.TYPED) { screen ->
                        nav.navigate(graph.routeOf(context, screen))
                    }
                }
            },
            onSetQuick = vm::setQuick,
            onNewAction = { nav.navigate(ActionEditRoute()) },
            onEditAction = { nav.navigate(ActionEditRoute(it)) },
            onOpenReminders = { nav.navigate(RemindersRoute()) },
            onOpenReminder = { nav.navigate(RemindersRoute(id = it)) },
            onCompleteReminder = { reminders.complete(it.id, it.at) },
            onNewReminder = { nav.navigate(RemindersRoute(create = true)) },
            onOpenLists = { nav.navigate(ListsRoute()) },
            onOpenList = { nav.navigate(ListRoute(it)) },
            onAddToList = { nav.navigate(ListRoute(it, focusAdd = true)) },
            onNewList = { nav.navigate(ListsRoute(create = true)) },
            onOpenNotes = { nav.navigate(NotesRoute) },
            onOpenNote = { nav.navigate(NoteRoute(it)) },
            onNewNote = { nav.navigate(NoteRoute()) },
            onBatteryChip = { SystemSettings.openBattery(context) },
            onZmanim = { nav.navigate(ZmanimRoute()) },
            onStat = { stat ->
                when (stat) {
                    HomeStat.BATTERY -> SystemSettings.openBattery(context)

                    HomeStat.STORAGE -> SystemSettings.openStorage(context)

                    HomeStat.SCREEN_TIME -> SystemSettings.openScreenTime(
                        context,
                        granted = ScreenTime(context) { graph.clock.zone }.granted(),
                    )

                    HomeStat.REMINDERS_TODAY -> nav.navigate(RemindersRoute())

                    HomeStat.LIST_ITEMS -> nav.navigate(ListsRoute())

                    HomeStat.NOTES -> nav.navigate(NotesRoute)

                    HomeStat.MISSED_CALLS -> SystemSettings.openCallLog(context)

                    HomeStat.DAF_YOMI -> assistant.submitText(resources.getString(R.string.stat_daf_yomi_ask))
                }
            },
            onSetStats = vm::setStats,
            onSetOrder = vm::setOrder,
            onShowSection = vm::setShown,
            onAlarms = { SystemSettings.openAlarms(context) },
            onOpenEvent = { event ->
                if (event.own) {
                    nav.navigate(EventRoute(event.id))
                } else {
                    runCatching {
                        context.startActivity(
                            WidgetIntents.openCalendarEvent(context, event.id, event.begin, event.end),
                        )
                    }
                }
            },
            onAsk = { assistant.submitText(it) },
            onOpenAutomations = { nav.navigate(AutomationsRoute) },
            onOpenAutomation = { nav.navigate(AutomationRoute(it)) },
            onToggleAutomation = vm::setAutomationEnabled,
        ),
        onAssistantEvent = host.onEvent,
    )
}

@Composable
private fun RemindersDestination(graph: AppGraph, route: RemindersRoute, nav: NavController) {
    val context = LocalContext.current
    val vm = viewModel { RemindersViewModel(graph) }
    val state by vm.state.collectAsStateWithLifecycle()
    val reminders = rememberUndoableReminders(graph)
    var editing by rememberSaveable { mutableStateOf<ReminderDraft?>(null) }
    var opened by rememberSaveable { mutableStateOf(false) }
    val notifications =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { vm.refreshPermissions() }
    LaunchedEffect(route) {
        if (opened) return@LaunchedEffect
        val now = LocalDateTime.now(graph.clock)
        val date = runCatching { LocalDate.parse(route.date) }.getOrNull()
        when {
            route.create -> editing = if (date == null) ReminderDraft.new(now) else ReminderDraft.on(date, now)
            route.id > 0L -> editing = graph.reminders.get(route.id)?.let { ReminderDraft.of(it, graph.clock.zone) }
        }
        opened = true
    }
    LifecycleResumeEffect(Unit) {
        vm.refreshPermissions()
        onPauseOrDispose { }
    }
    RemindersScreen(
        state = state,
        onToggle = { if (it.done) reminders.reopen(it.id) else reminders.complete(it.id, it.triggerAt) },
        onEdit = { row ->
            editing = ReminderDraft(
                id = row.id,
                text = row.text,
                date = row.at.toLocalDate(),
                time = row.at.toLocalTime(),
                repeat = row.repeat,
                priority = row.priority,
                hebrewRule = row.hebrewRule,
                hebrewDay = row.hebrewDay,
                hebrewMonth = row.hebrewMonth,
                alertStyle = row.alertStyle,
            )
        },
        onDelete = { reminders.delete(it.id) },
        onNew = { editing = ReminderDraft.new(LocalDateTime.now(graph.clock)) },
        onAllowNotifications = {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                SystemSettings.openAppNotifications(context)
            }
        },
        onBack = { nav.navigateUp() },
        onSettings = { nav.openSettings(SettingsTopic.CALENDAR) },
    )
    editing?.let { draft ->
        ReminderEditorDialog(
            initial = draft,
            now = LocalDateTime.now(graph.clock),
            onSave = { saved ->
                vm.save(saved)
                editing = null
            },
            onDismiss = { editing = null },
        )
    }
}

@Composable
private fun CustomizeDestination(graph: AppGraph, nav: NavController) {
    val vm = viewModel { CustomizeViewModel(graph.settings) }
    val appearance by graph.appearance.collectAsStateWithLifecycle()
    val look = appearance.toPreset()
    val dark = when (appearance.darkMode) {
        DarkMode.SYSTEM -> isSystemInDarkTheme()
        DarkMode.LIGHT -> false
        DarkMode.DARK -> true
    }
    val wallpaperColors = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    CustomizeScreen(
        state = CustomizeUiState(
            preset = look.id,
            shapes = look.shapes,
            darkMode = appearance.darkMode,
            dark = dark,
            colorSource = if (wallpaperColors) look.source else ColorSource.SEED,
            seed = look.seed,
            presetSeed = StylePresets.byId(look.id).seed,
            wallpaperColors = wallpaperColors,
            contrast = ContrastLevel.entries.firstOrNull { it.name == appearance.contrast },
            font = look.font,
            density = look.spacing,
            reducedMotion = look.motion == MotionStyle.REDUCED,
            addressForm = appearance.addressForm,
        ),
        actions = CustomizeActions(
            onPreset = vm::setPreset,
            onColorSource = vm::setColorSource,
            onSeed = vm::setSeed,
            onContrast = vm::setContrast,
            onFont = vm::setFont,
            onShapes = vm::setShapes,
            onDensity = vm::setDensity,
            onReducedMotion = vm::setReducedMotion,
            onAddressForm = vm::setAddressForm,
            onDarkMode = vm::setDarkMode,
            onBack = { nav.navigateUp() },
        ),
    )
}

@Composable
private fun OnboardingDestination(graph: AppGraph, nav: NavController) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val customize = viewModel { CustomizeViewModel(graph.settings) }
    val appearance by graph.appearance.collectAsStateWithLifecycle()
    val dark = when (appearance.darkMode) {
        DarkMode.SYSTEM -> isSystemInDarkTheme()
        DarkMode.LIGHT -> false
        DarkMode.DARK -> true
    }
    var step by rememberSaveable { mutableStateOf(OnboardingStep.WELCOME) }
    var grants by remember { mutableStateOf(OnboardingGrants.read(graph)) }
    val refresh = { grants = OnboardingGrants.read(graph) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { refresh() }
    LifecycleResumeEffect(Unit) {
        refresh()
        onPauseOrDispose { }
    }
    fun finish() {
        scope.launch {
            graph.settings.setOnboardingDone(true)
            if (!nav.popBackStack()) nav.navigate(HomeRoute)
        }
    }
    BackHandler { step.previous()?.let { step = it } ?: finish() }
    OnboardingScreen(
        step = step,
        state = grants.toUiState(StylePresets.byName(appearance.presetId).id, dark),
        actions = OnboardingActions(
            onSetDefaultAssistant = { SystemSettings.openDefaultAssistant(context) },
            onGrantMic = { permission.launch(Manifest.permission.RECORD_AUDIO) },
            onGrantNotifications = {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    SystemSettings.openAppNotifications(context)
                }
            },
            onGrantContacts = { permission.launch(Manifest.permission.READ_CONTACTS) },
            onBattery = { SystemSettings.openBatteryOptimization(context) },
            onAppBlocker = { SystemSettings.openAppBlocker(context) },
            onPreset = customize::setPreset,
            onStep = { step = it },
            onFinish = ::finish,
        ),
    )
}

@Composable
private fun SettingsDestination(graph: AppGraph, nav: NavController, initialTopic: SettingsTopic? = null) {
    val context = LocalContext.current
    val vm = viewModel { SettingsViewModel(graph, opened = initialTopic) }
    val settings by vm.state.collectAsStateWithLifecycle()
    val alsoSay by vm.alsoSay.collectAsStateWithLifecycle()
    val state = settings.copy(alsoSay = alsoSay)
    val backup = rememberBackupActions(graph)
    val request = rememberAccessRequest(vm::refresh)
    // Zmanim "לפי המיקום" needs location access: asked when it is chosen, and saved once either kind is granted.
    val activity = LocalActivity.current
    val locationPrompt = remember { AccessPrompt() }
    val locationAccess =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { answers ->
            val next = locationPrompt.onResult(answers.values.any { it }) { permission ->
                activity != null && ActivityCompat.shouldShowRequestPermissionRationale(activity, permission)
            }
            when (next) {
                AccessPrompt.Next.RERUN -> vm.setZmanimCity(ZmanimPlaces.HERE)
                AccessPrompt.Next.SETTINGS -> SystemSettings.openAppDetails(context)
                AccessPrompt.Next.NOTHING -> Unit
            }
        }
    // "חיוג ישיר" needs CALL_PHONE: asked when it is turned on, and saved once it is granted.
    val callPrompt = remember { AccessPrompt() }
    val callAccess =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { answers ->
            val next = callPrompt.onResult(answers.values.any { it }) { permission ->
                activity != null && ActivityCompat.shouldShowRequestPermissionRationale(activity, permission)
            }
            when (next) {
                AccessPrompt.Next.RERUN -> vm.setDirectCalls(true)
                AccessPrompt.Next.SETTINGS -> SystemSettings.openAppDetails(context)
                AccessPrompt.Next.NOTHING -> Unit
            }
        }
    // "מציאת הטלפון" needs to know of a call and who calls: all of it is asked together.
    val findPrompt = remember { AccessPrompt() }
    val findAccess =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            val next = findPrompt.onResult(PhoneCallReceiver.allowed(context)) { permission ->
                activity != null && ActivityCompat.shouldShowRequestPermissionRationale(activity, permission)
            }
            when (next) {
                AccessPrompt.Next.RERUN -> vm.setFindPhone(true)
                AccessPrompt.Next.SETTINGS -> SystemSettings.openAppDetails(context)
                AccessPrompt.Next.NOTHING -> Unit
            }
        }
    LifecycleResumeEffect(Unit) {
        vm.refresh()
        onPauseOrDispose { }
    }
    SettingsScreen(
        state = state,
        actions = SettingsActions(
            backup = backup,
            onAppDetails = { SystemSettings.openAppDetails(context) },
            onAppBlocker = { SystemSettings.openAppBlocker(context) },
            onHideStopWarning = vm::hideStopWarning,
            onSetDefaultAssistant = { SystemSettings.openDefaultAssistant(context) },
            onEngine = vm::setEngine,
            onAutoListen = vm::setAutoListen,
            onVoiceReplies = vm::setVoiceReplies,
            onCheckVoice = vm::checkVoice,
            onSpeakSample = vm::speakSample,
            onSpeechOutput = { SystemSettings.openSpeechOutput(context) },
            onDefaultApp = vm::setDefaultApp,
            onVoiceDevice = vm::setVoiceDevice,
            onGrantBluetooth = { request(Access.BLUETOOTH) },
            onListenAfterQuestion = vm::setListenAfterQuestion,
            onHearing = vm::setHearing,
            onListeningSound = vm::setListeningSound,
            onListeningVibration = vm::setListeningVibration,
            onHeadset = { press -> graph.headsetButton.choose(context, press) },
            onOnboarding = { nav.navigate(OnboardingRoute) },
            onGrantMic = { request(Access.MICROPHONE) },
            onGrantNotifications = { request(Access.NOTIFICATIONS) },
            onOpenZmanim = { nav.navigate(ZmanimRoute()) },
            onOpenCalendar = { nav.navigate(CalendarRoute()) },
            onCalendar = vm::setCalendar,
            onGrantCalendar = { request(Access.CALENDAR) },
            onAlertStyle = vm::setAlertStyle,
            onAllowFullScreen = { SystemSettings.openFullScreenAlerts(context) },
            onOpenPacks = { nav.navigate(PacksRoute) },
            onPrivateWhileLocked = vm::setPrivateWhileLocked,
            onHistory = vm::setHistory,
            onClearHistory = vm::clearHistory,
            onOpenHistory = { nav.navigate(HistoryRoute) },
            onDirectCalls = { on ->
                val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CALL_PHONE) ==
                    PackageManager.PERMISSION_GRANTED
                if (on && !granted) {
                    callPrompt.ask(Manifest.permission.CALL_PHONE) { callAccess.launch(ResultAction.request(it)) }
                } else {
                    vm.setDirectCalls(on)
                }
            },
            onFindPhone = { on ->
                if (on && !PhoneCallReceiver.allowed(context)) {
                    val missing = PhoneCallReceiver.PERMISSIONS.first {
                        ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
                    }
                    findPrompt.ask(missing) { findAccess.launch(PhoneCallReceiver.PERMISSIONS.toTypedArray()) }
                } else {
                    vm.setFindPhone(on)
                }
            },
            places = PlaceActions(
                locate = rememberLocating(graph.location),
                onSave = vm::savePlace,
                onDelete = vm::removePlace,
                onMap = { showOnMap(context, it) },
            ),
            onNotificationAccess = {
                vm.allowNotifications { context.startActivity(AndroidNotifications.accessIntent(context)) }
            },
            onRootActions = vm::setRootActions,
            onTakeSecureSettings = vm::takeSecureSettings,
            onListenInBackground = vm::setListenInBackground,
            onOpenAutomations = { nav.navigate(AutomationsRoute) },
            onPauseAutomations = vm::setAutomationsPaused,
            onPickWiki = rememberWikiPicker(vm::chooseWiki),
            onForgetWiki = vm::forgetWiki,
            onDownloadWiki = { openSite(context, it.url) },
            onUpdates = { nav.navigate(UpdatesRoute()) },
            onChangelog = { nav.navigate(ChangelogRoute) },
            onUnderstanding = { nav.navigate(UnderstandingRoute) },
            onLicenses = { nav.navigate(LicensesRoute) },
            onSource = { openSite(context, UpdateSources.REPOSITORY) },
            onCustomize = { nav.navigate(CustomizeRoute) },
            onDashboard = { nav.navigate(HomeSetupRoute) },
            onIcons = { nav.navigate(PhoneIconsRoute) },
            onZmanimCity = { id ->
                if (id == ZmanimPlaces.HERE && !graph.location.allowed()) {
                    locationPrompt.ask(Manifest.permission.ACCESS_FINE_LOCATION) {
                        locationAccess.launch(ResultAction.request(it))
                    }
                } else {
                    vm.setZmanimCity(id)
                }
            },
            onZmanimByElevation = vm::setZmanimByElevation,
            onZmanimElevation = vm::setZmanimElevation,
            onHomeZmanChip = vm::setHomeZmanChip,
        ),
        onBack = { nav.navigateUp() },
        initialTopic = initialTopic,
    )
}

/** Opens [url] in the browser: the user's choice, and not a request of the app, which stays without a network. */
private fun openSite(context: Context, url: String) {
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri())) }
}

@Composable
private fun ChangelogDestination(graph: AppGraph, nav: NavController) {
    val vm = viewModel { ChangelogViewModel(graph.whatsNew, AndroidInstalledApp(graph.context).versionName) }
    val state by vm.state.collectAsStateWithLifecycle()
    ChangelogScreen(state, onBack = { nav.navigateUp() })
}

@Composable
private fun UnderstandingDestination(graph: AppGraph, nav: NavController) {
    val vm = viewModel {
        UnderstandingViewModel(
            meaning = graph.engine::meaning,
            cases = {
                withContext(Dispatchers.IO) {
                    val text = graph.context.assets.open(CheckCases.ASSET).bufferedReader().use { it.readText() }
                    CheckCases.parse(text)
                }
            },
            toolName = { id ->
                withContext(Dispatchers.IO) {
                    graph.engineFactory.loadRegistry().registry.tool(id)?.tool?.name?.text
                        ?: id
                }
            },
        )
    }
    val state by vm.state.collectAsStateWithLifecycle()
    UnderstandingScreen(
        state = state,
        onText = vm::setText,
        onCheck = vm::check,
        onStop = vm::stop,
        onBack = { nav.navigateUp() },
    )
}

@Composable
private fun LicenseDestination(name: String, nav: NavController) {
    val context = LocalContext.current
    val component = COMPONENTS.flatMap { it.second }.firstOrNull { it.name == name } ?: return
    LicenseScreen(component, onSite = { openSite(context, it) }, onBack = { nav.navigateUp() })
}

@Composable
private fun UpdatesDestination(graph: AppGraph, install: Boolean, nav: NavController) {
    val context = LocalContext.current
    val vm = viewModel { UpdatesViewModel(graph) }
    val state by vm.state.collectAsStateWithLifecycle()
    val review by vm.installer.ui.collectAsStateWithLifecycle()
    var installHandled by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(install) {
        if (install && !installHandled) {
            installHandled = true
            vm.installApp()
        }
    }
    UpdatesScreen(
        state = state,
        actions = UpdatesActions(
            onCheckNow = vm::checkNow,
            onDownload = vm::download,
            onInstall = vm::installApp,
            onNotes = { url -> openSite(context, url) },
            onUpdatePack = vm::updatePack,
            onMode = vm::setMode,
            onChannel = vm::setChannel,
            onWifiOnly = vm::setWifiOnly,
            onSource = vm::setSource,
        ),
        onBack = { nav.navigateUp() },
    )
    review?.let { PackImportSheet(it, onInstall = vm.installer::install, onDismiss = vm.installer::dismiss) }
}

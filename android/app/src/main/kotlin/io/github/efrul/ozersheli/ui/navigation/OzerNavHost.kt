package io.github.efrul.ozersheli.ui.navigation

import android.Manifest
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavBackStackEntry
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
import io.github.efrul.ozersheli.assist.AccessPrompt
import io.github.efrul.ozersheli.assist.AssistantController
import io.github.efrul.ozersheli.assist.AssistantEvent
import io.github.efrul.ozersheli.assist.AssistantPhase
import io.github.efrul.ozersheli.assist.ChipKeys
import io.github.efrul.ozersheli.assist.ResultAction
import io.github.efrul.ozersheli.assist.autoCloseMillis
import io.github.efrul.ozersheli.assist.createMenuItems
import io.github.efrul.ozersheli.assist.runChipAction
import io.github.efrul.ozersheli.assist.speechInput
import io.github.efrul.ozersheli.builtins.ZmanimPlaces
import io.github.efrul.ozersheli.data.prefs.AppearanceSettings
import io.github.efrul.ozersheli.data.prefs.DarkMode
import io.github.efrul.ozersheli.data.prefs.HomeLayout
import io.github.efrul.ozersheli.data.prefs.HomeStat
import io.github.efrul.ozersheli.designsystem.component.CommandBarState
import io.github.efrul.ozersheli.designsystem.theme.ColorSource
import io.github.efrul.ozersheli.designsystem.theme.ContrastLevel
import io.github.efrul.ozersheli.designsystem.theme.MotionStyle
import io.github.efrul.ozersheli.designsystem.theme.StylePresets
import io.github.efrul.ozersheli.engine.InputSource
import io.github.efrul.ozersheli.platform.AndroidNotifications
import io.github.efrul.ozersheli.platform.ScreenTime
import io.github.efrul.ozersheli.platform.SystemSettings
import io.github.efrul.ozersheli.stt.SpeechError
import io.github.efrul.ozersheli.ui.actions.ActionEditActions
import io.github.efrul.ozersheli.ui.actions.ActionEditScreen
import io.github.efrul.ozersheli.ui.actions.ActionEditViewModel
import io.github.efrul.ozersheli.ui.automations.AutomationActions
import io.github.efrul.ozersheli.ui.automations.AutomationEditActions
import io.github.efrul.ozersheli.ui.automations.AutomationEditScreen
import io.github.efrul.ozersheli.ui.automations.AutomationEditViewModel
import io.github.efrul.ozersheli.ui.automations.AutomationRunsScreen
import io.github.efrul.ozersheli.ui.automations.AutomationScreen
import io.github.efrul.ozersheli.ui.automations.AutomationViewModel
import io.github.efrul.ozersheli.ui.automations.AutomationsActions
import io.github.efrul.ozersheli.ui.automations.AutomationsScreen
import io.github.efrul.ozersheli.ui.automations.AutomationsViewModel
import io.github.efrul.ozersheli.ui.calendar.CalendarDestination
import io.github.efrul.ozersheli.ui.calendar.EventDestination
import io.github.efrul.ozersheli.ui.customize.CustomizeActions
import io.github.efrul.ozersheli.ui.customize.CustomizeScreen
import io.github.efrul.ozersheli.ui.customize.CustomizeUiState
import io.github.efrul.ozersheli.ui.customize.CustomizeViewModel
import io.github.efrul.ozersheli.ui.history.HistoryActions
import io.github.efrul.ozersheli.ui.history.HistoryScreen
import io.github.efrul.ozersheli.ui.history.HistoryViewModel
import io.github.efrul.ozersheli.ui.home.HomeActions
import io.github.efrul.ozersheli.ui.home.HomeScreen
import io.github.efrul.ozersheli.ui.home.HomeViewModel
import io.github.efrul.ozersheli.ui.lists.ListAddController
import io.github.efrul.ozersheli.ui.lists.ListAddEvent
import io.github.efrul.ozersheli.ui.lists.ListDetailScreen
import io.github.efrul.ozersheli.ui.lists.ListDetailViewModel
import io.github.efrul.ozersheli.ui.lists.ListsScreen
import io.github.efrul.ozersheli.ui.lists.ListsViewModel
import io.github.efrul.ozersheli.ui.notes.NoteEditorDestination
import io.github.efrul.ozersheli.ui.notes.NotesScreen
import io.github.efrul.ozersheli.ui.notes.NotesViewModel
import io.github.efrul.ozersheli.ui.notes.VoiceSearch
import io.github.efrul.ozersheli.ui.onboarding.OnboardingActions
import io.github.efrul.ozersheli.ui.onboarding.OnboardingGrants
import io.github.efrul.ozersheli.ui.onboarding.OnboardingScreen
import io.github.efrul.ozersheli.ui.onboarding.OnboardingStep
import io.github.efrul.ozersheli.ui.reminders.ReminderDraft
import io.github.efrul.ozersheli.ui.reminders.ReminderEditorDialog
import io.github.efrul.ozersheli.ui.reminders.RemindersScreen
import io.github.efrul.ozersheli.ui.reminders.RemindersViewModel
import io.github.efrul.ozersheli.ui.settings.PackImportDialog
import io.github.efrul.ozersheli.ui.settings.SettingsActions
import io.github.efrul.ozersheli.ui.settings.SettingsScreen
import io.github.efrul.ozersheli.ui.settings.SettingsTopic
import io.github.efrul.ozersheli.ui.settings.SettingsTopicRoute
import io.github.efrul.ozersheli.ui.settings.SettingsViewModel
import io.github.efrul.ozersheli.ui.skills.SkillsRoute
import io.github.efrul.ozersheli.ui.skills.skillsScreens
import io.github.efrul.ozersheli.ui.stopwatch.StopwatchDestination
import io.github.efrul.ozersheli.ui.toPreset
import io.github.efrul.ozersheli.ui.updates.UpdatesActions
import io.github.efrul.ozersheli.ui.updates.UpdatesScreen
import io.github.efrul.ozersheli.ui.updates.UpdatesViewModel
import io.github.efrul.ozersheli.ui.zmanim.ZmanimDestination
import io.github.efrul.ozersheli.widgets.WidgetIntents
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDateTime

/**
 * The app's screens. [deepLink] (a route object) is opened on top of the dashboard, then [onDeepLinkHandled]. Whether
 * the app starts on it or is already open, it is there at once, with no transition from the dashboard, and "back" leads
 * to the dashboard. [pendingImport], a file opened with the app or shared to it, goes to the import review in settings.
 */
@Composable
fun OzerNavHost(
    graph: AppGraph,
    assistant: AssistantController,
    deepLink: Any?,
    onDeepLinkHandled: () -> Unit,
    pendingImport: Uri? = null,
    onImportHandled: () -> Unit = {},
) {
    val nav = rememberNavController()
    // The graph is built once, so its screens read here what may change later.
    val currentImport by rememberUpdatedState(pendingImport)
    val currentOnImportHandled by rememberUpdatedState(onImportHandled)
    val screens: NavGraphBuilder.() -> Unit = {
        composable<HomeRoute> { HomeDestination(graph, assistant, nav) }
        composable<NotesRoute> {
            val vm = viewModel { NotesViewModel(graph) }
            val state by vm.state.collectAsStateWithLifecycle()
            val context = LocalContext.current
            val voice = remember { VoiceSearch(graph.speechInput(context), onText = vm::setQuery) }
            DisposableEffect(voice) { onDispose { voice.release() } }
            val mic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
                if (granted) voice.listen() else voice.denied()
            }
            NotesScreen(
                state = state,
                onQueryChange = vm::setQuery,
                onOpen = { nav.navigate(NoteRoute(it.id)) },
                onNew = { nav.navigate(NoteRoute()) },
                onBack = { nav.navigateUp() },
                onFilter = vm::setFilter,
                onToggleLayout = { vm.setAsList(!state.asList) },
                listening = voice.listening,
                onMic = {
                    val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                        PackageManager.PERMISSION_GRANTED
                    if (voice.listening || granted) voice.toggle() else mic.launch(Manifest.permission.RECORD_AUDIO)
                },
                voiceError = voice.error,
                onVoiceErrorShown = voice::errorShown,
            )
        }
        composable<NoteRoute> { entry ->
            NoteEditorDestination(graph, entry.toRoute<NoteRoute>().id, onBack = { nav.navigateUp() })
        }
        composable<RemindersRoute> { entry -> RemindersDestination(graph, entry.toRoute<RemindersRoute>().create, nav) }
        composable<ListsRoute> { entry ->
            val vm = viewModel { ListsViewModel(graph) }
            val state by vm.state.collectAsStateWithLifecycle()
            ListsScreen(
                state = state,
                onOpen = { nav.navigate(ListRoute(it)) },
                onAdd = { nav.navigate(ListRoute(it, focusAdd = true)) },
                onCreate = { name -> vm.create(name) { id -> nav.navigate(ListRoute(id, focusAdd = true)) } },
                onBack = { nav.navigateUp() },
                startCreating = entry.toRoute<ListsRoute>().create,
            )
        }
        composable<ListRoute> { entry ->
            val route = entry.toRoute<ListRoute>()
            val vm = viewModel { ListDetailViewModel(graph, route.id) }
            val state by vm.state.collectAsStateWithLifecycle()
            val context = LocalContext.current
            val add = remember {
                ListAddController(
                    speech = graph.speechInput(context),
                    onTyped = vm::add,
                    onSpoken = vm::addSpoken,
                    focus = route.focusAdd,
                )
            }
            DisposableEffect(add) { onDispose { add.release() } }
            val mic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
                if (granted) add.listen() else add.micDenied()
            }
            ListDetailScreen(
                state = state,
                add = add.ui,
                onAddEvent = { event ->
                    val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                        PackageManager.PERMISSION_GRANTED
                    if (event == ListAddEvent.Mic && add.ui.bar != CommandBarState.LISTENING && !granted) {
                        mic.launch(Manifest.permission.RECORD_AUDIO)
                    } else {
                        add.on(event)
                    }
                },
                level = { add.level },
                onToggle = vm::toggle,
                onRemove = vm::remove,
                onRestore = vm::restore,
                onReorder = vm::reorder,
                onClearDone = vm::clearDone,
                onRename = vm::rename,
                onPin = vm::setPinned,
                onDelete = { vm.delete { nav.navigateUp() } },
                onBack = { nav.navigateUp() },
            )
        }
        composable<CustomizeRoute> { CustomizeDestination(graph, nav) }
        composable<OnboardingRoute> { OnboardingDestination(graph, nav) }
        composable<SettingsRoute> { entry ->
            SettingsDestination(graph, nav, entry, currentImport, currentOnImportHandled)
        }
        composable<SettingsTopicRoute> { entry ->
            val topic = SettingsTopic.entries.firstOrNull { it.name == entry.toRoute<SettingsTopicRoute>().topic }
            SettingsDestination(graph, nav, entry, currentImport, currentOnImportHandled, initialTopic = topic)
        }
        composable<UpdatesRoute> { entry -> UpdatesDestination(graph, entry.toRoute<UpdatesRoute>().install, nav) }
        composable<HistoryRoute> { HistoryDestination(graph, assistant, nav) }
        composable<AutomationsRoute> { AutomationsDestination(graph, nav) }
        composable<AutomationEditRoute> { entry ->
            AutomationEditDestination(graph, entry.toRoute<AutomationEditRoute>().idea, nav)
        }
        composable<AutomationRoute> { entry -> AutomationDestination(graph, entry.toRoute<AutomationRoute>().id, nav) }
        composable<AutomationRunsRoute> { AutomationRunsDestination(graph, nav) }
        composable<ActionEditRoute> { entry ->
            val route = entry.toRoute<ActionEditRoute>()
            ActionEditDestination(graph, route.id, route.said, nav)
        }
        composable<StopwatchRoute> { entry ->
            StopwatchDestination(graph, entry.toRoute<StopwatchRoute>().tab, onBack = { nav.navigateUp() })
        }
        composable<ZmanimRoute> {
            ZmanimDestination(graph, onBack = { nav.navigateUp() }, onPlace = { nav.navigate(SettingsRoute) })
        }
        composable<CalendarRoute> { entry ->
            CalendarDestination(
                graph,
                onBack = { nav.navigateUp() },
                onAdd = { nav.navigate(EventRoute(date = it.toString())) },
                onEdit = { nav.navigate(EventRoute(id = it)) },
                onReminders = { nav.navigate(RemindersRoute()) },
                start = entry.toRoute<CalendarRoute>().date.takeIf { it.isNotEmpty() }?.let(java.time.LocalDate::parse),
            )
        }
        composable<EventRoute> { entry ->
            val route = entry.toRoute<EventRoute>()
            val date = route.date.takeIf { it.isNotEmpty() }?.let(java.time.LocalDate::parse)
            EventDestination(graph, route.id, date, onClose = { nav.navigateUp() })
        }
        skillsScreens(graph, assistant, nav)
    }
    // When a shortcut, a widget or a notification starts the app, its screen goes over the dashboard before anything is
    // drawn. NavHost sets the controller up in the same way, but only then could the screen be opened, from a dashboard
    // that is already shown.
    val viewModels = checkNotNull(LocalViewModelStoreOwner.current) { "OzerNavHost needs an activity" }.viewModelStore
    var startedOnLink by remember(nav) {
        nav.setViewModelStore(viewModels)
        nav.graph = nav.createGraph(startDestination = HomeRoute, builder = screens)
        if (deepLink != null) nav.openOverDashboard(deepLink)
        mutableStateOf(deepLink != null)
    }
    // The entry of the last screen asked for while the app was open: it takes the place of the one shown at once.
    var fromOutside by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(deepLink) {
        val route = deepLink ?: return@LaunchedEffect
        if (startedOnLink) {
            startedOnLink = false
        } else {
            nav.openOverDashboard(route)
            fromOutside = nav.currentBackStackEntry?.id
        }
        onDeepLinkHandled()
    }
    NavHost(
        navController = nav,
        graph = nav.graph,
        enterTransition = { if (targetState.id == fromOutside) EnterTransition.None else screenFadeIn },
        exitTransition = { if (targetState.id == fromOutside) ExitTransition.None else screenFadeOut },
        popEnterTransition = { screenFadeIn },
        popExitTransition = { screenFadeOut },
    )
}

/**
 * Opens [route] with only the dashboard under it, where "back" leads. Settings that are already open stay: they take
 * the file to import, and it would be lost if new ones opened in their place.
 */
private fun NavController.openOverDashboard(route: Any) {
    if (route == SettingsRoute && currentDestination?.hasRoute<SettingsRoute>() == true) return
    navigate(route) {
        popUpTo<HomeRoute>()
        launchSingleTop = true
    }
}

/** One screen fades into another, as NavHost does by default. */
private val screenFadeIn = fadeIn(tween(700))
private val screenFadeOut = fadeOut(tween(700))

/** The automations: "אוטומציה חדשה" goes back to the dashboard and starts one in the command bar ("כש…"). */
@Composable
private fun AutomationsDestination(graph: AppGraph, nav: NavController) {
    val vm = viewModel { AutomationsViewModel(graph) }
    val state by vm.state.collectAsStateWithLifecycle()
    AutomationsScreen(
        state = state,
        actions = AutomationsActions(
            onOpen = { card -> nav.navigate(AutomationRoute(card.id)) },
            onToggle = { card, on -> vm.setEnabled(card.id, on) },
            onPause = vm::setPaused,
            onRuns = { nav.navigate(AutomationRunsRoute) },
            onNew = { nav.navigate(AutomationEditRoute()) },
            onIdea = { nav.navigate(AutomationEditRoute(idea = it)) },
            onBack = { nav.navigateUp() },
        ),
    )
}

/** The manual automation editor (U18); saving goes back to the automations. */
@Composable
private fun AutomationEditDestination(graph: AppGraph, idea: String?, nav: NavController) {
    val vm = viewModel(key = "automation-edit-${idea.orEmpty()}") { AutomationEditViewModel(graph, idea) }
    val state by vm.state.collectAsStateWithLifecycle()
    LaunchedEffect(state.done) { if (state.done) nav.popBackStack() }
    val on = stringResource(R.string.action_edit_switch_on)
    val off = stringResource(R.string.action_edit_switch_off)
    val notUnderstood = stringResource(R.string.automation_edit_not_a_step)
    val failed = stringResource(R.string.automation_edit_failed)
    AutomationEditScreen(
        draft = state,
        actions = AutomationEditActions(
            onChooseTrigger = vm::chooseTrigger,
            onValue = vm::setValue,
            onAddSwitch = { id, turnOn -> vm.addSwitch(id, turnOn, if (turnOn) on else off) },
            onAddRequest = { vm.addRequest(it, notUnderstood) },
            onRemoveStep = vm::removeStep,
            onAddCondition = vm::addCondition,
            onConditionValue = vm::setConditionValue,
            onRemoveCondition = vm::removeCondition,
            onTryStep = vm::tryStep,
            onTried = vm::clearTried,
            onEnd = vm::setOnEnd,
            onSave = { vm.save(failed) },
            onClose = { nav.navigateUp() },
        ),
    )
}

/** One automation; deleting it goes back. */
@Composable
private fun ActionEditDestination(graph: AppGraph, id: String?, said: String?, nav: NavController) {
    val vm = viewModel(key = "action-${id ?: "new"}-${said.orEmpty()}") { ActionEditViewModel(graph, id, said) }
    val state by vm.state.collectAsStateWithLifecycle()
    LaunchedEffect(state.done) { if (state.done) nav.popBackStack() }
    ActionEditScreen(
        draft = state,
        actions = ActionEditActions(
            onName = vm::setName,
            onChoose = vm::choose,
            onRequest = vm::setRequest,
            onSwitchMode = vm::setSwitchMode,
            onInQuick = vm::setInQuick,
            onInTile = vm::setInTile,
            onInShortcut = vm::setInShortcut,
            onShowWhen = vm::setShowWhen,
            onTry = vm::tryIt,
            onTried = vm::clearTried,
            onSave = vm::save,
            onDelete = vm::delete,
            onClose = { nav.popBackStack() },
        ),
    )
}

@Composable
private fun AutomationDestination(graph: AppGraph, id: String, nav: NavController) {
    val vm = viewModel(key = "automation-$id") { AutomationViewModel(graph, id) }
    val state by vm.state.collectAsStateWithLifecycle()
    AutomationScreen(
        state = state,
        actions = AutomationActions(
            onEnabled = vm::setEnabled,
            onRename = vm::rename,
            onRunNow = vm::runNow,
            onDelete = {
                vm.delete()
                nav.navigateUp()
            },
            onPin = vm::pin,
            onBack = { nav.navigateUp() },
        ),
        messages = vm.messages,
    )
}

/** The log of every automation's latest runs. */
@Composable
private fun AutomationRunsDestination(graph: AppGraph, nav: NavController) {
    val vm = viewModel { AutomationsViewModel(graph) }
    val state by vm.runs.collectAsStateWithLifecycle()
    AutomationRunsScreen(state = state, onBack = { nav.navigateUp() })
}

/** History: a request runs again, or is fixed, in the assistant on the dashboard. */
@Composable
private fun HistoryDestination(graph: AppGraph, assistant: AssistantController, nav: NavController) {
    val context = LocalContext.current
    val vm = viewModel { HistoryViewModel(graph) }
    val state by vm.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    fun backHome(then: () -> Unit) {
        nav.popBackStack(HomeRoute, inclusive = false)
        then()
    }
    HistoryScreen(
        state = state,
        actions = HistoryActions(
            onRunAgain = { row -> backHome { assistant.runAgain(row.text, row.toolId) } },
            onFix = { row -> backHome { assistant.startTyping(row.text) } },
            onDelete = { row -> vm.delete(row.id) },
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
    val assistantState by assistant.state.collectAsStateWithLifecycle()
    val level by assistant.level.collectAsStateWithLifecycle()
    // The suggested actions are the tiles above (docs/design/screens.md §1), so the dock shows no chips of its own;
    // "+" opens the menu of things to create.
    val create = remember { createMenuItems(context) }
    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) assistant.startListening() else assistant.showSpeechError(SpeechError.PERMISSION)
    }
    // A card's access button: once the permission is granted, the request that needed it runs again.
    val activity = LocalActivity.current
    val accessPrompt = remember { AccessPrompt() }
    val access = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { answers ->
        // Location asks for precise and approximate together; either one is enough.
        val granted = answers.values.any { it }
        val next = accessPrompt.onResult(granted) { permission ->
            activity != null && ActivityCompat.shouldShowRequestPermissionRationale(activity, permission)
        }
        when (next) {
            AccessPrompt.Next.RERUN -> assistant.rerun()
            AccessPrompt.Next.SETTINGS -> SystemSettings.openAppDetails(context)
            AccessPrompt.Next.NOTHING -> Unit
        }
    }
    fun hasMic() = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
        PackageManager.PERMISSION_GRANTED

    LifecycleResumeEffect(Unit) {
        vm.refreshDevice()
        // Behind another screen or app the card cannot be seen, and the microphone does not open for it.
        assistant.inSight = true
        onPauseOrDispose { assistant.inSight = false }
    }
    LaunchedEffect(assistantState.result) {
        val result = assistantState.result
        if (result?.autoClose == true) {
            delay(autoCloseMillis(context, result))
            assistant.reset()
        }
    }
    BackHandler(enabled = assistantState.phase != AssistantPhase.IDLE || assistantState.createOpen) {
        assistant.reset()
    }

    fun openResult(toolId: String?) {
        when (toolId?.substringBefore('.')) {
            "notes" -> nav.navigate(NotesRoute)
            "reminders", "reminder" -> nav.navigate(RemindersRoute())
            "lists", "list" -> nav.navigate(ListsRoute())
        }
        assistant.reset()
    }

    HomeScreen(
        state = state,
        assistant = assistantState,
        level = { level },
        createItems = create,
        actions = HomeActions(
            onSettings = { nav.navigate(SettingsRoute) },
            onCustomize = { nav.navigate(CustomizeRoute) },
            onHistory = { nav.navigate(HistoryRoute) },
            onSetDefaultAssistant = { SystemSettings.openDefaultAssistant(context) },
            onWelcome = { nav.navigate(OnboardingRoute) },
            onWelcomeLater = vm::dismissWelcome,
            onSuggestion = { suggestion ->
                // The same code as the window's chips and the widgets (ADR-0019); a screen opens over the dashboard.
                scope.launch {
                    graph.runAction(assistant, suggestion.action, InputSource.TYPED) { screen ->
                        nav.navigate(graph.routeOf(context, screen))
                    }
                }
            },
            onHideSuggestion = vm::hide,
            onUnhideSuggestion = vm::unhide,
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
            onCompleteReminder = vm::completeReminder,
            onNewReminder = { nav.navigate(RemindersRoute(create = true)) },
            onOpenLists = { nav.navigate(ListsRoute()) },
            onOpenList = { nav.navigate(ListRoute(it)) },
            onAddToList = { nav.navigate(ListRoute(it, focusAdd = true)) },
            onNewList = { nav.navigate(ListsRoute(create = true)) },
            onOpenNotes = { nav.navigate(NotesRoute) },
            onOpenNote = { nav.navigate(NoteRoute(it)) },
            onNewNote = { nav.navigate(NoteRoute()) },
            onBatteryChip = { SystemSettings.openBattery(context) },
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
            onAlarms = { SystemSettings.openAlarms(context) },
            onOpenEvent = { event ->
                runCatching {
                    context.startActivity(WidgetIntents.openCalendarEvent(context, event.id, event.begin, event.end))
                }
            },
            onAsk = { assistant.submitText(it) },
            onOpenAutomations = { nav.navigate(AutomationsRoute) },
            onOpenAutomation = { nav.navigate(AutomationRoute(it)) },
            onToggleAutomation = vm::setAutomationEnabled,
        ),
        onAssistantEvent = { event ->
            when (event) {
                is AssistantEvent.TextChange -> assistant.onTextChange(event.text)

                AssistantEvent.Submit -> assistant.submitTyped()

                AssistantEvent.FieldClick -> assistant.startTyping()

                AssistantEvent.Plus -> assistant.onPlus()

                AssistantEvent.Mic -> if (assistantState.phase == AssistantPhase.LISTENING || hasMic()) {
                    assistant.onMic()
                } else {
                    micPermission.launch(Manifest.permission.RECORD_AUDIO)
                }

                is AssistantEvent.Chip -> when {
                    event.chip.key == ChipKeys.NEW_LIST -> {
                        assistant.reset()
                        nav.navigate(ListsRoute(create = true))
                    }

                    event.chip.key.startsWith(ChipKeys.ACTION) -> scope.launch {
                        graph.runChipAction(assistant, context, event.chip)
                    }

                    else -> assistant.onChip(event.chip)
                }

                is AssistantEvent.Option -> assistant.onOption(event.option)

                is AssistantEvent.Action -> if (!assistant.onAction(event.action)) {
                    when (event.action) {
                        ResultAction.OPEN -> openResult(assistantState.result?.toolId)

                        ResultAction.SPEECH_SETTINGS -> {
                            assistant.reset()
                            nav.navigate(SettingsRoute)
                        }

                        ResultAction.GRANT_MIC -> micPermission.launch(Manifest.permission.RECORD_AUDIO)

                        ResultAction.NOTIFICATION_ACCESS -> {
                            assistant.reset()
                            context.startActivity(AndroidNotifications.accessIntent(context))
                        }

                        else -> event.action.permission?.let { p ->
                            accessPrompt.ask(p) { access.launch(ResultAction.request(it)) }
                        }
                    }
                }

                AssistantEvent.Reading -> assistant.keepOpen()

                AssistantEvent.Dismiss -> assistant.reset()

                // The dashboard is the app: nothing to open.
                AssistantEvent.OpenApp -> Unit
            }
        },
    )
}

@Composable
private fun RemindersDestination(graph: AppGraph, create: Boolean, nav: NavController) {
    val context = LocalContext.current
    val vm = viewModel { RemindersViewModel(graph) }
    val state by vm.state.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<ReminderDraft?>(null) }
    var createHandled by rememberSaveable { mutableStateOf(false) }
    val notifications =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { vm.refreshPermissions() }
    LaunchedEffect(create) {
        if (create && !createHandled) {
            createHandled = true
            editing = ReminderDraft.new(LocalDateTime.now(graph.clock))
        }
    }
    LifecycleResumeEffect(Unit) {
        vm.refreshPermissions()
        onPauseOrDispose { }
    }
    RemindersScreen(
        state = state,
        onTab = vm::selectTab,
        onToggle = vm::toggleDone,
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
            )
        },
        onDelete = { vm.delete(it.id) },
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
    val appearance by graph.settings.appearance.collectAsStateWithLifecycle(AppearanceSettings())
    val homeLayout by graph.settings.homeLayout.collectAsStateWithLifecycle(HomeLayout())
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
            homeLayout = homeLayout,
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
            onHomeOrder = vm::setHomeOrder,
            onHomeSectionShown = vm::setHomeSectionShown,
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
    val appearance by graph.settings.appearance.collectAsStateWithLifecycle(AppearanceSettings())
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
            onPreset = customize::setPreset,
            onStep = { step = it },
            onFinish = ::finish,
        ),
    )
}

@Composable
private fun SettingsDestination(
    graph: AppGraph,
    nav: NavController,
    entry: NavBackStackEntry,
    pendingImport: Uri?,
    onImportHandled: () -> Unit,
    initialTopic: SettingsTopic? = null,
) {
    val context = LocalContext.current
    val vm = viewModel { SettingsViewModel(graph) }
    val settings by vm.state.collectAsStateWithLifecycle()
    val alsoSay by vm.alsoSay.collectAsStateWithLifecycle()
    val state = settings.copy(alsoSay = alsoSay)
    val packImport by vm.packImport.collectAsStateWithLifecycle()
    LaunchedEffect(pendingImport) {
        val uri = pendingImport ?: return@LaunchedEffect
        // Settings that are fading out leave the file to the ones that open for it.
        if (entry.id != nav.currentBackStackEntry?.id) return@LaunchedEffect
        vm.importPack(uri)
        onImportHandled()
    }
    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { vm.refresh() }
    val bluetoothPermission =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { vm.refresh() }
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
    // Content is told apart by its bytes (zip, JSON or YAML), so the picker shows every file.
    val picker =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(vm::importPack) }
    LifecycleResumeEffect(Unit) {
        vm.refresh()
        onPauseOrDispose { }
    }
    SettingsScreen(
        state = state,
        actions = SettingsActions(
            onAppDetails = { SystemSettings.openAppDetails(context) },
            onSetDefaultAssistant = { SystemSettings.openDefaultAssistant(context) },
            onEngine = vm::setEngine,
            onAutoListen = vm::setAutoListen,
            onVoiceReplies = vm::setVoiceReplies,
            onDefaultApp = vm::setDefaultApp,
            onVoiceDevice = vm::setVoiceDevice,
            onGrantBluetooth = { bluetoothPermission.launch(Manifest.permission.BLUETOOTH_CONNECT) },
            onListenAfterQuestion = vm::setListenAfterQuestion,
            onListeningSound = vm::setListeningSound,
            onListeningVibration = vm::setListeningVibration,
            onHeadset = { press -> graph.headsetButton.choose(context, press) },
            onOnboarding = { nav.navigate(OnboardingRoute) },
            onGrantMic = { micPermission.launch(Manifest.permission.RECORD_AUDIO) },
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
            onPlaceAddress = vm::setPlaceAddress,
            onNotificationAccess = {
                if (!vm.allowNotificationsDirectly()) context.startActivity(AndroidNotifications.accessIntent(context))
            },
            onRootActions = vm::setRootActions,
            onListenInBackground = vm::setListenInBackground,
            onOpenAutomations = { nav.navigate(AutomationsRoute) },
            onPauseAutomations = vm::setAutomationsPaused,
            onUpdates = { nav.navigate(UpdatesRoute()) },
            onCustomize = { nav.navigate(CustomizeRoute) },
            onOpenSkills = { nav.navigate(SkillsRoute) },
            onImportPack = { picker.launch(arrayOf("*/*")) },
            onRemovePack = vm::removePack,
            onRollbackPack = vm::rollbackPack,
            onInstallPack = vm::installPack,
            onDismissImport = vm::dismissImport,
            onZmanimCity = { id ->
                if (id == ZmanimPlaces.HERE && !graph.location.allowed()) {
                    locationPrompt.ask(Manifest.permission.ACCESS_FINE_LOCATION) {
                        locationAccess.launch(ResultAction.request(it))
                    }
                } else {
                    vm.setZmanimCity(id)
                }
            },
            onHomeZmanChip = vm::setHomeZmanChip,
        ),
        onBack = { nav.navigateUp() },
        packImport = packImport,
        initialTopic = initialTopic,
    )
}

@Composable
private fun UpdatesDestination(graph: AppGraph, install: Boolean, nav: NavController) {
    val context = LocalContext.current
    val vm = viewModel { UpdatesViewModel(graph) }
    val state by vm.state.collectAsStateWithLifecycle()
    val review by vm.review.collectAsStateWithLifecycle()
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
            // The release notes open in the browser: the user's choice, not a request of the app.
            onNotes = { url -> runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri())) } },
            onUpdatePack = vm::updatePack,
            onMode = vm::setMode,
            onChannel = vm::setChannel,
            onWifiOnly = vm::setWifiOnly,
            onSource = vm::setSource,
        ),
        onBack = { nav.navigateUp() },
    )
    review?.let { PackImportDialog(it, onInstall = vm::installReviewed, onDismiss = vm::dismissReview) }
}

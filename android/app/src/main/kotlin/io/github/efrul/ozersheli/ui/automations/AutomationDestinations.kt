package io.github.efrul.ozersheli.ui.automations

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import androidx.navigation.NavDestination.Companion.hasRoute
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.platform.Access
import io.github.efrul.ozersheli.ui.common.AddBarEvent
import io.github.efrul.ozersheli.ui.common.AddBarHost
import io.github.efrul.ozersheli.ui.common.rememberAccessRequest
import io.github.efrul.ozersheli.ui.common.rememberAddBar
import io.github.efrul.ozersheli.ui.navigation.AssistantTry
import io.github.efrul.ozersheli.ui.navigation.AutomationEditRoute
import io.github.efrul.ozersheli.ui.navigation.AutomationRoute
import io.github.efrul.ozersheli.ui.navigation.AutomationsRoute
import io.github.efrul.ozersheli.ui.places.PlaceActions
import io.github.efrul.ozersheli.ui.places.rememberLocating
import io.github.efrul.ozersheli.ui.places.showOnMap
import kotlinx.coroutines.launch

/** The automations; a new one in words opens on its page, to be seen before it is saved. */
@Composable
fun AutomationsDestination(graph: AppGraph, nav: NavController) {
    val vm = viewModel { AutomationsViewModel(graph) }
    val state by vm.state.collectAsStateWithLifecycle()
    val extras by vm.extras.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val unclear = stringResource(R.string.automations_not_understood)
    var host: AddBarHost? = null
    val add = rememberAddBar(
        graph,
        onTyped = { text ->
            scope.launch {
                val page = vm.pageFor(text)
                if (page != null) {
                    nav.navigate(page)
                } else {
                    // What was written stays, to be fixed.
                    host?.controller?.on(AddBarEvent.TextChange(text))
                    vm.say(unclear)
                }
            }
        },
    ).also { host = it }
    LifecycleResumeEffect(vm) {
        vm.refresh()
        onPauseOrDispose {}
    }
    // What the page of an automation has to say after it closed ("שמרתי. תרוץ מחר ב-07:00.").
    val handle = remember(nav) { nav.currentBackStackEntry }?.savedStateHandle
    LaunchedEffect(handle) {
        handle?.getStateFlow<String?>(MESSAGE, null)?.collect { message ->
            if (message != null) {
                handle[MESSAGE] = null
                vm.say(message)
            }
        }
    }
    AutomationsScreen(
        state = state,
        extras = extras,
        actions = remember(vm, nav) {
            AutomationsActions(
                onOpen = { card -> nav.navigate(AutomationRoute(card.id)) },
                onToggle = { card, on -> vm.setEnabled(card.id, on) },
                onPause = vm::setPaused,
                onListen = vm::setListenInBackground,
                onNew = { nav.navigate(AutomationEditRoute()) },
                onNewCommand = { nav.navigate(AutomationEditRoute(command = "")) },
                onIdea = { nav.navigate(AutomationEditRoute(idea = it)) },
                onMessageShown = vm::messageShown,
                onBack = { nav.navigateUp() },
            )
        },
        add = add.controller.ui,
        onAddEvent = add.onEvent,
        level = { add.controller.level },
    )
}

/** The page of automation [id], or of a [new] one; a step is tried in the assistant over it. */
@Composable
fun AutomationPageDestination(
    graph: AppGraph,
    trying: AssistantTry,
    nav: NavController,
    id: String? = null,
    new: AutomationEditRoute = AutomationEditRoute(),
) {
    val vm =
        viewModel(key = "automation-$id-$new") {
            AutomationPageViewModel(graph, id, new.idea, new.command, new.action, new.waiting)
        }
    val state by vm.state.collectAsStateWithLifecycle()
    val grant = rememberAccessRequest(onAnswer = vm::refresh)
    val context = LocalContext.current
    val locate = rememberLocating(graph.location)
    LifecycleResumeEffect(vm) {
        vm.refresh()
        onPauseOrDispose {}
    }
    LaunchedEffect(vm) { vm.done.collect { message -> nav.leaveAutomation(message, new = id == null) } }
    AutomationScreen(
        state = state,
        name = vm.name,
        ways = vm.ways.orEmpty(),
        actions = remember(vm, nav, grant, locate) {
            AutomationActions(
                onBack = { nav.navigateUp() },
                onName = vm::rename,
                onEnabled = vm::setEnabled,
                onWay = vm::setWay,
                onTrigger = vm::setTrigger,
                onCondition = vm::setCondition,
                onRemoveCondition = vm::removeCondition,
                onStep = { index, step -> vm.setStep(index, step) },
                onWords = vm::setWords,
                onMine = vm::addSteps,
                onRemoveStep = vm::removeStep,
                onPutBack = vm::putBack,
                onRemovedGone = vm::forgetRemoved,
                onTry = { vm.toTry()?.let { (plan, said) -> trying.start { runPlan(plan, said) } } },
                onMoveSteps = vm::moveSteps,
                onTryStep = { index ->
                    vm.stepToTry(index)?.let { (plan, said) -> trying.start { runPlan(plan, said) } }
                },
                onRestore = vm::setRestore,
                onNotify = vm::setNotify,
                onAskFirst = { ask -> if (!vm.setAskFirst(ask)) grant(Access.NOTIFICATIONS) },
                onGrant = grant,
                onSavePlace = vm::savePlace,
                places = PlaceActions(locate = locate, onMap = { showOnMap(context, it) }),
                onAddPlace = vm::addPlace,
                onSave = vm::save,
                onRunNow = vm::runNow,
                onPin = vm::pin.takeIf { vm.canPin },
                onDelete = vm::delete,
                preview = vm::preview,
                picks = graph.appPicks(),
            )
        },
        messages = vm.messages,
    )
}

/** The page is over: back to the list, which says [message]. A [new] automation is seen there wherever it began. */
private fun NavController.leaveAutomation(message: String, new: Boolean) {
    val fromList = previousBackStackEntry?.destination?.hasRoute<AutomationsRoute>() == true
    when {
        fromList -> popBackStack()

        new -> navigate(AutomationsRoute) { popUpTo<AutomationEditRoute> { inclusive = true } }

        else -> {
            navigateUp()
            return
        }
    }
    currentBackStackEntry?.savedStateHandle?.set(MESSAGE, message)
}

private const val MESSAGE = "message"

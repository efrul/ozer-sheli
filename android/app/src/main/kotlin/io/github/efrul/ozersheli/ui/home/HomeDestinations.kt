package io.github.efrul.ozersheli.ui.home

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.ui.common.rememberAccessRequest
import io.github.efrul.ozersheli.ui.navigation.ActionEditRoute
import io.github.efrul.ozersheli.ui.navigation.SuggestionsRoute
import kotlinx.coroutines.flow.first

/** "המסך הראשי" in the settings. */
@Composable
internal fun HomeSetupDestination(graph: AppGraph, nav: NavController) {
    val vm = viewModel { HomeSetupViewModel(graph) }
    val state by vm.state.collectAsStateWithLifecycle()
    HomeSetupScreen(
        state = state,
        actions = remember(vm, nav) {
            HomeSetupActions(
                onOrder = vm::setOrder,
                onShown = vm::setShown,
                onQuick = vm::setQuick,
                onStats = vm::setStats,
                onSuggestions = { nav.navigate(SuggestionsRoute) },
                onNewAction = { nav.navigate(ActionEditRoute()) },
                onEditAction = { nav.navigate(ActionEditRoute(it)) },
                onBack = { nav.navigateUp() },
            )
        },
    )
}

/** What is suggested in "מתאים לעכשיו", and when; a condition asks for what it needs. */
@Composable
internal fun SuggestionsDestination(graph: AppGraph, nav: NavController) {
    val vm = viewModel { SuggestionsViewModel(graph) }
    val state by vm.state.collectAsStateWithLifecycle()
    val grant = rememberAccessRequest(onAnswer = vm::refresh)
    LifecycleResumeEffect(vm) {
        vm.refresh()
        onPauseOrDispose {}
    }
    SuggestionsScreen(
        state = state,
        actions = remember(vm, nav, grant) {
            SuggestionsActions(
                onTiming = vm::setTiming,
                onNewAction = { nav.navigate(ActionEditRoute()) },
                onEditAction = { nav.navigate(ActionEditRoute(it)) },
                onGrant = grant,
                preview = vm::preview,
                places = graph.settings.places::first,
                onBack = { nav.navigateUp() },
            )
        },
    )
}

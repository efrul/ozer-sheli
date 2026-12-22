package io.github.efrul.ozersheli.ui.skills

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.assist.AssistantController
import io.github.efrul.ozersheli.ui.common.rememberAccessRequest
import io.github.efrul.ozersheli.ui.navigation.AutomationsRoute
import io.github.efrul.ozersheli.ui.navigation.CalendarRoute
import io.github.efrul.ozersheli.ui.navigation.HomeRoute
import io.github.efrul.ozersheli.ui.navigation.ListsRoute
import io.github.efrul.ozersheli.ui.navigation.NotesRoute
import io.github.efrul.ozersheli.ui.navigation.PacksRoute
import io.github.efrul.ozersheli.ui.navigation.RemindersRoute
import io.github.efrul.ozersheli.ui.packs.PackImportSheet
import io.github.efrul.ozersheli.ui.packs.PacksActions
import io.github.efrul.ozersheli.ui.packs.PacksScreen
import io.github.efrul.ozersheli.ui.packs.PacksViewModel
import io.github.efrul.ozersheli.ui.packs.rememberPackPicker
import io.github.efrul.ozersheli.ui.settings.openSettings
import kotlinx.serialization.Serializable

/** "מה אפשר לבקש" (docs/design/screens.md §8). */
@Serializable
data object SkillsRoute

/** A skill's page, which is also its pack's, by pack id. */
@Serializable
data class SkillRoute(val id: String)

/**
 * The skills screens and the packs. A sentence is tried in the assistant on the dashboard, as a request from history is
 * (one that changes something was confirmed here first). [pendingImport] is a pack file that was opened with the app: the
 * packs screen reads it.
 */
fun NavGraphBuilder.skillsScreens(
    graph: AppGraph,
    assistant: AssistantController,
    nav: NavController,
    pendingImport: () -> Uri?,
    onImportHandled: () -> Unit,
) {
    fun tryOut(sentence: SkillSentence) {
        if (!nav.popBackStack(HomeRoute, inclusive = false)) nav.navigate(HomeRoute)
        assistant.submitText(sentence.text)
    }
    composable<SkillsRoute> {
        val vm = viewModel { SkillsViewModel(graph) }
        val state by vm.state.collectAsStateWithLifecycle()
        SkillsScreen(
            state = state,
            actions = SkillsActions(
                onBack = { nav.navigateUp() },
                onOpenSkill = { nav.navigate(SkillRoute(it.id)) },
                onTry = ::tryOut,
            ),
        )
    }
    composable<PacksRoute> { entry -> PacksDestination(graph, nav, entry, pendingImport(), onImportHandled) }
    composable<SkillRoute> { entry ->
        SkillDestination(graph, entry.toRoute<SkillRoute>().id, nav, ::tryOut)
    }
}

@Composable
private fun PacksDestination(
    graph: AppGraph,
    nav: NavController,
    entry: NavBackStackEntry,
    pendingImport: Uri?,
    onImportHandled: () -> Unit,
) {
    val vm = viewModel { PacksViewModel(graph) }
    val state by vm.state.collectAsStateWithLifecycle()
    val import by vm.installer.ui.collectAsStateWithLifecycle()
    LaunchedEffect(pendingImport) {
        val uri = pendingImport ?: return@LaunchedEffect
        // A packs screen that is fading out leaves the file to the one that opens for it.
        if (entry.id != nav.currentBackStackEntry?.id) return@LaunchedEffect
        vm.read(uri)
        onImportHandled()
    }
    LifecycleResumeEffect(Unit) {
        vm.refresh()
        onPauseOrDispose { }
    }
    PacksScreen(
        state = state,
        actions = PacksActions(
            onBack = { nav.navigateUp() },
            onOpen = { nav.navigate(SkillRoute(it.id)) },
            onUpdateAll = vm::updateAll,
            onAdd = rememberPackPicker(vm::read),
        ),
    )
    import?.let { PackImportSheet(it, onInstall = vm.installer::install, onDismiss = vm.installer::dismiss) }
}

@Composable
private fun SkillDestination(graph: AppGraph, id: String, nav: NavController, onTry: (SkillSentence) -> Unit) {
    val vm = viewModel(key = "skill-$id") { SkillDetailViewModel(graph, id) }
    val state by vm.state.collectAsStateWithLifecycle()
    val import by vm.installer.ui.collectAsStateWithLifecycle()
    LifecycleResumeEffect(Unit) {
        vm.refresh()
        onPauseOrDispose { }
    }
    // A pack that was removed has no page any more.
    LaunchedEffect(state.missing) { if (state.missing) nav.navigateUp() }
    SkillDetailScreen(
        state = state,
        actions = SkillDetailActions(
            onBack = { nav.navigateUp() },
            onTry = onTry,
            onOpenScreen = { screen ->
                nav.navigate(
                    when (screen) {
                        SkillScreen.NOTES -> NotesRoute
                        SkillScreen.REMINDERS -> RemindersRoute()
                        SkillScreen.LISTS -> ListsRoute()
                        SkillScreen.AUTOMATIONS -> AutomationsRoute
                        SkillScreen.CALENDAR -> CalendarRoute()
                    },
                )
            },
            onTune = { topic -> nav.openSettings(topic) },
            onGrant = rememberAccessRequest(vm::refresh),
            onUpdate = { vm.installer.update(listOf(id)) },
            onRemove = { vm.installer.remove(id) },
            onRollback = { vm.installer.rollback(id) },
        ),
    )
    import?.let { PackImportSheet(it, onInstall = vm.installer::install, onDismiss = vm.installer::dismiss) }
}

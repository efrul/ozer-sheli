package io.github.efrul.ozersheli.ui.skills

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.assist.AssistantController
import io.github.efrul.ozersheli.ui.navigation.AutomationsRoute
import io.github.efrul.ozersheli.ui.navigation.HomeRoute
import io.github.efrul.ozersheli.ui.navigation.ListsRoute
import io.github.efrul.ozersheli.ui.navigation.NotesRoute
import io.github.efrul.ozersheli.ui.navigation.RemindersRoute
import io.github.efrul.ozersheli.ui.settings.SettingsTopic
import io.github.efrul.ozersheli.ui.settings.SettingsTopicRoute
import kotlinx.serialization.Serializable

/** The skills screen (docs/design/screens.md §8). */
@Serializable
data object SkillsRoute

/** A skill's page, by pack id. */
@Serializable
data class SkillRoute(val id: String)

/** A list of the skills screen in full: [list] is "featured", "untried" or "topic", with the topic's [topic] id. */
@Serializable
data class SkillsListRoute(val list: String, val topic: String? = null) {
    val value: SkillsList
        get() = when (list) {
            FEATURED -> SkillsList.Featured
            UNTRIED -> SkillsList.Untried
            else -> SkillsList.Topic(topic.orEmpty())
        }

    companion object {
        private const val FEATURED = "featured"
        private const val UNTRIED = "untried"
        private const val TOPIC = "topic"

        fun of(list: SkillsList): SkillsListRoute = when (list) {
            SkillsList.Featured -> SkillsListRoute(FEATURED)
            SkillsList.Untried -> SkillsListRoute(UNTRIED)
            is SkillsList.Topic -> SkillsListRoute(TOPIC, list.id)
        }
    }
}

/**
 * The skills screens. A sentence is tried in the assistant on the dashboard, as a request from history is (one that
 * changes something was confirmed here first).
 */
fun NavGraphBuilder.skillsScreens(graph: AppGraph, assistant: AssistantController, nav: NavController) {
    fun tryOut(sentence: SkillSentence) {
        if (!nav.popBackStack(HomeRoute, inclusive = false)) nav.navigate(HomeRoute)
        assistant.submitText(sentence.text)
    }
    val actions = SkillsActions(
        onBack = { nav.navigateUp() },
        onOpenSkill = { nav.navigate(SkillRoute(it.id)) },
        onTry = ::tryOut,
        onShowAll = { nav.navigate(SkillsListRoute.of(it)) },
    )
    composable<SkillsRoute> { SkillsDestination(graph, actions) }
    composable<SkillsListRoute> { entry ->
        SkillsListDestination(graph, entry.toRoute<SkillsListRoute>().value, actions)
    }
    composable<SkillRoute> { entry ->
        val id = entry.toRoute<SkillRoute>().id
        val vm = viewModel(key = "skill-$id") { SkillDetailViewModel(graph, id) }
        val state by vm.state.collectAsStateWithLifecycle()
        SkillDetailScreen(
            state = state,
            actions = SkillDetailActions(
                onBack = { nav.navigateUp() },
                onTry = ::tryOut,
                onOpenScreen = { screen ->
                    nav.navigate(
                        when (screen) {
                            SkillScreen.NOTES -> NotesRoute
                            SkillScreen.REMINDERS -> RemindersRoute()
                            SkillScreen.LISTS -> ListsRoute()
                            SkillScreen.AUTOMATIONS -> AutomationsRoute
                        },
                    )
                },
                onManage = { nav.navigate(SettingsTopicRoute(SettingsTopic.SKILLS.name)) },
                onTune = { topic -> nav.navigate(SettingsTopicRoute(topic.name)) },
            ),
        )
    }
}

@Composable
private fun SkillsDestination(graph: AppGraph, actions: SkillsActions) {
    val vm = viewModel { SkillsViewModel(graph) }
    val state by vm.state.collectAsStateWithLifecycle()
    // Back from a sentence that was tried, it may no longer be "עוד לא נוסו".
    LifecycleResumeEffect(Unit) {
        vm.refresh()
        onPauseOrDispose { }
    }
    SkillsScreen(state = state, actions = actions)
}

@Composable
private fun SkillsListDestination(graph: AppGraph, list: SkillsList, actions: SkillsActions) {
    val vm = viewModel { SkillsViewModel(graph) }
    val state by vm.state.collectAsStateWithLifecycle()
    SkillsListScreen(title = titleOf(list, state.catalog), list = list, state = state, actions = actions)
}

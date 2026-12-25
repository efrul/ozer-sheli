package io.github.efrul.ozersheli.ui.home

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.data.action.Action
import io.github.efrul.ozersheli.data.action.ActionCatalog
import io.github.efrul.ozersheli.data.prefs.HomeLayout
import io.github.efrul.ozersheli.data.prefs.HomeSection
import io.github.efrul.ozersheli.data.prefs.HomeStat
import io.github.efrul.ozersheli.designsystem.component.GroupRow
import io.github.efrul.ozersheli.designsystem.component.GroupTitle
import io.github.efrul.ozersheli.designsystem.component.RowGroup
import io.github.efrul.ozersheli.designsystem.component.rowDetailStyle
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.ui.common.LoadingPage
import io.github.efrul.ozersheli.ui.common.OzerTopBar
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@Immutable
data class HomeSetupUiState(
    val layout: HomeLayout = HomeLayout(),
    /** "גישה מהירה" and the tiles of "נתונים", in order. */
    val quick: List<Action> = emptyList(),
    val stats: List<HomeStat> = HomeStat.DEFAULT,
    /** The user's own actions, for "גישה מהירה". */
    val personal: List<Action> = emptyList(),
    val loading: Boolean = true,
)

@Immutable
class HomeSetupActions(
    val onOrder: (List<HomeSection>) -> Unit = {},
    val onShown: (HomeSection, Boolean) -> Unit = { _, _ -> },
    val onQuick: (List<String>) -> Unit = {},
    val onStats: (List<HomeStat>) -> Unit = {},
    val onSuggestions: () -> Unit = {},
    val onNewAction: () -> Unit = {},
    val onEditAction: (String) -> Unit = {},
    val onBack: () -> Unit = {},
)

/** The dashboard's order and content, as its settings screen changes them. */
class HomeSetupViewModel(private val graph: AppGraph) : ViewModel() {
    val state: StateFlow<HomeSetupUiState> = combine(
        graph.settings.homeLayout,
        graph.settings.quickActions,
        graph.settings.homeStats,
        graph.personalActions.actions,
    ) { layout, quick, stats, personal ->
        val own = personal.associateBy { it.id }
        val actions = quick.mapNotNull { id -> own[id] ?: ActionCatalog.find(id) }
        HomeSetupUiState(layout, actions, stats, personal, loading = false)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeSetupUiState())

    fun setOrder(order: List<HomeSection>) {
        viewModelScope.launch { graph.settings.setHomeOrder(order) }
    }

    fun setShown(section: HomeSection, shown: Boolean) {
        viewModelScope.launch { graph.settings.setHomeSectionShown(section, shown) }
    }

    fun setQuick(ids: List<String>) {
        viewModelScope.launch { graph.settings.setQuickActions(ids) }
    }

    fun setStats(stats: List<HomeStat>) {
        viewModelScope.launch { graph.settings.setHomeStats(stats) }
    }
}

/**
 * "המסך הראשי" in the settings (docs/design/screens.md §1): the order of the dashboard's sections, dragged as on the
 * dashboard itself, which are shown, and what is in those that hold what the user chose.
 */
@Composable
fun HomeSetupScreen(state: HomeSetupUiState, actions: HomeSetupActions, modifier: Modifier = Modifier) {
    var panel by rememberSaveable { mutableStateOf<HomeSection?>(null) }
    val scroll = rememberScrollState()
    Scaffold(
        modifier = modifier,
        topBar = { OzerTopBar(title = stringResource(R.string.settings_topic_dashboard), onBack = actions.onBack) },
    ) { padding ->
        if (state.loading) {
            LoadingPage(Modifier.padding(padding))
            return@Scaffold
        }
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(scroll),
        ) {
            GroupTitle(stringResource(R.string.home_setup_order))
            HomeSections(state.layout, actions.onOrder, actions.onShown, scroll = scroll)
            Text(
                text = stringResource(R.string.home_setup_hint),
                style = rowDetailStyle,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .padding(horizontal = OzerTheme.spacing.screen + 6.dp)
                    .padding(top = 10.dp),
            )
            GroupTitle(stringResource(R.string.home_setup_content))
            RowGroup {
                GroupRow(
                    title = stringResource(R.string.home_suggested),
                    detail = stringResource(R.string.home_setup_suggested),
                    icon = OzerIcons.Sparkle,
                    onClick = actions.onSuggestions,
                )
                GroupRow(
                    title = stringResource(R.string.home_quick),
                    detail = state.quick.joinToString { it.label },
                    icon = OzerIcons.Bolt,
                    onClick = { panel = HomeSection.QUICK },
                )
                GroupRow(
                    title = stringResource(R.string.home_stats),
                    detail = state.stats.map { stringResource(it.label()) }.joinToString(),
                    icon = OzerIcons.Grid,
                    onClick = { panel = HomeSection.STATS },
                )
            }
            Spacer(Modifier.height(32.dp))
        }
    }
    when (panel) {
        HomeSection.QUICK -> QuickPanel(
            chosen = state.quick,
            personal = state.personal,
            onChange = actions.onQuick,
            onNew = {
                panel = null
                actions.onNewAction()
            },
            onEdit = {
                panel = null
                actions.onEditAction(it)
            },
            onDismiss = { panel = null },
        )

        HomeSection.STATS -> StatsPanel(state.stats, actions.onStats, onDismiss = { panel = null })

        else -> Unit
    }
}

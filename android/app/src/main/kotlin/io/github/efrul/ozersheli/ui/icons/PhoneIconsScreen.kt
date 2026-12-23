package io.github.efrul.ozersheli.ui.icons

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.designsystem.component.GroupRow
import io.github.efrul.ozersheli.designsystem.component.GroupTitle
import io.github.efrul.ozersheli.designsystem.component.RowGroup
import io.github.efrul.ozersheli.designsystem.component.RowTone
import io.github.efrul.ozersheli.designsystem.component.rowDetailStyle
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.designsystem.icon.ShortcutIcon
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.surfaces.PhoneIcon
import io.github.efrul.ozersheli.ui.common.LoadingPage
import io.github.efrul.ozersheli.ui.common.OzerSnackbarHost
import io.github.efrul.ozersheli.ui.common.OzerTopBar
import io.github.efrul.ozersheli.ui.navigation.ActionEditRoute
import io.github.efrul.ozersheli.widgets.config.WidgetKind
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

@Immutable
class PhoneIconsActions(
    val onIcon: (PhoneIcon) -> Unit = {},
    val onOwn: (OwnIcon, ShortcutIcon) -> Unit = { _, _ -> },
    val onWidget: (WidgetKind) -> Unit = {},
    val onNewAction: () -> Unit = {},
    val onBack: () -> Unit = {},
)

/**
 * "ווידג'טים ואייקונים" in the settings (docs/design/screens.md §12): a tap puts an icon on the phone's home screen, for
 * each thing the app does and for what the user made, or a widget. The launcher itself asks before it adds one.
 */
@Composable
fun PhoneIconsScreen(
    state: PhoneIconsUiState,
    actions: PhoneIconsActions,
    modifier: Modifier = Modifier,
    failed: Flow<Unit> = emptyFlow(),
) {
    var picking by remember { mutableStateOf<OwnIcon?>(null) }
    val snackbar = remember { SnackbarHostState() }
    val sorry = stringResource(R.string.phone_icons_failed)
    LaunchedEffect(failed) { failed.collect { snackbar.showSnackbar(sorry) } }
    Scaffold(
        modifier = modifier,
        topBar = { OzerTopBar(title = stringResource(R.string.settings_topic_icons), onBack = actions.onBack) },
        snackbarHost = { OzerSnackbarHost(snackbar) },
    ) { padding ->
        if (state.loading) {
            LoadingPage(Modifier.padding(padding))
            return@Scaffold
        }
        LazyColumn(
            contentPadding = PaddingValues(bottom = 32.dp),
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            if (!state.canPin) item("cannot") { Words(stringResource(R.string.phone_icons_cannot)) }
            if (state.canPin) {
                item("icons") {
                    GroupTitle(stringResource(R.string.phone_icons_icons))
                    Words(stringResource(R.string.phone_icons_hint))
                    IconGrid(
                        PhoneIcon.entries.map { icon ->
                            NamedIcon(icon.icon, stringResource(icon.label)) { actions.onIcon(icon) }
                        },
                        Modifier.padding(top = 6.dp),
                    )
                }
                item("own") {
                    GroupTitle(stringResource(R.string.phone_icons_own))
                    if (state.own.isEmpty()) {
                        Words(stringResource(R.string.phone_icons_none))
                    } else {
                        IconGrid(state.own.map { own -> NamedIcon(own.icon, own.label) { picking = own } })
                    }
                    RowGroup(Modifier.padding(top = 8.dp)) {
                        GroupRow(
                            title = stringResource(R.string.home_quick_new_action),
                            plainIcon = OzerIcons.Add,
                            tone = RowTone.ACTION,
                            onClick = actions.onNewAction,
                        )
                    }
                }
            }
            if (state.canPinWidgets) {
                item("widgets") {
                    GroupTitle(stringResource(R.string.phone_icons_widgets))
                    RowGroup {
                        WidgetKind.entries.forEach { widget ->
                            GroupRow(
                                title = stringResource(widget.label),
                                detail = stringResource(widget.description),
                                plainIcon = widget.icon(),
                                onClick = { actions.onWidget(widget) },
                            )
                        }
                    }
                }
            }
        }
    }
    picking?.let { own ->
        IconPanel(
            chosen = own.icon,
            onPick = { icon ->
                picking = null
                actions.onOwn(own, icon)
            },
            onDismiss = { picking = null },
        )
    }
}

@Composable
private fun Words(text: String) {
    Text(
        text = text,
        style = rowDetailStyle,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = OzerTheme.spacing.screen + 6.dp),
    )
}

@DrawableRes
private fun WidgetKind.icon(): Int = when (this) {
    WidgetKind.COMMAND_BAR -> OzerIcons.Keyboard
    WidgetKind.QUICK_CAPTURE -> OzerIcons.Create
    WidgetKind.LIST -> OzerIcons.Checklist
    WidgetKind.NOTE -> OzerIcons.Note
    WidgetKind.NOTES -> OzerIcons.Grid
    WidgetKind.NEXT_UP -> OzerIcons.Agenda
    WidgetKind.HEBREW_DATE -> OzerIcons.Today
    WidgetKind.SUGGESTIONS -> OzerIcons.Lightbulb
    WidgetKind.MY_ACTIONS -> OzerIcons.Bolt
    WidgetKind.DICTATE -> OzerIcons.Dictate
    WidgetKind.DIAL -> OzerIcons.Call
    WidgetKind.SONG -> OzerIcons.Music
    WidgetKind.ZMANIM -> OzerIcons.Twilight
    WidgetKind.MONTH -> OzerIcons.Month
}

@Composable
internal fun PhoneIconsDestination(graph: AppGraph, nav: NavController) {
    val vm = viewModel { PhoneIconsViewModel(graph) }
    val state by vm.state.collectAsStateWithLifecycle()
    PhoneIconsScreen(
        state = state,
        actions = remember(vm, nav) {
            PhoneIconsActions(
                onIcon = vm::pin,
                onOwn = vm::pin,
                onWidget = vm::pin,
                onNewAction = { nav.navigate(ActionEditRoute()) },
                onBack = { nav.navigateUp() },
            )
        },
        failed = vm.failed,
    )
}

@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package io.github.efrul.ozersheli.ui.packs

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.designsystem.component.FilterPill
import io.github.efrul.ozersheli.designsystem.component.GroupRow
import io.github.efrul.ozersheli.designsystem.component.GroupTitle
import io.github.efrul.ozersheli.designsystem.component.PillRow
import io.github.efrul.ozersheli.designsystem.component.RowButton
import io.github.efrul.ozersheli.designsystem.component.RowGroup
import io.github.efrul.ozersheli.designsystem.component.RowTone
import io.github.efrul.ozersheli.designsystem.component.SearchPill
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.ui.common.EmptyState
import io.github.efrul.ozersheli.ui.common.LoadingPage
import io.github.efrul.ozersheli.ui.common.TOP_BAR_HEIGHT
import io.github.efrul.ozersheli.ui.skills.Skill
import io.github.efrul.ozersheli.ui.skills.matches
import io.github.efrul.ozersheli.ui.skills.skillIcon

data class PacksActions(
    val onBack: () -> Unit = {},
    val onOpen: (Skill) -> Unit = {},
    val onUpdateAll: () -> Unit = {},
    val onAdd: () -> Unit = {},
)

/**
 * The packs (docs/design/screens.md §8): everything the assistant can do, by topic, with what each pack does in one line,
 * or what it is missing. A search in the header, one card for all the updates, and "+" for a pack from a file.
 */
@Composable
fun PacksScreen(state: PacksUiState, actions: PacksActions, modifier: Modifier = Modifier) {
    var query by rememberSaveable { mutableStateOf("") }
    var onlyMissing by rememberSaveable { mutableStateOf(false) }
    // The last missing access may be given while its filter is on: there is nothing left to filter by.
    val filtered = onlyMissing && state.missing > 0
    BackHandler(enabled = filtered) { onlyMissing = false }
    Scaffold(
        modifier = modifier,
        topBar = {
            SearchTopBar(
                query = query,
                onQuery = { query = it },
                placeholder = stringResource(R.string.packs_search),
                onBack = { if (filtered) onlyMissing = false else actions.onBack() },
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = actions.onAdd,
                shape = OzerTheme.shapes.fab,
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            ) { Icon(painterResource(OzerIcons.Add), contentDescription = stringResource(R.string.packs_add)) }
        },
    ) { padding ->
        val groups = state.groups
        if (groups == null) {
            LoadingPage(Modifier.padding(padding))
            return@Scaffold
        }
        val shown = groups
            .map { group ->
                group.copy(
                    rows = group.rows.filter {
                        (!filtered || it.missing != null) &&
                            it.skill.matches(query)
                    },
                )
            }
            .filter { it.rows.isNotEmpty() }
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(top = 6.dp, bottom = 96.dp),
        ) {
            if (state.missing > 0 && query.isBlank()) {
                item("filter") {
                    PillRow(Modifier.padding(bottom = 6.dp)) {
                        item {
                            FilterPill(
                                stringResource(R.string.filter_all),
                                selected = !filtered,
                                onClick = { onlyMissing = false },
                                count = state.rows.size,
                            )
                        }
                        item {
                            FilterPill(
                                stringResource(R.string.packs_filter_missing),
                                selected = filtered,
                                onClick = { onlyMissing = true },
                                count = state.missing,
                            )
                        }
                    }
                }
            }
            if (state.updates.isNotEmpty() && !filtered && query.isBlank()) {
                item("updates") { UpdatesRow(state, actions.onUpdateAll) }
            }
            shown.forEach { group ->
                item(group.topic?.id ?: "added") {
                    GroupTitle(group.topic?.name ?: stringResource(R.string.packs_added))
                    RowGroup { group.rows.forEach { PackListRow(it, onClick = { actions.onOpen(it.skill) }) } }
                }
            }
            if (shown.isEmpty()) {
                item("none") {
                    EmptyState(
                        icon = OzerIcons.Search,
                        title = stringResource(R.string.packs_none_title),
                        body = stringResource(R.string.packs_none_body),
                    )
                }
            }
        }
    }
}

@Composable
private fun PackListRow(row: PackRow, onClick: () -> Unit) {
    val error = MaterialTheme.colorScheme.error
    val missing = row.missing
    GroupRow(
        title = row.skill.name,
        detail = when {
            row.broken -> stringResource(R.string.pack_broken)
            missing != null -> stringResource(R.string.access_missing, stringResource(missing.label))
            else -> row.skill.summary
        },
        detailColor = if (row.broken || missing != null) error else Color.Unspecified,
        icon = skillIcon(row.skill),
        onClick = onClick,
    )
}

/** One card for every update: which packs, and a button that updates them all. */
@Composable
private fun UpdatesRow(state: PacksUiState, onUpdate: () -> Unit) {
    val updates = state.updates
    val busy = updates.any { it.busy }
    val failed = updates.firstNotNullOfOrNull { it.failure }
    RowGroup(Modifier.padding(top = 4.dp)) {
        GroupRow(
            title = if (updates.size == 1) {
                stringResource(R.string.packs_update_one)
            } else {
                stringResource(R.string.packs_update_many, updates.size)
            },
            detail = when {
                failed != null && !busy -> stringResource(R.string.packs_update_failed)
                else -> updates.joinToString(", ") { it.title }
            },
            icon = OzerIcons.Download,
            tone = RowTone.HIGHLIGHT,
            strong = true,
            trailing = {
                if (busy) {
                    LoadingIndicator()
                } else {
                    RowButton(stringResource(R.string.updates_pack_update), RowTone.HIGHLIGHT)
                }
            },
            onClick = { if (!busy) onUpdate() },
        )
    }
    Spacer(Modifier.height(4.dp))
}

/**
 * A header that is a search: back, and the pill to type in ([SearchPill]). "Back" from a search shows everything again,
 * and only the next one leaves.
 */
@Composable
fun SearchTopBar(query: String, onQuery: (String) -> Unit, placeholder: String, onBack: () -> Unit) {
    BackHandler(enabled = query.isNotEmpty()) { onQuery("") }
    TopAppBar(
        title = {
            SearchPill(
                query = query,
                onQuery = onQuery,
                placeholder = placeholder,
                clearLabel = stringResource(R.string.skills_search_clear),
                height = 48.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(end = 12.dp),
            )
        },
        navigationIcon = {
            IconButton(onClick = { if (query.isNotEmpty()) onQuery("") else onBack() }) {
                Icon(painterResource(OzerIcons.Back), contentDescription = stringResource(R.string.nav_back))
            }
        },
        expandedHeight = TOP_BAR_HEIGHT,
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
    )
}

/** Opens the system's file picker. A pack is told by its bytes (zip, JSON or YAML), so it shows every file. */
@Composable
fun rememberPackPicker(onPicked: (Uri) -> Unit): () -> Unit {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(onPicked) }
    return { picker.launch(arrayOf("*/*")) }
}

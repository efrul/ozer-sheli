package io.github.efrul.ozersheli.ui.about

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.designsystem.component.FilterPill
import io.github.efrul.ozersheli.designsystem.component.GroupGap
import io.github.efrul.ozersheli.designsystem.component.GroupRow
import io.github.efrul.ozersheli.designsystem.component.GroupTitle
import io.github.efrul.ozersheli.designsystem.component.PillRow
import io.github.efrul.ozersheli.designsystem.component.RowGroup
import io.github.efrul.ozersheli.designsystem.component.RowTone
import io.github.efrul.ozersheli.designsystem.component.rowColors
import io.github.efrul.ozersheli.designsystem.component.rowDetailStyle
import io.github.efrul.ozersheli.designsystem.component.rowShape
import io.github.efrul.ozersheli.designsystem.component.rowTitleStyle
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.platform.HebrewDates
import io.github.efrul.ozersheli.platform.HebrewLocale.ltr
import io.github.efrul.ozersheli.ui.common.LoadingPage
import io.github.efrul.ozersheli.ui.common.OzerTopBar

/** What [ChangelogScreen] shows. [fresh] are the ids of the changes that came with the last update. */
@Immutable
data class ChangelogUiState(
    /** The version that is installed. */
    val version: String = "",
    val releases: List<Release> = emptyList(),
    val fresh: Set<String> = emptySet(),
    val loading: Boolean = true,
)

/**
 * "מה חדש" (docs/design/screens.md §12): what changed in every version, the last one first and open, and each of those
 * before it opened by a tap. Pills show one kind of change, and first of them what the last update brought.
 */
@Composable
fun ChangelogScreen(state: ChangelogUiState, onBack: () -> Unit, modifier: Modifier = Modifier) {
    Scaffold(
        modifier = modifier,
        topBar = { OzerTopBar(title = stringResource(R.string.changelog_title), onBack = onBack) },
    ) { padding ->
        if (state.loading) return@Scaffold LoadingPage(Modifier.padding(padding))
        val kinds = remember(state.releases) { state.releases.flatMap { it.groups }.map { it.title }.distinct() }
        // Everything in the version is new after a real update: then there is nothing to tell apart.
        val apart =
            state.fresh.isNotEmpty() && state.releases.firstOrNull()?.changes.orEmpty().any { it.id !in state.fresh }
        var kind by rememberSaveable { mutableStateOf(if (apart) FRESH else ALL) }
        var open by rememberSaveable { mutableStateOf(listOf(0)) }
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            PillRow(Modifier.padding(bottom = 6.dp)) {
                items(listOfNotNull(ALL, FRESH.takeIf { apart }) + kinds) { name ->
                    FilterPill(
                        label = when (name) {
                            ALL -> stringResource(R.string.changelog_all)
                            FRESH -> stringResource(R.string.changelog_fresh)
                            else -> name
                        },
                        selected = kind == name,
                        onClick = { kind = if (kind == name) ALL else name },
                    )
                }
            }
            val shown = remember(state, kind) { state.releases.map { it.only(kind, state.fresh) } }
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 28.dp)) {
                shown.forEachIndexed { index, release ->
                    if (release.groups.isEmpty() && release.intro == null) return@forEachIndexed
                    release(
                        release = release,
                        // A trial build has the changes that are in no version yet, over those of the version it is after.
                        installed = release.version == state.version.takeIf { state.releases.first().version != null },
                        version = state.version,
                        open = kind == FRESH || index in open,
                        onToggle = {
                            open = if (index in
                                open
                            ) {
                                open - index
                            } else {
                                open + index
                            }
                        }.takeIf { kind != FRESH },
                    )
                }
            }
        }
    }
}

/** A row with the version, and when it is [open] its changes under it, a group of rows for each kind. */
private fun LazyListScope.release(
    release: Release,
    installed: Boolean,
    version: String,
    open: Boolean,
    onToggle: (() -> Unit)?,
) {
    val key = release.version.orEmpty()
    item(key = "version $key") {
        val count = release.changes.size.takeIf { it > 0 }
        val said = stringResource(if (open) R.string.changelog_opened else R.string.changelog_folded)
        RowGroup(Modifier.padding(top = 10.dp)) {
            GroupRow(
                title = ltr(release.version ?: version),
                titleNote = stringResource(R.string.changelog_installed).takeIf { installed },
                detail = listOfNotNull(
                    release.date?.let { HebrewDates.dayMonth(it) + " " + it.year },
                    count?.let { pluralStringResource(R.plurals.changelog_count, it, it) },
                ).joinToString(" · "),
                trailingIcon = (if (open) OzerIcons.ExpandLess else OzerIcons.ExpandMore).takeIf { onToggle != null },
                tone = if (installed) RowTone.HIGHLIGHT else RowTone.PLAIN,
                strong = true,
                onClick = onToggle,
                modifier = if (onToggle == null) Modifier else Modifier.semantics { stateDescription = said },
            )
        }
    }
    if (!open) return
    release.intro?.let { item(key = "intro $key") { Intro(it) } }
    release.groups.forEach { group ->
        item(key = "kind $key ${group.title}") { GroupTitle(group.title) }
        itemsIndexed(group.changes, key = { at, _ -> "change $key ${group.title} $at" }) { at, change ->
            ChangeRow(change, at, group.changes.size)
        }
    }
}

@Composable
private fun Intro(text: String) = Text(
    text = text,
    style = rowDetailStyle,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
    modifier = Modifier
        .padding(horizontal = OzerTheme.spacing.screen + 6.dp)
        .padding(top = 10.dp),
)

@Composable
private fun ChangeRow(change: Change, index: Int, count: Int) {
    val (container, content) = rowColors(RowTone.PLAIN)
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = OzerTheme.spacing.screen)
            .padding(bottom = if (index < count - 1) GroupGap else 0.dp)
            .background(container, rowShape(index, count))
            .padding(horizontal = 16.dp, vertical = 11.dp),
    ) {
        val quiet = MaterialTheme.colorScheme.onSurfaceVariant
        change.name?.let { Text(it, style = rowTitleStyle, color = content) }
        if (change.text.isNotEmpty()) {
            Text(change.text, style = rowDetailStyle, color = if (change.name == null) content else quiet)
        }
    }
}

/** The changes of a [kind] alone, of those in [fresh] or all of them. */
private fun Release.only(kind: String, fresh: Set<String>): Release = when (kind) {
    ALL -> this

    FRESH -> copy(
        intro = null,
        groups = groups.map { group -> group.copy(changes = group.changes.filter { it.id in fresh }) }
            .filter { it.changes.isNotEmpty() },
    )

    else -> copy(intro = null, groups = groups.filter { it.title == kind })
}

/** Not names of kinds: those are in Hebrew, as in the file. */
private const val ALL = "all"
private const val FRESH = "fresh"

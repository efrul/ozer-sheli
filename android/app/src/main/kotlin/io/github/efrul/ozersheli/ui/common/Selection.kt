@file:OptIn(ExperimentalMaterial3Api::class)

package io.github.efrul.ozersheli.ui.common

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.RowScope
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons

/**
 * What is chosen on a screen, to do something to all of it at once (docs/design/screens.md §6): a long press on one or a
 * tool starts it, taps add and take out, and taking out the last one ends it.
 */
@Stable
internal class Selection(ids: Set<Long>? = null) {
    /** The chosen ones; null while nothing is being chosen, and empty when a tool has just started it. */
    var ids by mutableStateOf(ids)
        private set

    val on: Boolean get() = ids != null

    operator fun contains(id: Long): Boolean = ids?.contains(id) == true

    fun start(id: Long? = null) {
        ids = setOfNotNull(id)
    }

    fun toggle(id: Long) {
        val now = ids.orEmpty()
        ids = if (id in now) (now - id).ifEmpty { null } else now + id
    }

    /** All of [all], or none of them when they are all chosen already. */
    fun toggleAll(all: Collection<Long>) {
        ids = if (ids.orEmpty().containsAll(all)) emptySet() else all.toSet()
    }

    fun end() {
        ids = null
    }
}

private val SelectionSaver = Saver<Selection, LongArray>(
    save = { it.ids?.toLongArray() },
    restore = { Selection(it.toSet()) },
)

/** A [Selection] that "back" ends; another [key] (another list) starts without one. */
@Composable
internal fun rememberSelection(key: Any? = null): Selection {
    val selection = rememberSaveable(key, saver = SelectionSaver) { Selection() }
    BackHandler(enabled = selection.on, onBack = selection::end)
    return selection
}

/** The top bar while things are being chosen: how many there are, instead of the screen's title. */
@Composable
internal fun SelectionTopBar(
    selection: Selection,
    count: Int,
    modifier: Modifier = Modifier,
    actions: @Composable RowScope.() -> Unit = {},
) {
    TopAppBar(
        title = {
            Text(
                text = if (count == 0) {
                    stringResource(R.string.selection_none)
                } else {
                    pluralStringResource(R.plurals.selection_count, count, count)
                },
                style = MaterialTheme.typography.titleLarge.copy(fontSize = 21.sp, lineHeight = 26.sp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        },
        modifier = modifier,
        expandedHeight = TOP_BAR_HEIGHT,
        navigationIcon = { ActionIcon(OzerIcons.Close, stringResource(R.string.selection_end), selection::end) },
        actions = actions,
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    )
}

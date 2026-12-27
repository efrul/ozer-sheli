@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package io.github.efrul.ozersheli.ui.places

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.assist.isTaken
import io.github.efrul.ozersheli.assist.words
import io.github.efrul.ozersheli.data.prefs.SavedPlace
import io.github.efrul.ozersheli.data.prefs.SavedPosition
import io.github.efrul.ozersheli.designsystem.component.GroupFieldRow
import io.github.efrul.ozersheli.designsystem.component.GroupRow
import io.github.efrul.ozersheli.designsystem.component.RowGroup
import io.github.efrul.ozersheli.designsystem.component.RowTone
import io.github.efrul.ozersheli.designsystem.component.TitleField
import io.github.efrul.ozersheli.designsystem.component.rowDetailStyle
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.ui.common.ActionIcon
import io.github.efrul.ozersheli.ui.common.Panel
import io.github.efrul.ozersheli.ui.common.PanelButtons
import kotlinx.coroutines.launch

/** What the editor of a place does besides keeping what is written. */
@Immutable
class PlaceActions(
    /** Where the phone is now, for "המיקום שלי עכשיו". */
    val locate: suspend () -> Located = { Located.Unknown(R.string.place_not_found) },
    val onSave: (SavedPlace) -> Unit = {},
    /** Removes an added place. */
    val onDelete: (SavedPlace) -> Unit = {},
    /** Shows it in a map app; false when there is none. */
    val onMap: (SavedPlace) -> Boolean = { true },
) {
    /** These, with [close] once the place was saved or deleted. */
    fun andThen(close: () -> Unit) = PlaceActions(
        locate = locate,
        onSave = {
            close()
            onSave(it)
        },
        onDelete = {
            close()
            onDelete(it)
        },
        onMap = onMap,
    )
}

/** The icon of a place, wherever places are listed. */
val SavedPlace.icon: Int
    get() = when (id) {
        SavedPlace.HOME -> OzerIcons.Home
        SavedPlace.WORK -> OzerIcons.Work
        else -> OzerIcons.Place
    }

/**
 * A place of the user's, to add ([place] is null) or to change: its name, which home and work have already, its address,
 * and where it is, saved while being there (docs/design/screens.md §10). An address that is written as coordinates, as
 * map apps copy them, is where it is. [places] are all of them, so that no two have one name, and [waiting] is how many
 * automations wait for arriving at this one or leaving it.
 */
@Composable
fun PlacePanel(
    place: SavedPlace?,
    places: List<SavedPlace>,
    actions: PlaceActions,
    onDismiss: () -> Unit,
    waiting: Int = 0,
) {
    val start = place ?: SavedPlace(id = "")
    var name by rememberSaveable(start.id) { mutableStateOf(start.name) }
    var address by rememberSaveable(start.id) { mutableStateOf(start.address.orEmpty()) }
    var saved by rememberSaveable(start.id) { mutableStateOf(start.position?.toString()) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    val position = SavedPosition.parse(address) ?: saved?.let(SavedPosition::parse)
    val now = start.copy(
        name = name.trim(),
        address = address.trim().ifEmpty { null }?.takeIf { SavedPosition.parse(it) == null },
        position = position,
    )
    val taken = now.isAdded && places.isTaken(now.name, start.id)
    val to = if (now.isAdded && now.name.isEmpty()) stringResource(R.string.place_uses_example) else now.words.to
    Panel(
        onDismiss = onDismiss,
        title = if (place == null) stringResource(R.string.place_new) else place.words.name,
        detail = stringResource(if (now.isAdded) R.string.place_uses else R.string.place_uses_waze, to),
        full = true,
        footer = {
            PanelButtons(
                confirm = stringResource(R.string.action_save),
                dismiss = stringResource(R.string.action_cancel),
                onConfirm = { actions.onSave(now) },
                onDismiss = onDismiss,
                enabled = !taken && (!now.isAdded || now.name.isNotEmpty()),
            )
        },
    ) {
        if (now.isAdded) {
            TitleField(name, stringResource(R.string.place_name), { name = it }, focus = place == null)
            if (taken) {
                Text(
                    stringResource(R.string.place_name_taken),
                    style = rowDetailStyle,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier
                        .padding(horizontal = OzerTheme.spacing.screen + 18.dp)
                        .padding(top = 6.dp)
                        .semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
        }
        RowGroup(Modifier.padding(top = if (now.isAdded) 10.dp else 0.dp)) {
            GroupFieldRow(
                value = address,
                label = stringResource(R.string.place_address),
                onChange = { address = it.replace('\n', ' ') },
                plainIcon = OzerIcons.Place,
            )
            PositionRow(
                position = position,
                locate = actions.locate,
                onPosition = {
                    saved = it?.toString()
                    // Coordinates that were written say where it is, and would win over what was found.
                    if (SavedPosition.parse(address) != null) address = ""
                },
            )
            if (now.isKnown) MapRow { actions.onMap(now) }
        }
        if (place != null && place.isAdded) {
            RowGroup(Modifier.padding(top = 10.dp)) {
                GroupRow(
                    title = stringResource(R.string.place_delete),
                    plainIcon = OzerIcons.Delete,
                    onClick = { deleting = true },
                )
            }
        }
    }
    if (deleting && place != null) {
        DeleteDialog(
            place = place,
            waiting = waiting,
            onDelete = { actions.onDelete(place) },
            onDismiss = { deleting = false },
        )
    }
}

/**
 * Where a place is: saved as where the phone is now, once it was asked, or taken away again. [why] says what it is for.
 */
@Composable
internal fun PositionRow(
    position: SavedPosition?,
    locate: suspend () -> Located,
    onPosition: (SavedPosition?) -> Unit,
    why: String = stringResource(R.string.place_here_body),
) {
    val scope = rememberCoroutineScope()
    var looking by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<Located.Unknown?>(null) }
    val find = {
        looking = true
        problem = null
        scope.launch {
            try {
                when (val found = locate()) {
                    is Located.Here -> onPosition(found.position)
                    is Located.Unknown -> problem = found
                }
            } finally {
                looking = false
            }
        }
        Unit
    }
    val failed = problem?.let { it.meters?.let { m -> stringResource(it.why, m) } ?: stringResource(it.why) }
    GroupRow(
        title = stringResource(
            when {
                looking -> R.string.place_looking
                position != null -> R.string.place_position
                else -> R.string.place_here
            },
        ),
        detail = when {
            looking -> null
            failed != null -> failed
            position != null -> stringResource(R.string.place_position_body)
            else -> why
        },
        detailColor = MaterialTheme.colorScheme.run { if (failed != null && !looking) error else onSurfaceVariant },
        plainIcon = if (looking) null else OzerIcons.MyLocation,
        leading = if (looking) {
            { LoadingIndicator(Modifier.size(40.dp)) }
        } else {
            null
        },
        trailing = if (position == null || looking) {
            null
        } else {
            {
                ActionIcon(OzerIcons.Close, stringResource(R.string.place_position_remove), {
                    problem = null
                    onPosition(null)
                })
            }
        },
        tone = if (position == null && !looking) RowTone.ACTION else RowTone.PLAIN,
        onClick = find.takeIf { !looking },
    )
}

@Composable
private fun MapRow(onMap: () -> Boolean) {
    var none by remember { mutableStateOf(false) }
    GroupRow(
        title = stringResource(R.string.place_map),
        detail = if (none) stringResource(R.string.place_no_map) else null,
        plainIcon = OzerIcons.Map,
        onClick = { none = !onMap() },
    )
}

@Composable
private fun DeleteDialog(place: SavedPlace, waiting: Int, onDelete: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.place_delete_ask, place.words.name)) },
        text = if (waiting == 0) {
            null
        } else {
            {
                Column {
                    Text(
                        if (waiting == 1) {
                            stringResource(R.string.place_delete_waits)
                        } else {
                            stringResource(R.string.place_delete_wait, waiting)
                        },
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDelete) { Text(stringResource(R.string.action_delete)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

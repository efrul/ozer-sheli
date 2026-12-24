package io.github.efrul.ozersheli.ui.automations

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.designsystem.component.GroupFieldRow
import io.github.efrul.ozersheli.designsystem.component.GroupRow
import io.github.efrul.ozersheli.designsystem.component.GroupTitle
import io.github.efrul.ozersheli.designsystem.component.RowGroup
import io.github.efrul.ozersheli.designsystem.component.RowTone
import io.github.efrul.ozersheli.designsystem.component.TitleField
import io.github.efrul.ozersheli.designsystem.component.rowDetailStyle
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.ui.common.MicButton
import io.github.efrul.ozersheli.ui.common.rememberDictation

/**
 * "כשאומרים" of a command's page (docs/design/screens.md §7): the [ways] to say it, edited in place. The first is its
 * name, in the large field, which is dictated into as well: what the phone writes down there is what it will write when
 * the command is said. The others come under it, with an empty one at their end for another. [note] says what is worth
 * knowing about the words, and [onOther] goes back to a time or a place.
 */
@Composable
internal fun ColumnScope.CommandWords(
    ways: List<String>,
    note: String?,
    onWay: (Int, String) -> Unit,
    onOther: (() -> Unit)?,
) {
    val first = ways.firstOrNull().orEmpty()
    // A command is said in one breath: what is heard comes in the place of what was there.
    val dictation = rememberDictation { onWay(0, it) }
    val listening = dictation.state.listening
    val mic: (@Composable () -> Unit)? = if (dictation.state.available) {
        { MicButton(listening, dictation.toggle) }
    } else {
        null
    }
    GroupTitle(stringResource(R.string.command_when))
    TitleField(
        value = if (listening) dictation.state.heard else first,
        label = stringResource(if (listening) R.string.note_dictating else R.string.command_words),
        onChange = { onWay(0, it) },
        focus = true,
        singleLine = false,
        readOnly = listening,
        trailing = mic,
    )
    if (note != null) {
        Text(
            text = note,
            style = rowDetailStyle,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .padding(horizontal = OzerTheme.spacing.screen + 6.dp)
                .padding(top = 8.dp)
                .semantics { liveRegion = LiveRegionMode.Polite },
        )
    }
    val others = ways.drop(1)
    if (others.isEmpty() && onOther == null) return
    RowGroup(Modifier.padding(top = 10.dp)) {
        others.forEachIndexed { i, way ->
            GroupFieldRow(
                value = way,
                label = stringResource(R.string.command_another_way),
                onChange = { onWay(i + 1, it) },
                singleLine = true,
            )
        }
        if (onOther != null) {
            GroupRow(
                title = stringResource(R.string.command_other_when),
                plainIcon = OzerIcons.Schedule,
                tone = RowTone.ACTION,
                onClick = onOther,
            )
        }
    }
}

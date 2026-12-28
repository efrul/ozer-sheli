package io.github.efrul.ozersheli.ui.common

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons

/**
 * Over the checked rows of a list, which stand under the others: how many there are ("מסומנים (3)"), taking the checks
 * off all of them, and clearing them. [actions] is false while the list is only read, or something else is done in it.
 */
@Composable
internal fun DoneHeader(
    count: Int,
    onUncheck: () -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
    actions: Boolean = true,
) {
    val content = LocalContentColor.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .padding(start = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(R.string.list_done_header, count),
            style = MaterialTheme.typography.titleSmall,
            color = content.copy(alpha = 0.75f),
            modifier = Modifier
                .weight(1f)
                .semantics { heading() },
        )
        if (actions) {
            ActionIcon(OzerIcons.ClearDone, stringResource(R.string.list_tool_uncheck), onUncheck)
            TextButton(onClick = onClear, colors = ButtonDefaults.textButtonColors(contentColor = content)) {
                Text(stringResource(R.string.list_clear_done))
            }
        }
    }
}

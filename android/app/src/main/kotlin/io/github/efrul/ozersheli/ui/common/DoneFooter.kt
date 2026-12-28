package io.github.efrul.ozersheli.ui.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.efrul.ozersheli.R

/**
 * Under a list, or a note's checklist: how many of its rows are checked, or that [all] are, and a button that clears
 * them. In a note [color] and [action] are its own.
 */
@Composable
internal fun DoneFooter(
    count: Int,
    all: Boolean,
    onClear: (() -> Unit)?,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    action: Color = MaterialTheme.colorScheme.primary,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .padding(start = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = if (all) {
                stringResource(
                    R.string.list_all_done,
                )
            } else {
                stringResource(R.string.list_done_header, count)
            },
            style = MaterialTheme.typography.titleSmall,
            color = color,
        )
        if (onClear != null) {
            TextButton(onClick = onClear, colors = ButtonDefaults.textButtonColors(contentColor = action)) {
                Text(stringResource(R.string.list_clear_done))
            }
        }
    }
}

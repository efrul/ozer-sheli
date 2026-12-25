package io.github.efrul.ozersheli.ui.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons

/**
 * "סומנו (3)", which shows and hides the checked rows of a list or of a note, with a labelled button that clears them
 * (the design review, D29). Over a note, [color] and [quiet] are the note's own.
 */
@Composable
internal fun DoneHeader(
    count: Int,
    expanded: Boolean,
    onToggle: () -> Unit,
    onClear: (() -> Unit)?,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
    quiet: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        TextButton(onClick = onToggle, colors = ButtonDefaults.textButtonColors(contentColor = color)) {
            Text(
                text = stringResource(R.string.list_done_header, count),
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                modifier = Modifier.semantics { heading() },
            )
            Icon(
                painter = painterResource(if (expanded) OzerIcons.ExpandLess else OzerIcons.ExpandMore),
                contentDescription = stringResource(if (expanded) R.string.list_done_hide else R.string.list_done_show),
                modifier = Modifier
                    .padding(start = 6.dp)
                    .size(20.dp),
            )
        }
        if (expanded && onClear != null) {
            TextButton(onClick = onClear) { Text(stringResource(R.string.list_clear_done), color = quiet) }
        }
    }
}

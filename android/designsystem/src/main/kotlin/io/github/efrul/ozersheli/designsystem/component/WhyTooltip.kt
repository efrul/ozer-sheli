package io.github.efrul.ozersheli.designsystem.component

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.RichTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import io.github.efrul.ozersheli.designsystem.R

/** A button inside a [WhySuggestedTooltip], such as pin or unpin. */
class TooltipAction(val label: String, val onClick: () -> Unit)

/**
 * "למה זה מוצע?" (docs/design/screens.md §1): a long press on [content] shows [explanation] in a rich tooltip, with
 * an optional [action]. The tooltip stays until it is dismissed, so there is time to read it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WhySuggestedTooltip(
    explanation: String,
    modifier: Modifier = Modifier,
    action: TooltipAction? = null,
    content: @Composable () -> Unit,
) {
    val state = rememberTooltipState(isPersistent = true)
    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above),
        tooltip = {
            RichTooltip(
                title = { Text(stringResource(R.string.ds_why_suggested)) },
                action = action?.let { button ->
                    {
                        TextButton(
                            onClick = {
                                button.onClick()
                                state.dismiss()
                            },
                        ) { Text(button.label) }
                    }
                },
            ) { Text(explanation) }
        },
        state = state,
        modifier = modifier,
        content = content,
    )
}

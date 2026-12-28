@file:OptIn(ExperimentalMaterial3Api::class)

package io.github.efrul.ozersheli.ui.common

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.designsystem.component.rowDetailStyle
import io.github.efrul.ozersheli.designsystem.component.rowTitleStyle
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.designsystem.R as DsR

/**
 * A panel that comes up from the bottom over a screen, to pick or to review something (docs/design/README.md, "גיליונות"):
 * across the whole width, half the screen at first when it is long, dragged up to all of it and down to close.
 * [footer] stays at the bottom while the content scrolls, and [onBack] goes back from its second step to the first. A
 * content with a lazy list of its own does the scrolling itself, and says so by [scrolls].
 *
 * With something in it that would be lost, a touch outside, a drag down and "back" do not close it: they call [asks],
 * which asks whether to keep it ([LeaveDialog]).
 */
@Composable
fun Panel(
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    title: String? = null,
    detail: String? = null,
    full: Boolean = false,
    onBack: (() -> Unit)? = null,
    footer: (@Composable ColumnScope.() -> Unit)? = null,
    scrolls: Boolean = false,
    asks: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val ask by rememberUpdatedState(asks)
    // One function for as long as the panel is open: with another one the sheet would come up anew.
    val mayMove = remember { { to: SheetValue -> to != SheetValue.Hidden || ask?.invoke() == null } }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        modifier = modifier,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = full, confirmValueChange = mayMove),
        shape = RoundedCornerShape(topStart = PANEL_CORNER, topEnd = PANEL_CORNER),
        containerColor = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        dragHandle = { PanelHandle() },
    ) {
        BackHandler(enabled = asks != null) { ask?.invoke() }
        if (title != null) PanelTitle(title, detail, onBack = onBack)
        Column(
            modifier = Modifier
                .weight(1f, fill = false)
                .then(
                    if (scrolls) Modifier else Modifier.verticalScroll(rememberScrollState()).padding(bottom = 20.dp),
                ),
            content = content,
        )
        footer?.invoke(this)
    }
}

@Composable
private fun PanelHandle() {
    val name = stringResource(DsR.string.ds_sheet_handle)
    Box(
        Modifier
            .semantics { contentDescription = name }
            .fillMaxWidth()
            .heightIn(min = 26.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(width = 34.dp, height = 4.dp)
                .background(MaterialTheme.colorScheme.outlineVariant, CircleShape),
        )
    }
}

/** The title of a [Panel], with an optional line under it, and a button before it when [onBack] is set. */
@Composable
fun PanelTitle(title: String, detail: String? = null, modifier: Modifier = Modifier, onBack: (() -> Unit)? = null) {
    val start = if (onBack == null) OzerTheme.spacing.screen + 6.dp else 4.dp
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = start, end = OzerTheme.spacing.screen + 6.dp)
            .padding(top = if (onBack == null) 2.dp else 0.dp, bottom = if (onBack == null) 10.dp else 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) ActionIcon(OzerIcons.Back, stringResource(R.string.nav_back), onBack)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                title,
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                modifier = Modifier.semantics { heading() },
            )
            if (!detail.isNullOrBlank()) {
                Text(detail, style = rowDetailStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/**
 * The two buttons at the bottom of a [Panel]: a way back first, and what it is for last, side by side. [inset] keeps
 * the screen's margins around them, for where nothing else does. The first can be something else that is done here, with
 * a [canDismiss] of its own.
 */
@Composable
fun PanelButtons(
    confirm: String?,
    dismiss: String?,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    inset: Boolean = true,
    canDismiss: Boolean = true,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (inset) {
                    Modifier
                        .padding(horizontal = OzerTheme.spacing.screen)
                        .padding(top = 8.dp, bottom = 16.dp)
                } else {
                    Modifier
                },
            ),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (dismiss != null) {
            FilledTonalButton(onClick = onDismiss, enabled = canDismiss, modifier = Modifier.panelButton(this)) {
                ButtonText(dismiss)
            }
        }
        if (confirm != null) {
            Button(onClick = onConfirm, enabled = enabled, modifier = Modifier.panelButton(this)) {
                ButtonText(confirm)
            }
        }
    }
}

private fun Modifier.panelButton(row: RowScope): Modifier = with(row) {
    this@panelButton
        .weight(1f)
        .heightIn(min = 50.dp)
}

@Composable
private fun ButtonText(text: String) {
    Text(text, style = rowTitleStyle.copy(fontWeight = FontWeight.Medium), textAlign = TextAlign.Center)
}

private val PANEL_CORNER = 28.dp

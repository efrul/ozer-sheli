package io.github.efrul.ozersheli.ui.common

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.res.stringResource
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.data.model.AlertStyle
import io.github.efrul.ozersheli.designsystem.component.GroupRow
import io.github.efrul.ozersheli.designsystem.component.RowGroup
import io.github.efrul.ozersheli.designsystem.component.RowTone
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons

/** How alerts come unless their own reminder or event says otherwise: the settings' choice, for every editor of the app. */
val LocalAlertStyle = compositionLocalOf { AlertStyle.SOUND }

/** How an alert comes, in a few words: "במסך מלא, עם צלצול". */
@StringRes
internal fun alertStyleLabel(style: AlertStyle): Int = when (style) {
    AlertStyle.QUIET -> R.string.alert_style_quiet
    AlertStyle.SOUND -> R.string.alert_style_sound
    AlertStyle.RING -> R.string.alert_style_ring
    AlertStyle.FULL -> R.string.alert_style_full
}

@StringRes
private fun alertStyleBody(style: AlertStyle): Int = when (style) {
    AlertStyle.QUIET -> R.string.alert_style_quiet_body
    AlertStyle.SOUND -> R.string.alert_style_sound_body
    AlertStyle.RING -> R.string.alert_style_ring_body
    AlertStyle.FULL -> R.string.alert_style_full_body
}

@DrawableRes
internal fun alertStyleIcon(style: AlertStyle): Int = when (style) {
    AlertStyle.QUIET -> OzerIcons.ExpandMore
    AlertStyle.SOUND -> OzerIcons.Notifications
    AlertStyle.RING -> OzerIcons.Alarm
    AlertStyle.FULL -> OzerIcons.Smartphone
}

/** [chosen] in words, and for null what the settings say, [usual]: "כמו בהגדרות: עם צליל". */
@Composable
private fun alertStyleText(chosen: AlertStyle?, usual: AlertStyle): String {
    val label = stringResource(alertStyleLabel(chosen ?: usual))
    return if (chosen == null) stringResource(R.string.alert_style_usual_now, label) else label
}

/** The row of an editor that says how its alert comes, and opens [AlertStylePanel]. */
@Composable
internal fun AlertStyleRow(chosen: AlertStyle?, onClick: () -> Unit) {
    val usual = LocalAlertStyle.current
    GroupRow(
        title = stringResource(R.string.alert_style_title),
        detail = alertStyleText(chosen, usual),
        plainIcon = alertStyleIcon(chosen ?: usual),
        onClick = onClick,
    )
}

/**
 * How a reminder or an event alerts (docs/design/screens.md §5): quietly in the shade, with a sound, ringing until it is
 * stopped, or over the whole screen. With [usual], what the settings say comes first and is the choice of null.
 */
@Composable
internal fun AlertStylePanel(
    chosen: AlertStyle?,
    onPick: (AlertStyle?) -> Unit,
    onDismiss: () -> Unit,
    usual: AlertStyle? = null,
) {
    val options: List<AlertStyle?> = (if (usual == null) emptyList() else listOf(null)) + AlertStyle.entries
    Panel(onDismiss = onDismiss, full = true, title = stringResource(R.string.alert_style_title)) {
        RowGroup {
            options.forEach { style ->
                GroupRow(
                    title = stringResource(style?.let(::alertStyleLabel) ?: R.string.alert_style_usual),
                    detail = stringResource(style?.let(::alertStyleBody) ?: alertStyleLabel(usual!!)),
                    plainIcon = style?.let(::alertStyleIcon) ?: OzerIcons.Settings,
                    tone = if (style == chosen) RowTone.HIGHLIGHT else RowTone.PLAIN,
                    trailingIcon = OzerIcons.Check.takeIf { style == chosen },
                    onClick = { onPick(style) },
                )
            }
        }
    }
}

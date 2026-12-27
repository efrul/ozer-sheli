package io.github.efrul.ozersheli.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.designsystem.component.GroupRow
import io.github.efrul.ozersheli.designsystem.component.RowGroup
import io.github.efrul.ozersheli.designsystem.component.RowTone
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons

/** When an event's alert comes, in [minutes] before it; null for none. */
@Composable
internal fun alertText(minutes: Int?): String = when (minutes) {
    null -> stringResource(R.string.alert_none)
    0 -> stringResource(R.string.alert_at_time)
    DAY -> stringResource(R.string.alert_day_before)
    else -> offsetText(minutes * SECONDS)
}

/** The alert of an event for the whole day, in minutes before its midnight: a time of that day, or of the day before. */
@Composable
internal fun dayAlertText(minutes: Int?): String = when (minutes) {
    null -> stringResource(R.string.alert_none)
    DAY_MORNING -> stringResource(R.string.alert_morning)
    DAY_EVE -> stringResource(R.string.alert_eve)
    else -> alertText(minutes)
}

/**
 * The choice of an event's alert: none, a few ready times before it, or any other ([OffsetDialog]). An event for the
 * whole day ([allDay]) has no hour to count from, so its choices are the morning of the day and the evening before it.
 * For one more alert, [beside] are those the event has: they are not offered again, and neither is "none".
 */
@Composable
internal fun AlertPanel(
    title: String,
    chosen: Int?,
    onPick: (Int?) -> Unit,
    onDismiss: () -> Unit,
    allDay: Boolean = false,
    beside: List<Int>? = null,
) {
    var asking by rememberSaveable { mutableStateOf(false) }
    val ready = if (allDay) DAY_ALERTS else ALERTS
    val times = (ready + listOfNotNull(chosen)).distinct().sorted() - beside.orEmpty().toSet()
    val options: List<Int?> = if (beside == null) listOf(null) + times else times
    Panel(onDismiss = onDismiss, full = true, title = title) {
        RowGroup {
            options.forEach { minutes ->
                GroupRow(
                    title = if (allDay) dayAlertText(minutes) else alertText(minutes),
                    plainIcon = if (minutes == null) OzerIcons.Close else OzerIcons.Notifications,
                    tone = if (minutes == chosen && beside == null) RowTone.HIGHLIGHT else RowTone.PLAIN,
                    trailingIcon = OzerIcons.Check.takeIf { minutes == chosen && beside == null },
                    onClick = { onPick(minutes) },
                )
            }
            if (!allDay) {
                GroupRow(
                    title = stringResource(R.string.offset_other),
                    plainIcon = OzerIcons.Edit,
                    onClick = { asking = true },
                )
            }
        }
    }
    if (asking) OffsetDialog(before = chosen ?: 0, onBefore = onPick, onDismiss = { asking = false })
}

private const val SECONDS = 60
private const val DAY = 24 * 60

/** Nine in the morning of the day, in minutes before its midnight. */
internal const val DAY_MORNING = -9 * 60

/** Eight in the evening before the day. */
internal const val DAY_EVE = 4 * 60
private val ALERTS = listOf(0, 10, 30, 60, DAY)
private val DAY_ALERTS = listOf(DAY_MORNING, DAY_EVE)

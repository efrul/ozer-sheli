package io.github.efrul.ozersheli.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.data.model.AlertStyle
import io.github.efrul.ozersheli.data.prefs.CalendarDates
import io.github.efrul.ozersheli.data.prefs.CalendarSettings
import io.github.efrul.ozersheli.designsystem.component.GroupTitle
import io.github.efrul.ozersheli.designsystem.component.RowGroup
import io.github.efrul.ozersheli.designsystem.component.rowDetailStyle
import io.github.efrul.ozersheli.designsystem.component.rowTitleStyle
import io.github.efrul.ozersheli.ui.common.AlertPanel
import io.github.efrul.ozersheli.ui.common.AlertStylePanel
import io.github.efrul.ozersheli.ui.common.SideChoice
import io.github.efrul.ozersheli.ui.common.alertStyleLabel
import io.github.efrul.ozersheli.ui.common.alertText
import kotlin.math.roundToInt

/**
 * "לוח שנה וזמנים" (docs/design/screens.md §12): which dates the calendar shows and what it shows beside our events, how
 * a date is chosen, how reminders and events alert, and the zmanim.
 */
@Composable
internal fun CalendarPage(
    state: SettingsUiState,
    actions: SettingsActions,
    onPickCity: () -> Unit,
    onPickChip: () -> Unit,
) {
    val calendar = state.calendar
    var alerting by rememberSaveable { mutableStateOf(false) }
    var styling by rememberSaveable { mutableStateOf(false) }
    var measuring by rememberSaveable { mutableStateOf(false) }
    fun change(now: CalendarSettings) = actions.onCalendar(now)
    GroupTitle(stringResource(R.string.settings_calendar_group))
    RowGroup {
        ChoiceRow(
            title = stringResource(R.string.settings_calendar_dates),
            options = CalendarDates.entries,
            chosen = calendar.dates,
            onChoose = { change(calendar.copy(dates = it)) },
        ) { stringResource(datesLabel(it)) }
        ChoiceRow(
            title = stringResource(R.string.settings_calendar_pick),
            options = listOf(true, false),
            chosen = calendar.pickHebrew,
            onChoose = { change(calendar.copy(pickHebrew = it)) },
        ) { stringResource(if (it) R.string.event_hebrew else R.string.event_gregorian) }
        SwitchRow(
            title = stringResource(R.string.settings_calendar_device),
            body = stringResource(
                if (state.calendarReadable) {
                    R.string.settings_calendar_device_body
                } else {
                    R.string.settings_calendar_device_ask
                },
            ),
            checked = calendar.deviceEvents && state.calendarReadable,
            onChange = { on ->
                change(calendar.copy(deviceEvents = on))
                if (on && !state.calendarReadable) actions.onGrantCalendar()
            },
        )
        SwitchRow(
            title = stringResource(R.string.settings_calendar_reminders),
            body = stringResource(R.string.settings_calendar_reminders_body),
            checked = calendar.reminders,
            onChange = { change(calendar.copy(reminders = it)) },
        )
        SettingRow(
            title = stringResource(R.string.settings_open_calendar),
            body = null,
            onClick = actions.onOpenCalendar,
        )
    }
    GroupTitle(stringResource(R.string.settings_alerts_group))
    RowGroup {
        SettingRow(
            title = stringResource(R.string.alert_style_title),
            body = stringResource(alertStyleLabel(state.alertStyle)),
            onClick = { styling = true },
        )
        if (state.alertStyle == AlertStyle.FULL && !state.fullScreenAllowed) {
            SettingRow(
                title = stringResource(R.string.settings_full_screen),
                body = stringResource(R.string.settings_full_screen_body),
                onClick = actions.onAllowFullScreen,
            )
        }
        SettingRow(
            title = stringResource(R.string.settings_calendar_alert),
            body = alertText(calendar.alert),
            onClick = { alerting = true },
        )
    }
    GroupTitle(stringResource(R.string.zmanim_title))
    RowGroup {
        SettingRow(stringResource(R.string.settings_zmanim_city), cityLabel(state), onPickCity)
        val byElevation = state.zmanimCity.byElevation
        ChoiceRow(
            title = stringResource(R.string.settings_zmanim_sun),
            options = listOf(true, false),
            chosen = byElevation,
            onChoose = actions.onZmanimByElevation,
            detail = stringResource(
                if (byElevation) R.string.settings_zmanim_height_body else R.string.settings_zmanim_plain_body,
            ),
        ) { stringResource(if (it) R.string.settings_zmanim_by_height else R.string.settings_zmanim_plain) }
        if (byElevation) {
            // Where the phone is, the height is of the town around it, and goes with it.
            SettingRow(
                title = stringResource(R.string.settings_zmanim_height),
                body = stringResource(R.string.settings_zmanim_meters, state.zmanimCity.elevation.roundToInt()),
                onClick = { measuring = true }.takeUnless { state.zmanimHere },
            )
        }
        SettingRow(
            title = stringResource(R.string.settings_home_chip),
            body = stringResource(chipLabel(state.homeZmanChip)),
            onClick = onPickChip,
        )
        SettingRow(stringResource(R.string.settings_open_zmanim), null, actions.onOpenZmanim)
    }
    if (measuring) {
        HeightDialog(
            meters = state.zmanimCity.elevation.roundToInt(),
            known = state.zmanimHeightKnown,
            onMeters = {
                measuring = false
                actions.onZmanimElevation(it)
            },
            onDismiss = { measuring = false },
        )
    }
    if (styling) {
        AlertStylePanel(
            chosen = state.alertStyle,
            onPick = { style ->
                styling = false
                if (style != null) {
                    actions.onAlertStyle(style)
                    if (style == AlertStyle.FULL && !state.fullScreenAllowed) actions.onAllowFullScreen()
                }
            },
            onDismiss = { styling = false },
        )
    }
    if (alerting) {
        AlertPanel(
            title = stringResource(R.string.settings_calendar_alert),
            chosen = calendar.alert,
            onPick = {
                alerting = false
                change(calendar.copy(alert = it))
            },
            onDismiss = { alerting = false },
        )
    }
}

/** A setting of a few short choices, side by side under its name. [detail] says under them what is chosen. */
@Composable
internal fun <T> ChoiceRow(
    title: String,
    options: List<T>,
    chosen: T,
    onChoose: (T) -> Unit,
    detail: String? = null,
    label: @Composable (T) -> String,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = MaterialTheme.shapes.extraSmall,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 12.dp)) {
            Text(title, style = rowTitleStyle, modifier = Modifier.padding(bottom = 8.dp))
            SideChoice(
                options = options,
                chosen = chosen,
                onChoose = onChoose,
                modifier = Modifier.fillMaxWidth(),
                track = MaterialTheme.colorScheme.surfaceContainerHighest,
                label = label,
            )
            if (detail != null) {
                Text(
                    detail,
                    style = rowDetailStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
    }
}

private fun datesLabel(dates: CalendarDates): Int = when (dates) {
    CalendarDates.BOTH -> R.string.settings_calendar_both
    CalendarDates.HEBREW -> R.string.event_hebrew
    CalendarDates.GREGORIAN -> R.string.event_gregorian
}

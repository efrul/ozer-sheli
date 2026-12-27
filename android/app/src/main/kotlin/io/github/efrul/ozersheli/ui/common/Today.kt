package io.github.efrul.ozersheli.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.delay
import java.time.Clock
import java.time.Duration
import java.time.LocalDate
import java.time.ZonedDateTime

/**
 * Today by [clock], and the next day once it comes: at midnight while the screen is open, and when the user comes back to
 * an app that stayed open in the background since yesterday.
 */
@Composable
internal fun rememberToday(clock: Clock): LocalDate {
    var today by remember(clock) { mutableStateOf(LocalDate.now(clock)) }
    LifecycleResumeEffect(clock) {
        today = LocalDate.now(clock)
        onPauseOrDispose {}
    }
    LaunchedEffect(clock, today) {
        delay(Duration.between(ZonedDateTime.now(clock), today.plusDays(1).atStartOfDay(clock.zone)).toMillis())
        today = LocalDate.now(clock)
    }
    return today
}

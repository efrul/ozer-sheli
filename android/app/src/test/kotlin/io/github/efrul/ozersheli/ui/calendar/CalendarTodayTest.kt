package io.github.efrul.ozersheli.ui.calendar

import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.data.db.OzerDatabase
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.designsystem.theme.StylePresets
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

/** The calendar that stayed open in the background is on today when the user comes back to it on another day. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "he-rIL-ldrtl-w411dp-h891dp-xhdpi", application = Application::class)
class CalendarTodayTest {
    @get:Rule
    val compose = createComposeRule()

    private val zone = ZoneId.of("Asia/Jerusalem")
    private val today = LocalDate.of(2026, 12, 16)
    private val clock = object : Clock() {
        var now: Instant = ZonedDateTime.of(2026, 12, 16, 22, 0, 0, 0, zone).toInstant()

        override fun instant() = now

        override fun getZone() = this@CalendarTodayTest.zone

        override fun withZone(zone: ZoneId): Clock = fixed(now, zone)
    }
    private val graph = AppGraph(ApplicationProvider.getApplicationContext(), clock, OzerDatabase::inMemory)
    private val phone = object : LifecycleOwner {
        override val lifecycle = LifecycleRegistry(this)
    }
    private val added = mutableListOf<LocalDate>()

    @After
    fun close() = graph.appScope.cancel()

    private fun start(day: LocalDate?) {
        compose.runOnUiThread { phone.lifecycle.currentState = Lifecycle.State.RESUMED }
        compose.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides phone) {
                OzerTheme(preset = StylePresets.Expressive, darkTheme = false, dynamicColor = false) {
                    CalendarDestination(
                        graph = graph,
                        onBack = {},
                        onAdd = { added += it },
                        onEdit = {},
                        onReminder = {},
                        onZmanim = {},
                        onSettings = {},
                        start = day,
                    )
                }
            }
        }
        compose.waitUntil(10_000) {
            compose.onAllNodesWithContentDescription(ADD).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun backTomorrow() {
        compose.runOnIdle { phone.lifecycle.currentState = Lifecycle.State.CREATED }
        clock.now += Duration.ofHours(10)
        compose.runOnIdle { phone.lifecycle.currentState = Lifecycle.State.RESUMED }
    }

    private fun selected(): LocalDate {
        compose.onNodeWithContentDescription(ADD).performClick()
        return compose.runOnIdle { added.last() }
    }

    @Test
    fun todayIsAnotherDayTomorrow() {
        start(null)
        assertEquals(today, selected())
        backTomorrow()
        assertEquals(today.plusDays(1), selected())
    }

    @Test
    fun aDayThatWasChosenStays() {
        start(today.plusDays(9))
        backTomorrow()
        assertEquals(today.plusDays(9), selected())
    }

    private companion object {
        const val ADD = "אירוע חדש"
    }
}

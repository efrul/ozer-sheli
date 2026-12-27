package io.github.efrul.ozersheli.automations

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.platform.CalendarEntry
import io.github.efrul.ozersheli.platform.CalendarSource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** What the calendar's triggers hear: what was added, changed and removed since the last look, and nothing else. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class CalendarFollowerTest {
    private var today = LocalDate.parse("2026-12-20")
    private val entries = mutableListOf<CalendarEntry>()
    private val events = mutableListOf<Map<String, Any?>>()
    private var rearmed = 0
    private var failing = false
    private var phone = true
    private val watched = mutableListOf<Boolean>()
    private val followed = MutableStateFlow(true)
    private val own = MutableStateFlow(0)
    private val snapshots = PrefsCalendarSnapshots(
        ApplicationProvider.getApplicationContext<Context>().getSharedPreferences("seen", Context.MODE_PRIVATE),
    )

    private val calendar = object : CalendarSource {
        override fun canRead() = true

        override suspend fun events(day: LocalDate) = entries.filter { it.start.toLocalDate() == day }
    }

    private val follower = CalendarFollower(
        followed = followed,
        ownChanges = own,
        shown = MutableStateFlow(true),
        phoneWatch = object : PhoneCalendarWatch {
            override fun set(on: Boolean) {
                watched += on
            }
        },
        snapshots = snapshots,
        calendar = calendar,
        source = { phone },
        today = { today },
        dispatch = { events += it },
        rearm = {
            if (failing) error("no engine")
            rearmed++
        },
    )

    private fun entry(id: Long, title: String, start: String) = LocalDateTime.parse(start).let {
        val begin = it.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        CalendarEntry(title, it, it.plusHours(1), eventId = id, beginMillis = begin, endMillis = begin + 3_600_000)
    }

    private fun told() = events.map { it["state"] to it["title"] }.also { events.clear() }

    @Test
    fun whatIsThereAtFirstIsNoChange() = runTest {
        entries += entry(1, "רופא", "2026-12-21T08:00")
        follower.changed()
        assertEquals(emptyList<Any>(), told())
        assertEquals(1, rearmed)
        // A sync that changed no event.
        follower.changed()
        assertEquals(1, rearmed)
    }

    @Test
    fun addedChangedAndRemoved() = runTest {
        entries += entry(1, "רופא", "2026-12-21T08:00")
        follower.changed()
        entries += entry(2, "חוג", "2026-12-22T17:00")
        follower.changed()
        assertEquals(listOf("added" to "חוג"), told())
        entries[0] = entry(1, "רופא", "2026-12-21T09:00")
        follower.changed()
        assertEquals(listOf("changed" to "רופא"), told())
        entries.removeAt(1)
        follower.changed()
        assertEquals(listOf<Pair<Any?, Any?>>("removed" to "אירוע"), told())
        assertEquals(4, rearmed)
    }

    @Test
    fun aChangeThatCouldNotBeArmedIsSeenAgain() = runTest {
        entries += entry(1, "רופא", "2026-12-21T10:00")
        follower.changed()
        entries[0] = entry(1, "רופא", "2026-12-21T09:00")
        failing = true
        assertTrue(runCatching { follower.changed() }.isFailure)
        failing = false
        follower.changed()
        assertEquals(2, rearmed)
        assertEquals(listOf("changed" to "רופא"), told())
    }

    @Test
    fun aDayThatPassesChangesNothing() = runTest {
        entries += entry(1, "רופא", "2026-12-20T08:00")
        // Beyond the days that are looked at now, and among them tomorrow.
        entries += entry(2, "טיול", "2027-02-18T08:00")
        follower.changed()
        today = today.plusDays(1)
        follower.changed()
        assertEquals(emptyList<Any>(), told())
    }

    @Test
    fun aCalendarThatWasTurnedOnIsNotNewEvents() = runTest {
        phone = false
        follower.changed()
        phone = true
        entries += entry(1, "רופא", "2026-12-21T08:00")
        follower.changed()
        assertEquals(emptyList<Any>(), told())
        assertEquals(2, rearmed)
    }

    @Test
    fun theCalendarIsWatchedOnlyWhileAnAutomationNeedsIt() = runTest {
        follower.start(backgroundScope)
        advanceTimeBy(1_000)
        assertTrue(watched.last())
        assertNotNull(snapshots.get())
        entries += entry(1, "רופא", "2026-12-21T08:00")
        own.value++
        advanceTimeBy(1_000)
        assertEquals(listOf("added" to "רופא"), told())
        followed.value = false
        advanceTimeBy(1_000)
        assertEquals(false, watched.last())
        assertNull(snapshots.get())
    }
}

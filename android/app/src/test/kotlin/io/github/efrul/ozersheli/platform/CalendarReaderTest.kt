package io.github.efrul.ozersheli.platform

import android.Manifest
import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.provider.CalendarContract.Instances
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.LocalDate

/** The days of a month that have events, for its dots (docs/design/screens.md §14). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class CalendarReaderTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val reader = CalendarReader(app)
    private val from = LocalDate.parse("2026-11-29")
    private val until = LocalDate.parse("2027-01-03")

    /** The phone's calendar: occurrences by their first and last Julian day, asked for by days as the real one is. */
    class FakeCalendar : ContentProvider() {
        override fun onCreate() = true

        override fun query(
            uri: Uri,
            columns: Array<String>?,
            where: String?,
            args: Array<String>?,
            sort: String?,
        ): Cursor {
            asked += uri.toString()
            val (first, last) = uri.pathSegments.takeLast(2).map { it.toLong() }
            val cursor = MatrixCursor(checkNotNull(columns))
            occurrences.filter { (start, end) -> start <= last && end >= first }.forEach { (start, end) ->
                val row = cursor.newRow()
                columns.forEach { column ->
                    row.add(
                        when (column) {
                            Instances.TITLE -> "אירוע"
                            Instances.START_DAY -> start
                            Instances.END_DAY -> end
                            Instances.EVENT_LOCATION -> null
                            else -> 0
                        },
                    )
                }
            }
            return cursor
        }

        override fun getType(uri: Uri): String? = null

        override fun insert(uri: Uri, values: ContentValues?): Uri? = null

        override fun delete(uri: Uri, where: String?, args: Array<String>?) = 0

        override fun update(uri: Uri, values: ContentValues?, where: String?, args: Array<String>?) = 0
    }

    private fun julian(date: String) = LocalDate.parse(date).toEpochDay() + 2_440_588

    private fun calendarHas(vararg events: Pair<String, String>) {
        asked.clear()
        occurrences = events.map { (first, last) -> julian(first) to julian(last) }
        Robolectric.setupContentProvider(FakeCalendar::class.java, "com.android.calendar")
    }

    @Test
    fun `the days with events are those that a question about each day finds, in one query`() = runBlocking {
        shadowOf(app).grantPermissions(Manifest.permission.READ_CALENDAR)
        calendarHas(
            "2026-12-02" to "2026-12-02",
            // Over midnight, and three days long.
            "2026-12-16" to "2026-12-17",
            "2026-12-20" to "2026-12-22",
            // Over the first and the last day of the month's view, and all of it outside.
            "2026-11-20" to "2026-11-30",
            "2027-01-02" to "2027-01-08",
            "2027-01-03" to "2027-01-03",
        )
        val month = generateSequence(from) { it.plusDays(1) }.takeWhile { it.isBefore(until) }.toList()
        val each = month.filter { reader.events(it).isNotEmpty() }.toSet()
        asked.clear()

        assertEquals(each, reader.daysWithEvents(from, until))
        assertEquals(1, asked.size)
        assertEquals(
            listOf("11-29", "11-30", "12-02", "12-16", "12-17", "12-20", "12-21", "12-22", "01-02"),
            each.sorted().map { it.toString().drop(5) },
        )
    }

    @Test
    fun `without access to the calendar nothing is asked`() = runBlocking {
        calendarHas("2026-12-02" to "2026-12-02")
        assertEquals(emptySet<LocalDate>(), reader.daysWithEvents(from, until))
        assertEquals(emptyList<String>(), asked)
    }

    private companion object {
        val asked = mutableListOf<String>()
        var occurrences = emptyList<Pair<Long, Long>>()
    }
}

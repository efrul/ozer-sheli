package io.github.efrul.ozersheli.executors

import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.engine.BuiltinContext
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.annotation.Config
import java.time.LocalDateTime

/** `content.query` over a fake of a provider, and [ResolverRows] over a provider registered in Robolectric. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class ContentQueryTest {
    private val context = BuiltinContext(LocalDateTime.parse("2026-12-18T20:00"))

    /** A step counter's table: a row a day, as the phone's provider keeps it. */
    private val days = (10..18).map { mapOf("_id" to it.toLong(), "date" to "2026-12-$it", "steps" to it * 1000L) }

    private class FakeRows(private val rows: List<Map<String, Any?>>) : ContentRows {
        val asked = mutableListOf<Pair<RowsRequest, Int>>()

        override fun read(request: RowsRequest, max: Int): RowsRead {
            asked += request to max
            return RowsRead.Ok(rows.take(max))
        }
    }

    @Test
    fun `where keeps the matching rows, and first is the first of them`() = runTest {
        val rows = FakeRows(days)
        val args = mapOf(
            "uri" to "content://com.example.steps/step",
            "where" to mapOf("date" to "2026-12-17"),
            "limit" to 1L,
        )
        val result = ContentQuery(rows).invoke(args, context)
        assertTrue(result.error, result.ok)
        assertEquals(mapOf("_id" to 17L, "date" to "2026-12-17", "steps" to 17000L), result.data["first"])
        assertEquals(1, result.data["count"])
        assertEquals("com.example.steps", result.data["authority"])
        val (request, max) = rows.asked.single()
        assertEquals("content://com.example.steps/step", request.uri)
        assertTrue("a filter reads past the limit, to find the row", max > days.size)
    }

    @Test
    fun `the provider's own arguments are passed, and lines are read`() = runTest {
        val rows = FakeRows(days)
        val args = mapOf(
            "uri" to "content://com.example.steps/step",
            "projection" to listOf("date", "steps"),
            "selection" to "steps > ?",
            "args" to listOf("12000"),
            "sort" to "date DESC",
            "limit" to 2L,
            "line" to "{date}: {steps}",
            "title" to "הצעדים:",
        )
        val result = ContentQuery(rows).invoke(args, context)
        val (request, max) = rows.asked.single()
        assertEquals(listOf("date", "steps"), request.projection)
        assertEquals("steps > ?", request.selection)
        assertEquals(listOf("12000"), request.args)
        assertEquals("date DESC", request.sort)
        assertEquals(2, max)
        assertEquals("הצעדים:\n2026-12-10: 10000\n2026-12-11: 11000", result.data["text"])
        assertEquals(2, (result.data["rows"] as List<*>).size)
    }

    @Test
    fun `no row is an answer, or a failure when it is required`() = runTest {
        val args = mapOf("uri" to "content://com.example.steps/step", "where" to mapOf("date" to "2027-01-01"))
        val empty = ContentQuery(FakeRows(days)).invoke(args, context)
        assertTrue(empty.ok)
        assertEquals(0, empty.data["count"])
        assertFalse(empty.data.containsKey("first"))
        val required = ContentQuery(FakeRows(days)).invoke(args + ("require" to true), context)
        assertEquals("content.query: not_found", required.error)
    }

    @Test
    fun `a uri that is not a provider's, and a provider's refusal, fail`() = runTest {
        val notContent = ContentQuery(FakeRows(days)).invoke(mapOf("uri" to "https://example.com"), context)
        assertEquals("content.query: bad_request", notContent.error)
        val denied = ContentQuery { _, _ -> RowsRead.Failed("denied") }
            .invoke(mapOf("uri" to "content://com.example.steps/step"), context)
        assertEquals("content.query: denied", denied.error)
        assertEquals("missing uri", ContentQuery(FakeRows(days)).invoke(emptyMap(), context).error)
    }

    @Test
    fun `a provider's rows are read with their types, up to the limit`() {
        Robolectric.setupContentProvider(StepsProvider::class.java, "com.example.steps")
        val resolver = ApplicationProvider.getApplicationContext<Application>().contentResolver
        val read = ResolverRows(resolver).read(RowsRequest("content://com.example.steps/step"), max = 2)
        val rows = (read as RowsRead.Ok).rows
        assertEquals(2, rows.size)
        assertEquals(mapOf("date" to "2026-12-17", "steps" to 8214L, "km" to 6.5, "note" to null), rows[0])
        assertNull("a binary column is left out", rows[0]["photo"])
        assertEquals(
            RowsRead.Failed("not_found"),
            ResolverRows(resolver).read(RowsRequest("content://com.example.missing/x"), max = 5),
        )
        val denied = ResolverRows(resolver).read(RowsRequest("content://com.example.steps/secret"), max = 5)
        assertEquals(RowsRead.Failed("denied"), denied)
    }

    /** A provider with a typed table, and a path that needs a permission. */
    class StepsProvider : ContentProvider() {
        override fun onCreate() = true

        override fun query(
            uri: Uri,
            projection: Array<out String>?,
            selection: String?,
            selectionArgs: Array<out String>?,
            sortOrder: String?,
        ): Cursor {
            if (uri.lastPathSegment == "secret") throw SecurityException("requires a permission")
            return MatrixCursor(arrayOf("date", "steps", "km", "note", "photo")).apply {
                addRow(arrayOf<Any?>("2026-12-17", 8214L, 6.5, null, byteArrayOf(1, 2)))
                addRow(arrayOf<Any?>("2026-12-18", 3100L, 2.4, "", byteArrayOf(3)))
                addRow(arrayOf<Any?>("2026-12-19", 0L, 0.0, null, null))
            }
        }

        override fun getType(uri: Uri): String? = null

        override fun insert(uri: Uri, values: ContentValues?): Uri? = null

        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0

        override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
    }
}

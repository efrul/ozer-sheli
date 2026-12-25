package io.github.efrul.ozersheli.engine

import io.github.efrul.ozersheli.skills.LocalizedText
import io.github.efrul.ozersheli.skills.RowsSpec
import io.github.efrul.ozersheli.skills.RunSpec
import io.github.efrul.ozersheli.skills.Tool
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.time.LocalDateTime

/** `rows` (pack-format.md §5.10): one row for each item of a list in the result, with the item as `item`. */
class RowsTest {
    private val now = LocalDateTime.parse("2026-12-16T16:00")

    private fun tool(rows: RowsSpec) = Tool(
        id = "calls.with",
        name = LocalizedText("שיחות"),
        run = RunSpec(builtin = "calllog.find"),
        rows = rows,
    )

    private val items = listOf(
        mapOf("name" to "יעל כהן", "detail" to "היום ב-14:32 · לא נענתה", "callTo" to "ליעל כהן"),
        // No name: no row, since the title has nothing to show.
        mapOf("detail" to "אתמול ב-09:10"),
        // No callTo: a row without a request.
        mapOf("name" to "מספר חסוי", "detail" to "ביום שני ב-08:00"),
    )

    private fun scope(result: Map<String, Any?>) = Scope.of(emptyMap(), now).with("result", result)

    @Test
    fun `a row for each item that has a title, with the fields that have a value`() {
        val spec = RowsSpec(
            each = "result.items",
            title = LocalizedText("{item.name}"),
            detail = LocalizedText("{item.detail}"),
            icon = "call",
            request = LocalizedText("להתקשר {item.callTo}"),
        )
        val rows = SayRenderer().rows(tool(spec), scope(mapOf("items" to items)))
        assertEquals(
            listOf(
                ResultRow("יעל כהן", "היום ב-14:32 · לא נענתה", icon = "call", request = "להתקשר ליעל כהן"),
                ResultRow("מספר חסוי", "ביום שני ב-08:00", icon = "call"),
            ),
            rows,
        )
    }

    @Test
    fun `an item that its builtin gave a call has it beside the row's request`() {
        val spec = RowsSpec(
            each = "result.items",
            title = LocalizedText("{item.name}"),
            request = LocalizedText("תחנה {item.code}"),
        )
        val stops = listOf(
            mapOf("name" to "הדקל", "code" to "2186", "call" to "להתקשר למוקד הקווים של תחנה 2186"),
            mapOf("name" to "רכבת", "code" to "700", "call" to null),
        )
        val rows = SayRenderer().rows(tool(spec), scope(mapOf("items" to stops)))
        assertEquals(listOf("להתקשר למוקד הקווים של תחנה 2186", null), rows.map { it.call })
        assertEquals("תחנה 2186", rows.first().request)
    }

    @Test
    fun `no list, or not a list, gives no rows, and many are cut at twenty`() {
        val spec = RowsSpec(each = "result.items", title = LocalizedText("{item.name}"), badge = "{item.line}")
        assertEquals(emptyList<ResultRow>(), SayRenderer().rows(tool(spec), scope(emptyMap())))
        assertEquals(emptyList<ResultRow>(), SayRenderer().rows(tool(spec), scope(mapOf("items" to "71"))))
        val many = (1..30).map { mapOf("name" to "קו $it", "line" to "$it") }
        val rows = SayRenderer().rows(tool(spec), scope(mapOf("items" to many)))
        assertEquals(20, rows.size)
        assertEquals(ResultRow("קו 1", badge = "1"), rows.first())
    }
}

package io.github.efrul.ozersheli.executors

import io.github.efrul.ozersheli.data.model.HistoryEntry
import io.github.efrul.ozersheli.data.repo.HebrewText
import io.github.efrul.ozersheli.data.repo.HistoryRepository
import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import io.github.efrul.ozersheli.engine.Values
import io.github.efrul.ozersheli.platform.HebrewDates
import java.time.Instant
import java.time.LocalDate

/**
 * `history.last { query?, date? }`: what was asked before, the newest first → `count`, `text` and `items`, a row for each
 * request (`text`, `detail` with when and what was answered). With `query`, the requests with these words in them or in
 * the answer ("תחפשו בהיסטוריה פיצה"), and with `date`, those of that day ("מה ביקשתי אתמול"). Without either, the last
 * one alone is said. A request about the history itself is not one of them.
 */
class HistoryLast(private val history: HistoryRepository, private val enabled: suspend () -> Boolean) : Builtin {
    override val id = "history.last"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val query = Args.string(args, "query")?.trim()?.ifEmpty { null }
        val said = Args.string(args, "date")?.trim()?.ifEmpty { null }
        val day = said?.let { Values.parseDate(it) ?: return BuiltinResult.fail("bad date: $it") }
        val today = context.now.toLocalDate()
        val found = history.all().asReversed().filter { entry ->
            entry.toolId != TOOL && (day == null || at(entry, context).toLocalDate() == day) &&
                (query == null || has(entry, query))
        }
        val rows = found.distinctBy { it.text }.take(MAX)
        val text = when {
            found.isEmpty() && !enabled() -> "ההיסטוריה כבויה בהגדרות, ולכן הבקשות לא נשמרות."
            else -> text(found, query, day, today, context)
        }
        return BuiltinResult(
            data = mapOf(
                "count" to found.size,
                "text" to text,
                "items" to rows.map { entry ->
                    mapOf(
                        "text" to entry.text,
                        "detail" to listOfNotNull(whenSaid(entry, today, context), answer(entry)).joinToString(" · "),
                    )
                },
            ),
        )
    }

    private fun text(
        found: List<HistoryEntry>,
        query: String?,
        day: LocalDate?,
        today: LocalDate,
        context: BuiltinContext,
    ): String {
        val where = day?.let { Agenda.dayLabel(it, today) }
        val newest = found.firstOrNull() ?: return when {
            query != null -> "לא מצאתי בקשה קודמת על $query."
            where != null -> "לא מצאתי בקשות של $where."
            else -> "עוד אין בקשות קודמות."
        }
        val about = query?.let { " על $it" }.orEmpty()
        return when {
            (query == null && where == null) || found.size == 1 -> {
                val answered = answer(newest)?.let { " עניתי: $it" }.orEmpty()
                "ביקשתם ${whenSaid(newest, today, context)}: \"${newest.text}\".$answered"
            }

            else -> "${found.size} בקשות$about${where?.let { " $it" }.orEmpty()}. האחרונה: \"${newest.text}\"."
        }
    }

    private fun has(entry: HistoryEntry, query: String): Boolean {
        val words = HebrewText.normalize(query).split(' ').filter { it.isNotEmpty() }
        val said = HebrewText.normalize(listOfNotNull(entry.text, entry.say).joinToString(" "))
        return words.all { it in said }
    }

    /** The first line of the answer, short enough for a row. */
    private fun answer(entry: HistoryEntry): String? {
        val line = entry.say?.lineSequence()?.firstOrNull { it.isNotBlank() }?.trim() ?: return null
        return if (line.length <= MAX_ANSWER) line else line.take(MAX_ANSWER).substringBeforeLast(' ') + "…"
    }

    private fun whenSaid(entry: HistoryEntry, today: LocalDate, context: BuiltinContext): String {
        val at = at(entry, context)
        return Agenda.dayLabel(at.toLocalDate(), today) + " ב-" + HebrewDates.time(at.toLocalTime())
    }

    private fun at(entry: HistoryEntry, context: BuiltinContext) =
        Instant.ofEpochMilli(entry.createdAt).atZone(context.zone).toLocalDateTime()

    private companion object {
        const val TOOL = "history.find"
        const val MAX = 10
        const val MAX_ANSWER = 80
    }
}

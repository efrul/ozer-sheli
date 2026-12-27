package io.github.efrul.ozersheli.executors

import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import io.github.efrul.ozersheli.wiki.WikiSource
import io.github.efrul.ozersheli.zim.Article
import io.github.efrul.ozersheli.zim.Lookup
import io.github.efrul.ozersheli.zim.Reading
import io.github.efrul.ozersheli.zim.ZimException
import java.io.IOException
import java.time.LocalDateTime

/**
 * What was read last, for "המשך" and for the answer to "לאיזו משמעות של תות הכוונה?". In memory only: it is what the user
 * and the assistant are talking about now, and after [OPEN_MINUTES] they are not.
 */
class WikiTalk {
    private class Now(val at: LocalDateTime, val reading: Reading?, val next: Int, val options: List<Article.Meaning>)

    @Volatile
    private var last: Now? = null

    /** [reading] was opened, and its first part said. */
    fun read(reading: Reading, now: LocalDateTime) {
        last = Now(now, reading, 1, emptyList())
    }

    /** It was asked which of [options] was meant. */
    fun asked(options: List<Article.Meaning>, now: LocalDateTime) {
        last = Now(now, null, 0, options)
    }

    /** The article that is being read, and the number of its next part; null when none is. */
    fun open(now: LocalDateTime): Pair<Reading, Int>? = at(now)?.let { on -> on.reading?.let { it to on.next } }

    /** The next part of what is being read was said. */
    fun advance(now: LocalDateTime) {
        last = at(now)?.let { Now(now, it.reading, it.next + 1, it.options) }
    }

    /** The one of the meanings that were offered which [said] names in full, whatever marks were lost on the way. */
    fun picked(said: String, now: LocalDateTime): Article.Meaning? =
        at(now)?.options?.firstOrNull { letters(it.title) == letters(said) }

    private fun at(now: LocalDateTime): Now? = last?.takeIf { now <= it.at.plusMinutes(OPEN_MINUTES) }

    private fun letters(text: String): String = text.filter { it.isLetterOrDigit() }

    private companion object {
        const val OPEN_MINUTES = 10L
    }
}

/**
 * `wiki.answer { query }`: what the file of Wikipedia that was chosen in the settings says of a name (ADR-0023) → `file`
 * (whether one was chosen: without one there is no `text`, and the pack searches the web), `found`, `title` (as the article
 * is called), `more` (whether "המשך" has more of it) and `text` ("פוטוסינתזה, מתוך ויקיפדיה. פוטוסינתזה היא…", or why there
 * is no answer). A name with a few meanings asks which: `text` "לאיזו משמעות של תות הכוונה?" and `items` to choose from
 * (`name`, `detail`, and the `request` that opens it).
 */
class WikiAnswer(private val wiki: WikiSource, private val talk: WikiTalk) : Builtin {
    override val id = "wiki.answer"

    private class Read(val source: String, val found: Lookup)

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val query = Args.string(args, "query") ?: return BuiltinResult.fail("missing query")
        val picked = talk.picked(query, context.now)
        val read = try {
            wiki.read { Read(it.title ?: WIKIPEDIA, if (picked != null) it.open(picked.path) else it.find(query)) }
        } catch (_: ZimException) {
            return none("קובץ ויקיפדיה שבטלפון פגום. אפשר לבחור קובץ אחר בהגדרות.")
        } catch (_: IOException) {
            return none("קובץ ויקיפדיה לא נמצא במקום שלו. אולי הוא הועבר, או שכרטיס הזיכרון הוצא.")
        } ?: return BuiltinResult(data = mapOf("file" to false, "found" to false, "more" to false))
        return when (val found = read.found) {
            is Lookup.Found -> article(found.article, read.source, context)
            is Lookup.Which -> which(found, context)
            Lookup.Nothing -> none("אין ערך על \"${query.trim()}\" ${inside(read.source)} שבטלפון.")
        }
    }

    /** "בוויקיפדיה": inside a word its first ו is written twice. */
    private fun inside(source: String): String = hebrewPrefix(if (source.startsWith("ו")) "בו" else "ב", source)

    private fun none(why: String) = BuiltinResult(
        data = mapOf("file" to true, "found" to false, "more" to false, "text" to why),
    )

    private fun article(article: Article, source: String, context: BuiltinContext): BuiltinResult {
        val reading = Reading.of(article)
        if (!context.dryRun) talk.read(reading, context.now)
        return BuiltinResult(
            data = mapOf(
                "file" to true,
                "found" to true,
                "title" to reading.title,
                "more" to (reading.parts.size > 1),
                "text" to "${reading.title}, מתוך $source.\n${reading.parts.first()}",
            ),
        )
    }

    private fun which(found: Lookup.Which, context: BuiltinContext): BuiltinResult {
        val options = found.options.take(MAX_OPTIONS)
        if (!context.dryRun) talk.asked(options, context.now)
        val names = options.map { it.title }
        val told = if (names.size <= MAX_TOLD) {
            hebrewJoin(names)
        } else {
            names.take(MAX_TOLD).joinToString(", ") + ", ועוד ${names.size - MAX_TOLD}"
        }
        return BuiltinResult(
            data = mapOf(
                "file" to true,
                "found" to true,
                "title" to found.title,
                "more" to false,
                "items" to options.map {
                    mapOf("name" to it.title, "detail" to it.text.ifBlank { null }, "request" to "מה זה ${it.title}")
                },
                "text" to "לאיזו משמעות של ${found.title} הכוונה? $told.",
            ),
        )
    }

    private companion object {
        const val WIKIPEDIA = "ויקיפדיה"

        /** What a card shows (pack-format.md §5.10), and how many of them are said. */
        const val MAX_OPTIONS = 20
        const val MAX_TOLD = 3
    }
}

/**
 * `wiki.next`: the next part of the article that `wiki.answer` opened → `open` (whether one is, from the last few minutes;
 * without it there is no `text`), `title`, `more` and `text` ("פוטוסינתזה, המשך. …", or that this was the end of it).
 */
class WikiNext(private val talk: WikiTalk) : Builtin {
    override val id = "wiki.next"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val (reading, next) =
            talk.open(context.now) ?: return BuiltinResult(data = mapOf("open" to false, "more" to false))
        val part = reading.parts.getOrNull(next)
        if (part != null && !context.dryRun) talk.advance(context.now)
        return BuiltinResult(
            data = mapOf(
                "open" to true,
                "title" to reading.title,
                "more" to (next + 1 < reading.parts.size),
                "text" to if (part == null) {
                    "זה כל מה שיש בקובץ על ${reading.title}."
                } else {
                    "${reading.title}, המשך.\n$part"
                },
            ),
        )
    }
}

package io.github.efrul.ozersheli.executors

import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import io.github.efrul.ozersheli.wiki.WikiSource
import io.github.efrul.ozersheli.zim.Article
import io.github.efrul.ozersheli.zim.Encyclopedia
import io.github.efrul.ozersheli.zim.Event
import io.github.efrul.ozersheli.zim.Fact
import io.github.efrul.ozersheli.zim.Lookup
import io.github.efrul.ozersheli.zim.Reading
import io.github.efrul.ozersheli.zim.ZimException
import java.io.IOException
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale
import kotlin.random.Random

/**
 * What was read last, for "המשך" and for the answer to "לאיזו משמעות של תות הכוונה?". In memory only: it is what the user
 * and the assistant are talking about now, and after [OPEN_MINUTES] they are not.
 */
class WikiTalk {
    private class Now(val at: LocalDateTime, val reading: Reading?, val next: Int, val options: List<Article.Meaning>)

    @Volatile
    private var last: Now? = null

    /** [reading] was opened, and its parts before [next] were said. */
    fun read(reading: Reading, now: LocalDateTime, next: Int = 1) {
        last = Now(now, reading, next, emptyList())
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

/** What the two tools that look a name up in the file share: the file, the meanings of a name, and why there is no answer. */
sealed class WikiLookup(private val wiki: WikiSource, protected val talk: WikiTalk) : Builtin {
    /** What the file calls itself, "ויקיפדיה", and the month it is of, "אוקטובר 2026". */
    protected class Source(val title: String, val month: String?)

    private class Read(val source: Source, val found: Lookup)

    /**
     * Looks [query] up, and answers with [say] of its article; of a name with a few meanings it asks which was meant, and
     * [request] is what a tap on one of them sends. [find] is for one that looks for more than a name.
     */
    protected suspend fun look(
        query: String,
        context: BuiltinContext,
        request: (String) -> String,
        find: (Encyclopedia) -> Lookup = { it.find(query) },
        say: (Article, Source) -> BuiltinResult,
    ): BuiltinResult {
        val picked = talk.picked(query, context.now)
        val read = try {
            wiki.read {
                val found = if (picked != null) it.open(picked.path) else find(it)
                Read(Source(it.title ?: WIKIPEDIA, month(it.date)), found)
            }
        } catch (_: ZimException) {
            return none("קובץ ויקיפדיה שבטלפון פגום. אפשר לבחור קובץ אחר בהגדרות.")
        } catch (_: IOException) {
            return none("קובץ ויקיפדיה לא נמצא במקום שלו. אולי הוא הועבר, או שכרטיס הזיכרון הוצא.")
        } ?: return BuiltinResult(data = mapOf("file" to false, "found" to false, "more" to false))
        return when (val found = read.found) {
            is Lookup.Found -> say(found.article, read.source)
            is Lookup.Which -> which(found, context, request)
            Lookup.Nothing -> none("אין ערך על \"${query.trim()}\" ${inside(read.source.title)} שבטלפון.")
        }
    }

    /** "בוויקיפדיה": inside a word its first ו is written twice. */
    private fun inside(source: String): String = hebrewPrefix(if (source.startsWith("ו")) "בו" else "ב", source)

    private fun month(date: String?): String? = try {
        date?.let { MONTH.format(LocalDate.parse(it)) }
    } catch (_: DateTimeParseException) {
        null
    }

    private fun none(why: String) = BuiltinResult(
        data = mapOf("file" to true, "found" to false, "more" to false, "text" to why),
    )

    private fun which(found: Lookup.Which, context: BuiltinContext, request: (String) -> String): BuiltinResult {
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
                    mapOf("name" to it.title, "detail" to it.text.ifBlank { null }, "request" to request(it.title))
                },
                "text" to "לאיזו משמעות של ${found.title} הכוונה? $told.",
            ),
        )
    }

    private companion object {
        const val WIKIPEDIA = "ויקיפדיה"
        val MONTH: DateTimeFormatter = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.forLanguageTag("he"))

        /** What a card shows (pack-format.md §5.10), and how many of them are said. */
        const val MAX_OPTIONS = 20
        const val MAX_TOLD = 3
    }
}

/**
 * `wiki.answer { query | random }`: what the file of Wikipedia that was chosen in the settings says of a name (ADR-0023) → `file`
 * (whether one was chosen: without one there is no `text`, and the pack searches the web), `found`, `title` (as the article
 * is called), `more` (whether "המשך" has more of it) and `text` ("פוטוסינתזה, מתוך ויקיפדיה. פוטוסינתזה היא…", or why there
 * is no answer). A name with a few meanings asks which: `text` "לאיזו משמעות של תות הכוונה?" and `items` to choose from
 * (`name`, `detail`, and the `request` that opens it). With `random` it is any article, of what is worth reading.
 */
class WikiAnswer(wiki: WikiSource, talk: WikiTalk, private val random: Random = Random.Default) :
    WikiLookup(wiki, talk) {
    override val id = "wiki.answer"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        if (Args.bool(args, "random") == true) {
            return look(ANY, context, request = { "מה זה $it" }, find = { it.any(random) }) { article, source ->
                article(article, source, context)
            }
        }
        val query = Args.string(args, "query") ?: return BuiltinResult.fail("missing query")
        return look(query, context, request = { "מה זה $it" }) { article, source -> article(article, source, context) }
    }

    private fun article(article: Article, source: Source, context: BuiltinContext): BuiltinResult {
        val reading = Reading.of(article)
        if (!context.dryRun) talk.read(reading, context.now)
        return BuiltinResult(
            data = mapOf(
                "file" to true,
                "found" to true,
                "title" to reading.title,
                "more" to (reading.parts.size > 1),
                "text" to "${reading.title}, מתוך ${source.title}.\n${reading.parts.first()}",
            ),
        )
    }

    private companion object {
        const val ANY = "משהו מעניין"
    }
}

/**
 * `wiki.fact { query, what, event? }`: one thing that the article of a name says ([Fact], by its id: `born_where`, `capital`) →
 * as `wiki.answer`, and `question` ("מקום הלידה של הרצל": what to search when there is no file). `text` is "מקום הלידה של
 * בנימין זאב הרצל, מתוך ויקיפדיה. פשט, האימפריה האוסטרית.", and "המשך" reads the article itself. [Event] is what
 * the query is of, when it was said before its name: `operation` of "קדש". With `what: day` the query says the day itself,
 * "יארצייט של הרמב״ם" ([Fact.ofDay]), and there is a `text` only when the file has it.
 */
class WikiFact(wiki: WikiSource, talk: WikiTalk) : WikiLookup(wiki, talk) {
    override val id = "wiki.fact"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val name = Args.string(args, "query")?.removeSuffix(" היום") ?: return BuiltinResult.fail("missing query")
        if (Args.string(args, "what") == DAY) {
            // The calendar did not have it. When the file does not either, there is nothing to add.
            val (fact, whose) = Fact.ofDay(name) ?: return NOT_THERE
            return answer(fact, whose, context).takeIf { it.data["found"] == true } ?: NOT_THERE
        }
        val query = Args.string(args, "event")?.let(Event::of)?.of(name) ?: name
        val what = Args.string(args, "what") ?: return BuiltinResult.fail("missing what")
        val fact = Fact.of(what) ?: return BuiltinResult.fail("unknown fact: $what")
        return answer(fact, query, context)
    }

    private suspend fun answer(fact: Fact, query: String, context: BuiltinContext): BuiltinResult {
        val answer = look(
            query,
            context,
            request = { fact.question(it) },
            find = { it.find(query, fact, context.now.toLocalDate()) },
        ) { article, source -> say(fact, article, source, context) }
        return answer.copy(data = mapOf("question" to fact.question(query.trim())) + answer.data)
    }

    private fun Fact.question(name: String) = "$label של $name"

    private companion object {
        const val DAY = "day"
        val NOT_THERE = BuiltinResult(data = mapOf("found" to false, "more" to false))
    }

    private fun say(fact: Fact, article: Article, source: Source, context: BuiltinContext): BuiltinResult {
        val reading = Reading.of(article)
        if (!context.dryRun) talk.read(reading, context.now, next = 0)
        val said = fact.of(article, context.now.toLocalDate())
        return BuiltinResult(
            data = mapOf(
                "file" to true,
                "found" to (said != null),
                "title" to article.title,
                "more" to reading.parts.isNotEmpty(),
                "question" to fact.question(article.title),
                "text" to when {
                    said == null -> "בערך שבקובץ לא מצאתי את ${fact.question(article.title)}."

                    said.whole -> "${article.title}, מתוך ${source.title}.\n${said.text}"

                    fact.changes && source.month != null ->
                        "${fact.question(article.title)}, מתוך ${source.title}.\n${said.text}, נכון ל${source.month}."

                    else -> "${fact.question(article.title)}, מתוך ${source.title}.\n${said.text.trimEnd('.')}."
                },
            ),
        )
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
                    // After one fact of it, the article is read from its start.
                    "${reading.title}${if (next == 0) "" else ", המשך"}.\n$part"
                },
            ),
        )
    }
}

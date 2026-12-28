package io.github.efrul.ozersheli.executors

import io.github.efrul.ozersheli.data.model.Note
import io.github.efrul.ozersheli.data.repo.HebrewText
import io.github.efrul.ozersheli.data.repo.ItemQuantity
import io.github.efrul.ozersheli.data.repo.ListsRepository
import io.github.efrul.ozersheli.data.repo.NotesRepository
import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult

/*
 * Notes builtins (docs/skills-system/builtins.md, "נתונים של העוזר"). Parameters and results are listed in each KDoc;
 * android/app/README.md has the full table.
 */

private fun Note.toData(): Map<String, Any?> = mapOf("id" to id, "title" to title, "text" to body, "pinned" to pinned)

/**
 * What was said for a note, as its title and its text: the words before a colon are the title ("קוד הכניסה: 4821"). A
 * time ("ב-08:30") is not one, nor is a long sentence that has a colon in it.
 */
internal fun titled(text: String): Pair<String, String> {
    val match = TITLED.matchEntire(text.trim()) ?: return "" to text
    return match.groupValues[1].trim() to match.groupValues[2].trim()
}

private val TITLED = Regex("""([^:\n]{2,30}):\s+(\S.*)""", RegexOption.DOT_MATCHES_ALL)

/**
 * `notes.create`: `text` (or `title` + `body`), optional `color`, `pinned` → `id`, `title`, `text`. Without a title, the
 * words before a colon are it. Undo deletes the note.
 */
class NotesCreate(private val notes: NotesRepository) : Builtin {
    override val id = "notes.create"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val text = Args.string(args, "body") ?: Args.string(args, "text").orEmpty()
        val given = Args.string(args, "title").orEmpty()
        val (title, body) = if (given.isEmpty()) titled(text) else given to text
        if (title.isEmpty() && body.isEmpty()) return BuiltinResult.fail("missing text")
        if (context.dryRun) return BuiltinResult(data = mapOf("title" to title, "text" to body))
        val note = notes.create(
            title = title,
            body = body,
            color = Args.string(args, "color"),
            pinned = Args.bool(args, "pinned") ?: false,
        )
        return BuiltinResult(data = note.toData(), undo = { notes.delete(note.id) })
    }
}

/**
 * `notes.append`: `text` and the note — `id`, or `note` (a title or words from it, "המתכון", or "האחרון" for the one
 * written last); without one, the most recently edited note that is not a list → `id`, `title`, `text`. In a list the
 * text is split into items, as `lists.add` does it. Undo takes back what was added.
 */
class NotesAppend(private val notes: NotesRepository, private val lists: ListsRepository) : Builtin {
    override val id = "notes.append"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val text = Args.string(args, "text") ?: return BuiltinResult.fail("missing text")
        val target = Args.long(args, "id")?.let { notes.get(it) }
            ?: Args.string(args, "note")?.let { if (saysLast(it)) notes.latest() else notes.findByTitle(it) }
            ?: Args.string(args, "title")?.let { notes.findByTitle(it) }
            ?: if (args["note"] == null && args["title"] == null) lastEdited() else null
        target ?: return BuiltinResult.fail("note not found")
        if (context.dryRun) return BuiltinResult(data = target.toData())
        if (target.checklist) {
            val added = lists.addItems(target.id, ItemSplitter.split(text))
            return BuiltinResult(data = target.toData(), undo = { lists.removeItems(added) })
        }
        val updated = notes.append(target.id, text) ?: return BuiltinResult.fail("note not found")
        return BuiltinResult(data = updated.toData(), undo = { notes.restore(target) })
    }

    private suspend fun lastEdited(): Note? = notes.search("").firstOrNull { !it.checklist }
}

/** "האחרון", "הפתק האחרון": the note written last, rather than one with that word in it (U68). */
internal fun saysLast(note: String): Boolean =
    HebrewText.normalize(note).split(' ').filter { it.isNotEmpty() }.let { words ->
        words.isNotEmpty() && words.all { it in LAST_WORDS }
    }

private val LAST_WORDS = setOf(
    "האחרון", "האחרונה", "אחרון", "אחרונה", "הפתק", "פתק", "לפתק", "שכתבתי", "ששמרתי",
)

/**
 * `notes.delete`: the note — `id`, or `note` (its title or words from it, "החניה", or "האחרון" for the one written
 * last) → `id`, `title`, `text` of the note it deleted. It goes to the trash, from where it can be taken out, and its
 * reminder is deleted. Undo puts both back. Fails when no note matches, rather than deleting another.
 */
class NotesDelete(private val notes: NotesRepository, private val trash: NoteTrash) : Builtin {
    override val id = "notes.delete"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val note = Args.string(args, "note")
        val target = Args.long(args, "id")?.let { notes.get(it) }
            ?: note?.takeIf(::saysLast)?.let { notes.latest() }
            // An item of a list by that name is not the list: only its title names it.
            ?: note?.let { said -> notes.findByTitle(said) ?: notes.search(said).firstOrNull { !it.checklist } }
            ?: return BuiltinResult.fail("note not found")
        if (context.dryRun) return BuiltinResult(data = target.toData())
        val thrown = trash.throwOut(listOf(target.id))
        return BuiltinResult(data = target.toData(), undo = { trash.takeBack(thrown) })
    }
}

/**
 * `notes.search`: `query` → `count`, `items` (id, title, text), and `summary` when something was found ("מצאתי 2
 * פתקים: …"); without `summary` the tool's `default` text is said. Without `query` ("הצג את הפתקים"), every note,
 * the latest first, without the lists (`lists.all`), and a `summary` that counts them ("יש 5 פתקים. האחרונים: …", or
 * "אין עדיין פתקים.").
 */
class NotesSearch(private val notes: NotesRepository) : Builtin {
    override val id = "notes.search"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val query = Args.string(args, "query")
        val all = notes.search(query.orEmpty())
        val found = if (query == null) all.filterNot { it.checklist } else all.sortedBy { it.checklist }
        val data = mutableMapOf<String, Any?>("count" to found.size, "items" to found.map { it.toData() })
        val names = found.take(3).map { nameOf(it) }
        data["summary"] = when {
            query == null -> when (found.size) {
                0 -> "אין עדיין פתקים."
                1 -> "יש פתק אחד: ${names.first()}"
                in 2..3 -> "יש ${found.size} פתקים: ${hebrewJoin(names)}"
                else -> "יש ${found.size} פתקים. האחרונים: ${hebrewJoin(names)}"
            }

            found.isEmpty() -> null

            found.size == 1 -> "מצאתי פתק אחד: ${names.first()}"

            else -> "מצאתי ${found.size} פתקים: ${hebrewJoin(names)}"
        }
        return BuiltinResult(data = data.filterValues { it != null })
    }

    /** What to call [note]: its title, or else its first line, which in a checklist is the first row. */
    private suspend fun nameOf(note: Note): String {
        if (note.title.isNotBlank()) return note.title
        val line = note.body.lineSequence().firstOrNull { it.isNotBlank() }
            ?: notes.items(note.id).firstOrNull { it.text.isNotBlank() }?.let(ItemQuantity::inline)
            ?: return "פתק ריק"
        return line.trim().let { if (it.length <= MAX_NAME) it else it.take(MAX_NAME).substringBeforeLast(' ') + "…" }
    }

    private companion object {
        /** A longer first line stops at the end of a word, with "…". */
        const val MAX_NAME = 40
    }
}

/**
 * `notes.read`: what one note says. `id`, or `note` (a title or words from it, or "האחרון"); without one, the note
 * written last → `id`, `title`, `text`, `count` (the rows left in a checklist) and `summary`, the title and the text, or
 * the rows that are not ticked. A long note stops at the end of a word (`more`: true). Fails when no note matches.
 */
class NotesRead(private val notes: NotesRepository) : Builtin {
    override val id = "notes.read"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val said = Args.string(args, "note")
        val asked = Args.long(args, "id")
        val note = when {
            asked != null -> notes.get(asked)
            said == null || saysLast(said) -> notes.latest()
            else -> notes.findByTitle(said) ?: notes.search(said).minByOrNull { it.checklist }
        } ?: return BuiltinResult.fail("note not found")
        val rows = if (note.checklist) notes.items(note.id).filter { it.text.isNotBlank() } else emptyList()
        val left = rows.filterNot { it.done }
        val body = when {
            left.isNotEmpty() -> hebrewJoin(left.map(ItemQuantity::inline))
            rows.isNotEmpty() -> "הכול מסומן."
            else -> note.body.trim()
        }
        val shown = if (body.length <= MAX_READ) body else body.take(MAX_READ).substringBeforeLast(' ') + "…"
        val summary = when {
            note.title.isBlank() -> shown.ifEmpty { "הפתק ריק." }
            shown.isEmpty() -> "${note.title}. אין בפתק עוד טקסט."
            else -> "${note.title}: $shown"
        }
        return BuiltinResult(
            data = note.toData() +
                mapOf("count" to left.size, "summary" to summary, "more" to (shown.length < body.length)),
        )
    }

    private companion object {
        /** About a minute read aloud. The whole note is in its screen. */
        const val MAX_READ = 700
    }
}

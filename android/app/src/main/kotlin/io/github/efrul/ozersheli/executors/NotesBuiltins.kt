package io.github.efrul.ozersheli.executors

import io.github.efrul.ozersheli.data.model.Note
import io.github.efrul.ozersheli.data.repo.HebrewText
import io.github.efrul.ozersheli.data.repo.NotesRepository
import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult

/*
 * Notes builtins (docs/skills-system/builtins.md, "נתונים של העוזר"). Parameters and results are listed in each KDoc;
 * android/app/README.md has the full table.
 */

private fun Note.toData(): Map<String, Any?> = mapOf("id" to id, "title" to title, "text" to body, "pinned" to pinned)

/** `notes.create`: `text` (or `title` + `body`), optional `color`, `pinned` → `id`, `title`, `text`. Undo deletes it. */
class NotesCreate(private val notes: NotesRepository) : Builtin {
    override val id = "notes.create"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val title = Args.string(args, "title").orEmpty()
        val body = Args.string(args, "body") ?: Args.string(args, "text").orEmpty()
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
 * `notes.append`: `text` and the note — `id`, or `note` (a title or words from it, "המתכון"); without one, the
 * most recently edited note → `id`, `title`, `text`. Undo restores the previous text.
 */
class NotesAppend(private val notes: NotesRepository) : Builtin {
    override val id = "notes.append"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val text = Args.string(args, "text") ?: return BuiltinResult.fail("missing text")
        val target = Args.long(args, "id")?.let { notes.get(it) }
            ?: Args.string(args, "note")?.let { notes.findByTitle(it) }
            ?: Args.string(args, "title")?.let { notes.findByTitle(it) }
            ?: if (args["note"] == null && args["title"] == null) notes.search("").firstOrNull() else null
        target ?: return BuiltinResult.fail("note not found")
        if (context.dryRun) return BuiltinResult(data = target.toData())
        val updated = notes.append(target.id, text) ?: return BuiltinResult.fail("note not found")
        return BuiltinResult(data = updated.toData(), undo = { notes.restore(target) })
    }
}

/** "האחרון", "הפתק האחרון": the note written last, rather than one with that word in it (U68). */
internal fun saysLast(note: String): Boolean =
    HebrewText.normalize(note).split(' ').filter { it.isNotEmpty() }.let { words ->
        words.isNotEmpty() && words.all { it in LAST_WORDS }
    }

private val LAST_WORDS = setOf("האחרון", "האחרונה", "אחרון", "אחרונה", "הפתק", "פתק", "שכתבתי", "ששמרתי")

/**
 * `notes.delete`: the note — `id`, or `note` (its title or words from it, "החניה", or "האחרון" for the one written
 * last) → `id`, `title`, `text` of the note it deleted. Undo puts it back. Fails when no note matches, rather than
 * deleting another.
 */
class NotesDelete(private val notes: NotesRepository) : Builtin {
    override val id = "notes.delete"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val note = Args.string(args, "note")
        val target = Args.long(args, "id")?.let { notes.get(it) }
            ?: note?.takeIf(::saysLast)?.let { notes.latest() }
            ?: note?.let { notes.findByTitle(it) ?: notes.search(it).firstOrNull() }
            ?: return BuiltinResult.fail("note not found")
        if (context.dryRun) return BuiltinResult(data = target.toData())
        // The rows and labels go with the note (CASCADE), so undo puts back a snapshot of all of it.
        val snapshot = notes.snapshot(target.id)
        notes.delete(target.id)
        return BuiltinResult(data = target.toData(), undo = {
            snapshot?.let { notes.restore(it) }
                ?: notes.restore(target)
        })
    }
}

/**
 * `notes.search`: `query` → `count`, `items` (id, title, text), and `summary` when something was found ("מצאתי 2
 * פתקים: …"); without `summary` the tool's `default` text is said. Without `query` ("הצג את הפתקים"), every note,
 * the latest first, and a `summary` that counts them ("יש 5 פתקים. האחרונים: …", or "אין עדיין פתקים.").
 */
class NotesSearch(private val notes: NotesRepository) : Builtin {
    override val id = "notes.search"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val query = Args.string(args, "query")
        val found = notes.search(query.orEmpty())
        val data = mutableMapOf<String, Any?>("count" to found.size, "items" to found.map { it.toData() })
        val names = found.take(3).map { note -> note.title.ifBlank { note.body.lineSequence().first().take(40) } }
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
}

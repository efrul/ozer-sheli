package io.github.efrul.ozersheli.ui.notes

import io.github.efrul.ozersheli.data.model.NoteItem
import io.github.efrul.ozersheli.data.model.Reminder
import io.github.efrul.ozersheli.data.repo.ItemQuantity
import io.github.efrul.ozersheli.executors.ItemSplitter
import io.github.efrul.ozersheli.ui.common.Dictated
import io.github.efrul.ozersheli.ui.common.DictatedWords

/** The note being edited. id 0 = not saved yet. */
data class NoteDraft(
    val id: Long = 0,
    val title: String = "",
    val body: String = "",
    val color: String? = null,
    val pinned: Boolean = false,
    val loaded: Boolean = false,
    /**
     * A list (docs/design/screens.md §6): [items] are its rows in their order, where one that is checked keeps its place,
     * and on the screen the checked ones are under the others ([open], [done]). A row that was added since the note was
     * opened has an id below 0 for as long as it is open.
     */
    val checklist: Boolean = false,
    val items: List<NoteItem> = emptyList(),
    val labels: List<String> = emptyList(),
    /** The reminder on the note, while it is pending. */
    val reminder: Reminder? = null,
    /** What was typed is written in the database. */
    val saved: Boolean = true,
    /** It was put away in the archive. */
    val archived: Boolean = false,
    /** It is in the trash, where it can only be read, taken out or deleted for good. */
    val trashed: Boolean = false,
    /** What was written before the last change, for "ביטול", and what was taken back last. */
    val before: Written? = null,
    val after: Written? = null,
    /** Where the writing goes on, when it moves without a tap; the field that takes it clears it. */
    val writeIn: Cursor? = null,
    /** It was there, and was deleted for good elsewhere. */
    val gone: Boolean = false,
    /** The id of the row that was added last: none gets the id of one that was taken out, which may come back. */
    val lastId: Long = 0,
) {
    val isEmpty: Boolean
        get() = title.isBlank() && body.isBlank() && items.all { it.text.isBlank() } && labels.isEmpty() &&
            reminder == null

    val open: List<NoteItem> get() = items.filterNot { it.done }
    val done: List<NoteItem> get() = items.filter { it.done }

    /** What is written: what "ביטול" takes back, and not the note's color or pin. */
    val written: Written get() = Written(title, body, checklist, items)
}

/** The words of a note, and its rows. */
data class Written(
    val title: String = "",
    val body: String = "",
    val checklist: Boolean = false,
    val items: List<NoteItem> = emptyList(),
) {
    /** Where the last thing that is not as in [old] ends here; null when only the order or the checks are different. */
    fun changeFrom(old: Written): Cursor? {
        if (title != old.title) return Cursor(NoteField.Title, endOfChange(old.title, title))
        if (body != old.body) return Cursor(NoteField.Body, endOfChange(old.body, body))
        val texts = old.items.associate { it.id to it.text }
        val row = items.lastOrNull { !it.done && texts[it.id] != it.text }
        if (row != null) return Cursor(NoteField.Row(row.id), endOfChange(texts[row.id].orEmpty(), row.text))
        val left = items.mapTo(HashSet()) { it.id }
        val gone = old.items.indexOfFirst { it.id !in left }.takeIf { it >= 0 } ?: return null
        val before = old.items.take(gone).lastOrNull { it.id in left } ?: return null
        return Cursor(NoteField.Row(before.id), before.text.length)
    }
}

/** A place to write in. */
sealed interface NoteField {
    data object Title : NoteField

    data object Body : NoteField

    data class Row(val id: Long) : NoteField

    /** The row that adds. */
    data object Add : NoteField
}

/** The place [at] in the text of a [field]. */
data class Cursor(val field: NoteField, val at: Int)

/** Where what is new in [new] ends. */
private fun endOfChange(old: String, new: String): Int {
    val same = old.commonPrefixWith(new).length
    return new.length - old.drop(same).commonSuffixWith(new.drop(same)).length
}

/** A new row in the place [at], by default the last. */
private fun NoteDraft.newRow(text: String, quantity: String? = null, at: Int = items.size): NoteDraft {
    val row = NoteItem(id = lastId - 1, noteId = id, text = text, quantity = quantity)
    return copy(items = items.take(at) + row + items.drop(at), lastId = row.id)
}

/** Adds a row after the others, with the quantity that is in [text] at its side ("2 חלב"); blank text adds nothing. */
internal fun NoteDraft.addRow(text: String): NoteDraft {
    val (words, quantity) = ItemQuantity.split(text)
    return if (words.isEmpty()) this else newRow(words, quantity)
}

/** Adds what was typed: one row per comma or line, as written ("חלב וביצים" stays one). */
internal fun NoteDraft.addTyped(text: String): NoteDraft = addRows(text.split('\n', ','))

private fun NoteDraft.addRows(texts: List<String>): NoteDraft = texts.fold(this, NoteDraft::addRow)

/**
 * The words or the check of a row. A new line in its text ends it: what is after it goes on in a row of its own, so that
 * "Enter" starts the next row, and several lines that are pasted become several rows. In an empty row it does nothing.
 */
internal fun NoteDraft.setRow(row: NoteItem): NoteDraft {
    val at = items.indexOfFirst { it.id == row.id }
    if (at < 0 || row.text == "\n") return this
    val old = items[at].text
    val lines = row.text.split('\n')
    val first = copy(items = items.toMutableList().apply { set(at, row.copy(text = lines.first())) })
    if (lines.size == 1) return first
    val written = lines.drop(1).foldIndexed(first) { i, draft, line -> draft.newRow(line, at = at + 1 + i) }
    val last = written.items[at + lines.lastIndex]
    // What was after the cursor is still after it.
    val rest = old.length - (endOfChange(row.text, old))
    return written.copy(writeIn = Cursor(NoteField.Row(last.id), (last.text.length - rest).coerceAtLeast(0)))
}

/**
 * What was dictated: words go to the end of the text, the first ones of a dictation on a line of their own, or to rows of
 * a checklist, split as the assistant splits them, so that "חלב, ביצים ולחם" is three (the design review, D27); and a
 * correction takes back the last word, line or row. Of the rows only one that was added since the note was opened, typed
 * or said, is corrected by voice.
 */
internal fun NoteDraft.dictated(said: Dictated): NoteDraft = when (said) {
    is Dictated.Words ->
        if (checklist) addRows(ItemSplitter.split(said.text)) else copy(body = DictatedWords.add(body, said))

    Dictated.DropWord -> {
        val row = lastAdded
        val text = row?.let { DictatedWords.withoutLastWord(it.text) }
        when {
            !checklist -> copy(body = DictatedWords.withoutLastWord(body))
            row == null || text == null -> this
            text.isBlank() -> removeRow(row.id)
            else -> copy(items = items.map { if (it.id == row.id) it.copy(text = text) else it })
        }
    }

    Dictated.DropLine ->
        if (checklist) {
            lastAdded?.let { removeRow(it.id) } ?: this
        } else {
            copy(body = DictatedWords.withoutLastLine(body))
        }

    Dictated.Stop -> this
}

/** The open row that was added here last: their ids go down. */
private val NoteDraft.lastAdded: NoteItem? get() = open.filter { it.id < 0 }.minByOrNull { it.id }

/** Takes a row out. */
internal fun NoteDraft.removeRow(id: Long): NoteDraft = removeRows(setOf(id))

internal fun NoteDraft.removeRows(ids: Set<Long>): NoteDraft = copy(items = items.filterNot { it.id in ids })

/** One more of the row [id], or one less when not [up]. */
internal fun NoteDraft.step(id: Long, up: Boolean): NoteDraft = copy(
    items = items.map { if (it.id == id) it.copy(quantity = ItemQuantity.step(it.text, it.quantity, up)) else it },
)

/** "Delete" at the start of a row that is not the first of its part: its words go on in the row before it. */
internal fun NoteDraft.joinRow(id: Long): NoteDraft {
    val at = items.indexOfFirst { it.id == id }
    val before = items.take(at.coerceAtLeast(0)).lastOrNull { it.done == items[at].done } ?: return this
    val joined = before.copy(text = before.text + items[at].text)
    return copy(
        items = items.mapNotNull { row ->
            when (row.id) {
                id -> null
                before.id -> joined
                else -> row
            }
        },
        writeIn = Cursor(NoteField.Row(before.id), before.text.length),
    )
}

/** The writing goes on at the end of the row [id]. */
internal fun NoteDraft.writeAfter(id: Long): NoteDraft =
    copy(writeIn = items.firstOrNull { it.id == id }?.let { Cursor(NoteField.Row(id), it.text.length) })

/** The rows [ids] in this order, in the places that they have: the others, like those that are checked, keep theirs. */
internal fun NoteDraft.reorder(ids: List<Long>): NoteDraft {
    val moved = ids.mapNotNull { id -> items.firstOrNull { it.id == id } }
    val dragged = moved.mapTo(HashSet()) { it.id }
    val inTurn = moved.iterator()
    return copy(items = items.map { if (it.id in dragged) inTurn.next() else it })
}

/** Checks the rows [ids], or takes their checks off. */
internal fun NoteDraft.check(ids: Set<Long>, done: Boolean = true): NoteDraft =
    copy(items = items.map { if (it.id in ids) it.copy(done = done) else it })

/** Puts the checks back on [rows] as they were. */
internal fun NoteDraft.checksOf(rows: List<NoteItem>): NoteDraft {
    val checks = rows.associate { it.id to it.done }
    return copy(items = items.map { it.copy(done = checks[it.id] ?: it.done) })
}

/** Puts back [rows] that were taken out of [all], each in its place; what was added since stays last. */
internal fun NoteDraft.putBack(rows: List<NoteItem>, all: List<NoteItem>): NoteDraft {
    val here = items.mapTo(HashSet()) { it.id }
    val order = all.withIndex().associate { (at, row) -> row.id to at }
    return copy(items = (items + rows.filter { it.id !in here }).sortedBy { order[it.id] ?: all.size })
}

/** Takes out the rows that nothing is written in. */
internal fun NoteDraft.withoutBlankRows(): NoteDraft =
    if (items.any { it.text.isBlank() }) copy(items = items.filter { it.text.isNotBlank() }) else this

/** The lines of the text become the rows of a checklist, or the rows go back to the end of the text. */
internal fun NoteDraft.asChecklist(on: Boolean): NoteDraft = when {
    on == checklist -> this

    on -> body.lines().map { it.trim().removePrefix("-").removePrefix("•").trim() }.filter { it.isNotEmpty() }
        .fold(copy(checklist = true, body = "", items = emptyList())) { draft, line -> draft.addRow(line) }

    else -> copy(
        checklist = false,
        body = (listOf(body.trimEnd()) + (open + done).map(ItemQuantity::inline)).filter { it.isNotEmpty() }
            .joinToString("\n"),
        items = emptyList(),
    )
}

/** The note as text, to send to another app: a row that is checked is after the others, and has a check. */
internal fun NoteDraft.asText(): String =
    (listOf(title, body) + (open + done).map { (if (it.done) "✓ " else "• ") + ItemQuantity.inline(it) })
        .filter { it.isNotBlank() }
        .joinToString("\n")

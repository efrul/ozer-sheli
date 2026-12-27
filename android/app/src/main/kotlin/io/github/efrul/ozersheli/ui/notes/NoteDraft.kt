package io.github.efrul.ozersheli.ui.notes

import io.github.efrul.ozersheli.data.model.NoteItem
import io.github.efrul.ozersheli.data.model.Reminder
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
     * Checklist mode (docs/design/screens.md §4): [items] are its rows, in the order they were put in. Checked ones are
     * shown last, and go back to their place when the check is taken off. A row that is not saved yet has an id below 0.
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
        val before = old.items.take(gone).lastOrNull { !it.done } ?: return null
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

private fun NoteDraft.newRow(text: String, before: List<NoteItem> = items): NoteItem =
    NoteItem(id = minOf(0, before.minOfOrNull { it.id } ?: 0) - 1, noteId = id, text = text)

/** Adds a row after the others; blank text adds nothing. */
internal fun NoteDraft.addRow(text: String): NoteDraft {
    val clean = text.trim().ifEmpty { return this }
    return copy(items = items + newRow(clean))
}

/**
 * The words or the check of a row. A new line in its text ends it: what is after it goes on in a row of its own, so that
 * "Enter" starts the next row, and several lines that are pasted become several rows. In an empty row it does nothing.
 */
internal fun NoteDraft.setRow(row: NoteItem): NoteDraft {
    val at = items.indexOfFirst { it.id == row.id }
    if (at < 0 || row.text == "\n") return this
    val old = items[at].text
    val lines = row.text.split('\n')
    var rows = items.toMutableList().apply { set(at, row.copy(text = lines.first())) }.toList()
    if (lines.size == 1) return copy(items = rows)
    lines.drop(1).forEachIndexed { i, line ->
        rows = rows.toMutableList().apply { add(at + 1 + i, newRow(line, before = rows)) }
    }
    val last = rows[at + lines.lastIndex]
    // What was after the cursor is still after it.
    val rest = old.length - (endOfChange(row.text, old))
    return copy(items = rows, writeIn = Cursor(NoteField.Row(last.id), (last.text.length - rest).coerceAtLeast(0)))
}

/**
 * What was dictated: words go to the end of the text, the first ones of a dictation on a line of their own, or each line
 * of them to a new row of a checklist; and a correction takes back the last word, line or row.
 */
internal fun NoteDraft.dictated(said: Dictated): NoteDraft = when (said) {
    is Dictated.Words ->
        if (checklist) {
            said.text.lines().fold(this) { draft, line -> draft.addRow(line.trimStart(',', '.', ' ')) }
        } else {
            copy(body = DictatedWords.add(body, said))
        }

    Dictated.DropWord -> {
        val row = items.lastOrNull { !it.done }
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
            items.lastOrNull { !it.done }?.let { removeRow(it.id) } ?: this
        } else {
            copy(body = DictatedWords.withoutLastLine(body))
        }

    Dictated.Stop -> this
}

/** Takes a row out. */
internal fun NoteDraft.removeRow(id: Long): NoteDraft = copy(items = items.filterNot { it.id == id })

/** "Delete" at the start of a row that is not the first: its words go on in the row before it. */
internal fun NoteDraft.joinRow(id: Long): NoteDraft {
    val at = open.indexOfFirst { it.id == id }
    val before = open.getOrNull(at - 1) ?: return this
    val joined = before.copy(text = before.text + open[at].text)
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

/** The open rows in the order [ids]; the checked ones keep the places between them. */
internal fun NoteDraft.reorder(ids: List<Long>): NoteDraft {
    val byId = items.associateBy { it.id }
    val next = ids.mapNotNull { byId[it] }.iterator()
    return copy(items = items.map { if (it.done || !next.hasNext()) it else next.next() })
}

/** Takes the check off every row. */
internal fun NoteDraft.uncheckAll(): NoteDraft = copy(items = items.map { it.copy(done = false) })

/** Checks the rows [ids], as they were before [uncheckAll]. */
internal fun NoteDraft.check(ids: Set<Long>): NoteDraft =
    copy(items = items.map { if (it.id in ids) it.copy(done = true) else it })

/** Takes out the rows that are checked. */
internal fun NoteDraft.removeDone(): NoteDraft = copy(items = open)

/** Puts back what [removeDone] took out of [all], each row in its place; what was added since stays last. */
internal fun NoteDraft.putBack(all: List<NoteItem>): NoteDraft {
    val here = items.mapTo(HashSet()) { it.id }
    val order = all.withIndex().associate { (at, row) -> row.id to at }
    return copy(items = (items + all.filter { it.done && it.id !in here }).sortedBy { order[it.id] ?: all.size })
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
        body = (listOf(body.trimEnd()) + items.map { it.text }).filter { it.isNotEmpty() }.joinToString("\n"),
        items = emptyList(),
    )
}

/** The note as text, to send to another app: a row that is checked has a check. */
internal fun NoteDraft.asText(): String =
    (listOf(title, body) + open.map { "• ${it.text}" } + done.map { "✓ ${it.text}" })
        .filter { it.isNotBlank() }
        .joinToString("\n")

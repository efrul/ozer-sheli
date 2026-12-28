package io.github.efrul.ozersheli.ui.notes

/**
 * What was written before each change, to take changes back and to do them again. Typing is taken back a word at a time:
 * letters that go on from each other are one change, until a new word starts, the letters are deleted instead of
 * written, or something else is written in.
 */
internal class WritingHistory<T> {
    private val before = ArrayDeque<T>()
    private val after = ArrayDeque<T>()
    private var last: Typed? = null

    /** What [undo] and [redo] would show now. */
    val previous: T? get() = before.lastOrNull()
    val next: T? get() = after.lastOrNull()

    /** What was [now] has just changed; [typed] when that was by typing in a field. */
    fun changed(now: T, typed: Typed? = null) {
        after.clear()
        if (typed == null || !typed.goesOnFrom(last)) {
            before.addLast(now)
            if (before.size > LIMIT) before.removeFirst()
        }
        last = typed
    }

    /** What was before the last change to [now], or null when nothing changed. */
    fun undo(now: T): T? = step(before, after, now)

    /** What [undo] took back last from what is [now]. */
    fun redo(now: T): T? = step(after, before, now)

    /** Nothing that was before now is taken back any more. */
    fun clear() {
        before.clear()
        after.clear()
        last = null
    }

    private fun step(from: ArrayDeque<T>, to: ArrayDeque<T>, now: T): T? {
        val shown = from.removeLastOrNull() ?: return null
        to.addLast(now)
        last = null
        return shown
    }

    private companion object {
        const val LIMIT = 200
    }
}

/** A change to the words of one [field]: whether it [adds] to them, and starts a new word. */
internal data class Typed(val field: NoteField, val adds: Boolean, val startsWord: Boolean) {
    fun goesOnFrom(last: Typed?): Boolean = last != null && last.field == field && last.adds == adds && !startsWord

    companion object {
        fun of(field: NoteField, from: String, to: String): Typed {
            val adds = to.length > from.length
            val start = from.commonPrefixWith(to).length
            val word = to.getOrNull(start)?.isWhitespace() == false
            val afterSpace = start > 0 && to[start - 1].isWhitespace()
            return Typed(field, adds, startsWord = adds && word && afterSpace)
        }
    }
}

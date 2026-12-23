package io.github.efrul.ozersheli.engine

import java.time.LocalDateTime

/**
 * What was done and can be undone. An app that builds its engine anew while it runs, as after the user named a place,
 * gives the new one the stack of the old, and "בטל" still undoes what was done just before.
 *
 * @param max how many actions back can be undone.
 */
class UndoStack(private val max: Int = 10) {
    /** An action that can be undone: [label] says what it was, [at] when it was done. */
    internal class Entry(val undo: suspend () -> Unit, val label: String, val at: LocalDateTime)

    private val entries = ArrayDeque<Entry>()

    /** The action the last call did, which "בטל" undoes without asking; the next call takes it. */
    @Volatile
    internal var justDone: Entry? = null

    internal val last: Entry? @Synchronized get() = entries.lastOrNull()

    @Synchronized
    internal fun add(entry: Entry) {
        entries.addLast(entry)
        justDone = entry
        while (entries.size > max) entries.removeFirst()
    }

    /** Takes [entry] off to be undone; false when it is no longer here. */
    @Synchronized
    internal fun remove(entry: Entry): Boolean = entries.remove(entry)

    @Synchronized
    internal fun removeLast(): Entry? = entries.removeLastOrNull()
}

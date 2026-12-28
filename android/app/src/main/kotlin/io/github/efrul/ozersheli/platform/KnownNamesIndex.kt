package io.github.efrul.ozersheli.platform

import android.os.SystemClock
import io.github.efrul.ozersheli.automations.SaidCommands
import io.github.efrul.ozersheli.data.model.SavedAutomation
import io.github.efrul.ozersheli.nlu.InstalledApps
import io.github.efrul.ozersheli.nlu.Known
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicLong

/**
 * The names the phone knows, for every request the assistant reads (U64, docs/nlu/stage1-rules.md §2.4): "תפעילו את
 * בוקר טוב" runs the automation by that name, "תוסיפו לסידורים לקנות מתנה" adds to the list by that name, and a name alone
 * is a contact, a bus stop, a list, a note or an artist.
 *
 * What the app keeps itself ([kept]: automations, lists, notes, stops) is known as it changes. What the phone keeps
 * ([read]: contacts, artists) is read again when a request comes and the last reading is [FRESH_MS] old, so a new
 * contact is known a few minutes later at most. Without access it is tried again at each request, so access that was
 * just given counts from the next one. A request never waits for that. A kind that was not read yet, or may not be
 * read, is not known.
 *
 * @param kept the names of each kind ([Known]), as they change.
 * @param read reads the names of a kind, or gives null without access to them.
 */
class KnownNamesIndex(
    kept: Map<String, Flow<List<String>>>,
    private val read: Map<String, suspend () -> List<String>?>,
    private val scope: CoroutineScope,
    private val elapsed: () -> Long = SystemClock::elapsedRealtime,
) {
    private val names = MutableStateFlow<Map<String, InstalledApps>>(emptyMap())

    /** When each kind of [read] was read last; [NEVER] too when it gave nothing, for want of access. */
    private val lastRead = read.mapValues { AtomicLong(NEVER) }

    init {
        for ((kind, flow) in kept) scope.launch { flow.map(::clean).distinctUntilChanged().collect { put(kind, it) } }
        refresh()
    }

    fun known(): Map<String, InstalledApps> {
        refresh()
        return names.value
    }

    private fun refresh() {
        val now = elapsed()
        for ((kind, names) in read) {
            val lastOfKind = lastRead.getValue(kind)
            val last = lastOfKind.get()
            if (last != NEVER && now - last < FRESH_MS) continue
            if (!lastOfKind.compareAndSet(last, now)) continue
            scope.launch {
                val called = runCatching { names() }.getOrNull()?.let(::clean)
                put(kind, called)
                if (called == null) lastOfKind.set(NEVER)
            }
        }
    }

    private fun put(kind: String, called: List<String>?) =
        names.update { if (called == null) it - kind else it + (kind to InstalledApps(called)) }

    private fun clean(called: List<String>): List<String> =
        called.map { it.trim() }.filter { it.isNotEmpty() }.distinct()

    companion object {
        private const val NEVER = -1L
        private const val FRESH_MS = 5 * 60_000L
        private const val LAST_NOTE = "האחרון"

        /**
         * An automation is called what the user named it, what it does in words, and a command also by the words that
         * run it.
         */
        fun called(automation: SavedAutomation): List<String> =
            listOf(automation.name.orEmpty(), automation.title) + SaidCommands.phrases(automation)

        /** A name with an article is said after a letter without it: "הבית" of "תוסיפו לבית". */
        fun withoutArticle(names: List<String>): List<String> =
            names.flatMap { name -> listOfNotNull(name, name.trim().removePrefix("ה").takeIf { it.length > 2 }) }

        /** The [titles], and the name that every note has in turn ("לפתק האחרון"). */
        fun ofNotes(titles: List<String>): List<String> = withoutArticle(titles) + LAST_NOTE
    }
}

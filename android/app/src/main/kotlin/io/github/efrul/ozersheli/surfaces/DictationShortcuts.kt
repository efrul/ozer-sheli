package io.github.efrul.ozersheli.surfaces

import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.data.model.TaskList
import io.github.efrul.ozersheli.designsystem.icon.ShortcutIcon
import io.github.efrul.ozersheli.widgets.WidgetIntents
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged

/** A note or a list of the user's that an icon can be dictated into by one tap, by the [name] it is known by. */
@Immutable
data class DictationPlace(val kind: Kind, val id: Long, val name: String) {
    enum class Kind { NOTE, LIST }

    companion object {
        /** The list [list]. */
        fun of(list: TaskList) = DictationPlace(Kind.LIST, list.id, list.name)

        /** The note [id], by its title, or else by how it begins: its text, or the first of its [rows]. */
        fun of(id: Long, title: String, body: String, rows: List<String> = emptyList()): DictationPlace {
            val name = (listOf(title) + body.lines() + rows).firstOrNull { it.isNotBlank() }.orEmpty().trim()
            return DictationPlace(
                Kind.NOTE,
                id,
                if (name.length >
                    LONGEST
                ) {
                    name.take(LONGEST).trimEnd() + "…"
                } else {
                    name
                },
            )
        }

        private const val LONGEST = 40
    }
}

/** What can be dictated into: the lists, and then the notes, the pinned and the latest first. */
fun AppGraph.dictationPlaces(): Flow<List<DictationPlace>> = combine(lists.all, notes.notes, notes.items) {
        lists,
        notes,
        rows,
    ->
    lists.map { DictationPlace.of(it.list) } +
        notes.map { note ->
            DictationPlace.of(note.id, note.title, note.body, rows[note.id].orEmpty().map { it.text })
        }.filter { it.name.isNotEmpty() }
}

/** Keeps the icons that dictate ([DictationShortcuts]) as the lists and the notes are, for as long as the app runs. */
suspend fun AppGraph.followDictationPlaces() {
    combine(lists.all, notes.notes, notes.archived, dictationPlaces()) { lists, notes, archived, places ->
        val there = lists.map { DictationShortcuts.idOf(DictationPlace.Kind.LIST, it.list.id) } +
            (notes + archived).map { DictationShortcuts.idOf(DictationPlace.Kind.NOTE, it.id) }
        there.toSet() to places.associateBy(DictationShortcuts::idOf)
    }.distinctUntilChanged().collect { (there, places) -> DictationShortcuts.follow(context, there, places) }
}

/**
 * Icons on the phone's home screen that open a note or a list and listen: what is said goes into it
 * (docs/platform/assistant.md §6.2). Other apps get them too, for a key of the phone or a gesture.
 */
object DictationShortcuts {
    /** Asks the launcher to put [place] on the home screen; false when it would not ask. */
    fun pin(context: Context, place: DictationPlace): Boolean = context.pinShortcut(shortcut(context, place))

    /** Gives the icon of [place], when there is one, the name it has now. */
    fun rename(context: Context, place: DictationPlace) {
        runCatching {
            val there = ShortcutManagerCompat.getShortcuts(context, ShortcutManagerCompat.FLAG_MATCH_PINNED)
            if (there.any { it.id == idOf(place) && it.shortLabel != place.name }) {
                ShortcutManagerCompat.updateShortcuts(context, listOf(shortcut(context, place)))
            }
        }
    }

    /**
     * The icons as the lists and notes are now, whoever changed them, also by voice: [there] are the ids of all there
     * are, and [places] those that have a name. One that is gone says so on a tap, and one that is back opens again.
     */
    fun follow(context: Context, there: Set<String>, places: Map<String, DictationPlace>) {
        runCatching {
            val icons = ShortcutManagerCompat.getShortcuts(context, ShortcutManagerCompat.FLAG_MATCH_PINNED)
                .filter { it.id.startsWith(PREFIX) }
            val gone = icons.map { it.id }.filter { it !in there }
            for ((isList, ids) in gone.groupBy { it.startsWith(idOf(DictationPlace.Kind.LIST, "")) }) {
                val says = if (isList) R.string.dictation_gone else R.string.dictation_note_gone
                ShortcutManagerCompat.disableShortcuts(context, ids, context.getString(says))
            }
            val back = icons.filter { !it.isEnabled && it.id in there }
            if (back.isNotEmpty()) ShortcutManagerCompat.enableShortcuts(context, back)
            val renamed = icons.mapNotNull { icon -> places[icon.id]?.takeIf { it.name != icon.shortLabel } }
            if (renamed.isNotEmpty()) {
                ShortcutManagerCompat.updateShortcuts(context, renamed.map { shortcut(context, it) })
            }
        }
    }

    /** The list or the note is gone for good: a tap on its icon says so. */
    fun disable(context: Context, place: DictationPlace) {
        runCatching {
            ShortcutManagerCompat.disableShortcuts(
                context,
                listOf(idOf(place)),
                context.getString(R.string.dictation_gone),
            )
        }
    }

    fun shortcut(context: Context, place: DictationPlace): ShortcutInfoCompat {
        val name = place.name.ifEmpty { context.getString(R.string.phone_icon_dictate) }
        return ShortcutInfoCompat.Builder(context, idOf(place))
            .setShortLabel(name)
            .setLongLabel(context.getString(R.string.dictation_into, name))
            .setIcon(IconCompat.createWithResource(context, ShortcutIcon.DICTATE.icon))
            .setIntent(
                when (place.kind) {
                    DictationPlace.Kind.NOTE -> WidgetIntents.openNote(context, place.id, dictate = true)
                    DictationPlace.Kind.LIST -> WidgetIntents.openList(context, place.id, dictate = true)
                },
            )
            .build()
    }

    internal fun idOf(place: DictationPlace) = idOf(place.kind, place.id)

    internal fun idOf(kind: DictationPlace.Kind, id: Any) = "$PREFIX${kind.name.lowercase()}:$id"

    private const val PREFIX = "dictate:"
}

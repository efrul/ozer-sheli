package io.github.efrul.ozersheli.surfaces

import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.data.model.FormerLists
import io.github.efrul.ozersheli.data.model.Note
import io.github.efrul.ozersheli.designsystem.icon.ShortcutIcon
import io.github.efrul.ozersheli.widgets.WidgetIntents
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * A note or a list of the user's that an icon can be dictated into by one tap, by the [name] it is known by. [id] is the
 * note's, also of a list, and [kind] is only how it is shown: a note that becomes a list keeps its icon.
 */
@Immutable
data class DictationPlace(val kind: Kind, val id: Long, val name: String) {
    enum class Kind { NOTE, LIST }

    companion object {
        /** [note], by its title, or else by how it begins: its text, or the first of its [rows]. */
        fun of(note: Note, rows: List<String> = emptyList()): DictationPlace =
            of(note.id, note.title, note.body, rows, note.checklist)

        fun of(id: Long, title: String, body: String, rows: List<String>, list: Boolean): DictationPlace {
            val name = (listOf(title) + body.lines() + rows).firstOrNull { it.isNotBlank() }.orEmpty().trim()
            val short = if (name.length > LONGEST) name.take(LONGEST).trimEnd() + "…" else name
            return DictationPlace(if (list) Kind.LIST else Kind.NOTE, id, short)
        }

        private const val LONGEST = 40
    }
}

/** What can be dictated into: the lists, and then the notes, of each the pinned and the latest first. */
fun AppGraph.dictationPlaces(): Flow<List<DictationPlace>> = combine(notes.notes, notes.items) { notes, rows ->
    notes.sortedByDescending { it.checklist }
        .map { note -> DictationPlace.of(note, rows[note.id].orEmpty().map { it.text }) }
        .filter { it.name.isNotEmpty() }
}

/** Keeps the icons that dictate ([DictationShortcuts]) as the lists and the notes are, for as long as the app runs. */
suspend fun AppGraph.followDictationPlaces() {
    combine(notes.ids, dictationPlaces()) { notes, places -> notes.toSet() to places.associateBy { it.id } }
        .distinctUntilChanged()
        .collect { (there, places) -> DictationShortcuts.follow(context, there, places) }
}

/**
 * Icons on the phone's home screen that open a note or a list and listen: what is said goes into it
 * (docs/platform/assistant.md §6.2). Other apps get them too, for a key of the phone or a gesture.
 */
object DictationShortcuts {
    /** Asks the launcher to put [place] on the home screen; false when it would not ask. */
    fun pin(context: Context, place: DictationPlace): Boolean = context.pinShortcut(shortcut(context, place))

    /**
     * The icons as the lists and notes are now, whoever changed them, also by voice: [there] are the ids of all there
     * are, and [places] those that have a name. One that is gone says so on a tap, and one that is back opens again.
     */
    fun follow(context: Context, there: Set<Long>, places: Map<Long, DictationPlace>) {
        runCatching {
            val icons = ShortcutManagerCompat.getShortcuts(context, ShortcutManagerCompat.FLAG_MATCH_PINNED)
                .mapNotNull { icon -> noteOf(icon.id)?.let { icon to it } }
            val gone = icons.filter { (_, note) -> note !in there }.map { (icon, _) -> icon.id }
            for ((isList, ids) in gone.groupBy { it.startsWith(FORMER_LIST) }) {
                val says = if (isList) R.string.dictation_gone else R.string.dictation_note_gone
                ShortcutManagerCompat.disableShortcuts(context, ids, context.getString(says))
            }
            val back = icons.filter { (icon, note) -> !icon.isEnabled && note in there }.map { (icon, _) -> icon }
            if (back.isNotEmpty()) ShortcutManagerCompat.enableShortcuts(context, back)
            val renamed = icons.mapNotNull { (icon, note) ->
                places[note]?.takeIf { it.name != icon.shortLabel }?.let { shortcut(context, it, icon.id) }
            }
            if (renamed.isNotEmpty()) ShortcutManagerCompat.updateShortcuts(context, renamed)
        }
    }

    fun shortcut(context: Context, place: DictationPlace): ShortcutInfoCompat =
        shortcut(context, place, id = "$PREFIX${place.id}")

    private fun shortcut(context: Context, place: DictationPlace, id: String): ShortcutInfoCompat {
        val name = place.name.ifEmpty { context.getString(R.string.phone_icon_dictate) }
        return ShortcutInfoCompat.Builder(context, id)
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

    /** The note that the icon [id] opens, or null for an icon of another kind. */
    private fun noteOf(id: String): Long? = when {
        id.startsWith(PREFIX) -> id.removePrefix(PREFIX).toLongOrNull()
        id.startsWith(FORMER_LIST) -> id.removePrefix(FORMER_LIST).toLongOrNull()?.let(FormerLists::noteId)
        else -> null
    }

    private const val PREFIX = "dictate:note:"

    /** An icon of a list from before the lists were notes, by the id that the list had. */
    private const val FORMER_LIST = "dictate:list:"
}

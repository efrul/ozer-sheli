package io.github.efrul.ozersheli.widgets.config

import android.os.Bundle
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import io.github.efrul.ozersheli.data.model.FormerLists

/** Per-instance widget styles (docs/design/widgets.md, "סגנונות לכל מופע"). */
enum class WidgetStyle {
    /** Wallpaper colors: `widgetBackground` and `onSurface`. The default. */
    SYSTEM,

    /** `primaryContainer` and `onPrimaryContainer`: stands out, but calm. */
    TONAL,

    /** `primary` and `onPrimary`: one bold widget. */
    VIVID,

    /** `surface` at an adjustable opacity that never drops below the contrast floor. */
    TRANSPARENT,

    /** No fill, only an outline; text light or dark by the wallpaper. */
    OUTLINE,

    /** The style chosen in the app (preset, seed color, light or dark), with the system style's roles. */
    APP,
}

/** Shapes for the 1×1 and 2×2 layouts that the doc calls for (quick capture, Hebrew date). */
enum class WidgetShape { ROUNDED, CIRCLE, COOKIE, ARCH }

/** What the quick capture widget's single button does at 1×1. */
enum class CaptureAction { CREATE, NOTE, REMINDER, VOICE }

/** The order of the notes widget: pinned notes first (as in the app), or only by the last edit. */
enum class NotesSource { PINNED, RECENT }

/**
 * The settings of one widget instance: its look and its content. They live in the instance's Glance state, so they
 * are stored per `appWidgetId`, and are edited in [WidgetConfigActivity]. Every field is optional in storage: a
 * widget added without configuration uses the defaults.
 *
 * @property opacity opacity of the transparent style, 0..100. It is drawn no lower than the contrast floor.
 * @property shape the shape of 1×1 and 2×2 layouts; null means the widget's default ([WidgetKind.defaultShape]).
 * @property listId the list widget's list, by the note that it is; null means automatic (the first pinned list, or the first list).
 * @property noteId the note widget's note; null means automatic (the latest pinned note, or the latest note).
 * @property actionIds the actions of "הפעולות שלי", in their order; empty means its defaults.
 * @property contacts the contacts of "חיוג" from two rows of cells, in their order, at most [MAX_CONTACTS].
 * @property zmanim the zmanim of "זמני היום", by their `zmanim.get` ids; null means its defaults (`ZmanimWidget.SHOWN`).
 */
data class WidgetSettings(
    val style: WidgetStyle = WidgetStyle.SYSTEM,
    val opacity: Int = DEFAULT_OPACITY,
    val shape: WidgetShape? = null,
    val listId: Long? = null,
    val noteId: Long? = null,
    val notesSource: NotesSource = NotesSource.PINNED,
    val captureAction: CaptureAction = CaptureAction.CREATE,
    val actionIds: List<String> = emptyList(),
    val contacts: List<WidgetContact> = emptyList(),
    val zmanim: Set<String>? = null,
) {
    fun writeTo(prefs: MutablePreferences) {
        prefs[StyleKey] = style.name
        prefs[OpacityKey] = opacity.coerceIn(0, 100)
        prefs.putOrRemove(ShapeKey, shape?.name)
        if (listId == null) prefs.remove(ListKey) else prefs[ListKey] = listId
        prefs.remove(FormerListKey)
        if (noteId == null) prefs.remove(NoteIdKey) else prefs[NoteIdKey] = noteId
        prefs[NotesSourceKey] = notesSource.name
        prefs[CaptureActionKey] = captureAction.name
        prefs.putOrRemove(ActionIdsKey, actionIds.takeIf { it.isNotEmpty() }?.joinToString(ID_SEPARATOR))
        val lines = contacts.map { "${it.name}$FIELD_SEPARATOR${it.number}" }
        prefs.putOrRemove(ContactsKey, lines.takeIf { it.isNotEmpty() }?.joinToString(ID_SEPARATOR))
        prefs.putOrRemove(ZmanimKey, zmanim?.takeIf { it.isNotEmpty() }?.joinToString(ID_SEPARATOR))
    }

    fun toPreferences(): Preferences = mutablePreferencesOf().also(::writeTo)

    /** The same as [toPreferences], for the saved state of the configuration screen. */
    fun toBundle(): Bundle = Bundle().apply {
        toPreferences().asMap().forEach { (key, value) ->
            when (value) {
                is Int -> putInt(key.name, value)
                is Long -> putLong(key.name, value)
                is String -> putString(key.name, value)
            }
        }
    }

    companion object {
        const val DEFAULT_OPACITY = 72

        private val StyleKey = stringPreferencesKey("look.style")
        private val OpacityKey = intPreferencesKey("look.opacity")
        private val ShapeKey = stringPreferencesKey("look.shape")

        private val ListKey = longPreferencesKey("list_note_id")

        /** The list of an instance from before the lists were notes, by the id that the list had ([FormerLists]). */
        private val FormerListKey = longPreferencesKey("list_id")
        private val NoteIdKey = longPreferencesKey("note_id")
        private val NotesSourceKey = stringPreferencesKey("notes.source")
        private val CaptureActionKey = stringPreferencesKey("capture.action")
        private val ActionIdsKey = stringPreferencesKey("actions.ids")
        private val ContactsKey = stringPreferencesKey("dial.contacts")
        private val ZmanimKey = stringPreferencesKey("zmanim.ids")

        /** The most contacts "חיוג" shows. */
        const val MAX_CONTACTS = 5

        /** Between a contact's name and number: names come cleaned of control characters ([WidgetContact.of]). */
        private const val FIELD_SEPARATOR = "\t"

        /** Action ids are words, dots and underscores (`ActionCatalog`, `personal.12`), never a newline. */
        private const val ID_SEPARATOR = "\n"

        /** What [toBundle] kept. */
        fun fromBundle(state: Bundle): WidgetSettings {
            val prefs = mutablePreferencesOf()
            listOf(OpacityKey).filter { state.containsKey(it.name) }.forEach { prefs[it] = state.getInt(it.name) }
            listOf(ListKey, NoteIdKey).filter { state.containsKey(it.name) }
                .forEach { prefs[it] = state.getLong(it.name) }
            listOf(StyleKey, ShapeKey, NotesSourceKey, CaptureActionKey, ActionIdsKey, ContactsKey, ZmanimKey)
                .forEach { key -> state.getString(key.name)?.let { prefs[key] = it } }
            return from(prefs)
        }

        fun from(prefs: Preferences): WidgetSettings = WidgetSettings(
            style = enumOf(prefs[StyleKey]) ?: WidgetStyle.SYSTEM,
            opacity = prefs[OpacityKey]?.coerceIn(0, 100) ?: DEFAULT_OPACITY,
            shape = enumOf<WidgetShape>(prefs[ShapeKey]),
            listId = prefs[ListKey] ?: prefs[FormerListKey]?.let(FormerLists::noteId),
            noteId = prefs[NoteIdKey],
            notesSource = enumOf(prefs[NotesSourceKey]) ?: NotesSource.PINNED,
            captureAction = enumOf(prefs[CaptureActionKey]) ?: CaptureAction.CREATE,
            actionIds = prefs[ActionIdsKey]?.split(ID_SEPARATOR)?.filter { it.isNotBlank() }.orEmpty(),
            contacts = prefs[ContactsKey]?.split(ID_SEPARATOR).orEmpty().mapNotNull { line ->
                val (name, number) = line.split(FIELD_SEPARATOR).takeIf { it.size == 2 } ?: return@mapNotNull null
                WidgetContact.of(name, number)
            }.take(MAX_CONTACTS),
            zmanim = prefs[ZmanimKey]?.split(ID_SEPARATOR)?.filter { it.isNotBlank() }?.toSet()
                ?.takeIf { it.isNotEmpty() },
        )

        private inline fun <reified E : Enum<E>> enumOf(name: String?): E? =
            enumValues<E>().firstOrNull { it.name == name }

        private fun MutablePreferences.putOrRemove(key: Preferences.Key<String>, value: String?) {
            if (value == null) remove(key) else this[key] = value
        }
    }
}

/** A contact chosen for "חיוג": the [name] shown and the [number] it calls, kept in the widget's own state. */
data class WidgetContact(val name: String, val number: String) {
    companion object {
        /** A contact from what the picker gave, or null without a name or a number that can be dialed. */
        fun of(name: String?, number: String?): WidgetContact? {
            val shown = name?.filterNot { it.isISOControl() }?.trim().orEmpty()
            val digits = number?.filter { it.isDigit() || it == '+' || it == '*' || it == '#' }.orEmpty()
            return if (shown.isEmpty() || digits.none(Char::isDigit)) null else WidgetContact(shown, digits)
        }
    }
}

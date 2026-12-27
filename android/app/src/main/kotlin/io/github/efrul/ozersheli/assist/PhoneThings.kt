package io.github.efrul.ozersheli.assist

import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.builtins.ShulNames
import io.github.efrul.ozersheli.data.repo.HebrewText
import io.github.efrul.ozersheli.executors.AutomationNames
import io.github.efrul.ozersheli.executors.findPending
import io.github.efrul.ozersheli.executors.saysLast
import io.github.efrul.ozersheli.minyan.called
import io.github.efrul.ozersheli.platform.AppIndex
import io.github.efrul.ozersheli.platform.ContactsDirectory
import io.github.efrul.ozersheli.stt.SpeechHints
import kotlinx.coroutines.flow.first
import java.util.Optional
import java.util.concurrent.ConcurrentHashMap

/** The kinds of things that a request calls by a name of the user's, and that this phone may not have. */
enum class Thing {
    CONTACT,
    APP,
    LIST,
    ITEM,

    /** A note by any word in it. */
    NOTE,

    /** A note by its title. */
    TITLE,
    AUTOMATION,
    PLACE,
    REMINDER,

    /** An artist of the music on the phone. */
    ARTIST,

    /** A synagogue that the user saved. */
    SHUL,
}

/**
 * What there is on this phone to ask about, so that nothing is offered about what is not there: a list that nobody
 * made, a contact with that name, an app that is not installed (docs/design/screens.md §8).
 */
interface PhoneThings {
    /**
     * Whether there is a [thing] called [said], as the builtin that gets the name would find it; for a blank one,
     * whether there is any. [within] is the list of an [Thing.ITEM]. What cannot be known, such as contacts that the
     * app was not allowed to read, counts as there.
     */
    suspend fun has(thing: Thing, said: String, within: String? = null): Boolean

    /** A [thing] that is here, by a name that is good to say in an example; null when there is none. */
    suspend fun one(thing: Thing, within: String? = null): String?

    /** What is here now, looked for once and not again, for whoever asks about many things in a row. */
    fun asNow(): PhoneThings = this
}

/** [PhoneThings] of this phone: the app's own data, the installed apps, and the contacts it was allowed to read. */
class ThingsHere(
    private val graph: AppGraph,
    private val contacts: ContactsDirectory = ContactsDirectory(graph.context),
) : PhoneThings {
    override fun asNow(): PhoneThings = ThingsOnce(ThingsHere(graph, contacts.asNow()))

    override suspend fun has(thing: Thing, said: String, within: String?): Boolean = when (thing) {
        Thing.CONTACT -> said.isBlank() || !contacts.canRead() || contacts.find(said, limit = 1).isNotEmpty()

        Thing.APP -> said.isBlank() || graph.appIndex.resolve(said) != null

        Thing.LIST -> if (said.isBlank()) graph.lists.allLists().isNotEmpty() else graph.lists.findList(said) != null

        Thing.ITEM -> openItems(within).let { (list, open) ->
            if (said.isBlank()) open.isNotEmpty() else list != null && graph.lists.findItems(list, said).isNotEmpty()
        }

        Thing.NOTE ->
            if (said.isBlank()) {
                graph.notes.latest() != null
            } else {
                graph.notes.findByTitle(said) != null || graph.notes.search(said).isNotEmpty()
            }

        Thing.TITLE -> if (said.isBlank() || saysLast(said)) {
            graph.notes.latest() != null
        } else {
            val title = HebrewText.stripArticle(HebrewText.normalize(said))
            graph.notes.notes.first().any { HebrewText.stripArticle(HebrewText.normalize(it.title)) == title }
        }

        Thing.ARTIST -> graph.musicNames.all().orEmpty().let { all ->
            if (said.isBlank()) all.isNotEmpty() else all.any { HebrewText.normalize(it) == HebrewText.normalize(said) }
        }

        Thing.SHUL -> graph.minyanim.all().let { if (said.isBlank()) it.isNotEmpty() else it.called(said) != null }

        Thing.AUTOMATION -> graph.automations.all().let { all ->
            if (said.isBlank()) all.isNotEmpty() else AutomationNames.find(said, all) != AutomationNames.Found.None
        }

        Thing.PLACE -> said.isBlank() || graph.settings.places.first().called(said)?.isKnown == true

        Thing.REMINDER ->
            if (said.isBlank()) {
                graph.reminders.pendingNow().isNotEmpty()
            } else {
                graph.reminders.findPending(mapOf("text" to said), graph.clock.zone) != null
            }
    }

    override suspend fun one(thing: Thing, within: String?): String? = when (thing) {
        // The starred ones come first.
        Thing.CONTACT -> SpeechHints.contactNames(graph.context, NAMES).pick()

        Thing.APP -> graph.appIndex.all()
            .sortedBy { app -> KNOWN_APPS.indexOf(app.packageName).takeIf { it >= 0 } ?: KNOWN_APPS.size }
            .mapNotNull { app -> (app.aliases + app.label).firstOrNull(::isHebrew) }
            .firstOrNull()

        Thing.LIST -> graph.lists.summaries.first().sortedByDescending {
            it.total - it.doneCount
        }.map { it.name }.pick()

        Thing.ITEM -> openItems(within).second.pick()

        Thing.NOTE, Thing.TITLE -> graph.notes.notes.first().map { it.title }.pick()

        Thing.ARTIST -> graph.musicNames.all().orEmpty().pick()

        // "באוהל משה" and not "בהגדול", as with a place.
        Thing.SHUL -> graph.minyanim.all().map { ShulNames.bare(it.shul.name) }.filterNot { it.startsWith("ה") }.pick()

        Thing.AUTOMATION -> graph.automations.all().filter { it.enabled }.map { it.name.orEmpty() }.pick()

        // "לסטודיו" and not "להסטודיו": one that needs no change after a prefix letter.
        Thing.PLACE -> graph.settings.places.first()
            .filter { it.isAdded && it.isKnown && !it.name.startsWith("ה") }.map { it.name }.pick()

        Thing.REMINDER -> graph.reminders.pendingNow().map { it.text }.pick()
    }

    /** The list called [name], and what is still open in it. */
    private suspend fun openItems(name: String?): Pair<Long?, List<String>> {
        val list = name?.let { graph.lists.findList(it)?.id } ?: return null to emptyList()
        return list to graph.lists.get(list)?.items.orEmpty().filterNot { it.done }.map { it.text }
    }

    /** The first that reads well inside a sentence: a word or a few, in Hebrew. */
    private fun List<String>.pick(): String? = map { it.trim() }.firstOrNull { name ->
        isHebrew(name) && name.length <= LONGEST && name.count { it == ' ' } < WORDS && '\n' !in name
    }

    private fun isHebrew(name: String): Boolean = name.firstOrNull()?.let { it in 'א'..'ת' } == true

    /** [things], each asked about once: the sentences of a screen name the same few again and again. */
    private class ThingsOnce(private val things: PhoneThings) : PhoneThings {
        private val there = ConcurrentHashMap<Triple<Thing, String, String?>, Boolean>()
        private val names = ConcurrentHashMap<Pair<Thing, String?>, Optional<String>>()

        override suspend fun has(thing: Thing, said: String, within: String?): Boolean =
            there.getOrPut(Triple(thing, said, within)) { things.has(thing, said, within) }

        override suspend fun one(thing: Thing, within: String?): String? =
            names.getOrPut(thing to within) { Optional.ofNullable(things.one(thing, within)) }.orElse(null)
    }

    private companion object {
        val KNOWN_APPS = AppIndex.ALIASES.keys.toList()

        /** How many contacts are looked at for a name that can be said. */
        const val NAMES = 30
        const val WORDS = 3
        const val LONGEST = 24
    }
}

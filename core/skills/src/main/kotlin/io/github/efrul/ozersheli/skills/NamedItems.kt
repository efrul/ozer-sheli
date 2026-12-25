package io.github.efrul.ozersheli.skills

import io.github.efrul.ozersheli.nlu.Lexicon
import io.github.efrul.ozersheli.nlu.ListEntry

/** A name the device knows, such as a place the user saved: "חדר כושר", with the [id] its data is kept under. */
data class KnownName(val id: String, val name: String)

/** Puts the names the device knows into the lists of a pack that ask for them ([ListItem.known]). */
internal object NamedItems {
    /** Where the name goes in a form of a list item. */
    const val NAME = "{name}"

    /** The prefixes that swallow the article of the word after them: "ל" and "הסופר" are "לסופר". */
    private const val TAKE_ARTICLE = "בכל"

    /**
     * [pack] with an item for each of [names] in place of the items that stand for them; [pack] itself without any. What
     * the user calls something is that thing: a form of a name ("לדירה") is taken from the pack's own items ("home").
     */
    fun fill(pack: Pack, names: Map<KnownKind, List<KnownName>>): Pack {
        if (pack.lists.values.none { items -> items.any { it.known != null } }) return pack
        val lists = pack.lists.mapValues { (_, items) ->
            val named = items.map { item ->
                item.known?.let { kind ->
                    names[kind].orEmpty().map { known ->
                        ListItem(known.id, item.he.flatMap { forms(it, known.name.trim()) }.distinct())
                    }
                }
            }
            val taken = named.filterNotNull().flatten().flatMapTo(mutableSetOf()) { it.he }
            items.zip(named).flatMap { (item, known) ->
                known ?: listOf(item.copy(he = item.he.filterNot { it in taken }.ifEmpty { item.he }))
            }
        }
        return pack.copy(lists = lists)
    }

    /**
     * [lexicon] with the words of [names] among the ones that are known, in a list that no tool takes. "לסטודיו" is a word
     * once "הסטודיו" is a place, and "תנווט לסטודיו גבעון" is still "ל" and another name only when "סטודיו" is one too.
     */
    fun known(lexicon: Lexicon, names: Map<KnownKind, List<KnownName>>): Lexicon {
        val lists = names.filterValues { it.isNotEmpty() }.entries.associate { (kind, known) ->
            "known/${kind.key}" to known.map { ListEntry(it.id, listOf(it.name, it.name.trim().removePrefix("ה"))) }
        }
        return if (lists.isEmpty()) lexicon else lexicon.copy(lists = lexicon.lists + lists)
    }

    /**
     * [form] with [name] in it. After a prefix that swallows the article, a name that starts with ה is said both ways:
     * "לסופר" for "הסופר", and "להדר" for "הדר", which only looks like one. A name in other letters may be joined with
     * a hyphen ("ל-IKEA").
     */
    internal fun forms(form: String, name: String): List<String> {
        val whole = form.replace(NAME, name)
        val prefix = form.getOrNull(form.indexOf(NAME) - 1) ?: return listOf(whole)
        return when {
            prefix in TAKE_ARTICLE && name.length > 2 && name.first() == 'ה' ->
                listOf(form.replace(NAME, name.drop(1)), whole)

            prefix in 'א'..'ת' && name.firstOrNull()?.let { it in 'א'..'ת' } != true ->
                listOf(form.replace(NAME, "-$name"), whole)

            else -> listOf(whole)
        }
    }
}

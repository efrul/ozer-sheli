package io.github.efrul.ozersheli.executors

import io.github.efrul.ozersheli.data.model.TaskList
import io.github.efrul.ozersheli.data.repo.HebrewText
import io.github.efrul.ozersheli.data.repo.ItemQuantity
import io.github.efrul.ozersheli.data.repo.ListsRepository
import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import kotlinx.coroutines.flow.first

/*
 * Lists builtins. The `list` parameter is a list object (`{id, name}`) or a spoken name: "רשימת הקניות",
 * "הקניות" and "קניות" all find "קניות". `to` is the name of a list that there is, said without the word "רשימה"
 * ("לסידורים"), and goes before `list`, which always has a value. Items go out as they are said, with their quantity first ("2 חלב",
 * "קילו עגבניות", see ItemQuantity).
 */

private suspend fun ListsRepository.resolve(args: Map<String, Any?>): TaskList? {
    val byName = Args.string(args, "to")?.isNotBlank() == true
    if (!byName) {
        Args.field(args, "list", "id")?.toString()?.toLongOrNull()?.let { id ->
            get(id)?.let { return it.list }
        }
    }
    Args.long(args, "listId")?.let { id -> get(id)?.let { return it.list } }
    return listName(args)?.let { findList(it) }
}

private fun listName(args: Map<String, Any?>): String? =
    Args.string(args, "to")?.takeIf { it.isNotBlank() } ?: Args.string(args, "list")

/** Takes back that the list [id] was made: one that got items since stays, with them. */
private suspend fun ListsRepository.deleteIfEmpty(id: Long) {
    if (get(id)?.items.isNullOrEmpty()) deleteList(id)
}

/**
 * `lists.add`: `list` (created when missing), `items` (a list, or text such as "חלב, ביצים ולחם") → `list`,
 * `listId`, `items`, `count`, `created`. Undo removes the added items (and the list, if it was created and has no
 * others).
 */
class ListsAdd(private val lists: ListsRepository) : Builtin {
    override val id = "lists.add"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val texts = Args.items(args, "items").ifEmpty { Args.items(args, "item") }
        if (texts.isEmpty()) return BuiltinResult.fail("missing items")
        val name = listName(args) ?: DEFAULT_LIST
        if (context.dryRun) {
            val existing = lists.resolve(args)
            return BuiltinResult(
                data = mapOf(
                    "list" to (existing?.name ?: name),
                    "items" to texts,
                    "count" to texts.size,
                    "created" to (existing == null),
                ),
            )
        }
        val (list, created) = lists.resolve(args)?.let { it to false } ?: lists.findOrCreate(name)
        val added = lists.addItems(list.id, texts)
        return BuiltinResult(
            data = mapOf(
                "list" to list.name,
                "listId" to list.id,
                "items" to added.map(ItemQuantity::inline),
                "count" to added.size,
                "created" to created,
            ),
            undo = {
                lists.removeItems(added)
                if (created) lists.deleteIfEmpty(list.id)
            },
        )
    }

    companion object {
        const val DEFAULT_LIST = "קניות"
    }
}

/** `lists.remove`: `list`, `item` or `items` → `list`, `removed`, `count`. Fails when nothing matched. Undo restores. */
class ListsRemove(private val lists: ListsRepository) : Builtin {
    override val id = "lists.remove"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val list = lists.resolve(args) ?: return BuiltinResult.fail("list not found")
        val texts = Args.items(args, "items").ifEmpty { Args.items(args, "item") }
        if (texts.isEmpty()) return BuiltinResult.fail("missing item")
        val matches = texts.mapNotNull { lists.findItems(list.id, it).firstOrNull() }.distinctBy { it.id }
        if (matches.isEmpty()) return BuiltinResult.fail("item not found")
        val removed = matches.map(ItemQuantity::inline)
        val data = mapOf("list" to list.name, "listId" to list.id, "removed" to removed, "count" to matches.size)
        if (context.dryRun) return BuiltinResult(data = data)
        lists.removeItems(matches)
        return BuiltinResult(data = data, undo = { lists.restoreItems(matches) })
    }
}

/**
 * `lists.show`: `list` → `list`, `listId`, `count` (open items), `total`, `items` (open), `done`, and `summary`: the open
 * items ("ברשימת קניות: 2 חלב, ביצים ולחם"), or that all are checked, that the list is empty, or that there is none.
 */
class ListsShow(private val lists: ListsRepository) : Builtin {
    override val id = "lists.show"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val name = listName(args) ?: ListsAdd.DEFAULT_LIST
        val list = lists.resolve(args)?.let { lists.get(it.id) }
            ?: return BuiltinResult(
                data = mapOf(
                    "list" to name,
                    "count" to 0,
                    "total" to 0,
                    "summary" to "לא מצאתי רשימה בשם ${HebrewText.listDisplayName(name)}",
                ),
            )
        val open = list.sortedItems.filterNot { it.done }.map(ItemQuantity::inline)
        val done = list.sortedItems.filter { it.done }.map(ItemQuantity::inline)
        val summary = when {
            open.isNotEmpty() -> "ברשימת ${list.list.name}: ${hebrewJoin(open)}"
            done.isNotEmpty() -> "ברשימת ${list.list.name} הכול כבר מסומן: ${hebrewJoin(done)}"
            else -> "רשימת ${list.list.name} ריקה"
        }
        return BuiltinResult(
            data = mapOf(
                "list" to list.list.name,
                "listId" to list.list.id,
                "count" to open.size,
                "total" to list.items.size,
                "items" to open,
                "done" to done,
                "summary" to summary,
            ),
        )
    }
}

/**
 * `lists.create`: `name` (or `list`), with what goes into it after a colon ("ציוד לטיול: פנס, מפה") → `list`, `listId`,
 * `created` (false if it existed), `items`, `text` (what was done) and `ask` (what to put in it, or what else). Undo
 * takes the items out, and deletes a new list that has no others.
 */
class ListsCreate(private val lists: ListsRepository) : Builtin {
    override val id = "lists.create"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val said = Args.string(args, "name") ?: Args.string(args, "list") ?: return BuiltinResult.fail("missing name")
        val (title, rest) = titled(said)
        val name = title.ifEmpty { said }.trim(' ', '"')
        val texts = if (title.isEmpty()) emptyList() else ItemSplitter.split(rest)
        if (context.dryRun) return BuiltinResult(data = answer(name, lists.findExactly(name) == null, texts))
        val existing = lists.findExactly(name)
        val list = existing ?: lists.createList(name)
        val added = lists.addItems(list.id, texts)
        return BuiltinResult(
            data = answer(list.name, existing == null, added.map(ItemQuantity::inline)) + ("listId" to list.id),
            undo = if (existing != null && added.isEmpty()) {
                null
            } else {
                suspend {
                    lists.removeItems(added)
                    if (existing == null) lists.deleteIfEmpty(list.id)
                }
            },
        )
    }

    private fun answer(name: String, created: Boolean, items: List<String>): Map<String, Any?> = mapOf(
        "list" to name,
        "created" to created,
        "items" to items,
        "text" to (if (created) "פתחתי רשימה: $name." else "כבר יש רשימה בשם $name.") +
            if (items.isEmpty()) "" else " הוספתי: ${hebrewJoin(items)}.",
        "ask" to if (items.isEmpty()) "מה להוסיף? בסוף אומרים \"זהו\"." else "עוד משהו?",
    )
}

/** `lists.clear_done`: `list` → `list`, `count` (items removed), `text`. Undo puts them back. */
class ListsClearDone(private val lists: ListsRepository) : Builtin {
    override val id = "lists.clear_done"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val list = lists.resolve(args) ?: return BuiltinResult.fail("list not found")
        if (context.dryRun) return answer(list, lists.get(list.id)?.items?.count { it.done } ?: 0)
        val removed = lists.clearDone(list.id)
        val answer = answer(list, removed.size)
        return if (removed.isEmpty()) answer else answer.copy(undo = { lists.restoreItems(removed) })
    }

    private fun answer(list: TaskList, count: Int): BuiltinResult {
        val text = if (count == 0) {
            "אין פריטים מסומנים ברשימת ${list.name}."
        } else {
            "הורדתי מרשימת ${list.name} ${items(count)}."
        }
        return BuiltinResult(data = mapOf("list" to list.name, "listId" to list.id, "count" to count, "text" to text))
    }

    private fun items(count: Int) = if (count == 1) "פריט אחד שסומן" else "$count פריטים שסומנו"
}

private fun itemCount(count: Int) = when (count) {
    0 -> "ריקה"
    1 -> "פריט אחד"
    else -> "$count פריטים"
}

/** `lists.all` → `count`, `text` ("יש 2 רשימות: קניות וסידורים."), `items`: `name`, `detail` ("3 פריטים"), `show`. */
class ListsAll(private val lists: ListsRepository) : Builtin {
    override val id = "lists.all"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val all = lists.summaries.first()
        val text = when (all.size) {
            0 -> "אין עדיין רשימות."
            1 -> "יש רשימה אחת: ${all.single().name}."
            else -> "יש ${all.size} רשימות: ${hebrewJoin(all.map { it.name })}."
        }
        val items = all.map { list ->
            val row = mapOf("name" to list.name, "detail" to itemCount(list.total - list.doneCount))
            // One without a name of its own is not found by asking for it.
            if (list.title.isBlank()) row else row + ("show" to "מה יש ברשימת ${list.title}")
        }
        return BuiltinResult(data = mapOf("count" to all.size, "text" to text, "items" to items))
    }
}

/**
 * `lists.has`: is `item` in `list` (or `to`)? → `found`, `list`, `text` ("כן, ברשימת קניות: 2 חלב."). An item that is
 * checked is not one still to buy, and `text` says so.
 */
class ListsHas(private val lists: ListsRepository) : Builtin {
    override val id = "lists.has"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val item = Args.string(args, "item")?.trim()?.ifEmpty { null } ?: return BuiltinResult.fail("missing item")
        val list = lists.resolve(args)
        val name = list?.name ?: listName(args) ?: ListsAdd.DEFAULT_LIST
        val found = list?.let { lists.findItems(it.id, item) }.orEmpty()
        val open = found.filterNot { it.done }
        val text = when {
            open.isNotEmpty() -> "כן, ברשימת $name: ${hebrewJoin(open.map(ItemQuantity::inline))}."
            found.isNotEmpty() -> "ברשימת $name, וכבר סומן: ${hebrewJoin(found.map(ItemQuantity::inline))}."
            else -> "לא מצאתי ברשימת $name: $item."
        }
        return BuiltinResult(data = mapOf("found" to open.isNotEmpty(), "list" to name, "text" to text))
    }
}

/**
 * `lists.change`: `do` is `empty` (every item goes), `delete` (the list too) or `rename` (to `name`), of the list whose
 * very name is said: a name that only starts like it ("קניות לחג" beside "קניות") changes nothing → `list`, `count` (its
 * items) and `text`. A list that is deleted goes to the trash, as a note does. Undo puts back the list as it was.
 */
class ListsChange(private val lists: ListsRepository, private val trash: NoteTrash) : Builtin {
    override val id = "lists.change"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val said = listName(args) ?: return BuiltinResult.fail("missing list")
        val list = lists.findExactly(said) ?: return BuiltinResult.fail("list not found")
        val items = lists.get(list.id)?.items.orEmpty()
        val name = Args.string(args, "name")?.trim(' ', '"')?.replace(LIST_WORD, "")?.trim(' ', '"').orEmpty()
        val (text, undo) = when (Args.string(args, "do")) {
            "empty" -> {
                if (!context.dryRun) lists.removeItems(items)
                "רוקנתי את רשימת ${list.name}." to suspend { lists.restoreItems(items) }
            }

            "delete" -> {
                val thrown = if (context.dryRun) null else trash.throwOut(listOf(list.id))
                "מחקתי את רשימת ${list.name}." to suspend { thrown?.let { trash.takeBack(it) } ?: Unit }
            }

            "rename" -> {
                if (name.isEmpty()) return BuiltinResult.fail("missing name")
                if (lists.findExactly(name).let { it != null && it.id != list.id }) {
                    return BuiltinResult(
                        data = mapOf("list" to list.name, "count" to items.size, "text" to "כבר יש רשימה בשם $name."),
                    )
                }
                if (!context.dryRun) lists.renameList(list.id, name)
                "השם של רשימת ${list.name} הוא עכשיו $name." to suspend { lists.renameList(list.id, list.name) }
            }

            else -> return BuiltinResult.fail("bad change")
        }
        return BuiltinResult(
            data = mapOf("list" to list.name, "count" to items.size, "text" to text),
            undo = if (context.dryRun) null else undo,
        )
    }

    private companion object {
        /** "לרשימת סופר" says that it is a list; its name is "סופר". */
        val LIST_WORD = Regex("^ה?רשימ(ה|ת)( של)? ")
    }
}

/**
 * `lists.move`: `item`, from `list` (any list that has it, when none is said) to the list `to`, which is made when there
 * is none → `list`, `moved`, `text`. A longer name than that of a list there is ("קניות לחג" beside "קניות") is another
 * list. Undo puts the items back in their place, and deletes a list that was made and has no others.
 */
class ListsMove(private val lists: ListsRepository) : Builtin {
    override val id = "lists.move"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val target = Args.string(args, "to")?.takeIf { it.isNotBlank() } ?: return BuiltinResult.fail("missing list")
        val texts = Args.items(args, "item")
        val from = Args.string(args, "list")?.takeIf { it.isNotBlank() }
        val sources = if (from == null) lists.allLists() else listOfNotNull(lists.findList(from))
        val key = HebrewText.listKey(target)
        val known = lists.findExactly(target)
            ?: lists.findList(target)?.takeIf { HebrewText.listKey(it.name).startsWith(key) }
        val items = texts.mapNotNull { text ->
            sources.filter { it.id != known?.id }.firstNotNullOfOrNull { lists.findItems(it.id, text).firstOrNull() }
        }.distinctBy { it.id }
        if (items.isEmpty()) return BuiltinResult.fail("item not found")
        val moved = items.map(ItemQuantity::inline)
        if (context.dryRun) return answer(known?.name ?: target, moved)
        val created = known == null
        val list = known ?: lists.createList(HebrewText.listDisplayName(target))
        lists.moveItems(items, list.id)
        return answer(list.name, moved).copy(
            undo = {
                lists.putBack(items)
                if (created) lists.deleteIfEmpty(list.id)
            },
        )
    }

    private fun answer(list: String, moved: List<String>) = BuiltinResult(
        data = mapOf("list" to list, "moved" to moved, "text" to "העברתי לרשימת $list: ${hebrewJoin(moved)}."),
    )
}

package io.github.efrul.ozersheli.executors

import io.github.efrul.ozersheli.data.model.TaskList
import io.github.efrul.ozersheli.data.repo.ItemQuantity
import io.github.efrul.ozersheli.data.repo.ListsRepository
import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult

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

/**
 * `lists.add`: `list` (created when missing), `items` (a list, or text such as "חלב, ביצים ולחם") → `list`,
 * `listId`, `items`, `count`, `created`. Undo removes the added items (and the list, if it was created).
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
                if (created) lists.deleteList(list.id) else lists.removeItems(added)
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
 * `lists.show`: `list` → `list`, `listId`, `count` (open items), `total`, `items` (open), `done`, and `summary`
 * when there are open items ("ברשימת קניות: 2 חלב, ביצים ולחם").
 */
class ListsShow(private val lists: ListsRepository) : Builtin {
    override val id = "lists.show"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val name = listName(args) ?: ListsAdd.DEFAULT_LIST
        val list = lists.resolve(args)?.let { lists.get(it.id) }
            ?: return BuiltinResult(data = mapOf("list" to name, "count" to 0, "total" to 0))
        val open = list.sortedItems.filterNot { it.done }.map(ItemQuantity::inline)
        val done = list.sortedItems.filter { it.done }.map(ItemQuantity::inline)
        val data = mutableMapOf<String, Any?>(
            "list" to list.list.name,
            "listId" to list.list.id,
            "count" to open.size,
            "total" to list.items.size,
            "items" to open,
            "done" to done,
        )
        if (open.isNotEmpty()) data["summary"] = "ברשימת ${list.list.name}: ${hebrewJoin(open)}"
        return BuiltinResult(data = data)
    }
}

/**
 * `lists.create`: `name` (or `list`), with what goes into it after a colon ("ציוד לטיול: פנס, מפה") → `list`, `listId`,
 * `created` (false if it existed), `items`, `text` (what was done) and `ask` (what to put in it, or what else). Undo
 * deletes a new list, and takes the items out of one that was there.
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
            undo = when {
                existing == null -> ({ lists.deleteList(list.id) })
                added.isNotEmpty() -> ({ lists.removeItems(added) })
                else -> null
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

/** `lists.clear_done`: `list` → `list`, `count` (items removed). Undo puts them back. */
class ListsClearDone(private val lists: ListsRepository) : Builtin {
    override val id = "lists.clear_done"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val list = lists.resolve(args) ?: return BuiltinResult.fail("list not found")
        if (context.dryRun) {
            val count = lists.get(list.id)?.items?.count { it.done } ?: 0
            return BuiltinResult(data = mapOf("list" to list.name, "count" to count))
        }
        val removed = lists.clearDone(list.id)
        return BuiltinResult(
            data = mapOf("list" to list.name, "listId" to list.id, "count" to removed.size),
            undo = { lists.restoreItems(removed) },
        )
    }
}

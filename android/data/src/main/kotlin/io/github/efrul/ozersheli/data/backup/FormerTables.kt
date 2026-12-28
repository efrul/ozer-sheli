package io.github.efrul.ozersheli.data.backup

import io.github.efrul.ozersheli.data.model.FormerLists
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull

private const val LISTS = "lists"
private const val LIST_ITEMS = "list_items"
private const val ROWS = "note_items"

/**
 * The tables of a backup from before version 12 of the database, when lists had tables of their own, as they are now: a
 * list is a note that is a checklist, as `ListsToNotes` makes of it on the phone. Its rows get new ids, since those of
 * the items and of the rows were counted apart.
 */
internal fun withListsAsNotes(tables: Map<String, List<JsonObject>>): Map<String, List<JsonObject>> {
    val lists = tables[LISTS] ?: return tables
    val items = tables[LIST_ITEMS].orEmpty()
    val rows = tables[ROWS].orEmpty()
    val made = items.groupBy { it.long("listId") }.mapValues { (_, all) -> all.maxOf { it.long("createdAt") } }
    val asNotes = lists.map { list ->
        val created = list.long("createdAt")
        JsonObject(
            mapOf(
                "id" to JsonPrimitive(FormerLists.noteId(list.long("id"))),
                "title" to (list["name"] ?: JsonPrimitive("")),
                "body" to JsonPrimitive(""),
                "pinned" to (list["pinned"] ?: JsonPrimitive(0)),
                "createdAt" to JsonPrimitive(created),
                "updatedAt" to JsonPrimitive(maxOf(created, made[list.long("id")] ?: 0)),
                "checklist" to JsonPrimitive(1),
            ),
        )
    }
    val after = rows.maxOfOrNull { it.long("id") } ?: 0
    val asRows = items.sortedWith(compareBy({ it.long("listId") }, { it.long("position") }, { it.long("id") }))
        .mapIndexed { at, item ->
            val kept: Map<String, JsonElement> = item.filterKeys { it != "listId" }
            JsonObject(
                kept + mapOf(
                    "id" to JsonPrimitive(after + 1 + at),
                    "noteId" to JsonPrimitive(FormerLists.noteId(item.long("listId"))),
                    "quantity" to (item["quantity"] ?: JsonNull),
                ),
            )
        }
    return tables - LISTS - LIST_ITEMS +
        mapOf(Backup.NOTES to tables[Backup.NOTES].orEmpty() + asNotes, ROWS to rows + asRows)
}

private fun JsonObject.long(column: String): Long = (this[column] as? JsonPrimitive)?.longOrNull ?: 0

package io.github.efrul.ozersheli.data.repo

import io.github.efrul.ozersheli.data.db.MinyanDao
import io.github.efrul.ozersheli.data.model.Minyan
import io.github.efrul.ozersheli.data.model.Shul
import io.github.efrul.ozersheli.data.model.ShulWithMinyanim
import kotlinx.coroutines.flow.Flow
import java.time.Clock

/**
 * The synagogues and the prayers in them (ADR-0024, docs/design/screens.md §19). It stores and reads them; when each
 * prayer comes is worked out by `MinyanTimes` of core:builtins, by the day and its zmanim.
 */
class MinyanimRepository(private val dao: MinyanDao, private val clock: Clock) {
    /** Every synagogue with its prayers, in the user's order. */
    val shuls: Flow<List<ShulWithMinyanim>> = dao.observeAll()

    suspend fun all(): List<ShulWithMinyanim> = dao.all()

    suspend fun get(id: Long): ShulWithMinyanim? = dao.get(id)

    /**
     * Saves [shul] with [minyanim] and no others: a new one (id 0) comes last. A prayer that was
     * there keeps its id. Returns it as it was saved.
     */
    suspend fun save(shul: Shul, minyanim: List<Minyan>): ShulWithMinyanim {
        val now = clock.millis()
        val row = if (shul.id == 0L) {
            shul.copy(position = dao.maxPosition() + 1, createdAt = now, updatedAt = now)
        } else {
            shul.copy(updatedAt = now)
        }
        val id = dao.write(row, minyanim)
        return dao.get(id) ?: ShulWithMinyanim(row.copy(id = id), minyanim)
    }

    /** Adds [minyan] to the synagogue [shulId] beside those it has. Returns its id. */
    suspend fun add(shulId: Long, minyan: Minyan): Long =
        dao.insertMinyanim(listOf(minyan.copy(id = 0, shulId = shulId))).single()

    /** Sets how long before each prayer, by its id, the phone reminds of it, in minutes; null for never. */
    suspend fun remind(before: Map<Long, Int?>) = dao.remind(before)

    /** Writes [minyan] over the one with its id; nothing when it is gone. */
    suspend fun change(minyan: Minyan) = dao.updateMinyan(minyan)

    suspend fun deleteMinyan(id: Long) = dao.deleteMinyan(id)

    /** Deletes the synagogue [id] and its prayers. */
    suspend fun delete(id: Long) = dao.deleteShul(id)

    /** Puts back what [delete] took, with the ids it had. */
    suspend fun restore(old: ShulWithMinyanim) {
        dao.insertShul(old.shul)
        dao.insertMinyanim(old.minyanim)
    }

    /** Puts back what [deleteMinyan] took, unless its synagogue is gone since. */
    suspend fun restore(old: Minyan) {
        if (dao.get(old.shulId) != null) dao.insertMinyanim(listOf(old))
    }
}

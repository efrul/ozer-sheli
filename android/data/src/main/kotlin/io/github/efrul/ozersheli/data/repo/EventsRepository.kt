package io.github.efrul.ozersheli.data.repo

import io.github.efrul.ozersheli.data.db.EventDao
import io.github.efrul.ozersheli.data.model.CalendarEvent
import kotlinx.coroutines.flow.Flow
import java.time.Clock
import java.time.Instant

/**
 * The events of the assistant's own calendar (ADR-0020, docs/design/screens.md §14). It stores and reads them; the
 * days a repeating event falls on are worked out by the app, with the Hebrew calendar of core:builtins.
 */
class EventsRepository(private val dao: EventDao, private val clock: Clock) {
    /** The events that start in [from, to), and every repeating one. */
    fun observeBetween(from: Instant, to: Instant): Flow<List<CalendarEvent>> =
        dao.observeBetween(from.toEpochMilli(), to.toEpochMilli())

    /** The events that start in [from, to), and every repeating one. */
    suspend fun between(from: Instant, to: Instant): List<CalendarEvent> =
        dao.between(from.toEpochMilli(), to.toEpochMilli())

    suspend fun get(id: Long): CalendarEvent? = dao.get(id)

    /** The events with an alert that start at [from] or later, and every repeating one with an alert. */
    suspend fun withAlerts(from: Instant): List<CalendarEvent> = dao.withAlerts(from.toEpochMilli())

    /** Saves [event]: a new one (id 0) gets its id and creation time, an existing one its update time. */
    suspend fun save(event: CalendarEvent): CalendarEvent {
        val now = clock.millis()
        return if (event.id == 0L) {
            val created = event.copy(createdAt = now, updatedAt = now)
            created.copy(id = dao.insert(created))
        } else {
            event.copy(updatedAt = now).also { dao.update(it) }
        }
    }

    suspend fun delete(id: Long) = dao.delete(id)

    /** Brings back [event] as it was before [delete], with its id: what points at it finds it again. */
    suspend fun restore(event: CalendarEvent) {
        dao.insert(event)
    }
}

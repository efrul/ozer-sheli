package io.github.efrul.ozersheli.automations

import io.github.efrul.ozersheli.automations.AutomationManager.Companion.watched
import io.github.efrul.ozersheli.builtins.DeviceEvents
import io.github.efrul.ozersheli.data.repo.AutomationsRepository

/**
 * Hands an event on the phone to the automations that wait for it (docs/platform/automation.md §3): those that are on
 * and armed for an event, whose trigger's answer [DeviceEvents.matches] the event, and those that wait for the end of
 * their trigger to put values back. Each one runs through [queue], with
 * the event's values, since running waits for the engine. Reads only Room, so an event is handed over at once, also
 * while the engine is still being built.
 */
class AutomationEvents(private val repository: AutomationsRepository, private val queue: AutomationQueue) {
    /**
     * Hands [event] (`watch` and what happened, as [DeviceEvents.matches] reads it) to every automation that waits
     * for it. Returns their ids.
     */
    suspend fun dispatch(event: Map<String, Any?>): List<String> {
        val starts = repository.watchingNow()
            .filter { saved -> saved.watched()?.let { DeviceEvents.matches(it, event) } == true }
            .map { it.id }
        // The end of a trigger that an automation waits for to put values back ("בסיום", automation.md §3.1), also
        // when it is no longer armed: it ran its last time, or was turned off since.
        val ends = repository.restoreEnds()
            .filter { row -> AutomationManager.data(row.previous)?.let { DeviceEvents.matches(it, event) } == true }
            .map { it.automationId }
        val ids = (starts + ends).distinct()
        for (id in ids) queue.fire(id, armedAt = null, event = event)
        return ids
    }
}

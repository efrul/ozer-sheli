package io.github.efrul.ozersheli.automations

import io.github.efrul.ozersheli.automations.AutomationManager.Companion.watched
import io.github.efrul.ozersheli.builtins.DeviceEvents
import io.github.efrul.ozersheli.data.repo.AutomationsRepository

/**
 * Hands an event on the phone to the automations that wait for it (docs/platform/automation.md §3): those that are on
 * and armed for an event, whose trigger's answer [DeviceEvents.matches] the event. Each one runs through [queue], with
 * the event's values, since running waits for the engine. Reads only Room, so an event is handed over at once, also
 * while the engine is still being built.
 */
class AutomationEvents(private val repository: AutomationsRepository, private val queue: AutomationQueue) {
    /**
     * Hands [event] (`watch` and what happened, as [DeviceEvents.matches] reads it) to every automation that waits
     * for it. Returns their ids.
     */
    suspend fun dispatch(event: Map<String, Any?>): List<String> {
        val ids = repository.watchingNow()
            .filter { saved -> saved.watched()?.let { DeviceEvents.matches(it, event) } == true }
            .map { it.id }
        for (id in ids) queue.fire(id, armedAt = null, event = event)
        return ids
    }
}

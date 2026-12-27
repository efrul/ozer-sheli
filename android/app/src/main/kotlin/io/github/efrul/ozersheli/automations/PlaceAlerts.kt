package io.github.efrul.ozersheli.automations

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.location.LocationManager
import androidx.core.content.edit
import io.github.efrul.ozersheli.builtins.DeviceEvents
import io.github.efrul.ozersheli.builtins.PlacePosition
import io.github.efrul.ozersheli.builtins.PlacePresence
import io.github.efrul.ozersheli.builtins.TriggerPlace
import io.github.efrul.ozersheli.platform.Fix
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * The circle around a saved place that an automation waits for (`trigger.place`): one alert for each place and
 * radius.
 */
data class Fence(val place: String, val radius: Int, val latitude: Double, val longitude: Double) {
    val key: String get() = key(place, radius)

    companion object {
        fun key(place: String, radius: Int) = "$place:$radius"

        /** The place and radius of [key], or null when it is not one. */
        fun parse(key: String): Pair<String, Int>? {
            val place = key.substringBeforeLast(':', "").ifEmpty { return null }
            val radius = key.substringAfterLast(':').toIntOrNull() ?: return null
            return place to radius
        }

        /** The circle the armed answer of a `trigger.place` waits for, or null for any other answer. */
        fun of(armed: Map<String, Any?>): Fence? {
            if (armed["watch"]?.toString() != DeviceEvents.PLACE) return null
            val place = armed["place"]?.toString()?.ifBlank { null } ?: return null
            val radius = (armed["radius"] as? Number)?.toInt() ?: TriggerPlace.DEFAULT_RADIUS
            val latitude = (armed["latitude"] as? Number)?.toDouble() ?: return null
            val longitude = (armed["longitude"] as? Number)?.toDouble() ?: return null
            return Fence(place, radius, latitude, longitude)
        }
    }
}

/** Where the circles are watched: Android's proximity alerts, or a fake in tests. */
interface Geofences {
    /** Watches [fence], in place of the circle set before for its place and radius. False when it cannot. */
    fun set(fence: Fence): Boolean

    /**
     * Whether the circle of [fence]'s place and radius is still watched: Android drops them all after a reboot, and
     * when the app is force-stopped.
     */
    fun isSet(fence: Fence): Boolean

    /** Stops watching the circle of [place] and [radius]. */
    fun remove(place: String, radius: Int)
}

/**
 * Android's proximity alerts (`LocationManager.addProximityAlert`), which [PlaceEventReceiver] gets, also while the
 * app is not running. They need precise location, and in the background location all the time; without them the
 * circle is not set. They stay set when the process dies, and go with a reboot or a force stop, which also cancels
 * their intents: an intent that is still there says the circle is ([isSet]).
 */
class AndroidGeofences(private val context: Context) : Geofences {
    private val manager: LocationManager? get() = context.getSystemService(LocationManager::class.java)

    // Without location access Android throws, and the circle is not set.
    @SuppressLint("MissingPermission")
    override fun set(fence: Fence): Boolean {
        val intent = PlaceEventReceiver.pendingIntent(context, fence.place, fence.radius)
        val done = try {
            val manager = manager
            if (manager != null) {
                // Android keeps a circle for each position given with the same intent: the old one goes first.
                manager.removeProximityAlert(intent)
                manager.addProximityAlert(
                    fence.latitude,
                    fence.longitude,
                    fence.radius.toFloat(),
                    NEVER_EXPIRES,
                    intent,
                )
            }
            manager != null
        } catch (_: SecurityException) {
            false
        } catch (_: IllegalArgumentException) {
            false
        }
        if (!done) intent.cancel()
        return done
    }

    override fun isSet(fence: Fence): Boolean =
        PlaceEventReceiver.existingPendingIntent(context, fence.place, fence.radius) != null

    override fun remove(place: String, radius: Int) {
        val intent = PlaceEventReceiver.existingPendingIntent(context, place, radius) ?: return
        try {
            manager?.removeProximityAlert(intent)
        } catch (_: SecurityException) {
            // Nothing was set without location access.
        }
        intent.cancel()
    }

    private companion object {
        const val NEVER_EXPIRES = -1L
    }
}

/**
 * What is known between alerts, kept across restarts: which circles are set, and for each the position it was set
 * for, whether the phone is inside it (null: not known), and whether that is sure: said by an alert, or by a position
 * after the circle was set. What was known before a circle was set again (after a reboot) is a guess, which a
 * position replaces.
 */
class PlacePresenceStore(private val prefs: SharedPreferences) {
    data class Presence(val latitude: Double, val longitude: Double, val inside: Boolean?, val sure: Boolean)

    fun registered(): Set<String> = prefs.getStringSet(REGISTERED, null).orEmpty().toSet()

    fun setRegistered(keys: Set<String>) = prefs.edit { putStringSet(REGISTERED, keys) }

    fun presence(key: String): Presence? {
        val position = prefs.getString("$key.position", null)?.split(',') ?: return null
        val latitude = position.getOrNull(0)?.toDoubleOrNull() ?: return null
        val longitude = position.getOrNull(1)?.toDoubleOrNull() ?: return null
        val inside = if (prefs.contains("$key.inside")) prefs.getBoolean("$key.inside", false) else null
        return Presence(latitude, longitude, inside, prefs.getBoolean("$key.sure", false))
    }

    /** Whether the phone is inside the circle of [key], as last known. */
    fun inside(key: String): Boolean? = presence(key)?.inside

    /** The circle of [fence], with whether the phone is [inside] it, and whether that is [sure]. */
    fun put(fence: Fence, inside: Boolean?, sure: Boolean) = prefs.edit {
        putString("${fence.key}.position", "${fence.latitude},${fence.longitude}")
        if (inside == null) remove("${fence.key}.inside") else putBoolean("${fence.key}.inside", inside)
        putBoolean("${fence.key}.sure", sure)
    }

    /** Whether the phone is [inside] the circle of [key], as an alert said. */
    fun setInside(key: String, inside: Boolean) = prefs.edit {
        putBoolean("$key.inside", inside)
        putBoolean("$key.sure", true)
    }

    /** What is known for the circle of [key] is only a guess from now on: it was set again. */
    fun doubt(key: String) = prefs.edit { putBoolean("$key.sure", false) }

    fun forget(key: String) = prefs.edit {
        remove("$key.position")
        remove("$key.inside")
        remove("$key.sure")
    }

    private companion object {
        const val REGISTERED = "registered"
    }
}

/**
 * Watches the saved places that automations wait for (`trigger.place`, docs/platform/automation.md §3): a circle
 * around each place their armed answers name ([watching]), set through [geofences], and turns Android's alerts into
 * the events [AutomationEvents] hands on ([alert]).
 *
 * A circle is set when an automation starts waiting for it, when its place moves, and when Android dropped it (a
 * reboot or a force stop, [Geofences.isSet]); not each time the process starts, since Android says "entered" again
 * for a circle the phone is in whenever one is set, and that alert would start the process again. Whether the phone
 * is inside each circle is kept ([store]), and an alert that does not change it is no event ([PlacePresence]). For a
 * circle that was just set it is worked out from a recent position ([position], [SEED_MAX_AGE_MS]) unless an alert
 * said first ([settle]). Until then it is what was known before, or not known for a new circle, and then the first
 * alert only says where the phone is.
 */
class PlaceAlerts(
    private val watching: Flow<List<Map<String, Any?>>>,
    private val geofences: Geofences,
    private val store: PlacePresenceStore,
    private val position: suspend () -> Fix?,
) {
    private val lock = Any()

    /** Keeps the circles set as the automations change, in [scope], for as long as it lives. */
    fun start(scope: CoroutineScope): Job = scope.launch {
        watching.map { armed -> armed.mapNotNull(Fence::of).toSet() }.distinctUntilChanged().collect { fences ->
            val unsure = sync(fences)
            if (unsure.isNotEmpty()) settle(unsure)
        }
    }

    /**
     * Sets a circle for each of [fences] that is not set, and takes away the ones no automation waits for any more →
     * the circles where whether the phone is inside is not sure, for [settle].
     */
    fun sync(fences: Set<Fence>): Set<Fence> = synchronized(lock) {
        val wanted = fences.associateBy { it.key }
        val registered = store.registered()
        for (key in registered - wanted.keys) {
            Fence.parse(key)?.let { (place, radius) -> geofences.remove(place, radius) }
            store.forget(key)
        }
        val set = mutableSetOf<String>()
        val unsure = mutableSetOf<Fence>()
        for (fence in wanted.values) {
            val known = store.presence(fence.key)
            val moved = known == null || known.latitude != fence.latitude || known.longitude != fence.longitude
            if (!moved && fence.key in registered && geofences.isSet(fence)) {
                set += fence.key
                if (known?.sure != true) unsure += fence
                continue
            }
            // While it was not set the phone may have moved: what was known is a guess until a position or an alert.
            if (moved) store.put(fence, null, sure = false) else store.doubt(fence.key)
            unsure += fence
            if (geofences.set(fence)) set += fence.key
        }
        store.setRegistered(set)
        unsure
    }

    /**
     * Works out whether the phone is inside each of [fences] from a recent position, where no alert said since the
     * circle was set: an alert that started the process may still be on its way, and a position must not swallow it.
     */
    suspend fun settle(fences: Set<Fence>) {
        val fix = position()?.takeIf { it.ageMillis <= SEED_MAX_AGE_MS } ?: return
        synchronized(lock) {
            for (fence in fences) {
                val known = store.presence(fence.key) ?: continue
                if (known.sure || known.latitude != fence.latitude || known.longitude != fence.longitude) continue
                store.put(fence, inside(fence, fix), sure = true)
            }
        }
    }

    /**
     * An alert from Android that the phone entered the circle of [place] and [radius] ([entering]) or left it: the
     * event for [AutomationEvents.dispatch], or null when it changes nothing that was known.
     */
    fun alert(place: String, radius: Int, entering: Boolean): Map<String, Any?>? {
        val key = Fence.key(place, radius)
        val change = synchronized(lock) {
            PlacePresence.alert(store.inside(key), entering).also { store.setInside(key, it.inside) }
        }
        val state = change.event ?: return null
        return mapOf("watch" to DeviceEvents.PLACE, "place" to place, "state" to state, "radius" to radius.toLong())
    }

    /** Whether the phone is within [radius] of [place], when an alert or a position said since its circle was set. */
    fun isInside(place: String, radius: Int): Boolean? = synchronized(lock) {
        store.presence(Fence.key(place, radius))?.takeIf { it.sure }?.inside
    }

    private fun inside(fence: Fence, fix: Fix): Boolean = PlacePresence.inside(
        PlacePosition(fence.latitude, fence.longitude),
        fence.radius.toDouble(),
        fix.latitude,
        fix.longitude,
        fix.accuracyMeters?.toDouble(),
    )

    companion object {
        /** A position older than this may be from somewhere else, and does not say where the phone is now. */
        const val SEED_MAX_AGE_MS = 10 * 60 * 1000L
    }
}

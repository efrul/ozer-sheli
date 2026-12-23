package io.github.efrul.ozersheli.builtins

import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import kotlin.math.floor
import kotlin.math.max

/*
 * Place triggers (docs/platform/automation.md §3): arriving at a saved place, or leaving it. The app keeps where the
 * places are ([SavedPlaces]) and asks Android to watch a circle around each place an automation waits for
 * (`LocationManager.addProximityAlert`). Asked like a query, as the device triggers are, the trigger answers what to
 * watch: `watch: place`, the place, `state`, the circle (`latitude`, `longitude`, `radius`), `text`, and `permissions`.
 * Android tells an app it entered or left a place only with precise location, and in the background with location
 * all the time.
 */

/** Where a saved place is, in degrees. */
data class PlacePosition(val latitude: Double, val longitude: Double)

/**
 * The places the user saved, by id: [Places.ALL], and those the user added. The app reads them from its settings; tests
 * give them.
 */
fun interface SavedPlaces {
    /** Where [place] is, or null when no position was saved for it. */
    suspend fun position(place: String): PlacePosition?

    /** How [place] is said, or null for one that is not there, or no longer. */
    suspend fun words(place: String): Places.Words? = Places.ALL[place]

    companion object {
        /** Every place saved, at a sample position and called by its id: for `ozer`, where a trigger only says itself. */
        val ANY: SavedPlaces = object : SavedPlaces {
            override suspend fun position(place: String) = PlacePosition(31.7683, 35.2137)

            override suspend fun words(place: String) = Places.ALL[place] ?: Places.named(place)
        }

        /** No place saved. */
        val NONE: SavedPlaces = SavedPlaces { null }
    }
}

/** The places a trigger can wait for, and how the card says arriving at each and leaving it. */
object Places {
    /** A saved place: its name, where to ("הביתה") and where from ("מהבית"). */
    data class Words(val name: String, val to: String, val from: String)

    /** By id: `home` and `work`, as `places.saved` and the navigation pack's `saved_place` list name them. */
    val ALL: Map<String, Words> = linkedMapOf(
        "home" to Words("הבית", "הביתה", "מהבית"),
        "work" to Words("העבודה", "לעבודה", "מהעבודה"),
    )

    private val OTHER_NAMES = mapOf(
        "home" to setOf("בית", "דירה"),
        "work" to setOf("עבודה", "משרד", "מקום עבודה", "מקום העבודה"),
    )

    /**
     * The id of home or work when [name] is one of the ways to call them ("הבית שלי", "המשרד"), for a request whose
     * place was said as free text: "נווט למשרד בגוגל מפות". Null for any other name.
     */
    fun idOf(name: String): String? {
        val own = name.trim().removeSuffix(" שלי").removeSuffix(" שלנו")
        return OTHER_NAMES.entries.firstOrNull { (_, names) -> own in names || own.removePrefix("ה") in names }?.key
    }

    /**
     * How a place the user added is said, by its [name]: "לחדר כושר" and "מחדר כושר", "ל-IKEA". A name that starts with ה
     * may have the article or only look so ("הסופר", "הדר"), and "אל" goes before both.
     */
    fun named(name: String): Words = Words(
        name = name,
        to = if (name.startsWith('ה')) "אל $name" else prefixed('ל', name),
        from = prefixed('מ', name),
    )

    private fun prefixed(letter: Char, name: String) =
        if (name.firstOrNull()?.let { it in 'א'..'ת' } == true) "$letter$name" else "$letter-$name"
}

/**
 * Whether the phone is inside a saved place, between Android's proximity alerts. An alert says the phone entered the
 * circle or left it; Android also says "entered" for a circle the phone is already in, the first time it finds the
 * phone there after the alert is set, which happens again after every reboot. So an alert is an event only when it
 * changes what was known: [alert].
 */
object PlacePresence {
    /**
     * What an alert means: whether the phone is [inside] the place now, and the event to hand on, [DeviceEvents.ARRIVE]
     * or [DeviceEvents.LEAVE], or null when it is none.
     */
    data class Change(val inside: Boolean, val event: String?)

    /**
     * An alert that the phone entered the place ([entering]) or left it, when it was known to be inside it ([inside] true),
     * outside it (false), or not known (null). Entering a place it was outside is arriving and leaving one it was in
     * is leaving; anything else only says where it is now: entering a place it is in, or one where it was not known to
     * be, such as when the alert was set with no position to tell.
     */
    fun alert(inside: Boolean?, entering: Boolean): Change = when {
        entering && inside == false -> Change(true, DeviceEvents.ARRIVE)
        entering -> Change(true, null)
        inside == true -> Change(false, DeviceEvents.LEAVE)
        else -> Change(false, null)
    }

    /**
     * Whether a position at [latitude], [longitude], to within [accuracyMeters], is inside the circle of [radiusMeters]
     * around [place], as Android counts it: within the radius, or within the accuracy when it is the larger.
     */
    fun inside(
        place: PlacePosition,
        radiusMeters: Double,
        latitude: Double,
        longitude: Double,
        accuracyMeters: Double? = null,
    ): Boolean {
        val meters = Localities.distanceKm(place.latitude, place.longitude, latitude, longitude) * 1000
        return meters <= max(radiusMeters, accuracyMeters ?: 0.0)
    }
}

/**
 * `trigger.place { place, state, radius }`: when the phone arrives at a saved place (`state: arrive`, the default) or
 * leaves it (`leave`). `place` is the id of one of [Places.ALL] or of a place the user added, and needs a position saved
 * for it ([SavedPlaces]); `radius` is how far from it still counts as there, in whole meters ([MIN_RADIUS] to
 * [MAX_RADIUS], [DEFAULT_RADIUS] when missing). Answers `watch: place`, `place`, `state`, `radius`, `latitude`,
 * `longitude`, `text` ("כשמגיעים הביתה") and `permissions`. Fails when no position is saved for the place, with "no
 * position saved for <place>", and with "unknown place '<place>'" for one the user removed.
 */
class TriggerPlace(private val places: SavedPlaces) : Builtin {
    override val id: String = "trigger.place"

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult = guarded {
        val place = Args.requireText(args, "place").lowercase()
        val words = places.words(place) ?: throw ArgumentException("unknown place '$place'")
        val state = Args.text(args, "state")?.lowercase() ?: DeviceEvents.ARRIVE
        if (state != DeviceEvents.ARRIVE && state != DeviceEvents.LEAVE) {
            throw ArgumentException("'state' is ${DeviceEvents.ARRIVE} or ${DeviceEvents.LEAVE}, not '$state'")
        }
        val radius = radius(args)
        val position = places.position(place) ?: return@guarded BuiltinResult.fail("no position saved for $place")
        val text = if (state == DeviceEvents.ARRIVE) "כשמגיעים ${words.to}" else "כשיוצאים ${words.from}"
        DeviceArgs.answer(
            DeviceEvents.PLACE,
            text,
            mapOf(
                "place" to place,
                "state" to state,
                "radius" to radius.toLong(),
                "latitude" to position.latitude,
                "longitude" to position.longitude,
            ),
            listOf(DeviceEvents.FINE_LOCATION, DeviceEvents.BACKGROUND_LOCATION),
            DeviceArgs.TriggerEnd(DeviceEvents.LEAVE, "כשיוצאים ${words.from}").takeIf { state == DeviceEvents.ARRIVE },
        )
    }

    private fun radius(args: Map<String, Any?>): Int {
        val meters = Args.number(args, "radius") ?: return DEFAULT_RADIUS
        if (meters != floor(meters) || meters < MIN_RADIUS || meters > MAX_RADIUS) {
            val said = Numbers.format(meters)
            throw ArgumentException("'radius' is whole meters from $MIN_RADIUS to $MAX_RADIUS, not $said")
        }
        return meters.toInt()
    }

    companion object {
        /** Wide enough for a position found in the background, from Wi-Fi or cell towers, to land inside it. */
        const val DEFAULT_RADIUS = 150

        /** A smaller circle is within the error of a position found in the background. */
        const val MIN_RADIUS = 50

        const val MAX_RADIUS = 10_000
    }
}

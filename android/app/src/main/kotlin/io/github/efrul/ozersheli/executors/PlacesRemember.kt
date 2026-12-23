package io.github.efrul.ozersheli.executors

import android.Manifest
import io.github.efrul.ozersheli.assist.called
import io.github.efrul.ozersheli.assist.words
import io.github.efrul.ozersheli.data.prefs.SavedPlace
import io.github.efrul.ozersheli.data.prefs.SavedPosition
import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import io.github.efrul.ozersheli.platform.MissingAccess
import io.github.efrul.ozersheli.platform.NoFix
import io.github.efrul.ozersheli.platform.PositionSource
import kotlin.math.roundToInt

/**
 * `places.remember { place }`: saves where the phone is now as the position of `place`, which automations that wait for
 * arriving there or leaving it watch (`trigger.place`, docs/platform/automation.md §3). It is `home`, `work`, or a place
 * the user added, by its id or its name; any other name is a new place. → `place` (its id), `label` ("הבית"),
 * `latitude`, `longitude`, `accuracy` (meters), `added` and `text` ("שמרתי את המיקום הנוכחי בתור הבית."). Undo puts back
 * the position saved before, or none, and removes a place that is new.
 *
 * A position older than [MAX_AGE_MS] fails with "no fresh position", and one less precise than [MAX_ACCURACY_M] with
 * "position not precise: <meters>", since either could save a place somewhere else. Without location access it fails
 * with `permission android.permission.ACCESS_FINE_LOCATION`, and the card asks for it.
 */
class PlacesRemember(
    private val position: PositionSource,
    private val places: suspend () -> List<SavedPlace>,
    private val save: suspend (SavedPlace) -> SavedPlace,
    private val remove: suspend (String) -> Unit,
) : Builtin {
    override val id = "places.remember"
    override val permissions: Set<String> = setOf(Manifest.permission.ACCESS_FINE_LOCATION)

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val said = Args.string(args, "place") ?: return BuiltinResult.fail("missing place")
        val fix = when (val found = position.current()) {
            is PositionSource.Result.Missing -> return when (found.why) {
                NoFix.PERMISSION -> BuiltinResult.fail(MissingAccess.reason(Manifest.permission.ACCESS_FINE_LOCATION))
                NoFix.OFF -> BuiltinResult.fail("location off")
                NoFix.TIMEOUT -> BuiltinResult.fail("no position")
            }

            is PositionSource.Result.Found -> found.fix
        }
        if (fix.ageMillis > MAX_AGE_MS) return BuiltinResult.fail("no fresh position")
        val accuracy = fix.accuracyMeters?.roundToInt()
        if (accuracy != null && accuracy > MAX_ACCURACY_M) return BuiltinResult.fail("position not precise: $accuracy")
        val before = places().called(said)
        val here = SavedPosition(fix.latitude, fix.longitude)
        val place = save((before ?: SavedPlace("", name = said)).copy(position = here))
        return BuiltinResult(
            data = buildMap {
                put("place", place.id)
                put("label", place.words.name)
                put("added", before == null)
                put("latitude", fix.latitude)
                put("longitude", fix.longitude)
                accuracy?.let { put("accuracy", it.toLong()) }
                put("text", "שמרתי את המיקום הנוכחי בתור ${place.words.name}.")
            },
            undo = { if (before == null) remove(place.id) else save(before) },
        )
    }

    companion object {
        /** A position older than this may be from somewhere else: the phone may have moved since. */
        const val MAX_AGE_MS = 2 * 60 * 1000L

        /** Farther than a street or two away: a place saved like this would not be found again. */
        const val MAX_ACCURACY_M = 500
    }
}

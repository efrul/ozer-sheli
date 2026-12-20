package io.github.efrul.ozersheli.executors

import android.Manifest
import io.github.efrul.ozersheli.builtins.Places
import io.github.efrul.ozersheli.data.prefs.SavedPosition
import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import io.github.efrul.ozersheli.platform.MissingAccess
import io.github.efrul.ozersheli.platform.NoFix
import io.github.efrul.ozersheli.platform.PositionSource
import kotlin.math.roundToInt

/**
 * `places.remember { place: home | work }`: saves where the phone is now as the position of `place`, which
 * automations that wait for arriving there or leaving it watch (`trigger.place`, docs/platform/automation.md §3) →
 * `place`, `label` ("הבית"), `latitude`, `longitude`, `accuracy` (meters) and `text` ("שמרתי את המיקום הנוכחי בתור
 * הבית."). Undo puts back the position saved before, or none.
 *
 * A position older than [MAX_AGE_MS] fails with "no fresh position", and one less precise than [MAX_ACCURACY_M] with
 * "position not precise: <meters>", since either could save a place somewhere else. Without location access it fails
 * with `permission android.permission.ACCESS_FINE_LOCATION`, and the card asks for it.
 */
class PlacesRemember(
    private val position: PositionSource,
    private val saved: suspend () -> Map<String, SavedPosition>,
    private val save: suspend (String, SavedPosition?) -> Unit,
) : Builtin {
    override val id = "places.remember"
    override val permissions: Set<String> = setOf(Manifest.permission.ACCESS_FINE_LOCATION)

    override suspend fun invoke(args: Map<String, Any?>, context: BuiltinContext): BuiltinResult {
        val place = Args.string(args, "place")?.lowercase() ?: return BuiltinResult.fail("missing place")
        val words = Places.ALL[place] ?: return BuiltinResult.fail("places.remember: unknown place '$place'")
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
        val before = saved()[place]
        save(place, SavedPosition(fix.latitude, fix.longitude))
        return BuiltinResult(
            data = buildMap {
                put("place", place)
                put("label", words.name)
                put("latitude", fix.latitude)
                put("longitude", fix.longitude)
                accuracy?.let { put("accuracy", it.toLong()) }
                put("text", "שמרתי את המיקום הנוכחי בתור ${words.name}.")
            },
            undo = { save(place, before) },
        )
    }

    companion object {
        /** A position older than this may be from somewhere else: the phone may have moved since. */
        const val MAX_AGE_MS = 2 * 60 * 1000L

        /** Farther than a street or two away: a place saved like this would not be found again. */
        const val MAX_ACCURACY_M = 500
    }
}

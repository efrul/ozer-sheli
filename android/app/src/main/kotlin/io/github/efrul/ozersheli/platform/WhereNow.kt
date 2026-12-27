package io.github.efrul.ozersheli.platform

import android.Manifest
import io.github.efrul.ozersheli.builtins.PhonePlace
import io.github.efrul.ozersheli.builtins.PlacePosition
import io.github.efrul.ozersheli.builtins.PlacePresence
import io.github.efrul.ozersheli.builtins.Read

/**
 * Whether the phone is at a saved place now, for `condition.place`: from a position of the last minutes, and when there
 * is none, as when nothing finds the phone indoors, from what the proximity alerts of an automation that waits for the
 * same place last said ([known]).
 */
class WhereNow(
    private val source: PositionSource,
    private val known: (place: String, radius: Int) -> Boolean? = { _, _ -> null },
) : PhonePlace {
    override suspend fun isAt(place: String, position: PlacePosition, radius: Int): Read<Boolean> {
        val result = source.current()
        if (result is PositionSource.Result.Found && result.fix.ageMillis <= MAX_AGE_MS) {
            val fix = result.fix
            val inside = PlacePresence.inside(
                position,
                radius.toDouble(),
                fix.latitude,
                fix.longitude,
                fix.accuracyMeters?.toDouble(),
            )
            return Read.Value(inside)
        }
        known(place, radius)?.let { return Read.Value(it) }
        return when ((result as? PositionSource.Result.Missing)?.why) {
            NoFix.PERMISSION -> Read.Denied(Manifest.permission.ACCESS_FINE_LOCATION)
            NoFix.OFF -> Read.Unknown("location is turned off")
            NoFix.TIMEOUT, null -> Read.Unknown("no position found")
        }
    }

    private companion object {
        /** A position older than this may be from somewhere else. */
        const val MAX_AGE_MS = 10 * 60 * 1000L
    }
}

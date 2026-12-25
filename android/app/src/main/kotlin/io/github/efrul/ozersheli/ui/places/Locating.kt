package io.github.efrul.ozersheli.ui.places

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.core.net.toUri
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.assist.words
import io.github.efrul.ozersheli.data.prefs.SavedPlace
import io.github.efrul.ozersheli.data.prefs.SavedPosition
import io.github.efrul.ozersheli.executors.PlacesRemember
import io.github.efrul.ozersheli.platform.Access
import io.github.efrul.ozersheli.platform.LocationReader
import io.github.efrul.ozersheli.platform.NoFix
import io.github.efrul.ozersheli.platform.PositionSource
import io.github.efrul.ozersheli.ui.common.rememberAccessRequest
import kotlinx.coroutines.CompletableDeferred
import kotlin.math.roundToInt

/** What "המיקום שלי עכשיו" found. */
sealed interface Located {
    data class Here(val position: SavedPosition) : Located

    /** [why] it is not known, with how many [meters] around for one that is too rough to save. */
    data class Unknown(@param:StringRes val why: Int, val meters: Int? = null) : Located
}

/** Where the phone is now, when that is good enough to be saved as a place: as [PlacesRemember] takes it. */
suspend fun PositionSource.here(): Located {
    val fix = when (val found = current()) {
        is PositionSource.Result.Found -> found.fix

        is PositionSource.Result.Missing -> return Located.Unknown(
            when (found.why) {
                NoFix.PERMISSION -> R.string.place_no_access
                NoFix.OFF -> R.string.place_off
                NoFix.TIMEOUT -> R.string.place_not_found
            },
        )
    }
    val meters = fix.accuracyMeters?.roundToInt()
    return when {
        fix.ageMillis > PlacesRemember.MAX_AGE_MS -> Located.Unknown(R.string.place_not_found)

        meters != null && meters > PlacesRemember.MAX_ACCURACY_M ->
            Located.Unknown(R.string.place_not_precise, meters)

        else -> Located.Here(SavedPosition(fix.latitude, fix.longitude))
    }
}

/** Finds where the phone is, asking for access to its location first when it was not given. */
@Composable
fun rememberLocating(location: LocationReader): suspend () -> Located {
    val answers = remember { Answers() }
    val request = rememberAccessRequest(onAnswer = answers::given)
    return remember(location, request) {
        suspend {
            if (!location.allowed()) {
                val answer = answers.next()
                request(Access.LOCATION)
                answer.await()
            }
            location.here()
        }
    }
}

/** The answer to the dialog of a permission, for whoever waits for it. */
private class Answers {
    private var waiting: CompletableDeferred<Unit>? = null

    fun next(): CompletableDeferred<Unit> = CompletableDeferred<Unit>().also { waiting = it }

    fun given() {
        waiting?.complete(Unit)
        waiting = null
    }
}

/** Opens [place] in the phone's map app: where it is, or else its address. False when no app shows places. */
fun showOnMap(context: Context, place: SavedPlace): Boolean {
    val where = place.position?.let { "$it(${place.words.name})" } ?: place.address ?: return false
    val at = place.position?.toString() ?: "0,0"
    return runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, "geo:$at?q=${Uri.encode(where)}".toUri()))
    }.isSuccess
}

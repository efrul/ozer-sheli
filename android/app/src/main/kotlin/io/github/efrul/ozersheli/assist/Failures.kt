package io.github.efrul.ozersheli.assist

import android.Manifest
import androidx.annotation.StringRes
import io.github.efrul.ozersheli.R
import io.github.efrul.ozersheli.builtins.TriggerPlace
import io.github.efrul.ozersheli.executors.ContactsFind
import io.github.efrul.ozersheli.executors.MediaLatest
import io.github.efrul.ozersheli.executors.MusicLines
import io.github.efrul.ozersheli.executors.PhoneDial
import io.github.efrul.ozersheli.platform.MissingAccess
import io.github.efrul.ozersheli.platform.ScreenLook

/**
 * What to say when a request failed for a reason that something can be done about: a tool's own `he.fail` is one text
 * for every reason, and "לא קיבלתי מסלול" says nothing to someone whose location is off (docs/design/screens.md §18).
 */
internal object Failures {
    private const val MOOVIDOS = "moovidos: "

    private val LOCATION = setOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)

    private val WORDS = setOf("${MOOVIDOS}to_not_found", "${MOOVIDOS}from_not_found", TriggerPlace.UNKNOWN_WAY)

    /** What failed is what was said, a place that nobody knows: the same request again would fail the same way. */
    fun isInTheWords(reason: String?): Boolean = reason in WORDS

    /**
     * An automation waits for a place ("כשאני מגיע לסבתא") that was not saved, or was saved without where it is
     * (`trigger.place`, `condition.place`): the settings are where a place is added, also from afar.
     */
    fun isUnknownPlace(reason: String?): Boolean =
        reason != null && (reason.startsWith("no position saved for ") || reason.startsWith("unknown place '"))

    /** The text for a failure's `reason`, or null when the tool's own text is the better one. */
    @StringRes
    fun text(reason: String?): Int? = when {
        reason == null -> null
        reason == MusicLines.UNTRUSTED -> R.string.fail_player_access
        reason == MusicLines.NO_FILES -> R.string.fail_music_access
        reason == PhoneDial.BAD_DIGITS -> R.string.fail_press_digits
        reason == ContactsFind.WHICH -> R.string.fail_which_contact
        reason == MediaLatest.NONE -> null
        reason.startsWith(MediaLatest.PREFIX_SOME) -> R.string.fail_media_some
        reason.startsWith(MediaLatest.PREFIX) -> R.string.fail_media_access
        MissingAccess.permission(reason) in LOCATION -> R.string.fail_location_access
        reason == "location off" -> R.string.fail_location_off
        reason == "no position" -> R.string.fail_no_position
        reason == ScreenLook.OWN -> R.string.fail_screen_own
        reason == ScreenLook.NOT_ASSISTANT -> R.string.fail_screen_not_assistant
        reason == ScreenLook.NO_TEXT -> R.string.fail_screen_no_text
        reason == ScreenLook.NO_SHOT -> R.string.fail_screen_no_shot
        reason.startsWith(MOOVIDOS) -> moovidos(reason.removePrefix(MOOVIDOS))
        else -> null
    }

    private fun moovidos(error: String): Int? = when (error) {
        "denied" -> R.string.fail_moovidos_denied
        "to_not_found" -> R.string.fail_moovidos_to
        "from_not_found" -> R.string.fail_moovidos_from
        "no_route" -> R.string.fail_moovidos_no_route
        "not_ready" -> R.string.fail_moovidos_not_ready
        "rate_limited" -> R.string.fail_moovidos_rate_limited
        "timeout" -> R.string.fail_moovidos_timeout
        "not_supported" -> R.string.fail_moovidos_old
        else -> null
    }
}

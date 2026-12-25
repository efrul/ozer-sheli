package io.github.efrul.ozersheli.builtins

import io.github.efrul.ozersheli.nlu.Zmanim
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * When the zmanim are at [place], for the recognizer: "מחר עשרים דקות לפני השקיעה" is a time once it is known when the sun
 * sets there. The times are those of `zmanim.get`, with the same rounding, on the clock of [zone], where the user is.
 */
class PlaceZmanim(private val place: ZmanimPlace, private val zone: ZoneId = place.zone) : Zmanim {
    private val dates = HebrewDates(place.inIsrael)

    override fun at(id: String, date: LocalDate, opinion: String?): LocalDateTime? {
        val zman = Zman.entries.firstOrNull { it.id == id } ?: return null
        val at = TriggerTimes.zmanOf(zman, place, date, dates, opinion) ?: return null
        return at.atZone(place.zone).withZoneSameInstant(zone).toLocalDateTime()
    }
}

package io.github.efrul.ozersheli.assist

import androidx.compose.runtime.Immutable
import java.time.LocalTime

/** One way to go by bus or train, as `transit.route` found it (docs/design/screens.md §18). Times are "HH:MM". */
@Immutable
data class Trip(
    val departure: String,
    val arrival: String,
    val minutes: Int,
    val legs: List<TripLeg>,
    /** When it is not today: "מחר". */
    val day: String? = null,
) {
    val rides: List<TripLeg.Ride> get() = legs.filterIsInstance<TripLeg.Ride>()

    /** When to be reminded to leave: a little before [departure], or null when there is no time for it any more. */
    fun reminder(now: LocalTime): String? {
        val leave = LocalTime.parse(departure)
        val early = leave.minusMinutes(REMIND_BEFORE)
        if (day != null) return early.toString()
        return early.takeIf { it > now && it < leave }?.toString()
    }

    private companion object {
        const val REMIND_BEFORE = 5L
    }
}

/** A part of a [Trip]. What Moovidos did not say is null. */
@Immutable
sealed interface TripLeg {
    data class Walk(val minutes: Int?) : TripLeg

    data class Ride(
        val line: String,
        val from: String,
        val to: String?,
        val departure: String?,
        val arrival: String?,
        val minutes: Int?,
    ) : TripLeg
}

/** The ways to go from [from] to [to]. */
@Immutable
data class TripAnswer(val from: String?, val to: String?, val trips: List<Trip>) {
    companion object {
        /** From what the tool found (`ResultCard.data`); null when it is not a trip. */
        fun of(data: Map<String, Any?>): TripAnswer? {
            val trips = data.objects("trips").mapNotNull(::trip)
            if (trips.isEmpty()) return null
            return TripAnswer(data.text("from"), data.text("to"), trips)
        }

        private fun trip(data: Map<*, *>): Trip? {
            val legs = data.objects("legs").map { leg ->
                if (leg.text("kind") == "ride") {
                    TripLeg.Ride(
                        line = leg.text("line").orEmpty(),
                        from = leg.text("from").orEmpty(),
                        to = leg.text("to"),
                        departure = leg.text("departure"),
                        arrival = leg.text("arrival"),
                        minutes = leg.number("minutes"),
                    )
                } else {
                    TripLeg.Walk(leg.number("minutes"))
                }
            }
            // Without a ride it is a walk, and the answer's words say it.
            if (legs.none { it is TripLeg.Ride }) return null
            return Trip(
                departure = data.text("departure") ?: return null,
                arrival = data.text("arrival") ?: return null,
                minutes = data.number("minutes") ?: return null,
                legs = legs,
                day = data.text("day"),
            )
        }
    }
}

/** The next departures at a stop, a row for each line and direction, the soonest first (`transit.departures`). */
@Immutable
data class StopAnswer(val name: String, val code: String, val lines: List<Line>, val call: String? = null) {
    /**
     * [first] is "4 דק׳" or "09:52", and [then] the times after it. [request] asks about this line alone, and [call]
     * calls the lines' centre about it.
     */
    data class Line(
        val line: String,
        val headsign: String,
        val first: String,
        val then: String?,
        val request: String? = null,
        val call: String? = null,
    )

    companion object {
        private val THEN = Regex("""\d{1,2}:\d{2}(, \d{1,2}:\d{2})*""")

        fun of(data: Map<String, Any?>): StopAnswer? {
            // Only departures have "departures"; nearby stops have a code and items too.
            if ("departures" !in data) return null
            val lines = data.objects("items").mapNotNull { item ->
                Line(
                    line = item.text("line") ?: return@mapNotNull null,
                    headsign = item.text("headsign").orEmpty(),
                    first = item.text("eta") ?: return@mapNotNull null,
                    then = item.text("detail")?.let { THEN.find(it)?.value },
                    request = item.text("request"),
                    call = item.text("call"),
                )
            }
            if (lines.isEmpty()) return null
            return StopAnswer(data.text("name") ?: return null, data.text("code").orEmpty(), lines, data.text("call"))
        }
    }
}

internal fun Map<*, *>.text(key: String): String? = this[key]?.toString()?.ifBlank { null }

private fun Map<*, *>.number(key: String): Int? = (this[key] as? Number)?.toInt()

internal fun Map<*, *>.objects(key: String): List<Map<*, *>> =
    (this[key] as? List<*>)?.filterIsInstance<Map<*, *>>().orEmpty()

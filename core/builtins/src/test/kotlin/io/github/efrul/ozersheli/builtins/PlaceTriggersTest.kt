package io.github.efrul.ozersheli.builtins

import io.github.efrul.ozersheli.engine.Builtin
import io.github.efrul.ozersheli.engine.BuiltinContext
import io.github.efrul.ozersheli.engine.BuiltinResult
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDateTime
import java.time.ZoneId

/** Arriving at a saved place and leaving it: what the trigger answers, and when an alert from Android is an event. */
class PlaceTriggersTest {
    private val context =
        BuiltinContext(LocalDateTime.parse("2026-12-20T10:00"), dryRun = true, zone = ZoneId.of("Asia/Jerusalem"))

    private val home = PlacePosition(31.7780, 35.2354)
    private val saved = SavedPlaces { place -> if (place == "home") home else null }
    private val trigger = TriggerPlace(saved)

    private suspend fun Builtin.answer(vararg args: Pair<String, Any?>): BuiltinResult = invoke(mapOf(*args), context)

    @Test
    fun `arriving home is watched in a circle around where home was saved`() = runTest {
        val arrive = trigger.answer("place" to "home")
        assertTrue(arrive.ok)
        val circle = mapOf(
            "watch" to "place",
            "place" to "home",
            "radius" to 150L,
            "latitude" to home.latitude,
            "longitude" to home.longitude,
        )
        assertEquals(
            circle + mapOf(
                "state" to "arrive",
                "text" to "כשמגיעים הביתה",
                "permissions" to listOf(DeviceEvents.FINE_LOCATION, DeviceEvents.BACKGROUND_LOCATION),
                // Its end, for "בסיום": leaving the same circle.
                "end" to circle + mapOf("state" to "leave", "text" to "כשיוצאים מהבית"),
            ),
            arrive.data,
        )
        assertNull(arrive.data["at"], "a place trigger never answers a time")
        val leave = trigger.answer("place" to "HOME", "state" to "leave", "radius" to 300)
        assertEquals("כשיוצאים מהבית", leave.data["text"])
        assertNull(leave.data["end"], "leaving has no end")
        assertEquals("leave", leave.data["state"])
        assertEquals(300L, leave.data["radius"])
        // As a pack's number param may give it.
        assertEquals(500L, trigger.answer("place" to "home", "radius" to "500").data["radius"])
    }

    @Test
    fun `work is said as work`() = runTest {
        val everywhere = TriggerPlace(SavedPlaces.ANY)
        assertEquals("כשמגיעים לעבודה", everywhere.answer("place" to "work").data["text"])
        assertEquals("כשיוצאים מהעבודה", everywhere.answer("place" to "work", "state" to "leave").data["text"])
    }

    @Test
    fun `a place the user added is said by its name`() = runTest {
        val gym = TriggerPlace(
            object : SavedPlaces {
                override suspend fun position(place: String) = home.takeIf { place == "3fa9c1" }

                override suspend fun words(place: String) = Places.named("חדר כושר").takeIf { place == "3fa9c1" }
            },
        )
        val arrive = gym.answer("place" to "3fa9c1")
        assertEquals("כשמגיעים לחדר כושר", arrive.data["text"])
        assertEquals("כשיוצאים מחדר כושר", (arrive.data["end"] as Map<*, *>)["text"])
        assertEquals("3fa9c1", arrive.data["place"])
        // After it was removed, or for a name in place of its id.
        assertEquals("unknown place 'חדר כושר'", gym.answer("place" to "חדר כושר").error)
        assertEquals(Places.Words("הסופר", "אל הסופר", "מהסופר", "ליד הסופר"), Places.named("הסופר"))
        assertEquals(Places.Words("IKEA", "ל-IKEA", "מ-IKEA", "ב-IKEA"), Places.named("IKEA"))
    }

    @Test
    fun `home and work have other names`() {
        for (name in listOf("הבית", "בית", "הבית שלי", "הדירה שלנו")) assertEquals("home", Places.idOf(name), name)
        for (name in listOf("העבודה", "משרד", "המשרד שלי", "מקום העבודה")) assertEquals("work", Places.idOf(name), name)
        for (name in listOf("בית שמש", "סבתא", "העבודה של אבא", "")) assertNull(Places.idOf(name), name)
    }

    @Test
    fun `a place with no position saved cannot be watched`() = runTest {
        val work = trigger.answer("place" to "work")
        assertFalse(work.ok)
        assertEquals("no position saved for work", work.error)
        assertEquals("no position saved for home", TriggerPlace(SavedPlaces.NONE).answer("place" to "home").error)
    }

    @Test
    fun `a place, a state or a radius it does not know is an error`() = runTest {
        assertEquals("'place' is missing", trigger.answer().error)
        assertEquals("unknown place 'gym'", trigger.answer("place" to "gym").error)
        assertEquals(
            "'state' is arrive or leave, not 'connected'",
            trigger.answer(
                "place" to "home",
                "state" to "connected",
            ).error,
        )
        val toward = trigger.answer("place" to "home", "state" to "toward")
        assertEquals(TriggerPlace.UNKNOWN_WAY, toward.error)
        for (radius in listOf(49, 10_001, 120.5, "קרוב")) {
            assertFalse(trigger.answer("place" to "home", "radius" to radius).ok, "radius $radius")
        }
        assertTrue(trigger.answer("place" to "home", "radius" to 50).ok)
        assertTrue(trigger.answer("place" to "home", "radius" to 10_000).ok)
    }

    @Test
    fun `being at a place is read from the phone, within the same radius`() = runTest {
        var asked: Triple<String, PlacePosition, Int>? = null
        val phone = PhonePlace { place, position, radius ->
            asked = Triple(place, position, radius)
            Read.Value(radius >= 300)
        }
        val now = BuiltinContext(LocalDateTime.parse("2026-12-20T10:00"), zone = ZoneId.of("Asia/Jerusalem"))
        val condition = ConditionPlace(saved, phone)
        val far = condition.invoke(mapOf("place" to "home"), now)
        assertEquals(false, far.data["value"])
        assertEquals("כשנמצאים בבית", far.data["text"])
        assertEquals(listOf(DeviceEvents.FINE_LOCATION, DeviceEvents.BACKGROUND_LOCATION), far.data["permissions"])
        assertEquals(Triple("home", home, 150), asked)
        assertEquals(true, condition.invoke(mapOf("place" to "home", "radius" to 300), now).data["value"])
        // Dry, it says itself and does not look for the phone.
        asked = null
        assertFalse("value" in condition.answer("place" to "home").data)
        assertNull(asked)
        assertEquals("no position saved for work", condition.answer("place" to "work").error)
        assertEquals("unknown place 'gym'", condition.answer("place" to "gym").error)
        val hidden = ConditionPlace(saved) { _, _, _ -> Read.Denied(DeviceEvents.FINE_LOCATION) }
        assertEquals(
            "permission ${DeviceEvents.FINE_LOCATION}",
            hidden.invoke(mapOf("place" to "home"), now).error,
        )
    }

    @Test
    fun `an event is the one when it is the place and the state the trigger waits for`() {
        val arriveHome = mapOf("watch" to "place", "place" to "home", "state" to "arrive", "radius" to 150L)
        fun event(place: String, state: String) = mapOf("watch" to "place", "place" to place, "state" to state)
        assertTrue(DeviceEvents.matches(arriveHome, event("home", "arrive")))
        assertFalse(DeviceEvents.matches(arriveHome, event("home", "leave")))
        assertFalse(DeviceEvents.matches(arriveHome, event("work", "arrive")))
        assertFalse(DeviceEvents.matches(arriveHome, mapOf("watch" to "wifi", "state" to "arrive", "place" to "home")))
        val leaveWork = mapOf("watch" to "place", "place" to "work", "state" to "leave")
        assertTrue(DeviceEvents.matches(leaveWork, event("work", "leave")))
        // An armed answer without a state waits for arriving, as the trigger does.
        assertTrue(DeviceEvents.matches(mapOf("watch" to "place", "place" to "home"), event("home", "arrive")))
        assertFalse(DeviceEvents.matches(mapOf("watch" to "place"), event("home", "arrive")))
        // An event from a circle of another radius is another circle's.
        assertTrue(DeviceEvents.matches(arriveHome, event("home", "arrive") + ("radius" to 150L)))
        assertFalse(DeviceEvents.matches(arriveHome, event("home", "arrive") + ("radius" to 500L)))
        assertTrue(DeviceEvents.matches(arriveHome - "radius", event("home", "arrive") + ("radius" to 150L)))
    }

    @Test
    fun `an alert is an event only when it changes where the phone was known to be`() {
        val arrive = PlacePresence.alert(inside = false, entering = true)
        assertEquals(PlacePresence.Change(true, DeviceEvents.ARRIVE), arrive)
        assertEquals(
            PlacePresence.Change(false, DeviceEvents.LEAVE),
            PlacePresence.alert(inside = true, entering = false),
        )
        // Android says "entered" again for a place the phone is in, after a reboot or when the alert is set anew.
        assertEquals(PlacePresence.Change(true, null), PlacePresence.alert(inside = true, entering = true))
        // Where it was not known, an alert only says where it is.
        assertEquals(PlacePresence.Change(true, null), PlacePresence.alert(inside = null, entering = true))
        assertEquals(PlacePresence.Change(false, null), PlacePresence.alert(inside = null, entering = false))
        assertEquals(PlacePresence.Change(false, null), PlacePresence.alert(inside = false, entering = false))
    }

    @Test
    fun `a position is inside a place within the radius, or within its accuracy when that is larger`() {
        // About 111 meters north of home.
        val north = home.latitude + 0.001
        assertTrue(PlacePresence.inside(home, 150.0, north, home.longitude))
        assertFalse(PlacePresence.inside(home, 100.0, north, home.longitude))
        assertTrue(PlacePresence.inside(home, 100.0, north, home.longitude, accuracyMeters = 200.0))
        assertFalse(PlacePresence.inside(home, 150.0, home.latitude + 0.01, home.longitude, accuracyMeters = 30.0))
    }
}

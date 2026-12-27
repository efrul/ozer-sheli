package io.github.efrul.ozersheli.engine

import io.github.efrul.ozersheli.engine.EngineFixtures.interpretation
import io.github.efrul.ozersheli.nlu.CompoundInterpretation
import io.github.efrul.ozersheli.nlu.CompoundKind
import io.github.efrul.ozersheli.nlu.SlotValue
import io.github.efrul.ozersheli.nlu.TimePreference
import io.github.efrul.ozersheli.nlu.Zmanim
import io.github.efrul.ozersheli.nlu.slots.HebrewDateTimes
import io.github.efrul.ozersheli.nlu.slots.HebrewDates
import io.github.efrul.ozersheli.nlu.slots.HebrewTimes
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** Days and hours of a saved plan that are of the moment it runs (plan-ir.md §3). */
class SaidTimesTest {
    // Wednesday 2026-12-16 14:00.
    private val now = EngineFixtures.NOW
    private val params = EngineFixtures.registry().tool("reminders.create")!!.tool.params
    private val alarm = EngineFixtures.registry().tool("alarm.set")!!.tool.params

    private fun dateTime(said: String, at: LocalDateTime = now) =
        SlotValue.DateTime(HebrewDateTimes.parse(said, at)!!, said)

    private fun keptOf(value: SlotValue): Map<String, String> =
        SaidTimes.kept(interpretation("reminders.create", "when" to value), params, now)

    @Test
    fun `what is said by the moment is kept in words, and a date or an hour of its own is not`() {
        for (said in listOf("בעוד שעה", "מחר בשמונה", "ביום ראשון בעשר", "הערב")) {
            assertEquals(mapOf("when" to said), keptOf(dateTime(said)), said)
        }
        // The hour that is said is the same at any hour of the day, and so is a date with its year.
        val six = SlotValue.Time(HebrewTimes.parse("שש בבוקר", now, TimePreference.FUTURE)!!, "שש בבוקר")
        assertEquals(emptyMap<String, String>(), SaidTimes.kept(interpretation("alarm.set", "time" to six), alarm, now))
        val date = HebrewDates.parse("5 בינואר 2030", now.toLocalDate())!!.atTime(9, 0)
        assertEquals(emptyMap<String, String>(), keptOf(SlotValue.DateTime(date, "5 בינואר 2030")))
    }

    @Test
    fun `words that do not say the value again are not kept in its place`() {
        val moved = SlotValue.DateTime(now.plusHours(3), "בעוד שעה")
        assertEquals(emptyMap<String, String>(), keptOf(moved))
        assertEquals(emptyMap<String, String>(), keptOf(SlotValue.DateTime(now.plusHours(3), "")))
        assertEquals(emptyMap<String, String>(), keptOf(SlotValue.DateTime(now.plusHours(3), "כשיהיה לי זמן")))
    }

    @Test
    fun `the words are read when the plan runs`() {
        val spec = params.getValue("when")
        assertEquals("2026-12-16T15:00", SaidTimes.read("בעוד שעה", spec, now))
        assertEquals("2026-12-31T00:30", SaidTimes.read("בעוד שעה", spec, LocalDateTime.of(2026, 12, 30, 23, 30)))
        assertEquals("2026-12-31T08:00", SaidTimes.read("מחר בשמונה", spec, LocalDateTime.of(2026, 12, 30, 7, 0)))
        assertNull(SaidTimes.read("כשיהיה לי זמן", spec, now))
        assertEquals("15:00", SaidTimes.read("בעוד שעה", alarm.getValue("time"), now))
    }

    /** As the editor of automations writes the time that is chosen for a reminder (`ReminderTimes` in the app). */
    @Test
    fun `a while that was chosen, and an hour of the clock, are read from the run on`() {
        val spec = params.getValue("when")
        val run = LocalDateTime.of(2026, 12, 30, 21, 40)
        for (minutes in 1L..1_440L) {
            val said = "בעוד " + HebrewText.duration(minutes * 60)
            assertEquals(run.plusMinutes(minutes).toString(), SaidTimes.read(said, spec, run), said)
        }
        // With its part of the day: "בשעה 10:00", said at night, is ten at night.
        for (from in listOf(run, run.withHour(3), run.withHour(9), run.withHour(13))) {
            for (hour in 0..23) {
                val part = when (hour) {
                    in 1..3 -> " בלילה"
                    in 4..11 -> " בבוקר"
                    12 -> " בצהריים"
                    else -> ""
                }
                for (minute in listOf(0, 7, 30, 59)) {
                    val at = from.toLocalDate().atTime(hour, minute)
                    val next = if (at > from) at else at.plusDays(1)
                    val said = "בשעה %02d:%02d%s".format(hour, minute, part)
                    assertEquals(next.toString(), SaidTimes.read(said, spec, from), "$said, $from")
                }
            }
        }
    }

    /** Sunset is at 16:38 today, and a minute later every day after it. */
    private val zmanim = Zmanim { id, date, _ ->
        val days = ChronoUnit.DAYS.between(now.toLocalDate(), date)
        if (id == "sunset") date.atTime(16, 38).plusMinutes(days) else null
    }

    @Test
    fun `a time by a zman follows the sun`() {
        val spec = params.getValue("when")
        val said = "עשרים דקות לפני השקיעה"
        val read = interpretation(
            "reminders.create",
            "when" to SlotValue.DateTime(now.withHour(16).withMinute(18), said),
        )
        assertEquals(mapOf("when" to said), SaidTimes.kept(read, params, now, zmanim))
        assertEquals("2026-12-16T16:18", SaidTimes.read(said, spec, now, zmanim))
        assertEquals("2026-12-26T16:28", SaidTimes.read(said, spec, now.plusDays(10), zmanim))
        assertEquals("16:18", SaidTimes.read(said, alarm.getValue("time"), now, zmanim))
        // Where the user is, is not known: it says no time. It is one all the same, for a plan that is checked.
        assertNull(SaidTimes.read(said, spec, now))
        assertTrue(SaidTimes.isTime(said, spec))
        assertTrue(SaidTimes.isTime("בעוד שעה", spec))
        assertFalse(SaidTimes.isTime("לפני הפגישה", spec))
    }

    @Test
    fun `a reminder in an hour is an hour after its automation runs, each time`() = runTest {
        val clock = MovingClock(now)
        val reminders = FakeBuiltin("reminders.create")
        val headphones = FakeBuiltin("trigger.location.arrive") {
            BuiltinResult(data = mapOf("watch" to "place", "text" to "כשמגיעים הביתה"))
        }
        val request = "כשאני מגיע הביתה תזכירו לי בעוד שעה להוציא כביסה"
        val saved = mutableListOf<Pair<Plan, AutomationText>>()
        val engine = DefaultAssistantEngine(
            TableRecognizer(
                compound = mapOf(
                    request to CompoundInterpretation(
                        kind = CompoundKind.AUTOMATION,
                        trigger = interpretation("trigger.location.arrive", "place" to SlotValue.Text("הבית")),
                        steps = listOf(
                            interpretation(
                                "reminders.create",
                                "text" to SlotValue.Text("להוציא כביסה"),
                                "when" to dateTime("בעוד שעה"),
                            ),
                        ),
                        score = 0.9,
                    ),
                ),
            ),
            EngineFixtures.registry(),
            listOf(reminders, headphones),
            RecordingLauncher(),
            clock = clock,
            options = EngineOptions(
                automations = object : AutomationSink {
                    override suspend fun save(plan: Plan): Boolean = false

                    override suspend fun save(plan: Plan, text: AutomationText): Boolean = saved.add(plan to text)
                },
            ),
        )
        val asked = engine.handle(Request(request)) as Response.NeedsConfirmation
        assertEquals("לשמור אוטומציה? בכל פעם שמגיעים הביתה: תזכורת חדשה: להוציא כביסה, בעוד שעה", asked.summary)
        engine.confirm(asked.token)

        val (plan, text) = saved.single()
        assertEquals("תזכורת חדשה: להוציא כביסה, בעוד שעה", text.steps)
        assertEquals(PlanJson.parse(PlanJson.encode(plan)), plan, "it is kept as it is")
        val steps = plan.copy(kind = PlanKind.IMMEDIATE, trigger = null)
        for (at in listOf(now.plusDays(2), now.plusDays(9).plusMinutes(20))) {
            clock.now = at
            engine.run(steps, "כביסה")
            assertEquals(at.plusHours(1).toString(), reminders.calls.last()["when"].toString())
        }
        assertEquals(2, reminders.calls.size)
    }

    private class MovingClock(var now: LocalDateTime) : Clock() {
        override fun getZone(): ZoneId = ZoneId.of("Asia/Jerusalem")
        override fun withZone(zone: ZoneId): Clock = this
        override fun instant(): Instant = now.atZone(zone).toInstant()
    }
}

package io.github.efrul.ozersheli.data

import io.github.efrul.ozersheli.data.action.Action
import io.github.efrul.ozersheli.data.action.ActionCatalog
import io.github.efrul.ozersheli.data.action.ActionDoes
import io.github.efrul.ozersheli.data.action.AppScreen
import io.github.efrul.ozersheli.data.action.ShowWhen
import io.github.efrul.ozersheli.data.action.Switch
import io.github.efrul.ozersheli.data.model.HistoryEntry
import io.github.efrul.ozersheli.data.suggest.SuggestionFeed
import io.github.efrul.ozersheli.data.suggest.SuggestionFit
import io.github.efrul.ozersheli.data.suggest.SuggestionRanker
import io.github.efrul.ozersheli.data.suggest.SuggestionReason.Kind
import io.github.efrul.ozersheli.data.suggest.SuggestionRules
import io.github.efrul.ozersheli.data.suggest.SuggestionSignals
import io.github.efrul.ozersheli.data.suggest.SuggestionTiming
import io.github.efrul.ozersheli.data.suggest.UpcomingReminder
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/** The offline ranker (docs/design/screens.md §1, "הצעות חכמות"). Wednesday 2026-12-16, 08:30 in Jerusalem. */
class SuggestionRankerTest {
    private val zone = ZoneId.of("Asia/Jerusalem")
    private val today = LocalDate.of(2026, 12, 16)
    private val now = at(0, 8, 30)
    private val ranker = SuggestionRanker()
    private var nextId = 1L

    private fun at(daysAgo: Long, hour: Int, minute: Int = 0): Instant =
        ZonedDateTime.of(today.minusDays(daysAgo), LocalTime.of(hour, minute), zone).toInstant()

    private fun entry(text: String, tool: String?, time: Instant, outcome: String = "done") = HistoryEntry(
        id = nextId++,
        text = text,
        source = "typed",
        outcome = outcome,
        toolId = tool,
        createdAt = time.toEpochMilli(),
    )

    private fun rank(
        history: List<HistoryEntry> = emptyList(),
        pinned: List<String> = emptyList(),
        signals: SuggestionSignals = SuggestionSignals(),
        time: Instant = now,
    ) = ranker.rank(time, zone, history, pinned, signals)

    @Test
    fun newInstallOffersTheStartersWithTheMorningFirst() {
        val ranked = rank()
        assertEquals(
            listOf("agenda", "note", "reminder", "timer", "shopping", "torch", "battery", "alarm", "media", "shabbat"),
            ranked.map { it.id },
        )
        assertEquals("שעות הבוקר", ranked.first().explanation)
        assertEquals(SuggestionRanker.STARTER_TEXT, ranked[1].explanation)
        assertTrue(ranked.none { it.pinned })
    }

    @Test
    fun frequentUseRanksFirstAndSaysHowOften() {
        val history = (1L..5L).map { entry("להדליק את הפנס", "torch.set", at(it, 21)) }
        val first = rank(history).first()
        assertEquals("torch", first.id)
        assertEquals(Kind.USED_OFTEN, first.reasons.first().kind)
        assertEquals("השתמשתם בזה 5 פעמים בחודש האחרון", first.explanation)
    }

    @Test
    fun habitsOfHourAndWeekdayAreExplained() {
        val history = listOf(7L, 14L, 21L, 28L).map { entry("כמה סוללה נשארה?", "battery.status", at(it, 8, 15)) }
        val battery = rank(history).first()
        assertEquals("battery", battery.id)
        val kinds = battery.reasons.map { it.kind }
        assertTrue(kinds.containsAll(listOf(Kind.USUAL_HOUR, Kind.USUAL_DAY, Kind.USED_OFTEN)))
        assertTrue(battery.reasons.any { it.text == "בדרך כלל בימי רביעי" })
        assertTrue(battery.reasons.any { it.text == "בדרך כלל בשעה הזו" })
    }

    @Test
    fun repeatedRequestsBecomeActionsOfTheirOwn() {
        val history = listOf(
            entry("תתקשר לאמא", "phone.call", at(3, 18)),
            entry("תתקשר לאמא", "phone.call", at(2, 18)),
            entry("תתקשר לאמא?", "phone.call", at(1, 18)),
            entry("תתקשר לאבא", "phone.call", at(1, 19)),
        )
        val ranked = rank(history)
        val mom = ranked.first { it.id == "say:תתקשר לאמא" }
        assertEquals("תתקשר לאמא", mom.action.label)
        assertEquals(ActionDoes.Say("תתקשר לאמא?"), mom.action.does)
        assertEquals("phone.call", mom.action.icon)
        assertEquals("השתמשתם בזה 3 פעמים בחודש האחרון", mom.explanation)
        assertEquals("3 פעמים בחודש", mom.hint)
        assertTrue("said once is not a habit", ranked.none { it.id == "say:תתקשר לאבא" })

        // The app names it with the NLU's neutral name; what runs is still the request.
        val named = SuggestionRanker(labeler = { if (it == "תתקשר לאמא") "להתקשר לאמא" else it })
            .rank(now, zone, history)
            .first { it.id == "say:תתקשר לאמא" }
        assertEquals("להתקשר לאמא", named.action.label)
        assertEquals(ActionDoes.Say("תתקשר לאמא?"), named.action.does)
    }

    @Test
    fun requestsThatCreateSomethingAreNotLearned() {
        val history = (1L..3L).map { entry("פתק: לקנות חלב", "notes.create", at(it, 12)) }
        val ranked = rank(history)
        assertTrue(ranked.none { it.id.startsWith(SuggestionRanker.LEARNED_PREFIX) })
        assertEquals("השתמשתם בזה 3 פעמים בחודש האחרון", ranked.first { it.id == "note" }.explanation)
    }

    @Test
    fun answersToQuestionsAreNotLearned() {
        val history = (1L..3L).flatMap { day ->
            listOf(
                entry("תזכורת", null, at(day, 12), outcome = "needs_input"),
                entry("בשמונה", "reminders.create", at(day, 12).plusSeconds(30)),
            )
        }
        val ranked = rank(history)
        assertTrue(ranked.none { it.id.startsWith(SuggestionRanker.LEARNED_PREFIX) })
        assertEquals("השתמשתם בזה 3 פעמים בחודש האחרון", ranked.first { it.id == "reminder" }.explanation)
    }

    @Test
    fun aConfirmedRequestCountsOnce() {
        val history = (1L..2L).flatMap { day ->
            listOf(
                entry("תתקשר לאמא", "phone.call", at(day, 18), outcome = "confirm"),
                entry("תתקשר לאמא", "phone.call", at(day, 18).plusSeconds(5)),
            )
        }
        val mom = rank(history).first { it.id == "say:תתקשר לאמא" }
        assertEquals("השתמשתם בזה פעמיים בחודש האחרון", mom.explanation)
    }

    @Test
    fun aLearnedPhrasingReplacesTheGenericAction() {
        val history = (1L..3L).map { entry("כמה בטריה יש", "battery.status", at(it, 21)) }
        val ids = rank(history).map { it.id }
        assertTrue("say:כמה בטריה יש" in ids)
        assertFalse("battery" in ids)
        assertTrue("a pinned action stays", "battery" in rank(history, pinned = listOf("battery")).map { it.id })
    }

    @Test
    fun aSwitchCountsTheRequestsThatItDoesWithoutWords() {
        val history = (1L..3L).map { entry("תדליק פנס", "torch.set", at(it, 21)) } +
            (4L..5L).map { entry("פנס", "torch.toggle", at(it, 21)) }
        val ranked = rank(history)
        assertTrue(ranked.none { it.id.startsWith(SuggestionRanker.LEARNED_PREFIX) })
        val torch = ranked.first()
        assertEquals(ActionCatalog.TORCH, torch.id)
        assertEquals(ActionDoes.Toggle(Switch.TORCH), torch.action.does)
        assertEquals("השתמשתם בזה 5 פעמים בחודש האחרון", torch.explanation)
    }

    @Test
    fun pinsOfEveryStarterIdStillFindTheirAction() {
        // The ids are those of the suggested actions before 0.5: what was pinned then is pinned now.
        val before = listOf("note", "reminder", "timer", "shopping", "torch", "battery", "agenda", "alarm", "media")
        val ranked = rank(pinned = before + "shabbat")
        assertEquals(before + "shabbat", ranked.take(before.size + 1).map { it.id })
        assertTrue(ranked.take(before.size + 1).all { it.pinned })
        assertEquals(ActionDoes.OpenScreen(AppScreen.NEW_NOTE), ranked.first().action.does)
    }

    @Test
    fun headphonesSuggestMusic() {
        val first = rank(signals = SuggestionSignals(headphones = true)).first()
        assertEquals("media", first.id)
        assertEquals("אוזניות מחוברות", first.explanation)
    }

    @Test
    fun chargingSuggestsBattery() {
        val battery = rank(signals = SuggestionSignals(charging = true)).first { it.id == "battery" }
        assertEquals(Kind.CHARGING, battery.reasons.first().kind)
    }

    @Test
    fun aReminderDueSoonSuggestsTheAgenda() {
        val signals = SuggestionSignals(nextReminder = UpcomingReminder("לקנות חלב", now.plusSeconds(20 * 60)))
        val first = rank(signals = signals).first()
        assertEquals("agenda", first.id)
        assertEquals("תזכורת בעוד 20 דקות: לקנות חלב · שעות הבוקר", first.explanation)
    }

    @Test
    fun anEveningWithoutAnAlarmSuggestsOne() {
        val evening = at(0, 21, 30)
        val noAlarm = rank(time = evening).first()
        assertEquals("alarm", noAlarm.id)
        assertEquals(SuggestionRanker.NO_ALARM_TEXT, noAlarm.reasons.first().text)

        val tomorrow = ZonedDateTime.of(today.plusDays(1), LocalTime.of(6, 30), zone).toInstant()
        val withAlarm = rank(signals = SuggestionSignals(nextAlarm = tomorrow), time = evening)
        assertTrue(withAlarm.first { it.id == "alarm" }.reasons.none { it.kind == Kind.NO_ALARM })
    }

    @Test
    fun candleLightingOffersAReminderBeforeIt() {
        val friday = LocalDate.of(2026, 12, 18)
        val morning = ZonedDateTime.of(friday, LocalTime.of(10, 0), zone).toInstant()
        val candles = ZonedDateTime.of(friday, LocalTime.of(16, 5), zone).toInstant()
        val ranked = rank(signals = SuggestionSignals(candleLighting = candles), time = morning)
        val reminder = ranked.first()
        assertEquals(ActionCatalog.CANDLES, reminder.id)
        assertEquals(ActionDoes.Say("תזכורת להדליק נרות ב-15:35"), reminder.action.does)
        assertEquals("הדלקת נרות היום ב-16:05", reminder.explanation)
        val shabbat = ranked.first { it.id == "shabbat" }
        assertEquals(listOf(Kind.CANDLE_LIGHTING, Kind.DAY_OF_WEEK), shabbat.reasons.map { it.kind })

        val late = ZonedDateTime.of(friday, LocalTime.of(15, 45), zone).toInstant()
        val lateRanked = rank(signals = SuggestionSignals(candleLighting = candles), time = late)
        assertTrue("too late for a reminder", lateRanked.none { it.id == ActionCatalog.CANDLES })
        assertEquals("shabbat", lateRanked.first().id)
    }

    @Test
    fun pinnedActionsComeFirstInPinOrder() {
        val ranked = rank(pinned = listOf("battery", "say:נווט הביתה"))
        assertEquals(listOf("battery", "say:נווט הביתה"), ranked.take(2).map { it.id })
        assertTrue(ranked.take(2).all { it.pinned })
        assertEquals(SuggestionRanker.PINNED_TEXT, ranked.first().reasons.first().text)
        assertEquals(ActionDoes.Say("נווט הביתה"), ranked[1].action.does)
    }

    @Test
    fun oldHistoryIsIgnoredAndRankingIsDeterministic() {
        val old = (90L..95L).map { entry("להדליק את הפנס", "torch.set", at(it, 8)) }
        assertEquals(rank().map { it.id }, rank(old).map { it.id })
        val history = (1L..4L).map { entry("טיימר לעשר דקות", "timer.set", at(it, 8)) }
        assertEquals(rank(history), rank(history))
    }

    @Test
    fun theFeedRanksAndFindsById() = runTest {
        val clock = Clock.fixed(now, zone)
        val history = (1L..3L).map { entry("תתקשר לאמא", "phone.call", at(it, 8)) }
        val feed = SuggestionFeed(
            history = flowOf(history),
            pinned = flowOf(emptyList()),
            signals = { SuggestionSignals(headphones = true) },
            clock = clock,
        )
        val current = feed.current()
        assertEquals("say:תתקשר לאמא", current.first().id)
        assertEquals(current, feed.observe(ticks = flowOf(Unit)).first())

        val hidden = SuggestionFeed(
            history = flowOf(history),
            pinned = flowOf(listOf("battery")),
            signals = { SuggestionSignals(headphones = true) },
            clock = clock,
            hidden = flowOf(setOf("say:תתקשר לאמא", "battery")),
        ).current()
        assertTrue("לא להציע", hidden.none { it.id == "say:תתקשר לאמא" })
        assertTrue("a pinned one stays", hidden.any { it.id == "battery" })
        assertNotNull(feed.find("media"))
        assertNull(feed.find("say:משהו אחר"))
    }

    @Test
    fun whatHasNothingToDoHereIsNotSuggested() = runTest {
        val history = (1L..3L).flatMap {
            listOf(entry("תתקשר לאמא", "phone.call", at(it, 8)), entry("תפתח סיגנל", "apps.open", at(it, 9)))
        }
        val asked = mutableListOf<String>()
        val fit = object : SuggestionFit {
            // What was learned from history takes a while, and the shopping list is known not to be here.
            override suspend fun known(action: Action): Boolean? =
                if (action.id.startsWith("say:")) null else action.id != ActionCatalog.SHOPPING

            override suspend fun fits(action: Action): Boolean {
                asked += action.id
                return action.id != "say:תפתח סיגנל"
            }
        }
        fun feed(pinned: List<String> = emptyList()) = SuggestionFeed(
            history = flowOf(history),
            pinned = flowOf(pinned),
            signals = { SuggestionSignals() },
            clock = Clock.fixed(now, zone),
            fit = fit,
        )
        val (first, second) = feed().observe(ticks = flowOf(Unit)).toList().map { list -> list.map { it.id } }
        assertTrue("$first", "say:תפתח סיגנל" in first && ActionCatalog.SHOPPING !in first)
        assertEquals("it leaves once that is known", first - "say:תפתח סיגנל", second)
        assertEquals(listOf("say:תתקשר לאמא", "say:תפתח סיגנל"), asked.sorted().reversed())

        val now = feed().current().map { it.id }
        assertEquals("the widgets do not wait", first, now)
        assertNotNull("a tile that was drawn before still runs", feed().find(ActionCatalog.SHOPPING))
        val pins = listOf(ActionCatalog.SHOPPING, "say:תפתח סיגנל")
        val kept = feed(pins).observe(ticks = flowOf(Unit)).toList().last().map { it.id }
        assertEquals("what was pinned stays", pins, kept.take(2))
    }

    /** The conditions of the test hold when they are in [holding]. */
    private class Checks(vararg holding: ShowWhen) : SuggestionRules {
        val holding = holding.toMutableSet()

        override suspend fun holds(show: ShowWhen): Boolean? = if (show is ShowWhen.Other) null else show in holding

        override suspend fun why(show: ShowWhen): String = "עד 23:00"
    }

    private val evening = ShowWhen.Hours(LocalTime.of(19, 0), LocalTime.of(23, 0))
    private val mine = Action("my:1", "שלום בית", "lightbulb", ActionDoes.Say("תתקשר לנועה"))

    private fun ruled(
        rules: Map<String, ShowWhen>,
        checks: SuggestionRules,
        pinned: List<String> = emptyList(),
        hidden: Set<String> = emptySet(),
        history: List<HistoryEntry> = emptyList(),
        fit: SuggestionFit = SuggestionFit.Always,
    ) = SuggestionFeed(
        history = flowOf(history),
        pinned = flowOf(pinned),
        signals = { SuggestionSignals() },
        clock = Clock.fixed(now, zone),
        ranker = SuggestionRanker(labeler = { "ל" + it.removePrefix("ת") }),
        hidden = flowOf(hidden),
        personal = flowOf(listOf(mine)),
        fit = fit,
        rules = flowOf(rules),
        checks = checks,
    )

    @Test
    fun anActionWithAConditionIsSuggestedOnlyWhileItHolds() = runTest {
        val checks = Checks(evening)
        val rules = mapOf("wifi" to evening, ActionCatalog.NOTE to ShowWhen.Car, "my:1" to evening)
        val feed = ruled(rules, checks, pinned = listOf(ActionCatalog.TORCH))

        val seen = feed.observe(ticks = flowOf(Unit)).toList()
        val shown = seen.last()
        assertEquals("right after what was pinned", listOf("torch", "wifi", "my:1"), shown.take(3).map { it.id })
        assertEquals("עד 23:00", shown[1].hint)
        assertTrue("not by habits either", shown.none { it.id == ActionCatalog.NOTE })
        assertTrue("before it was checked it is not said to hold", seen.first().none { it.id == "wifi" })
        assertEquals("known from the last check", shown, feed.current())

        checks.holding.clear()
        assertTrue(feed.observe(ticks = flowOf(Unit)).toList().last().none { it.id in rules })
        assertNotNull("a tile that was drawn before still runs", feed.find("wifi"))
        assertNull(feed.find("bluetooth"))
    }

    /** "גישה מהירה" pins what the ranking does not know too, such as the stopwatch; only its condition suggests it. */
    @Test
    fun aConditionAlsoSuggestsAPinnedActionThatIsNotRanked() = runTest {
        val rules = mapOf(ActionCatalog.STOPWATCH to evening, ActionCatalog.TORCH to evening)
        val feed = ruled(rules, Checks(evening), pinned = listOf(ActionCatalog.STOPWATCH, ActionCatalog.TORCH))
        val shown = feed.observe(ticks = flowOf(Unit)).toList().last().map { it.id }
        assertEquals(listOf(ActionCatalog.TORCH, ActionCatalog.STOPWATCH), shown.take(2))
        assertEquals("once each", shown.distinct(), shown)
    }

    @Test
    fun hidingWinsOverACondition() = runTest {
        val feed = ruled(mapOf("wifi" to evening), Checks(evening), hidden = setOf("wifi"))
        assertTrue(feed.observe(ticks = flowOf(Unit)).toList().last().none { it.id == "wifi" })
    }

    @Test
    fun aConditionThatCannotBeCheckedDoesNotHold() = runTest {
        val other = ShowWhen.parse("""{"if":[{"call":"condition.screen","args":{"state":"on"}}]}""")
        val feed = ruled(mapOf(ActionCatalog.NOTE to other), Checks(other))
        assertTrue(feed.observe(ticks = flowOf(Unit)).toList().last().none { it.id == ActionCatalog.NOTE })
    }

    @Test
    fun theChoicesAreWhatCanBeSuggestedAndWhen() = runTest {
        val history = (1L..3L).map { entry("תתקשר לאמא", "phone.call", at(it, 8)) }
        val fit = object : SuggestionFit {
            override suspend fun known(action: Action): Boolean? = fits(action)

            override suspend fun fits(action: Action): Boolean = action.id != ActionCatalog.SHOPPING
        }
        val feed = ruled(
            rules = mapOf("wifi" to evening, ActionCatalog.NOTE to ShowWhen.Car, "my:1" to evening),
            checks = Checks(),
            pinned = listOf(ActionCatalog.TORCH),
            hidden = linkedSetOf("battery", "say:תשתיק", "my:1", "candles", "something:new"),
            history = history,
            fit = fit,
        )
        val choices = feed.observeChoices().first()
        fun choice(id: String) = choices.single { it.action.id == id }

        assertEquals("the best first", "say:תתקשר לאמא", choices.first().action.id)
        assertEquals(SuggestionTiming.Habits, choices.first().timing)
        assertTrue(choices.first().hint.isNotEmpty())
        assertTrue("nothing to do with it here", choices.none { it.action.id == ActionCatalog.SHOPPING })
        assertTrue("in \"גישה מהירה\"", choice(ActionCatalog.TORCH).pinned)

        assertEquals(SuggestionTiming.Condition(ShowWhen.Car), choice(ActionCatalog.NOTE).timing)
        assertTrue("it can go back to the ranking", choice(ActionCatalog.NOTE).byHabits)
        assertEquals(SuggestionTiming.Condition(evening), choice("wifi").timing)
        assertFalse("only a condition suggests it", choice("wifi").byHabits)

        val never = choices.filter { it.timing == SuggestionTiming.Never }.map { it.action }
        assertEquals(setOf("battery", "say:תשתיק", "my:1", "candles"), never.map { it.id }.toSet())
        assertEquals("newest first", listOf("candles", "my:1", "say:תשתיק"), (never.map { it.id } - "battery"))
        assertEquals("a learned one is named as the ranking names it", "לשתיק", choice("say:תשתיק").action.label)
    }
}

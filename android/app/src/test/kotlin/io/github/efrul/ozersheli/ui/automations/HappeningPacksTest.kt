package io.github.efrul.ozersheli.ui.automations

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.PlainApp
import io.github.efrul.ozersheli.data.db.OzerDatabase
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.engine.AutomationCheck
import io.github.efrul.ozersheli.engine.Plan
import io.github.efrul.ozersheli.engine.PlanCall
import io.github.efrul.ozersheli.engine.PlanKind
import io.github.efrul.ozersheli.screenshots.Shots
import io.github.efrul.ozersheli.screenshots.WidgetShots
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** What the forms of [Happening] and the tiles make, against the packs of the app: each call is taken, and says itself. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [Shots.SDK], application = PlainApp::class)
class HappeningPacksTest {
    private val graph =
        AppGraph(ApplicationProvider.getApplicationContext<Application>(), WidgetShots.clock, OzerDatabase::inMemory)

    private fun named(name: String): JsonElement = JsonObject(mapOf("query" to JsonPrimitive(name)))

    private fun call(tool: String, vararg args: Pair<String, Any>) = PlanCall(
        tool,
        args.associate { (name, value) ->
            name to when (value) {
                is JsonElement -> value
                is Int -> JsonPrimitive(value)
                else -> JsonPrimitive(value.toString())
            }
        },
    )

    @Test
    fun thePacksTakeWhatTheFormsMake(): Unit = runBlocking {
        val tools = graph.engine.automationTools().map { it.id }.toSet()
        assertEquals(emptyList<String>(), Happening.entries.flatMap { it.tools.asList() } - tools)
        val calls = listOf(
            call("trigger.message"),
            call("trigger.message", "from" to named("אמא")),
            call("trigger.alert", "words" to "משלוח"),
            call("trigger.call.incoming"),
            call("trigger.call.incoming", "from" to named("אמא")),
            call("trigger.call.stranger"),
            call("trigger.call.over", "state" to "ended"),
            call("trigger.call.over", "state" to "missed"),
            call("trigger.event.start"),
            call("trigger.event.start", "before" to 600, "words" to "פגישה"),
            call("trigger.event.end"),
            call("trigger.calendar.change"),
            call("trigger.calendar.change", "state" to "added"),
            call("trigger.calendar.change", "state" to "changed"),
            call("trigger.calendar.change", "state" to "removed"),
            call("trigger.every", "every" to "1h", "from" to "08:00", "to" to "22:00"),
            call("trigger.every.days", "every" to "2w", "time" to "08:00"),
            call("trigger.alarm", "before" to 600),
            call("trigger.nfc"),
            call("trigger.nfc", "tag" to "מיטה"),
            call("trigger.screen.unlock"),
            call("trigger.screen.state", "state" to "on"),
            call("trigger.screen.state", "state" to "off"),
            call("trigger.phone.start"),
            call("condition.zmanim", "light" to "dark"),
            call("condition.zmanim", "light" to "light"),
            call("condition.zmanim", "after" to "sunset"),
            call("condition.zmanim", "before" to "sof_shma"),
            call("condition.place", "place" to "home"),
            call("condition.event"),
            call("condition.event", "words" to "פגישה"),
            call("condition.alert"),
            call("condition.alert", "from" to named("אמא"), "words" to "משלוח"),
        )
        assertEquals(emptyList<PlanCall>(), unsaid(calls))
    }

    @Test
    fun thePacksTakeWhatTheTilesPick(): Unit = runBlocking {
        val tools = graph.engine.automationTools()
        val calls = (AutomationTiles.triggers(tools) + AutomationTiles.conditions(tools)).flatMap {
            it.tiles
        }.flatMap { tile ->
            when (val opens = tile.opens) {
                is Opens.Part -> listOf(opens.call)
                is Opens.Options -> opens.options.map { it.call }
                else -> emptyList()
            }
        }
        assertTrue("$calls", calls.size > 10)
        assertEquals(emptyList<PlanCall>(), unsaid(calls))
    }

    /** Each tile and form of "מה לעשות?", as a step of an automation that can be saved, in words of the page's own. */
    @Test
    fun thePacksTakeWhatIsDone(): Unit = runBlocking {
        val written = listOf(
            call("reminders.create", "text" to "לקחת כביסה", "when" to ReminderTimes.NOW),
            call("reminders.create", "text" to "לקחת כביסה", "when" to ReminderTimes.later(30)),
            call("sms.compose", "contact" to named("אמא"), "text" to "בדרך"),
            call("whatsapp.send", "contact" to named("אמא"), "text" to "בדרך"),
            call("phone.call", "contact" to "אמא"),
            call("phone.call", "contact" to named("אמא")),
            call("notes.create", "text" to "מספר החניה"),
            call("music.play", "query" to "שירים שקטים"),
            call("speech.say", "text" to "ברוכים הבאים"),
            call("notify.show", "text" to "לחבר מטען"),
            call("clipboard.copy", "text" to "שלום"),
            call("navigate.to", "destination" to named("הרצל 1 חיפה")),
            call("navigate.home", "place" to "home"),
            call("steps.wait", "duration" to 300),
            call("steps.restore"),
        )
        val tiles = AutomationTiles.actions(call("trigger.message")).flatMap { it.tiles }.flatMap { tile ->
            when (val opens = tile.opens) {
                is Opens.Part -> listOf(opens.call)
                is Opens.Options -> opens.options.map { it.call }
                is Opens.Length -> opens.ready.map { call(opens.tool, "duration" to it) }
                is Opens.Level -> listOf(10, 70, 100).map { call(opens.tool, "level" to it) }
                else -> emptyList()
            }
        }
        val pieces = AutomationPieces(ApplicationProvider.getApplicationContext())
        val headphones = call("trigger.headphones", "state" to "connected")
        val not = (written + tiles).mapNotNull { call ->
            val step = AutomationTiles.step(call).copy(id = "s1")
            val text = pieces.step(step, null).text
            val plan = Plan(steps = listOf(step), kind = PlanKind.AUTOMATION, trigger = headphones)
            val checked = graph.engine.check(plan, listOf(text))
            "$call $checked".takeIf { checked !is AutomationCheck.Ok || text == "פעולה" }
        }
        assertEquals(emptyList<String>(), not)
        // Every one has an icon of its own.
        assertEquals(
            emptyList<PlanCall>(),
            (written + tiles).filter {
                AutomationPieces.stepIcon(AutomationTiles.step(it)) ==
                    OzerIcons.Bolt
            },
        )
    }

    /**
     * Those of [calls] that do not say themselves. Three cannot here: a phone without NFC, a place that was not saved,
     * and a command, whose words are written on the page.
     */
    private suspend fun unsaid(calls: List<PlanCall>) = calls.filter {
        it.call !in setOf("trigger.nfc", "condition.place", "trigger.said") &&
            (graph.engine.preview(it)?.data?.get("text") as? String).isNullOrBlank()
    }
}

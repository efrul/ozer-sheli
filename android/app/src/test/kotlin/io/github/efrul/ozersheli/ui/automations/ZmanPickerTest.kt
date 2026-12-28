package io.github.efrul.ozersheli.ui.automations

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.PlainApp
import io.github.efrul.ozersheli.assist.EngineFactory
import io.github.efrul.ozersheli.data.db.OzerDatabase
import io.github.efrul.ozersheli.engine.AutomationTool
import io.github.efrul.ozersheli.engine.CallPreview
import io.github.efrul.ozersheli.engine.PlanCall
import io.github.efrul.ozersheli.screenshots.Shots
import io.github.efrul.ozersheli.screenshots.setThemed
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** "לפי איזה זמן?": all the times of the day, and not a few of them (docs/design/screens.md §7). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [Shots.SDK], qualifiers = Shots.MINI_PHONE, application = PlainApp::class)
class ZmanPickerTest {
    @get:Rule
    val compose = createComposeRule()

    private var picked: PlanCall? = null

    private fun open(current: PlanCall? = null) = compose.setThemed {
        WhenPanel(
            tools = listOf("trigger.time.at", "trigger.zmanim").map {
                AutomationTool(
                    it,
                    AutomationTool.Kind.TRIGGER,
                    it,
                    icon = null,
                    tags = emptyList(),
                    params = emptyList(),
                )
            },
            current = current,
            preview = { call ->
                val hour = if (call.args["event"] == JsonPrimitive("sof_shma")) "08:28" else "16:39"
                CallPreview(ok = true, data = mapOf("text" to "בזמן", "time" to hour, "date" to "2026-12-25"))
            },
            onPick = { picked = it },
            onDismiss = {},
        )
    }

    /** The list is written in the app, for its parts and names, so it is held to what the trigger understands. */
    @Test
    fun everyTimeThatCanBeSaidCanBeChosen() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val registry = EngineFactory(app.assets, AppGraph(app, databaseFactory = OzerDatabase::inMemory).packStore)
            .loadRegistry().registry
        val said = registry.packs.map {
            it.pack
        }.single { it.id == "core.automation" }.lists.getValue("zman").map { it.id }
        assertEquals(said.toSet(), ZmanEvent.entries.map { it.id }.toSet())
    }

    @Test
    fun aTimeByOneOfTwoOpinions() {
        open()
        compose.onNodeWithText("זמני היום").performClick()
        compose.onNodeWithText("08:28").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("סוף זמן קריאת שמע").performClick()
        compose.onNodeWithText("לפי המג״א").assertIsSelected()
        compose.onNodeWithText("לפי הגר״א").performClick()
        compose.onNodeWithText("רבע שעה לפני").performClick()
        compose.onNodeWithText("אישור").performClick()
        val expected = mapOf(
            "event" to JsonPrimitive("sof_shma"),
            "before" to JsonPrimitive(900),
            "opinion" to JsonPrimitive("gra"),
        )
        assertEquals(PlanCall("trigger.zmanim", expected), picked)
    }

    /** "מחר בשקיעה" is of one day, which is seen in the form and can be taken off. */
    @Test
    fun theDayOfATimeCanBeTakenOff() {
        open(
            PlanCall(
                "trigger.zmanim",
                mapOf("event" to JsonPrimitive("sunset"), "date" to JsonPrimitive("2026-12-29")),
            ),
        )
        compose.onNodeWithText("יום שלישי, 29 בדצמבר").assertIsSelected().performClick()
        compose.onNodeWithText("אישור").performClick()
        assertEquals(mapOf("event" to JsonPrimitive("sunset")), picked?.args)
    }

    /** "חזרה" goes one step at a time: from the form to all the times, and from them to the tiles. */
    @Test
    fun backIsToAllTheTimes_andThenToTheTiles() {
        open(PlanCall("trigger.zmanim", mapOf("event" to JsonPrimitive("sof_shma"), "opinion" to JsonPrimitive("gra"))))
        compose.onNodeWithText("לפי הגר״א").assertIsSelected()
        compose.onNodeWithContentDescription("חזרה").performClick()
        compose.onNodeWithText("לפי איזה זמן?").assertIsDisplayed()
        // Another time has no opinion to be by.
        compose.onNodeWithText("חצות הלילה").performScrollTo().performClick()
        compose.onNodeWithText("אישור").performClick()
        assertEquals(mapOf("event" to JsonPrimitive("chatzot_layla")), picked?.args)
        compose.onNodeWithContentDescription("חזרה").performClick()
        compose.onNodeWithContentDescription("חזרה").performClick()
        compose.onNodeWithText("מתי?").assertIsDisplayed()
    }
}
